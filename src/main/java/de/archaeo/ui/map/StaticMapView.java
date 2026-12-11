package de.archaeo.ui.map;

import de.archaeo.AppContext;
import de.archaeo.domain.dto.CrudQuery;
import de.archaeo.domain.dto.CrudRow;
import de.archaeo.domain.dto.Option;
import de.archaeo.domain.meta.EntityType;
import de.archaeo.i18n.Messages;
import de.archaeo.security.AuthSession;
import de.archaeo.service.CrudService;
import de.archaeo.ui.Ui;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Статичная карта: Canvas, локальная геометрия, фильтры и кластеры. */
public final class StaticMapView extends BorderPane {
    private static final ExecutorService DB = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "archaeo-static-map");
        thread.setDaemon(true);
        return thread;
    });

    private final AppContext context;
    private final AuthSession session;
    private final Messages messages;
    private final Consumer<Long> openDetail;
    private final CrudService crud;
    private final StaticMapCanvas canvas = new StaticMapCanvas();
    private final ComboBox<Option> epoch = new ComboBox<>();
    private final ComboBox<Option> siteType = new ComboBox<>();
    private final TextField search = new TextField();
    private final Label counter = new Label();
    private final Label noCoordinates = new Label();
    private Map<String, String> filters = Map.of();
    private int total = 0;
    private int withoutCoordinates = 0;

    public StaticMapView(AppContext context, AuthSession session, Messages messages,
                         Consumer<Long> openDetail) {
        this.context = context;
        this.session = session;
        this.messages = messages;
        this.openDetail = openDetail;
        this.crud = new CrudService(context.activeDataSource(), context.activeKind(),
                context.auditService(), session, context.syncService(session));
        setPadding(new Insets(0));
        setTop(toolbar());
        canvas.setOnOpen(id -> openDetail.accept(id));
        StackPane center = new StackPane(canvas);
        center.setMinHeight(420);
        canvas.widthProperty().bind(javafx.beans.binding.Bindings.min(8000, center.widthProperty()));
        canvas.heightProperty().bind(javafx.beans.binding.Bindings.min(6000, center.heightProperty()));
        VBox zoom = new VBox(6,
                Ui.button("+", null, "secondary-button"),
                Ui.button("−", null, "secondary-button"),
                Ui.button(messages.get("map.reset"), FontAwesomeSolid.HOME, "secondary-button"));
        zoom.setAlignment(Pos.TOP_RIGHT);
        zoom.setMaxWidth(180);
        zoom.setPrefWidth(180);
        StackPane.setAlignment(zoom, Pos.TOP_RIGHT);
        StackPane.setMargin(zoom, new Insets(12));
        zoom.getChildren().forEach(node -> {
            if (node instanceof Button button) {
                button.setMaxWidth(178);
                button.setPrefWidth(178);
            }
        });
        ((Button) zoom.getChildren().get(0)).setOnAction(event -> canvas.zoomIn());
        ((Button) zoom.getChildren().get(1)).setOnAction(event -> canvas.zoomOut());
        ((Button) zoom.getChildren().get(2)).setOnAction(event -> canvas.resetView());
        center.getChildren().add(zoom);
        setCenter(center);
        setBottom(legend());
        sceneProperty().addListener((observable, oldScene, scene) -> {
            if (scene != null) {
                applyTheme(scene.getStylesheets().toString());
                scene.getStylesheets().addListener((javafx.collections.ListChangeListener<String>) change ->
                        applyTheme(scene.getStylesheets().toString()));
            }
        });
        loadFilters();
        reload();
    }

    private void applyTheme(String styles) {
        canvas.setDark(styles.contains("dark.css"));
    }

    private VBox toolbar() {
        VBox box = new VBox(8);
        box.setPadding(new Insets(0, 0, 12, 0));
        search.setPromptText(messages.get("cards.search"));
        search.getStyleClass().add("search-pill");
        search.setPrefWidth(360);
        search.textProperty().addListener((observable, oldValue, newValue) -> {
            Map<String, String> next = new LinkedHashMap<>(filters);
            if (newValue == null || newValue.isBlank()) {
                next.remove("__search");
            } else {
                next.put("__search", newValue.trim());
            }
            filters = next;
            reload();
        });
        epoch.setPromptText(messages.get("cards.filter.epoch"));
        siteType.setPromptText(messages.get("cards.filter.type"));
        epoch.getStyleClass().add("filter-chip");
        siteType.getStyleClass().add("filter-chip");
        epoch.setPrefWidth(170);
        siteType.setPrefWidth(170);
        epoch.valueProperty().addListener((observable, oldValue, newValue) -> {
            Map<String, String> next = new LinkedHashMap<>(filters);
            if (newValue == null) {
                next.remove("epoch_id");
            } else {
                next.put("epoch_id", String.valueOf(newValue.id()));
            }
            filters = next;
            reload();
        });
        siteType.valueProperty().addListener((observable, oldValue, newValue) -> {
            Map<String, String> next = new LinkedHashMap<>(filters);
            if (newValue == null) {
                next.remove("site_type");
            } else {
                next.put("site_type", newValue.label());
            }
            filters = next;
            reload();
        });
        Button reset = Ui.button(messages.get("cards.reset"), FontAwesomeSolid.TIMES, "secondary-button");
        reset.setOnAction(event -> {
            filters = Map.of();
            epoch.setValue(null);
            siteType.setValue(null);
            search.clear();
            reload();
        });
        Button export = Ui.button(messages.get("map.exportPng"), FontAwesomeSolid.IMAGE, "secondary-button");
        export.setOnAction(event -> exportPng());
        search.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(search, javafx.scene.layout.Priority.ALWAYS);
        HBox searchRow = Ui.toolbar(search);
        javafx.scene.layout.FlowPane filterRow = new javafx.scene.layout.FlowPane(8, 8,
                epoch, siteType, reset, export, counter);
        box.getChildren().addAll(searchRow, filterRow);
        return box;
    }

    private HBox legend() {
        HBox box = new HBox(14);
        box.setPadding(new Insets(8, 0, 0, 0));
        box.setAlignment(Pos.CENTER_LEFT);
        box.getChildren().addAll(
                legendItem("#BF9959", messages.get("map.legend.other")),
                legendItem("#B5533C", messages.get("map.legend.hillfort")),
                legendItem("#6F7F5E", messages.get("map.legend.settlement")),
                legendItem("#8C6A43", messages.get("map.legend.burial")),
                noCoordinates,
                Ui.spacer(),
                new Label(messages.get("map.attribution")));
        return box;
    }

    private HBox legendItem(String color, String text) {
        Label dot = new Label("●");
        dot.setStyle("-fx-text-fill: " + color + ";");
        return new HBox(5, dot, new Label(text));
    }

    private void loadFilters() {
        Task<Map<String, List<Option>>> task = new Task<>() {
            @Override
            protected Map<String, List<Option>> call() {
                Map<String, List<Option>> result = new LinkedHashMap<>();
                result.put("epoch", crud.options(EntityType.EPOCH));
                result.put("site", crud.distinct(EntityType.MONUMENT, "site_type", 100).stream()
                        .map(value -> new Option(value, value)).toList());
                return result;
            }
        };
        task.setOnSucceeded(event -> {
            epoch.getItems().setAll(task.getValue().get("epoch"));
            siteType.getItems().setAll(task.getValue().get("site"));
        });
        DB.submit(task);
    }

    private void reload() {
        Map<String, String> requested = new LinkedHashMap<>(filters);
        requested.remove("__search");
        Task<List<CrudRow>> task = new Task<>() {
            @Override
            protected List<CrudRow> call() {
                return crud.exportRows(EntityType.MONUMENT,
                        new CrudQuery(filters.getOrDefault("__search", ""), requested,
                                false, 0, 100_000, "name", true), 100_000);
            }
        };
        task.setOnSucceeded(event -> {
            List<MapMarker> markers = new ArrayList<>();
            int missing = 0;
            for (CrudRow row : task.getValue()) {
                if (row.get("latitude") == null || row.get("longitude") == null) {
                    missing++;
                    continue;
                }
                markers.add(new MapMarker(((Number) row.get("monument_id")).longValue(),
                        String.valueOf(row.get("name")),
                        ((Number) row.get("latitude")).doubleValue(),
                        ((Number) row.get("longitude")).doubleValue(),
                        row.get("site_type") == null ? "" : String.valueOf(row.get("site_type")),
                        row.labels().getOrDefault("epoch_id", ""),
                        row.get("district") == null ? "" : String.valueOf(row.get("district"))));
            }
            total = task.getValue().size();
            withoutCoordinates = missing;
            canvas.setMarkers(markers);
            counter.setText(messages.format("map.count", markers.size()));
            noCoordinates.setText(messages.format("map.withoutCoordinates", missing));
        });
        task.setOnFailed(event -> Ui.error(getScene() == null ? null : getScene().getWindow(),
                messages.get("map.error"), messages.get("map.error.text"), task.getException()));
        DB.submit(task);
    }

    private void exportPng() {
        javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
        chooser.setTitle(messages.get("map.exportPng"));
        chooser.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("PNG", "*.png"));
        java.io.File target = Ui.showSaveDialog(chooser, getScene() == null ? null : getScene().getWindow());
        if (target == null) {
            return;
        }
        try {
            javafx.scene.image.WritableImage image = canvas.snapshot(
                    new javafx.scene.SnapshotParameters(), null);
            javax.imageio.ImageIO.write(javafx.embed.swing.SwingFXUtils.fromFXImage(image, null),
                    "png", target);
            Ui.success(getScene() == null ? null : getScene().getWindow(),
                    messages.get("map.exportPng"), target.getAbsolutePath());
        } catch (java.io.IOException e) {
            Ui.error(getScene() == null ? null : getScene().getWindow(),
                    messages.get("map.exportPng"), e.getMessage(), e);
        }
    }

    public StaticMapCanvas canvas() {
        return canvas;
    }
}
