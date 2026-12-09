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
import java.nio.file.Path;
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
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(MonumentsView.class);
    private static final ExecutorService DB = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "archaeo-cards");
        thread.setDaemon(true);
        return thread;
    });

    private final AppContext context;
    private final AuthSession session;
    private final Messages messages;
    private final CrudService crud;
    private final Consumer<Long> openDetail;
    private final FlowPane cards = new FlowPane(14, 14);
    private final FlowPane filters = new FlowPane(8, 8);
    private final Map<String, ComboBox<Option>> filterControls = new LinkedHashMap<>();
    private final TextFieldWithDelay search = new TextFieldWithDelay();
    private final Label pageLabel = new Label();
    private final Label totalLabel = new Label();
    private final ProgressIndicator busy = new ProgressIndicator();
    private final AtomicLong requestCounter = new AtomicLong();
    private CrudQuery query = new CrudQuery("", Map.of(), false, 0, 24, "name", true);
    private CrudView tableMode;
    private boolean cardsVisible = true;
    private StackPane centerHost;
    private int lastPages = 1;
    private Button previousButton;
    private Button nextButton;
    private final ComboBox<String> pageSize = new ComboBox<>();
    private Map<Long, String> covers = Map.of();
    private java.util.Set<String> serverUuids = java.util.Set.of();

    public MonumentsView(AppContext context, AuthSession session, Messages messages,
                         Consumer<Long> openDetail) {
        this.context = context;
        this.session = session;
        this.messages = messages;
        this.openDetail = openDetail;
        this.crud = new CrudService(context.activeDataSource(), context.activeKind(),
                context.auditService(), session, context.syncService(session));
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
        Button reset = resetButton();
        Button table = tableToggleButton();
        Button loadFromApi = apiButton();
        HBox toolbar = Ui.toolbar(
                search,
                Ui.spacer(),
                busy,
                reset,
                table,
                loadFromApi,
                newButton()
        );
        search.setPromptText(messages.get("cards.search"));
        search.getStyleClass().add("search-pill");
        search.setMinWidth(320);
        search.setPrefWidth(520);
        search.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(search, Priority.ALWAYS);
        reset.setText("");
        reset.setTooltip(new javafx.scene.control.Tooltip(messages.get("cards.reset")));
        table.setText("");
        table.setTooltip(new javafx.scene.control.Tooltip(messages.get("cards.table")));
        filters.setHgap(8);
        filters.setVgap(8);
        HBox.setHgrow(filters, Priority.ALWAYS);
        HBox filterRow = new HBox(8, filters);
        filterRow.setAlignment(Pos.CENTER_LEFT);
        filterRow.setPadding(new Insets(0, 0, 12, 0));
        search.delayProperty().addListener((observable, oldValue, newValue) -> {
            query = new CrudQuery(newValue, query.filters(), query.deleted(), 0,
                    query.pageSize(), query.sortColumn(), query.ascending());
            reload();
        });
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

    private Button apiButton() {
        Button button = Ui.button(messages.get("api.button"), FontAwesomeSolid.CLOUD_DOWNLOAD_ALT,
                "secondary-button");
        button.setOnAction(event -> {
            ApiCatalogDialog dialog = new ApiCatalogDialog(context, session, messages,
                    EntityType.MONUMENT, null, this::reload);
            Ui.initOwner(dialog, window());
            dialog.showAndWait();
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
            tableMode.newRecord();
        });
        return button;
    }

    private Button resetButton() {
        Button button = Ui.button(messages.get("cards.reset"), FontAwesomeSolid.TIMES, "secondary-button");
        button.setOnAction(event -> {
            filterControls.values().forEach(combo -> {
                combo.setValue(null);
                combo.getSelectionModel().clearSelection();
            });
            search.clear();
            query = new CrudQuery("", Map.of(), false, 0, query.pageSize(), "name", true);
            reload();
        });
        return button;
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
                Ui.filterPrompt(combo, switch (column) {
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
        Task<CardPage> task = new Task<>() {
            @Override
            protected CardPage call() {
                PageResult<CrudRow> page = crud.list(EntityType.MONUMENT, current);
                java.util.List<String> uuids = page.items().stream()
                        .map(row -> row.get("sync_uuid"))
                        .filter(value -> value != null && !String.valueOf(value).isBlank())
                        .map(String::valueOf).toList();
                return new CardPage(page, context.photoService(session).coverThumbs("monument"),
                        context.syncService(session).serverUuids(EntityType.MONUMENT, uuids));
            }
        };
        task.setOnSucceeded(event -> {
            if (request != requestCounter.get()) {
                return;
            }
            CardPage result = task.getValue();
            PageResult<CrudRow> page = result.page();
            covers = result.covers();
            serverUuids = result.serverUuids();
            if (page.items().isEmpty()) {
                Label empty = new Label(messages.get("cards.empty"));
                empty.getStyleClass().add("muted");
                cards.getChildren().setAll(empty);
            } else {
                cards.getChildren().setAll(page.items().stream().map(this::card).toList());
            }
            lastPages = Math.max(1, page.pages());
            pageLabel.setText(messages.format("crud.page", page.page() + 1, lastPages, page.total()));
            totalLabel.setText(messages.format("cards.total", page.total()));
            if (previousButton != null) {
                previousButton.setDisable(page.page() <= 0);
                nextButton.setDisable(page.page() + 1 >= lastPages);
            }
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
        pageSize.getItems().setAll("12", "24", "48", "96");
        pageSize.setValue(String.valueOf(query.pageSize()));
        pageSize.setOnAction(event -> {
            if (pageSize.getValue() == null) {
                return;
            }
            query = new CrudQuery(query.search(), query.filters(), query.deleted(), 0,
                    Integer.parseInt(pageSize.getValue()), query.sortColumn(), query.ascending());
            reload();
        });
        pager.getChildren().addAll(totalLabel, Ui.spacer(),
                new Label(messages.get("crud.pageSize")), pageSize, pageLabel, previousButton, nextButton);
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
        preview.setMinSize(300, 185);
        preview.setPrefSize(300, 185);
        preview.setMaxSize(300, 185);
        javafx.scene.shape.Rectangle clip = new javafx.scene.shape.Rectangle(300, 185);
        clip.setArcWidth(12);
        clip.setArcHeight(12);
        preview.setClip(clip);
        long id = ((Number) row.get("monument_id")).longValue();
        String localCover = covers.get(id);
        String imageUrl = localCover != null && !localCover.isBlank()
                ? Path.of(localCover).toUri().toString()
                : row.get("image_url") == null ? "" : String.valueOf(row.get("image_url"));
        if (!imageUrl.isBlank()) {
            Node fallback = placeholder(row.get("site_type") == null ? "?" : String.valueOf(row.get("site_type")));
            preview.getChildren().add(fallback);
            ImageLoader.load(imageUrl, image -> {
                preview.getChildren().remove(fallback);
                ImageView view = new ImageView(image);
                view.setSmooth(true);
                ImageFit.cover(view, image, 300, 185);
                preview.getChildren().add(0, view);
            }, error -> log.warn("Не удалось загрузить изображение {}: {}", imageUrl, error.getMessage()));
        } else {
            preview.getChildren().add(placeholder(row.get("site_type") == null ? "?" : String.valueOf(row.get("site_type"))));
        }
        String syncUuid = row.get("sync_uuid") == null ? "" : String.valueOf(row.get("sync_uuid"));
        boolean onServer = !syncUuid.isBlank() && serverUuids.contains(syncUuid);
        Label storage = new Label(messages.get(onServer ? "cards.storage.server" : "cards.storage.local"));
        storage.getStyleClass().addAll("card-published",
                onServer ? "storage-server" : "storage-local");
        StackPane.setAlignment(storage, Pos.TOP_RIGHT);
        StackPane.setMargin(storage, new Insets(10));
        preview.getChildren().add(storage);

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

    private record CardPage(PageResult<CrudRow> page, Map<Long, String> covers,
                            java.util.Set<String> serverUuids) {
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
