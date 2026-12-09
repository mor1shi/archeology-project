package de.archaeo.ui;

import de.archaeo.AppContext;
import de.archaeo.domain.dto.CrudQuery;
import de.archaeo.domain.dto.CrudRow;
import de.archaeo.domain.dto.Option;
import de.archaeo.domain.dto.PageResult;
import de.archaeo.domain.meta.EntityType;
import de.archaeo.domain.meta.FieldDef;
import de.archaeo.ui.map.MapPickerDialog;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import de.archaeo.domain.meta.FieldKind;
import de.archaeo.i18n.Messages;
import de.archaeo.security.AuthSession;
import de.archaeo.service.CrudService;
import de.archaeo.service.ExcavationWorkflowService;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.CustomMenuItem;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Универсальная CRUD-страница: форма, таблица, сортировка, фильтры,
 * множественное выделение, пагинация, корзина и аудит.
 */
public final class CrudView extends BorderPane {
    private static final Logger log = LoggerFactory.getLogger(CrudView.class);
    private static final ExecutorService DB = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "archaeo-crud");
        thread.setDaemon(true);
        return thread;
    });

    private final AppContext context;
    private final AuthSession session;
    private final Messages messages;
    private final EntityType type;
    private final CrudService crud;
    private final ExcavationWorkflowService workflow;
    private final ObservableList<CrudRow> rows = FXCollections.observableArrayList();
    private final Map<String, Node> controls = new LinkedHashMap<>();
    private final Map<String, ComboBox<Option>> relationControls = new LinkedHashMap<>();
    private final Map<EntityType, List<Option>> lookupCache = new LinkedHashMap<>();
    private final TableView<CrudRow> table = new TableView<>();
    private final TextField search = new TextField();
    private final ComboBox<String> pageSize = new ComboBox<>();
    private final Label pageLabel = new Label();
    private int lastPages = 1;
    private Button previousButton;
    private Button nextButton;
    private final CheckBox trash = new CheckBox();
    private final ProgressIndicator busy = new ProgressIndicator();
    private final FlowPane filters = new FlowPane(8, 8);
    private final FlowPane form = new FlowPane(14, 10);
    private final VBox formCard = new VBox(12);
    private final Map<String, ComboBox<String>> filterControls = new LinkedHashMap<>();
    private final List<FieldDef> visibleColumns = new ArrayList<>();

    private CrudQuery query = CrudQuery.firstPage();
    private Object currentId;
    private CrudRow selected;
    private Button saveButton;
    private Button deleteButton;
    private Button restoreButton;
    private Runnable importAction;
    private Runnable exportAction;
    private Map<String, Object> pendingPreset;

    public CrudView(AppContext context, AuthSession session) {
        this(context, session, EntityType.MONUMENT);
    }

    public CrudView(AppContext context, AuthSession session, EntityType type) {
        this.context = context;
        this.session = session;
        this.messages = contextMessages(context);
        this.type = type;
        this.crud = new CrudService(context.activeDataSource(), context.activeKind(),
                context.auditService(), session, context.syncService(session));
        this.workflow = new ExcavationWorkflowService(crud, session, context.notificationService());
        getStyleClass().add("crud-page");
        setPadding(new Insets(0));
        setCenter(buildBody());
        loadOptions();
        reload();
    }

    public void setImportAction(Runnable action) {
        this.importAction = action;
    }

    public void setExportAction(Runnable action) {
        this.exportAction = action;
    }

    /** Сообщение об успехе можно показать после импорта/внешнего изменения. */
    public void refresh() {
        reload();
    }

    public void focusSearch() {
        search.requestFocus();
        search.selectAll();
    }

    public void newRecord() {
        clearForm();
        Node first = form.getChildren().isEmpty() ? null : form.getChildren().get(0);
        if (first != null) {
            first.requestFocus();
        }
    }

    /** Новая запись с предзаполненными полями (например, monument_id). */
    public void newRecord(Map<String, Object> preset) {
        newRecord();
        if (preset == null || preset.isEmpty()) {
            return;
        }
        pendingPreset = preset;
        applyPreset(preset);
    }

    private void applyPreset(Map<String, Object> preset) {
        for (FieldDef field : type.formFields()) {
            if (!preset.containsKey(field.column())) {
                continue;
            }
            Node control = controls.get(field.column());
            Object value = preset.get(field.column());
            if (control instanceof TextField text) {
                text.setText(value == null ? "" : String.valueOf(value));
            } else if (control instanceof TextArea area) {
                area.setText(value == null ? "" : String.valueOf(value));
            } else if (control instanceof DatePicker picker) {
                try {
                    picker.setValue(value == null ? null : LocalDate.parse(String.valueOf(value)));
                } catch (RuntimeException ignored) {
                    picker.setValue(null);
                }
            } else if (control instanceof CheckBox check) {
                check.setSelected(value instanceof Boolean bool ? bool
                        : "1".equals(String.valueOf(value)) || "true".equalsIgnoreCase(String.valueOf(value)));
            } else if (control instanceof ComboBox<?> raw && field.kind() == FieldKind.FK) {
                @SuppressWarnings("unchecked")
                ComboBox<Option> combo = (ComboBox<Option>) raw;
                if (combo.getItems().isEmpty()) {
                    return;
                }
                combo.getItems().stream()
                        .filter(option -> java.util.Objects.equals(
                                String.valueOf(option.id()), String.valueOf(value)))
                        .findFirst().ifPresentOrElse(combo::setValue, () -> combo.setValue(null));
            } else if (control instanceof ComboBox<?> raw) {
                @SuppressWarnings("unchecked")
                ComboBox<String> combo = (ComboBox<String>) raw;
                combo.setValue(value == null ? null : String.valueOf(value));
            }
        }
        currentId = null;
        selected = null;
        saveButton.setDisable(!can("create"));
    }

    public void saveRecord() {
        save();
    }

    public void deleteSelected() {
        delete();
    }

    private Messages contextMessages(AppContext context) {
        return new Messages(context.settingsService().get("app.language", "ru"));
    }

    private Node buildHeader() {
        VBox header = new VBox(10);
        header.getStyleClass().add("page-header");
        Label title = new Label(type.title(messages.isRussian()));
        title.getStyleClass().add("page-heading");
        Label subtitle = new Label(messages.format("crud.subtitle", type.title(messages.isRussian())));
        subtitle.getStyleClass().add("page-subheading");
        HBox titleRow = new HBox(12, new VBox(2, title, subtitle), Ui.spacer(), busy);
        busy.setVisible(false);
        busy.setPrefSize(22, 22);
        header.getChildren().add(titleRow);
        return header;
    }

    private Node buildBody() {
        VBox content = new VBox(12);
        content.getStyleClass().add("crud-content");

        formCard.getStyleClass().add("content-card");
        Label formTitle = new Label(messages.get("crud.form.title"));
        formTitle.getStyleClass().add("card-heading");
        buildForm();
        Button clear = Ui.button(messages.get("crud.new"), org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.PLUS,
                "secondary-button");
        clear.setOnAction(event -> clearForm());
        saveButton = Ui.button(messages.get("common.save"), org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.SAVE,
                "primary-button");
        saveButton.setOnAction(event -> save());
        saveButton.setDisable(!can("create") && !can("update"));
        formCard.getChildren().addAll(formTitle, form, new HBox(8, saveButton, clear));
        content.getChildren().add(formCard);

        HBox primaryActions = Ui.toolbar(
                search,
                trash,
                Ui.spacer(),
                buildWorkflowButton(),
                buildDeleteButton(),
                buildRestoreButton()
        );
        HBox secondaryActions = Ui.toolbar(
                getFilterArea(),
                Ui.spacer(),
                buildColumnMenu(),
                buildImportButton(),
                buildExportButton(),
                buildRefreshButton()
        );
        VBox toolbar = new VBox(8, primaryActions, secondaryActions);
        toolbar.getStyleClass().add("data-toolbar");
        search.setPromptText(messages.get("crud.search"));
        search.getStyleClass().add("search-pill");
        search.setPrefWidth(280);
        search.textProperty().addListener((observable, oldValue, newValue) -> {
            query = new CrudQuery(newValue, query.filters(), query.deleted(), 0,
                    query.pageSize(), query.sortColumn(), query.ascending());
            javafx.animation.PauseTransition pause = new javafx.animation.PauseTransition(
                    javafx.util.Duration.millis(250));
            pause.setOnFinished(event -> reload());
            pause.playFromStart();
        });
        trash.setText(messages.get("crud.trash"));
        trash.selectedProperty().addListener((observable, oldValue, newValue) -> {
            query = query.withDeleted(newValue);
            reload();
        });
        content.getChildren().add(toolbar);

        buildTable();
        VBox.setVgrow(table, Priority.ALWAYS);
        content.getChildren().addAll(table, buildPager());
        return content;
    }

    private Node getFilterArea() {
        filters.getStyleClass().add("filter-row");
        filters.setAlignment(Pos.CENTER_LEFT);
        filters.setMinWidth(0);
        filterControls.clear();
        for (String column : type.filterColumns()) {
            if (!type.hasColumn(column)) {
                continue;
            }
            FieldDef field = type.field(column);
            ComboBox<String> combo = new ComboBox<>();
            combo.setPromptText(field.label(messages.isRussian()));
            combo.getStyleClass().add("filter-chip");
            combo.setPrefWidth(Math.max(130, field.width()));
            combo.valueProperty().addListener((observable, oldValue, newValue) -> {
                Map<String, String> next = new LinkedHashMap<>(query.filters());
                if (newValue == null || newValue.isBlank()) {
                    next.remove(column);
                } else {
                    next.put(column, newValue);
                }
                query = new CrudQuery(query.search(), next, query.deleted(), 0,
                        query.pageSize(), query.sortColumn(), query.ascending());
                reload();
            });
            filterControls.put(column, combo);
            filters.getChildren().add(combo);
        }
        Button reset = Ui.button(messages.get("crud.filters.reset"), null, "link-button");
        reset.setOnAction(event -> {
            filterControls.values().forEach(combo -> combo.setValue(null));
            query = new CrudQuery(query.search(), Map.of(), query.deleted(), 0,
                    query.pageSize(), null, true);
            reload();
        });
        filters.getChildren().add(reset);
        return filters;
    }

    private Button buildRefreshButton() {
        Button button = Ui.button(messages.get("common.refresh"), org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.SYNC_ALT,
                "secondary-button");
        button.setOnAction(event -> reload());
        return button;
    }

    private Button buildDeleteButton() {
        deleteButton = Ui.button(messages.get("crud.delete"), org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.TRASH_ALT,
                "secondary-button danger");
        deleteButton.setOnAction(event -> delete());
        deleteButton.setDisable(!can("delete"));
        return deleteButton;
    }

    private Button buildRestoreButton() {
        restoreButton = Ui.button(messages.get("crud.restore"), org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.UNDO_ALT,
                "secondary-button");
        restoreButton.setOnAction(event -> restore());
        restoreButton.setDisable(!can("restore"));
        return restoreButton;
    }

    private Node buildWorkflowButton() {
        if (type != EntityType.EXCAVATION) {
            return new Label();
        }
        MenuButton menu = new MenuButton(messages.get("workflow.title"));
        menu.getStyleClass().add("secondary-button");
        MenuItem start = new MenuItem(messages.get("workflow.start"));
        start.setOnAction(event -> transition("in_progress"));
        MenuItem complete = new MenuItem(messages.get("workflow.complete"));
        complete.setOnAction(event -> transition("completed"));
        MenuItem reopen = new MenuItem(messages.get("workflow.reopen"));
        reopen.setOnAction(event -> transition("new"));
        menu.getItems().addAll(start, complete, reopen);
        menu.setDisable(!can("update"));
        return menu;
    }

    private void transition(String target) {
        if (!(currentId instanceof Number number)) {
            Ui.warning(window(), messages.get("workflow.title"), messages.get("workflow.select"));
            return;
        }
        async(() -> {
            workflow.transition(number.longValue(), target);
            return null;
        }, ignored -> {
            Ui.success(window(), messages.get("workflow.title"), messages.get("workflow.done"));
            reload();
        });
    }

    private Button buildImportButton() {
        Button button = Ui.button(messages.get("crud.import"), org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.FILE_IMPORT,
                "secondary-button");
        button.setOnAction(event -> {
            if (importAction != null) {
                importAction.run();
            } else {
                ImportWizardDialog dialog = new ImportWizardDialog(context, session, messages, type);
                Ui.initOwner(dialog, window());
                dialog.showAndWait();
                reload();
            }
        });
        button.setDisable(!session.can("import"));
        return button;
    }

    private Button buildExportButton() {
        Button button = Ui.button(messages.get("crud.export"), org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.FILE_EXPORT,
                "secondary-button");
        button.setOnAction(event -> {
            if (exportAction != null) {
                exportAction.run();
            } else {
                java.util.List<CrudRow> selected = new ArrayList<>(table.getSelectionModel().getSelectedItems());
                ExportDialog dialog = new ExportDialog(context, session, messages, type, selected);
                Ui.initOwner(dialog, window());
                dialog.showAndWait();
            }
        });
        button.setDisable(!session.can("export"));
        return button;
    }

    private Node buildColumnMenu() {
        MenuButton menu = new MenuButton(messages.get("crud.columns"));
        menu.getStyleClass().add("secondary-button");
        for (FieldDef field : type.tableFields()) {
            CheckBox check = new CheckBox(field.label(messages.isRussian()));
            check.setSelected(true);
            check.selectedProperty().addListener((observable, oldValue, newValue) -> {
                if (newValue) {
                    if (!visibleColumns.contains(field)) {
                        visibleColumns.add(field);
                    }
                } else {
                    visibleColumns.remove(field);
                }
                rebuildColumns();
            });
            CustomMenuItem item = new CustomMenuItem(check, true);
            menu.getItems().add(item);
        }
        return menu;
    }

    private void buildForm() {
        controls.clear();
        relationControls.clear();
        for (FieldDef field : type.formFields()) {
            if (field.kind() == FieldKind.TIMESTAMP) {
                continue;
            }
            VBox box = new VBox(4);
            Label label = new Label(field.label(messages.isRussian())
                    + (field.required() ? " *" : ""));
            label.getStyleClass().add("field-label");
            Node control = buildControl(field);
            control.setDisable(field.readOnly() || (field.kind() == FieldKind.CHOICE
                    && field.column().equals("status")));
            controls.put(field.column(), control);
            box.getChildren().addAll(label, control);
            box.setPrefWidth(field.kind() == FieldKind.LONG_TEXT ? 420 : 190);
            form.getChildren().add(box);
        }
        if (type == EntityType.MONUMENT && controls.get("latitude") instanceof TextField latField
                && controls.get("longitude") instanceof TextField lonField) {
            Button pick = Ui.button(messages.get("map.picker.button"), FontAwesomeSolid.MAP_MARKED_ALT,
                    "secondary-button");
            pick.setOnAction(event -> {
                Double lat = number(latField.getText());
                Double lon = number(lonField.getText());
                double[] picked = MapPickerDialog.show(getScene() == null ? null : getScene().getWindow(),
                        messages, lat, lon);
                if (picked != null) {
                    latField.setText(String.format(java.util.Locale.ROOT, "%.5f", picked[0]));
                    lonField.setText(String.format(java.util.Locale.ROOT, "%.5f", picked[1]));
                }
            });
            form.getChildren().add(pick);
        }
    }

    private static Double number(String text) {
        try {
            return text == null || text.isBlank() ? null : Double.valueOf(text.replace(',', '.'));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private Node buildControl(FieldDef field) {
        return switch (field.kind()) {
            case LONG_TEXT -> {
                TextArea area = new TextArea();
                area.setPrefRowCount(2);
                area.setWrapText(true);
                yield area;
            }
            case DATE -> new DatePicker();
            case BOOLEAN -> new CheckBox();
            case FK -> {
                ComboBox<Option> combo = new ComboBox<>();
                combo.setMaxWidth(Double.MAX_VALUE);
                combo.setPrefWidth(field.width());
                List<Option> options = lookupCache.get(field.relation());
                if (options != null) {
                    combo.getItems().setAll(options);
                }
                relationControls.put(field.column(), combo);
                yield combo;
            }
            case CHOICE -> {
                ComboBox<String> combo = new ComboBox<>();
                combo.getItems().setAll(field.choices());
                combo.setMaxWidth(Double.MAX_VALUE);
                combo.setPrefWidth(field.width());
                if (field.column().equals("status")) {
                    combo.setConverter(new javafx.util.StringConverter<>() {
                        @Override
                        public String toString(String value) {
                            return value == null ? "" : statusText(value);
                        }

                        @Override
                        public String fromString(String value) {
                            return value;
                        }
                    });
                }
                yield combo;
            }
            default -> {
                TextField text = new TextField();
                text.setPromptText(field.hint(messages.isRussian()));
                yield text;
            }
        };
    }

    private void buildTable() {
        table.setItems(rows);
        table.getStyleClass().add("data-table");
        table.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        table.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);
        table.setPlaceholder(new Label(messages.get("crud.empty")));
        rebuildColumns();
        table.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, newValue) -> {
            if (newValue != null) {
                selected = newValue;
                currentId = newValue.id(type);
                fillForm(newValue);
            }
        });
        table.setRowFactory(view -> {
            javafx.scene.control.TableRow<CrudRow> row = new javafx.scene.control.TableRow<>();
            ContextMenu menu = new ContextMenu();
            MenuItem edit = new MenuItem(messages.get("crud.edit"));
            edit.setOnAction(event -> {
                if (row.getItem() != null) {
                    table.getSelectionModel().select(row.getItem());
                    fillForm(row.getItem());
                }
            });
            MenuItem delete = new MenuItem(messages.get("crud.delete"));
            delete.setOnAction(event -> {
                if (row.getItem() != null) {
                    table.getSelectionModel().select(row.getItem());
                    delete();
                }
            });
            MenuItem restore = new MenuItem(messages.get("crud.restore"));
            restore.setOnAction(event -> {
                if (row.getItem() != null) {
                    table.getSelectionModel().select(row.getItem());
                    restore();
                }
            });
            menu.getItems().addAll(edit, delete, restore);
            row.setContextMenu(menu);
            row.setOnMouseClicked(event -> {
                if (event.getClickCount() == 2 && row.getItem() != null) {
                    fillForm(row.getItem());
                }
            });
            return row;
        });
        table.getSortOrder().addListener((javafx.collections.ListChangeListener<TableColumn<CrudRow, ?>>) change -> {
            if (!table.getSortOrder().isEmpty()) {
                TableColumn<CrudRow, ?> column = table.getSortOrder().get(0);
                String columnId = (String) column.getUserData();
                if (columnId != null) {
                    query = new CrudQuery(query.search(), query.filters(), query.deleted(), 0,
                            query.pageSize(), columnId, column.getSortType()
                            == TableColumn.SortType.ASCENDING);
                    reload();
                }
            }
        });
    }

    private void rebuildColumns() {
        table.getColumns().clear();
        visibleColumns.clear();
        visibleColumns.addAll(type.tableFields());
        for (FieldDef field : visibleColumns) {
            TableColumn<CrudRow, String> column = new TableColumn<>(field.label(messages.isRussian()));
            column.setUserData(field.column());
            column.setCellValueFactory(data -> new ReadOnlyObjectWrapper<>(formatCell(data.getValue(), field)));
            column.setPrefWidth(field.width());
            column.setSortable(true);
            table.getColumns().add(column);
        }
    }

    private String formatCell(CrudRow row, FieldDef field) {
        String value = row.display(field);
        if (value == null || value.isBlank()) {
            return "—";
        }
        if (field.kind() == FieldKind.TIMESTAMP || field.kind() == FieldKind.DATE) {
            try {
                if (value.contains("T")) {
                    Instant instant = Instant.parse(value);
                    return DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
                            .withZone(ZoneId.systemDefault()).format(instant);
                }
                return LocalDate.parse(value).format(DateTimeFormatter.ofPattern("dd.MM.yyyy"));
            } catch (RuntimeException ignored) {
                return value;
            }
        }
        if (field.column().equals("status")) {
            return statusText(value);
        }
        return value;
    }

    private String statusText(String status) {
        return switch (status) {
            case "new" -> messages.get("status.new");
            case "in_progress" -> messages.get("status.inProgress");
            case "completed" -> messages.get("status.completed");
            default -> status;
        };
    }

    private Node buildPager() {
        HBox pager = new HBox(8);
        pager.setAlignment(Pos.CENTER_RIGHT);
        pager.getStyleClass().add("pager");
        previousButton = Ui.button("‹", null, "icon-button");
        previousButton.setOnAction(event -> {
            if (query.page() > 0) {
                query = query.withPage(query.page() - 1);
                reload();
            }
        });
        nextButton = Ui.button("›", null, "icon-button");
        nextButton.setOnAction(event -> {
            if (query.page() + 1 < lastPages) {
                query = query.withPage(query.page() + 1);
                reload();
            }
        });
        pageSize.getItems().setAll("25", "50", "100", "200");
        pageSize.setValue("50");
        pageSize.setOnAction(event -> {
            query = new CrudQuery(query.search(), query.filters(), query.deleted(), 0,
                    Integer.parseInt(pageSize.getValue()), query.sortColumn(), query.ascending());
            reload();
        });
        pager.getChildren().addAll(new Label(messages.get("crud.pageSize")), pageSize,
                Ui.spacer(), pageLabel, previousButton, nextButton);
        return pager;
    }

    private void reload() {
        busy.setVisible(true);
        CrudQuery request = query;
        async(() -> crud.list(type, request), page -> {
            rows.setAll(page.items());
            lastPages = Math.max(1, page.pages());
            pageLabel.setText(messages.format("crud.page", page.page() + 1, lastPages, page.total()));
            if (previousButton != null) {
                previousButton.setDisable(page.page() <= 0);
                nextButton.setDisable(page.page() + 1 >= lastPages);
            }
            busy.setVisible(false);
            if (currentId == null && !rows.isEmpty()) {
                table.getSelectionModel().clearSelection();
            }
        });
    }

    private void loadOptions() {
        List<EntityType> relations = type.formFields().stream()
                .filter(f -> f.kind() == FieldKind.FK && f.relation() != null)
                .map(FieldDef::relation).distinct().toList();
        async(() -> {
            Map<EntityType, List<Option>> loaded = new LinkedHashMap<>();
            relations.forEach(relation -> loaded.put(relation, crud.options(relation)));
            Map<String, List<String>> filterValues = new LinkedHashMap<>();
            for (String column : type.filterColumns()) {
                if (type.hasColumn(column) && type.field(column).kind() != FieldKind.FK) {
                    filterValues.put(column, crud.distinct(type, column, 100));
                }
            }
            return new Options(loaded, filterValues);
        }, options -> {
            lookupCache.putAll(options.lookups());
            relationControls.forEach((column, combo) -> {
                FieldDef field = type.field(column);
                combo.getItems().setAll(lookupCache.getOrDefault(field.relation(), List.of()));
            });
            filterControls.forEach((column, combo) -> combo.getItems()
                    .setAll(options.filters().getOrDefault(column, List.of())));
            if (pendingPreset != null) {
                Map<String, Object> preset = pendingPreset;
                pendingPreset = null;
                applyPreset(preset);
            }
        });
    }

    private void fillForm(CrudRow row) {
        for (FieldDef field : type.formFields()) {
            if (field.kind() == FieldKind.TIMESTAMP) {
                continue;
            }
            Node control = controls.get(field.column());
            Object value = row.get(field.column());
            if (control instanceof TextField text) {
                text.setText(value == null ? "" : String.valueOf(value));
            } else if (control instanceof TextArea area) {
                area.setText(value == null ? "" : String.valueOf(value));
            } else if (control instanceof DatePicker picker) {
                try {
                    picker.setValue(value == null ? null : LocalDate.parse(String.valueOf(value)));
                } catch (RuntimeException e) {
                    picker.setValue(null);
                }
            } else if (control instanceof CheckBox check) {
                check.setSelected((value instanceof Boolean bool && bool)
                        || "1".equals(String.valueOf(value)) || "true".equalsIgnoreCase(String.valueOf(value)));
            } else if (control instanceof ComboBox<?> raw) {
                if (field.kind() == FieldKind.FK) {
                    @SuppressWarnings("unchecked")
                    ComboBox<Option> combo = (ComboBox<Option>) raw;
                    combo.getItems().stream()
                            .filter(option -> Objects.equals(String.valueOf(option.id()), String.valueOf(value)))
                            .findFirst().ifPresentOrElse(combo::setValue, () -> combo.setValue(null));
                } else {
                    @SuppressWarnings("unchecked")
                    ComboBox<String> combo = (ComboBox<String>) raw;
                    combo.setValue(value == null ? null : String.valueOf(value));
                }
            }
        }
        saveButton.setDisable(!can("update"));
    }

    private void clearForm() {
        currentId = null;
        selected = null;
        table.getSelectionModel().clearSelection();
        for (FieldDef field : type.formFields()) {
            Node control = controls.get(field.column());
            if (control instanceof TextField text) {
                text.clear();
            } else if (control instanceof TextArea area) {
                area.clear();
            } else if (control instanceof DatePicker picker) {
                picker.setValue(null);
            } else if (control instanceof CheckBox check) {
                check.setSelected(field.column().equals("published"));
            } else if (control instanceof ComboBox<?> combo) {
                combo.setValue(null);
                if (field.column().equals("status") && field.kind() == FieldKind.CHOICE) {
                    @SuppressWarnings("unchecked")
                    ComboBox<String> statusCombo = (ComboBox<String>) combo;
                    statusCombo.setValue("new");
                }
            }
        }
        saveButton.setDisable(!can("create"));
        controls.forEach((column, control) -> {
            FieldDef field = type.field(column);
            control.setDisable(field.readOnly() || column.equals("status"));
        });
    }

    private void save() {
        Map<String, Object> values = collectValues();
        Object id = currentId;
        async(() -> {
            if (id == null) {
                return crud.create(type, values);
            }
            crud.update(type, id, values);
            return id;
        }, created -> {
            Ui.success(getScene() == null ? null : getScene().getWindow(),
                    messages.get("crud.saved"), type.title(messages.isRussian()));
            currentId = created;
            reload();
            loadOptions();
        });
    }

    private Map<String, Object> collectValues() {
        Map<String, Object> values = new LinkedHashMap<>();
        for (FieldDef field : type.formFields()) {
            if (field.kind() == FieldKind.TIMESTAMP) {
                continue;
            }
            Node control = controls.get(field.column());
            Object value = null;
            if (control instanceof TextField text) {
                value = text.getText();
            } else if (control instanceof TextArea area) {
                value = area.getText();
            } else if (control instanceof DatePicker picker) {
                value = picker.getValue();
            } else if (control instanceof CheckBox check) {
                value = check.isSelected();
            } else if (control instanceof ComboBox<?> combo) {
                Object selected = combo.getValue();
                if (selected instanceof Option option) {
                    value = option.id();
                } else {
                    value = selected;
                }
            }
            if (value != null && (field.kind() == FieldKind.TEXT
                    || field.kind() == FieldKind.LONG_TEXT)
                    && String.valueOf(value).isBlank()) {
                value = null;
            }
            values.put(field.column(), value);
        }
        return values;
    }

    private void delete() {
        if (currentId == null) {
            return;
        }
        if (!Ui.confirm(window(), messages.get("crud.delete.title"),
                messages.format("crud.delete.confirm", type.title(messages.isRussian())), messages)) {
            return;
        }
        Object id = currentId;
        async(() -> {
            crud.softDelete(type, id);
            return null;
        }, ignored -> {
            Ui.success(window(), messages.get("crud.deleted"), type.title(messages.isRussian()));
            clearForm();
            reload();
        });
    }

    private void restore() {
        if (currentId == null) {
            return;
        }
        Object id = currentId;
        async(() -> {
            crud.restore(type, id);
            return null;
        }, ignored -> {
            Ui.success(window(), messages.get("crud.restored"), type.title(messages.isRussian()));
            clearForm();
            reload();
        });
    }

    private boolean can(String action) {
        return session.can("entity." + type.permissionCode() + "." + action);
    }

    private Window window() {
        return getScene() == null ? null : getScene().getWindow();
    }

    private <T> void async(Callable<T> work, Consumer<T> success) {
        Task<T> task = new Task<>() {
            @Override
            protected T call() throws Exception {
                return work.call();
            }
        };
        task.setOnSucceeded(event -> success.accept(task.getValue()));
        task.setOnFailed(event -> {
            busy.setVisible(false);
            Throwable error = task.getException();
            log.warn("Ошибка CRUD {}: {}", type, error == null ? "?" : error.getMessage());
            Ui.error(window(), messages.get("crud.error.title"),
                    messages.get("crud.error.text"), error);
        });
        DB.submit(task);
    }

    private record Options(Map<EntityType, List<Option>> lookups, Map<String, List<String>> filters) {
    }
}
