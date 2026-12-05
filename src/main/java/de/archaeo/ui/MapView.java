package de.archaeo.ui;

import com.fasterxml.jackson.databind.ObjectMapper;
import de.archaeo.AppContext;
import de.archaeo.domain.dto.CrudQuery;
import de.archaeo.domain.dto.CrudRow;
import de.archaeo.domain.dto.Option;
import de.archaeo.domain.meta.EntityType;
import de.archaeo.i18n.Messages;
import de.archaeo.security.AuthSession;
import de.archaeo.service.CrudService;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.web.WebEngine;
import javafx.scene.web.WebView;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Карта памятников: локальный Leaflet, кластеры, тайловый кеш и фильтры. */
public final class MapView extends BorderPane {
    private static final ExecutorService DB = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "archaeo-map");
        thread.setDaemon(true);
        return thread;
    });
    private static final ObjectMapper JSON = new ObjectMapper();
    private static TileCacheServer sharedServer;

    private final AppContext context;
    private final AuthSession session;
    private final Messages messages;
    private final Consumer<Long> openDetail;
    private final CrudService crud;
    private final WebView web = new WebView();
    private final WebEngine engine = web.getEngine();
    private final ComboBox<Option> epoch = new ComboBox<>();
    private final ComboBox<Option> siteType = new ComboBox<>();
    private final Label counter = new Label();
    private final ProgressIndicator busy = new ProgressIndicator();
    private Map<String, String> filters = Map.of();
    private boolean loaded;

    public MapView(AppContext context, AuthSession session, Messages messages, Consumer<Long> openDetail) {
        this.context = context;
        this.session = session;
        this.messages = messages;
        this.openDetail = openDetail;
        this.crud = new CrudService(context.activeDataSource(), context.activeKind(),
                context.auditService(), session, context.syncService(session));
        setPadding(new Insets(0));
        setTop(buildToolbar());
        setCenter(web);
        web.setContextMenuEnabled(false);
        try {
            TileCacheServer server = sharedServer();
            engine.setJavaScriptEnabled(true);
            engine.getLoadWorker().stateProperty().addListener((observable, oldValue, newValue) -> {
                if (newValue == javafx.concurrent.Worker.State.SUCCEEDED) {
                    Object window = engine.executeScript("window");
                    if (window instanceof netscape.javascript.JSObject js) {
                        js.setMember("javaBridge", new Bridge());
                    }
                    loaded = true;
                    reload();
                }
            });
            engine.load(server.mapUrl());
        } catch (Exception e) {
            VBox fallback = new VBox(10, Ui.icon(FontAwesomeSolid.MAP, 40),
                    new Label(messages.get("map.unavailable")),
                    new Label(e.getMessage() == null ? "" : e.getMessage()));
            fallback.setAlignment(Pos.CENTER);
            fallback.getStyleClass().add("empty-state");
            setCenter(fallback);
        }
        loadFilters();
    }

    private static synchronized TileCacheServer sharedServer() throws java.io.IOException {
        if (sharedServer == null) {
            // dataDir передаётся через системное свойство, чтобы сервер мог
            // быть общим для всех открытий экрана.
            String dir = System.getProperty("archaeo.data.dir",
                    System.getProperty("user.home") + "/.archaeo");
            sharedServer = new TileCacheServer(java.nio.file.Path.of(dir), "light");
        }
        return sharedServer;
    }

    private HBox buildToolbar() {
        HBox toolbar = Ui.toolbar();
        toolbar.setPadding(new Insets(0, 0, 12, 0));
        epoch.setPromptText(messages.get("cards.filter.epoch"));
        siteType.setPromptText(messages.get("cards.filter.type"));
        epoch.getStyleClass().add("filter-chip");
        siteType.getStyleClass().add("filter-chip");
        epoch.setPrefWidth(180);
        siteType.setPrefWidth(180);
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
            epoch.setValue(null);
            siteType.setValue(null);
            filters = Map.of();
            reload();
        });
        Button refresh = Ui.button(messages.get("common.refresh"), FontAwesomeSolid.SYNC_ALT, "secondary-button");
        refresh.setOnAction(event -> reload());
        toolbar.getChildren().addAll(epoch, siteType, reset, Ui.spacer(), counter, refresh, busy);
        busy.setVisible(false);
        busy.setPrefSize(22, 22);
        return toolbar;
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
        if (!loaded) {
            return;
        }
        busy.setVisible(true);
        Map<String, String> requested = filters;
        Task<List<CrudRow>> task = new Task<>() {
            @Override
            protected List<CrudRow> call() {
                return crud.exportRows(EntityType.MONUMENT,
                        new CrudQuery("", requested, false, 0, 5000, "name", true), 5000);
            }
        };
        task.setOnSucceeded(event -> {
            List<CrudRow> rows = task.getValue();
            List<Map<String, Object>> items = new ArrayList<>();
            for (CrudRow row : rows) {
                if (row.get("latitude") == null || row.get("longitude") == null) {
                    continue;
                }
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", ((Number) row.get("monument_id")).longValue());
                item.put("name", row.get("name"));
                item.put("lat", row.get("latitude"));
                item.put("lon", row.get("longitude"));
                item.put("epoch", row.labels().get("epoch_id"));
                item.put("district", row.get("district"));
                item.put("wikidata", row.get("wikidata_id"));
                item.put("osm", row.get("osm_id"));
                items.add(item);
            }
            try {
                String json = JSON.writeValueAsString(items);
                String literal = JSON.writeValueAsString(json);
                Platform.runLater(() -> engine.executeScript("setMonuments(" + literal + ")"));
            } catch (Exception e) {
                Ui.error(window(), messages.get("map.error"), messages.get("map.error.text"), e);
            }
            counter.setText(messages.format("map.count", items.size()));
            busy.setVisible(false);
        });
        task.setOnFailed(event -> {
            busy.setVisible(false);
            Ui.error(window(), messages.get("map.error"), messages.get("map.error.text"),
                    task.getException());
        });
        DB.submit(task);
    }

    private javafx.stage.Window window() {
        return getScene() == null ? null : getScene().getWindow();
    }

    /** Мост, который Leaflet вызывает при клике на маркер. */
    public final class Bridge {
        public void openMonument(int id) {
            Platform.runLater(() -> openDetail.accept((long) id));
        }
    }
}
