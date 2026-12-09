package de.archaeo.ui;

import de.archaeo.AppContext;
import de.archaeo.domain.dto.CrudQuery;
import de.archaeo.domain.dto.CrudRow;
import de.archaeo.domain.dto.Option;
import de.archaeo.domain.dto.PageResult;
import de.archaeo.domain.meta.EntityType;
import de.archaeo.i18n.Messages;
import de.archaeo.security.AuthSession;
import de.archaeo.service.CrudService;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/** Карточный каталог артефактов: поиск, фильтры, карточки, таблица и создание. */
public final class ArtifactCardsView extends BorderPane {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ArtifactCardsView.class);
    private static final ExecutorService DB = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "archaeo-artifact-cards");
        thread.setDaemon(true);
        return thread;
    });

    private final AppContext context;
    private final AuthSession session;
    private final Messages messages;
    private final CrudService crud;
    private final Consumer<Long> openDetail;
    private final FlowPane cards = new FlowPane(14, 14);
    private final HBox filters = new HBox(8);
    private final Map<String, ComboBox<Option>> filterControls = new LinkedHashMap<>();
    private final TextFieldWithDelay search = new TextFieldWithDelay();
    private final Label pageLabel = new Label();
    private final Label totalLabel = new Label();
    private final ProgressIndicator busy = new ProgressIndicator();
    private final AtomicLong requestCounter = new AtomicLong();
    private final StackPane centerHost = new StackPane();
    private CrudQuery query = new CrudQuery("", Map.of(), false, 0, 24, "name", true);
    private Map<Long, String> covers = Map.of();
    private java.util.Set<String> serverUuids = java.util.Set.of();
    private CrudView tableMode;
    private boolean cardsVisible = true;
    private int lastPages = 1;
    private Button previousButton;
    private Button nextButton;
    private final ComboBox<String> pageSize = new ComboBox<>();

    public ArtifactCardsView(AppContext context, AuthSession session, Messages messages,
                             Consumer<Long> openDetail) {
        this.context = context;
        this.session = session;
        this.messages = messages;
        this.openDetail = openDetail;
        this.crud = new CrudService(context.activeDataSource(), context.activeKind(),
                context.auditService(), session, context.syncService(session));
        getStyleClass().add("cards-page");
        setTop(buildHeader());
        setCenter(centerHost);
        showCards();
        loadFilterOptions();
        reload();
    }

    public void refresh() {
        if (cardsVisible) {
            reload();
        } else if (tableMode != null) {
            tableMode.refresh();
        }
    }

    public void focusSearch() {
        if (cardsVisible) {
            search.requestFocus();
            search.selectAll();
        } else if (tableMode != null) {
            tableMode.focusSearch();
        }
    }

    public void newRecord() {
        newRecord(null);
    }

    public void newRecord(Map<String, Object> preset) {
        if (tableMode == null) {
            tableMode = new CrudView(context, session, EntityType.ARTIFACT);
        }
        showTable();
        tableMode.newRecord(preset);
    }

    private Node buildHeader() {
        VBox header = new VBox(10);
        header.getStyleClass().add("page-header");
        busy.setVisible(false);
        busy.setPrefSize(22, 22);
        Button reset = resetButton();
        Button table = tableToggleButton();
        Button loadFromApi = apiButton();
        Button create = newButton();
        HBox toolbar = Ui.toolbar(search, Ui.spacer(), busy, reset, table, loadFromApi, create);
        search.setPromptText(messages.get("artifacts.search"));
        search.getStyleClass().add("search-pill");
        search.setMinWidth(320);
        search.setPrefWidth(520);
        search.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(search, Priority.ALWAYS);
        reset.setText("");
        reset.setTooltip(new Tooltip(messages.get("cards.reset")));
        table.setText("");
        table.setTooltip(new Tooltip(messages.get("cards.table")));
        filters.setAlignment(Pos.CENTER_LEFT);
        filters.setPadding(new Insets(0, 0, 12, 0));
        search.delayProperty().addListener((observable, oldValue, newValue) -> {
            query = new CrudQuery(newValue, query.filters(), query.deleted(), 0,
                    query.pageSize(), query.sortColumn(), query.ascending());
            reload();
        });
        return new VBox(8, toolbar, filters);
    }

    private void showCards() {
        cardsVisible = true;
        VBox content = new VBox(10);
        cards.getStyleClass().add("card-grid");
        ScrollPane scroll = new ScrollPane(cards);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("content-scroll");
        cards.prefWrapLengthProperty().bind(scroll.widthProperty().subtract(24));
        VBox.setVgrow(scroll, Priority.ALWAYS);
        content.getChildren().addAll(scroll, buildPager());
        centerHost.getChildren().setAll(content);
    }

    private void showTable() {
        cardsVisible = false;
        if (tableMode == null) {
            tableMode = new CrudView(context, session, EntityType.ARTIFACT);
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
                    EntityType.ARTIFACT, null, this::reload);
            Ui.initOwner(dialog, window());
            dialog.showAndWait();
        });
        return button;
    }

    private Button newButton() {
        Button button = Ui.button(messages.get("cards.create"), FontAwesomeSolid.PLUS, "primary-button");
        button.setDisable(!session.can("entity.artifact.create"));
        button.setOnAction(event -> newRecord());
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
                options.put("collection_id", crud.options(EntityType.COLLECTION));
                options.put("artifact_type", distinctOptions("artifact_type"));
                options.put("material", distinctOptions("material"));
                return options;
            }

            private List<Option> distinctOptions(String column) {
                return crud.distinct(EntityType.ARTIFACT, column, 200).stream()
                        .map(value -> new Option(value, value)).toList();
            }
        };
        task.setOnSucceeded(event -> {
            task.getValue().forEach((column, options) -> {
                ComboBox<Option> combo = new ComboBox<>();
                combo.getItems().setAll(options);
                Ui.filterPrompt(combo, switch (column) {
                    case "epoch_id" -> messages.get("cards.filter.epoch");
                    case "collection_id" -> messages.get("artifacts.filter.collection");
                    case "artifact_type" -> messages.get("artifacts.filter.type");
                    default -> messages.get("artifacts.filter.material");
                });
                combo.getStyleClass().add("filter-chip");
                combo.setPrefWidth(column.endsWith("_id") ? 190 : 170);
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
                PageResult<CrudRow> page = crud.list(EntityType.ARTIFACT, current);
                java.util.List<String> uuids = page.items().stream()
                        .map(row -> row.get("sync_uuid"))
                        .filter(value -> value != null && !String.valueOf(value).isBlank())
                        .map(String::valueOf).toList();
                return new CardPage(page, context.photoService(session).coverThumbs("artifact"),
                        context.syncService(session).serverUuids(EntityType.ARTIFACT, uuids));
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
        long id = ((Number) row.get("artifact_id")).longValue();
        card.setOnMousePressed(event -> {
            if (event.isPrimaryButtonDown() && event.getClickCount() == 1) {
                openDetail.accept(id);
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

        String localCover = covers.get(id);
        String imageUrl = localCover != null && !localCover.isBlank()
                ? Path.of(localCover).toUri().toString()
                : row.get("image_url") == null ? "" : String.valueOf(row.get("image_url"));
        Node fallback = placeholder(row.get("artifact_type") == null
                ? "?" : String.valueOf(row.get("artifact_type")));
        preview.getChildren().add(fallback);
        if (!imageUrl.isBlank()) {
            ImageLoader.load(imageUrl, image -> {
                preview.getChildren().remove(fallback);
                ImageView view = new ImageView(image);
                view.setSmooth(true);
                ImageFit.cover(view, image, 300, 185);
                preview.getChildren().add(0, view);
            }, error -> log.warn("Не удалось загрузить изображение {}: {}", imageUrl, error.getMessage()));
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
        Label inventory = new Label(Ui.text(row.get("inventory_no")));
        inventory.getStyleClass().add("monument-card-meta");
        HBox meta = new HBox(6);
        Label type = new Label(Ui.text(row.get("artifact_type")));
        type.getStyleClass().add("monument-card-meta");
        Label dot = new Label("·");
        dot.getStyleClass().add("monument-card-meta");
        Label material = new Label(Ui.text(row.get("material")));
        material.getStyleClass().add("monument-card-meta");
        meta.getChildren().addAll(type, dot, material);
        HBox sourceRow = new HBox(6);
        sourceRow.setAlignment(Pos.CENTER_LEFT);
        sourceRow.getChildren().addAll(sourceBadge(row), new Label(Ui.text(row.get("storage_place"))));
        sourceRow.getChildren().get(1).getStyleClass().add("monument-card-source");
        bottom.getChildren().addAll(name, inventory, meta, sourceRow);
        card.getChildren().addAll(preview, bottom);
        return card;
    }

    private Node placeholder(String type) {
        VBox box = new VBox(6);
        box.setAlignment(Pos.CENTER);
        box.getStyleClass().add("monument-placeholder");
        box.getChildren().addAll(Ui.icon(FontAwesomeSolid.CUBES, 34), new Label(type));
        return box;
    }

    private Label sourceBadge(CrudRow row) {
        String source = row.get("source_api") != null ? "Wikidata"
                : row.get("external_item_id") != null ? "External" : "Local";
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

    /** TextField с задержкой, чтобы не отправлять запрос на каждый символ. */
    private static final class TextFieldWithDelay extends javafx.scene.control.TextField {
        private final javafx.beans.property.StringProperty delay =
                new javafx.beans.property.SimpleStringProperty("");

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
