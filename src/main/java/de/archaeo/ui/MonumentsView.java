package de.archaeo.ui;

import de.archaeo.AppContext;
import de.archaeo.domain.dto.CrudQuery;
import de.archaeo.domain.dto.CrudRow;
import de.archaeo.domain.dto.Option;
import de.archaeo.domain.dto.PageResult;
import de.archaeo.domain.meta.EntityType;
import de.archaeo.domain.meta.FieldKind;
import de.archaeo.i18n.Messages;
import de.archaeo.security.AuthSession;
import de.archaeo.service.CrudService;
import de.archaeo.service.SavedFilterService;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TextInputDialog;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/** Страница карточек памятников: поиск, чипы, сохранённые фильтры, пагинация. */
public final class MonumentsView extends BorderPane {
    private static final ExecutorService DB = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "archaeo-cards");
        thread.setDaemon(true);
        return thread;
    });

    private final AppContext context;
    private final AuthSession session;
    private final Messages messages;
    private final CrudService crud;
    private final SavedFilterService savedFilters;
    private final Consumer<Long> openDetail;
    private final FlowPane cards = new FlowPane(14, 14);
    private final FlowPane filters = new FlowPane(8, 8);
    private final Map<String, ComboBox<Option>> filterControls = new LinkedHashMap<>();
    private final TextFieldWithDelay search = new TextFieldWithDelay();
    private final Label pageLabel = new Label();
    private final Label totalLabel = new Label();
    private final ProgressIndicator busy = new ProgressIndicator();
    private final AtomicLong requestCounter = new AtomicLong();
    private final MenuButton savedMenu = new MenuButton();
    private CrudQuery query = new CrudQuery("", Map.of(), false, 0, 24, "name", true);
    private CrudView tableMode;
    private boolean cardsVisible = true;
    private StackPane centerHost;

    public MonumentsView(AppContext context, AuthSession session, Messages messages,
                         Consumer<Long> openDetail) {
        this.context = context;
        this.session = session;
        this.messages = messages;
        this.openDetail = openDetail;
        this.crud = new CrudService(context.activeDataSource(), context.activeKind(),
                context.auditService(), session, context.syncService(session));
        this.savedFilters = context.savedFilterService();
        getStyleClass().add("cards-page");
        setTop(buildHeader());
        centerHost = new StackPane();
        setCenter(centerHost);
        showCards();
        loadFilterOptions();
        reload();
    }

    public void focusSearch() {
        if (cardsVisible) {
            search.requestFocus();
            search.selectAll();
        } else if (tableMode != null) {
            tableMode.focusSearch();
        }
    }

    public void refresh() {
        if (cardsVisible) {
            reload();
        } else if (tableMode != null) {
            tableMode.refresh();
        }
    }

    public void newRecord() {
        if (tableMode == null) {
            tableMode = new CrudView(context, session, EntityType.MONUMENT);
        }
        showTable();
        tableMode.newRecord();
    }

    private Node buildHeader() {
        VBox header = new VBox(10);
        header.getStyleClass().add("page-header");
        busy.setVisible(false);
        busy.setPrefSize(22, 22);
        Button saveFilter = saveFilterButton();
        Button reset = resetButton();
        Button table = tableToggleButton();
        HBox toolbar = Ui.toolbar(
                search,
                Ui.spacer(),
                busy,
                savedMenu,
                saveFilter,
                reset,
                table,
                newButton()
        );
        search.setPromptText(messages.get("cards.search"));
        search.getStyleClass().add("search-pill");
        search.setMinWidth(320);
        search.setPrefWidth(520);
        search.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(search, Priority.ALWAYS);
        savedMenu.setText("");
        savedMenu.setGraphic(Ui.icon(FontAwesomeSolid.BOOKMARK, 14));
        savedMenu.setTooltip(new javafx.scene.control.Tooltip(messages.get("cards.savedFilters")));
        saveFilter.setText("");
        saveFilter.setTooltip(new javafx.scene.control.Tooltip(messages.get("cards.saveFilter")));
        reset.setText("");
        reset.setTooltip(new javafx.scene.control.Tooltip(messages.get("cards.reset")));
        table.setText("");
        table.setTooltip(new javafx.scene.control.Tooltip(messages.get("cards.table")));
        filters.setHgap(8);
        filters.setVgap(8);
        HBox.setHgrow(filters, Priority.ALWAYS);
        HBox filterRow = new HBox(8, filters);
        filterRow.setAlignment(Pos.CENTER_LEFT);
        search.delayProperty().addListener((observable, oldValue, newValue) -> {
            query = new CrudQuery(newValue, query.filters(), query.deleted(), 0,
                    query.pageSize(), query.sortColumn(), query.ascending());
            reload();
        });
        savedMenu.getStyleClass().add("secondary-button");
        reloadSavedFilters();
        return new VBox(8, toolbar, filterRow);
    }

    private void showCards() {
        cardsVisible = true;
        VBox content = new VBox(10);
        content.setPadding(new Insets(0));
        cards.getStyleClass().add("card-grid");
        ScrollPane scroll = new ScrollPane(cards);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("content-scroll");
        cards.prefWrapLengthProperty().bind(scroll.widthProperty().subtract(24));
        VBox.setVgrow(scroll, Priority.ALWAYS);
        HBox pager = buildPager();
        content.getChildren().addAll(scroll, pager);
        centerHost.getChildren().setAll(content);
    }

    private void showTable() {
        cardsVisible = false;
        if (tableMode == null) {
            tableMode = new CrudView(context, session, EntityType.MONUMENT);
        }
        centerHost.getChildren().setAll(tableMode);
    }

    private Button tableToggleButton() {
        Button button = Ui.button(messages.get("cards.table"), FontAwesomeSolid.TABLE, "secondary-button");
        button.setOnAction(event -> {
            if (cardsVisible) {
                showTable();
                button.setGraphic(Ui.icon(FontAwesomeSolid.TABLE, 14));
            } else {
                showCards();
                button.setGraphic(Ui.icon(FontAwesomeSolid.TH_LARGE, 14));
            }
        });
        return button;
    }

    private Button newButton() {
        Button button = Ui.button(messages.get("cards.create"), FontAwesomeSolid.PLUS, "primary-button");
        button.setDisable(!session.can("entity.monument.create"));
        button.setOnAction(event -> {
            if (tableMode == null) {
                tableMode = new CrudView(context, session, EntityType.MONUMENT);
            }
            showTable();
            tableMode.refresh();
            button.setText(messages.get("cards.cards"));
        });
        return button;
    }

    private Button saveFilterButton() {
        Button button = Ui.button(messages.get("cards.saveFilter"), FontAwesomeSolid.BOOKMARK, "secondary-button");
        button.setOnAction(event -> {
            TextInputDialog dialog = new TextInputDialog();
            dialog.setTitle(messages.get("cards.saveFilter"));
            dialog.setHeaderText(messages.get("cards.saveFilter.hint"));
            dialog.setContentText(messages.get("cards.saveFilter.name"));
            Optional<String> name = dialog.showAndWait();
            name.filter(value -> !value.isBlank()).ifPresent(value -> {
                Map<String, String> saved = new LinkedHashMap<>(query.filters());
                if (query.search() != null && !query.search().isBlank()) {
                    saved.put("__search", query.search());
                }
                new Thread(() -> {
                    try {
                        savedFilters.save(session.userId(), "monument", value.trim(), saved, false);
                        Platform.runLater(() -> {
                            reloadSavedFilters();
                            Ui.success(window(), messages.get("cards.filterSaved"), value.trim());
                        });
                    } catch (RuntimeException e) {
                        Platform.runLater(() -> Ui.error(window(), messages.get("cards.filterError"),
                                messages.get("cards.filterError.text"), e));
                    }
                }, "saved-filter").start();
            });
        });
        return button;
    }

    private Button resetButton() {
        Button button = Ui.button(messages.get("cards.reset"), FontAwesomeSolid.TIMES, "secondary-button");
        button.setOnAction(event -> {
            filterControls.values().forEach(combo -> combo.setValue(null));
            search.clear();
            query = new CrudQuery("", Map.of(), false, 0, query.pageSize(), "name", true);
            reload();
        });
        return button;
    }

    private void reloadSavedFilters() {
        new Thread(() -> {
            List<SavedFilterService.SavedFilter> loaded = savedFilters.list(session.userId(), "monument");
            Platform.runLater(() -> {
                savedMenu.getItems().clear();
                if (loaded.isEmpty()) {
                    MenuItem empty = new MenuItem(messages.get("cards.noSavedFilters"));
                    empty.setDisable(true);
                    savedMenu.getItems().add(empty);
                    return;
                }
                for (SavedFilterService.SavedFilter filter : loaded) {
                    MenuItem item = new MenuItem(filter.name());
                    item.setOnAction(event -> applySaved(filter));
                    savedMenu.getItems().add(item);
                }
            });
        }, "saved-filters-read").start();
    }

    private void applySaved(SavedFilterService.SavedFilter filter) {
        Map<String, String> values = filter.values();
        filterControls.values().forEach(combo -> combo.setValue(null));
        values.forEach((key, value) -> {
            if (key.equals("__search")) {
                search.setText(value);
            } else {
                ComboBox<Option> combo = filterControls.get(key);
                if (combo != null) {
                    combo.getItems().stream()
                            .filter(option -> String.valueOf(option.id()).equals(value))
                            .findFirst().ifPresent(combo::setValue);
                }
            }
        });
        Map<String, String> applied = new LinkedHashMap<>(values);
        String text = applied.remove("__search");
        query = new CrudQuery(text == null ? "" : text, applied, false, 0,
                query.pageSize(), "name", true);
        reload();
    }

    private void loadFilterOptions() {
        Task<Map<String, List<Option>>> task = new Task<>() {
            @Override
            protected Map<String, List<Option>> call() {
                Map<String, List<Option>> options = new LinkedHashMap<>();
                options.put("epoch_id", crud.options(EntityType.EPOCH));
                options.put("site_type", distinctOptions("site_type"));
                options.put("district", distinctOptions("district"));
                options.put("protection_status", distinctOptions("protection_status"));
                return options;
            }

            private List<Option> distinctOptions(String column) {
                return crud.distinct(EntityType.MONUMENT, column, 200).stream()
                        .map(value -> new Option(value, value)).toList();
            }
        };
        task.setOnSucceeded(event -> {
            task.getValue().forEach((column, options) -> {
                ComboBox<Option> combo = new ComboBox<>();
                combo.getItems().setAll(options);
                combo.setPromptText(switch (column) {
                    case "epoch_id" -> messages.get("cards.filter.epoch");
                    case "site_type" -> messages.get("cards.filter.type");
                    case "district" -> messages.get("cards.filter.region");
                    default -> messages.get("cards.filter.protection");
                });
                combo.getStyleClass().add("filter-chip");
                combo.setPrefWidth(column.equals("epoch_id") ? 190 : 180);
                combo.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
                combo.valueProperty().addListener((observable, oldValue, newValue) -> {
                    Map<String, String> next = new LinkedHashMap<>(query.filters());
                    if (newValue == null) {
                        next.remove(column);
                    } else {
                        next.put(column, String.valueOf(newValue.id()));
                    }
                    query = new CrudQuery(query.search(), next, false, 0,
                            query.pageSize(), query.sortColumn(), query.ascending());
                    reload();
                });
                filterControls.put(column, combo);
                filters.getChildren().add(combo);
            });
        });
        DB.submit(task);
    }

    private void reload() {
        long request = requestCounter.incrementAndGet();
        busy.setVisible(true);
        CrudQuery current = query;
        Task<PageResult<CrudRow>> task = new Task<>() {
            @Override
            protected PageResult<CrudRow> call() {
                return crud.list(EntityType.MONUMENT, current);
            }
        };
        task.setOnSucceeded(event -> {
            if (request != requestCounter.get()) {
                return;
            }
            PageResult<CrudRow> page = task.getValue();
            if (page.items().isEmpty()) {
                Label empty = new Label(messages.get("cards.empty"));
                empty.getStyleClass().add("muted");
                cards.getChildren().setAll(empty);
            } else {
                cards.getChildren().setAll(page.items().stream().map(this::card).toList());
            }
            pageLabel.setText(messages.format("crud.page", page.page() + 1, page.pages(), page.total()));
            totalLabel.setText(messages.format("cards.total", page.total()));
            busy.setVisible(false);
        });
        task.setOnFailed(event -> {
            busy.setVisible(false);
            Ui.error(window(), messages.get("cards.error"), messages.get("cards.error.text"),
                    task.getException());
        });
        DB.submit(task);
    }

    private HBox buildPager() {
        HBox pager = new HBox(8);
        pager.setAlignment(Pos.CENTER_RIGHT);
        pager.getStyleClass().add("pager");
        Button previous = Ui.button("‹", null, "icon-button");
        previous.setOnAction(event -> {
            if (query.page() > 0) {
                query = query.withPage(query.page() - 1);
                reload();
            }
        });
        Button next = Ui.button("›", null, "icon-button");
        next.setOnAction(event -> {
            query = query.withPage(query.page() + 1);
            reload();
        });
        pager.getChildren().addAll(totalLabel, Ui.spacer(), pageLabel, previous, next);
        return pager;
    }

    private Node card(CrudRow row) {
        VBox card = new VBox();
        card.getStyleClass().add("monument-card");
        card.setMinWidth(300);
        card.setPrefWidth(300);
        card.setMaxWidth(300);
        card.setOnMousePressed(event -> {
            if (event.isPrimaryButtonDown() && event.getClickCount() == 1) {
                openDetail.accept(((Number) row.get("monument_id")).longValue());
            }
        });

        StackPane preview = new StackPane();
        preview.getStyleClass().add("monument-preview");
        preview.setMinHeight(185);
        String imageUrl = row.get("image_url") == null ? "" : String.valueOf(row.get("image_url"));
        if (!imageUrl.isBlank()) {
            Image source = new Image(imageUrl, true);
            ImageView image = new ImageView(source);
            image.setPreserveRatio(false);
            image.setSmooth(true);
            image.fitWidthProperty().bind(preview.widthProperty());
            image.fitHeightProperty().bind(preview.heightProperty());
            source.errorProperty().addListener((observable, oldValue, failed) -> {
                if (Boolean.TRUE.equals(failed)) {
                    preview.getChildren().setAll(placeholder(
                            row.get("site_type") == null ? "?" : String.valueOf(row.get("site_type"))));
                }
            });
            preview.getChildren().add(image);
        } else {
            preview.getChildren().add(placeholder(row.get("site_type") == null ? "?" : String.valueOf(row.get("site_type"))));
        }
        Label published = new Label(row.get("published") == null || "true".equalsIgnoreCase(String.valueOf(row.get("published")))
                || "1".equals(String.valueOf(row.get("published"))) ? messages.get("cards.published") : messages.get("cards.draft"));
        published.getStyleClass().add("card-published");
        StackPane.setAlignment(published, Pos.TOP_RIGHT);
        StackPane.setMargin(published, new Insets(10));
        preview.getChildren().add(published);

        VBox bottom = new VBox(3);
        bottom.getStyleClass().add("monument-card-bottom");
        Label name = new Label(Ui.text(row.get("name")));
        name.getStyleClass().add("monument-card-title");
        name.setWrapText(true);
        Label epoch = new Label(Ui.text(row.labels().get("epoch_id")));
        epoch.getStyleClass().add("monument-card-meta");
        HBox meta = new HBox(6);
        Label district = new Label(Ui.text(row.get("district")));
        district.getStyleClass().add("monument-card-meta");
        RegionLine line = new RegionLine();
        meta.getChildren().addAll(epoch, line, district);
        HBox sourceRow = new HBox(6);
        sourceRow.setAlignment(Pos.CENTER_LEFT);
        sourceRow.getChildren().addAll(sourceBadge(row), new Label(Ui.text(row.get("site_type"))));
        sourceRow.getChildren().get(1).getStyleClass().add("monument-card-source");
        bottom.getChildren().addAll(name, meta, sourceRow);
        card.getChildren().addAll(preview, bottom);
        return card;
    }

    private Node placeholder(String siteType) {
        VBox box = new VBox(6);
        box.setAlignment(Pos.CENTER);
        box.getStyleClass().add("monument-placeholder");
        box.getChildren().addAll(Ui.icon(FontAwesomeSolid.LANDMARK, 34), new Label(siteType));
        return box;
    }

    private Label sourceBadge(CrudRow row) {
        String source = row.get("wikidata_id") != null ? "Wikidata"
                : row.get("osm_id") != null ? "OSM" : "Local";
        Label label = new Label(source);
        label.getStyleClass().addAll("source-badge", "source-" + source.toLowerCase());
        return label;
    }

    private javafx.stage.Window window() {
        return getScene() == null ? null : getScene().getWindow();
    }

    private static final class RegionLine extends javafx.scene.layout.Region {
        RegionLine() {
            setPrefWidth(8);
            setMinWidth(8);
        }
    }

    /** TextField с задержкой, чтобы не отправлять запрос на каждый символ. */
    private static final class TextFieldWithDelay extends javafx.scene.control.TextField {
        private final javafx.beans.property.StringProperty delay = new javafx.beans.property.SimpleStringProperty("");

        TextFieldWithDelay() {
            textProperty().addListener((observable, oldValue, newValue) -> {
                javafx.animation.PauseTransition pause = new javafx.animation.PauseTransition(
                        javafx.util.Duration.millis(250));
                pause.setOnFinished(event -> delay.set(newValue == null ? "" : newValue));
                pause.playFromStart();
            });
        }

        javafx.beans.property.StringProperty delayProperty() {
            return delay;
        }
    }
}
