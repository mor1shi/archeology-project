package de.archaeo.ui;

import de.archaeo.AppContext;
import de.archaeo.db.SyncService;
import de.archaeo.domain.meta.EntityType;
import de.archaeo.i18n.Messages;
import de.archaeo.security.AuthSession;
import de.archaeo.service.ApiCacheService;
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
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Экран синхронизации: очередь, конфликты, реплика и статистика кеша API. */
public final class SyncView extends BorderPane {
    private static final ExecutorService DB = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "archaeo-sync");
        thread.setDaemon(true);
        return thread;
    });

    private final AppContext context;
    private final AuthSession session;
    private final Messages messages;
    private final SyncService sync;
    private final ApiCacheService cache;
    private final ObservableList<SyncService.QueueItem> queue = FXCollections.observableArrayList();
    private final TableView<SyncService.QueueItem> queueTable = new TableView<>(queue);
    private final TableView<ApiCacheService.SourceStats> cacheTable = new TableView<>();
    private final Label pendingValue = new Label("0");
    private final Label conflictValue = new Label("0");
    private final Label errorValue = new Label("0");
    private final Label cacheValue = new Label("0");
    private final Label statusValue = new Label("—");
    private final Label lastCheckValue = new Label("—");
    private final Label nextCheckValue = new Label("—");
    private final ComboBox<String> interval = new ComboBox<>();
    private final ProgressIndicator busy = new ProgressIndicator();
    private final ComboBox<EntityType> replicaEntity = new ComboBox<>();

    public SyncView(AppContext context, AuthSession session, Messages messages) {
        this.context = context;
        this.session = session;
        this.messages = messages;
        this.sync = context.syncService(session);
        this.cache = context.apiCacheService();
        VBox content = new VBox(14);
        content.setPadding(new Insets(0));
        content.getChildren().addAll(statusCard(), stats(), toolbar(), queueTable, replicaBar(), cacheCard());
        ScrollPaneBox.wrap(this, content);
        buildTables();
        refresh();
        sync.statusProperty().addListener((observable, oldValue, newValue) ->
                Platform.runLater(this::refresh));
        javafx.animation.Timeline countdown = new javafx.animation.Timeline(
                new javafx.animation.KeyFrame(javafx.util.Duration.seconds(1), event -> updateCountdown()));
        countdown.setCycleCount(javafx.animation.Animation.INDEFINITE);
        countdown.play();
    }

    private Node statusCard() {
        VBox card = new VBox(4,
                statusValue,
                lastCheckValue,
                nextCheckValue);
        card.getStyleClass().add("content-card");
        statusValue.getStyleClass().add("card-heading");
        lastCheckValue.getStyleClass().add("muted");
        nextCheckValue.getStyleClass().add("muted");
        return card;
    }

    private Node stats() {
        HBox row = new HBox(12);
        row.getChildren().addAll(stat(messages.get("sync.pending"), pendingValue, FontAwesomeSolid.CLOCK),
                stat(messages.get("sync.errors"), errorValue, FontAwesomeSolid.TIMES_CIRCLE),
                stat(messages.get("sync.conflicts"), conflictValue, FontAwesomeSolid.EXCLAMATION_TRIANGLE),
                stat(messages.get("sync.received"), cacheValue, FontAwesomeSolid.DATABASE));
        row.getChildren().forEach(node -> HBox.setHgrow(node, Priority.ALWAYS));
        return row;
    }

    private Node stat(String title, Label value, FontAwesomeSolid icon) {
        HBox card = new HBox(16, Ui.icon(icon, 20), new VBox(2, new Label(title), value));
        card.getStyleClass().add("stat-card");
        card.setAlignment(Pos.CENTER_LEFT);
        card.setMaxWidth(Double.MAX_VALUE);
        value.getStyleClass().add("stat-value-small");
        return card;
    }

    private Node toolbar() {
        interval.getItems().addAll("0", "1", "5", "10", "30", "60");
        interval.setValue(context.settingsService().get("sync.interval_minutes", "10"));
        interval.valueProperty().addListener((observable, oldValue, newValue) -> {
            if (newValue != null) {
                context.settingsService().set("sync.interval_minutes", newValue);
            }
        });
        Button check = Ui.button(messages.get("sync.check"), FontAwesomeSolid.PLUG, "secondary-button");
        Button now = Ui.button(messages.get("sync.now"), FontAwesomeSolid.SYNC_ALT, "primary-button");
        Button retry = Ui.button(messages.get("sync.retry"), FontAwesomeSolid.REDO, "secondary-button");
        Button resolve = Ui.button(messages.get("sync.resolve"), FontAwesomeSolid.HANDSHAKE, "secondary-button");
        Button cancel = Ui.button(messages.get("sync.cancel"), FontAwesomeSolid.BAN, "secondary-button");
        cancel.setDisable(true);
        Button clear = Ui.button(messages.get("sync.clearCache"), FontAwesomeSolid.ERASER, "secondary-button");
        check.setOnAction(event -> check());
        now.setOnAction(event -> push());
        retry.setOnAction(event -> retry());
        resolve.setOnAction(event -> resolve());
        clear.setOnAction(event -> clearCache());
        HBox first = Ui.toolbar(check, now, Ui.spacer(), interval, busy);
        HBox second = Ui.toolbar(retry, resolve, cancel, clear, Ui.spacer());
        busy.setVisible(false);
        busy.setPrefSize(22, 22);
        return new VBox(8, first, second);
    }

    private Node replicaBar() {
        HBox bar = Ui.toolbar();
        replicaEntity.getItems().setAll(EntityType.crudEntities());
        replicaEntity.setValue(EntityType.MONUMENT);
        Button refresh = Ui.button(messages.get("sync.replica"), FontAwesomeSolid.DOWNLOAD, "secondary-button");
        refresh.setOnAction(event -> refreshReplica());
        Label explanation = new Label(messages.get("sync.replica.hint"));
        explanation.getStyleClass().add("muted");
        bar.getChildren().addAll(explanation, Ui.spacer(), replicaEntity, refresh);
        return bar;
    }

    private void buildTables() {
        queueTable.getStyleClass().add("data-table");
        queueTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        TableColumn<SyncService.QueueItem, String> created = new TableColumn<>(messages.get("sync.time"));
        created.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                format(data.getValue().createdAt())));
        TableColumn<SyncService.QueueItem, String> entity = new TableColumn<>(messages.get("sync.entity"));
        entity.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                data.getValue().entity() + " #" + data.getValue().entityId()));
        TableColumn<SyncService.QueueItem, String> operation = new TableColumn<>(messages.get("sync.operation"));
        operation.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                data.getValue().op()));
        TableColumn<SyncService.QueueItem, String> status = new TableColumn<>(messages.get("sync.status"));
        status.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                data.getValue().status()));
        TableColumn<SyncService.QueueItem, String> error = new TableColumn<>(messages.get("sync.error"));
        error.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                Ui.text(data.getValue().lastError())));
        queueTable.getColumns().addAll(created, entity, operation, status, error);
        queueTable.setPlaceholder(new Label(messages.get("sync.empty")));
        queueTable.setPrefHeight(300);

        cacheTable.getStyleClass().add("data-table");
        cacheTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        TableColumn<ApiCacheService.SourceStats, String> source = new TableColumn<>(messages.get("sync.source"));
        source.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                data.getValue().source()));
        TableColumn<ApiCacheService.SourceStats, String> all = new TableColumn<>(messages.get("sync.cache.total"));
        all.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                String.valueOf(data.getValue().total())));
        TableColumn<ApiCacheService.SourceStats, String> fresh = new TableColumn<>(messages.get("sync.cache.fresh"));
        fresh.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                String.valueOf(data.getValue().fresh())));
        TableColumn<ApiCacheService.SourceStats, String> stale = new TableColumn<>(messages.get("sync.cache.stale"));
        stale.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                String.valueOf(data.getValue().stale())));
        cacheTable.getColumns().addAll(source, all, fresh, stale);
        cacheTable.setPrefHeight(190);
        cacheTable.setPlaceholder(new Label(messages.get("sync.cache.empty")));
    }

    private Node cacheCard() {
        VBox card = new VBox(8, new Label(messages.get("sync.cache.title")), cacheTable,
                new Label(messages.get("sync.cache.attribution")));
        card.getStyleClass().add("content-card");
        card.getChildren().get(0).getStyleClass().add("card-heading");
        card.getChildren().get(2).getStyleClass().add("muted");
        return card;
    }

    private void updateCountdown() {
        int minutes;
        try {
            minutes = Integer.parseInt(context.settingsService().get("sync.interval_minutes", "10"));
        } catch (NumberFormatException e) {
            minutes = 10;
        }
        Instant last = sync.lastCheck();
        if (minutes <= 0 || last == null || sync.status() == de.archaeo.db.SyncStatus.DISABLED) {
            nextCheckValue.setText(messages.get("sync.next.disabled"));
            return;
        }
        long seconds = Math.max(0, minutes * 60L - java.time.Duration.between(last, Instant.now()).toSeconds());
        nextCheckValue.setText(messages.format("sync.next",
                String.format(java.util.Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)));
    }

    private void refresh() {
        busy.setVisible(true);
        Task<Data> task = new Task<>() {
            @Override
            protected Data call() {
                return new Data(sync.queue(null, 1000), sync.pendingCount(), sync.failedCount(),
                        sync.conflictCount(), cache.stats(), sync.status(), sync.lastCheck());
            }
        };
        task.setOnSucceeded(event -> {
            Data data = task.getValue();
            queue.setAll(data.queue());
            pendingValue.setText(String.valueOf(data.pending()));
            errorValue.setText(String.valueOf(data.errors()));
            conflictValue.setText(String.valueOf(data.conflicts()));
            cacheValue.setText(String.valueOf(data.stats().total()));
            statusValue.setText(statusText(data.status()));
            lastCheckValue.setText(messages.format("sync.lastCheck",
                    data.lastCheck() == null ? "—" : format(data.lastCheck())));
            interval.setValue(context.settingsService().get("sync.interval_minutes", "10"));
            cacheTable.getItems().setAll(data.stats().bySource());
            busy.setVisible(false);
        });
        task.setOnFailed(event -> {
            busy.setVisible(false);
            Ui.error(window(), messages.get("sync.error.title"), messages.get("sync.error.text"),
                    task.getException());
        });
        DB.submit(task);
    }

    private String statusText(de.archaeo.db.SyncStatus status) {
        return switch (status) {
            case DISABLED -> messages.get("sync.status.disabled");
            case OFFLINE -> messages.get("sync.status.offline");
            case SYNCING -> messages.get("sync.status.syncing");
            case PENDING -> messages.get("sync.status.pending");
            case CONFLICT -> messages.get("sync.status.conflict");
            case ERROR -> messages.get("sync.status.error");
            default -> messages.get("sync.status.online");
        };
    }

    private void check() {
        busy.setVisible(true);
        Task<SyncService.ConnectionCheck> task = new Task<>() {
            @Override
            protected SyncService.ConnectionCheck call() {
                return sync.checkConnection();
            }
        };
        task.setOnSucceeded(event -> {
            busy.setVisible(false);
            SyncService.ConnectionCheck check = task.getValue();
            Ui.info(window(), messages.get("sync.check"), check.online()
                    ? messages.get("sync.check.online") : messages.get("sync.check.offline"));
            refresh();
        });
        task.setOnFailed(event -> {
            busy.setVisible(false);
            Ui.error(window(), messages.get("sync.error.title"), messages.get("sync.error.text"),
                    task.getException());
        });
        DB.submit(task);
    }

    private void push() {
        busy.setVisible(true);
        Task<SyncService.PushReport> task = new Task<>() {
            @Override
            protected SyncService.PushReport call() {
                return sync.runCycle("manual");
            }
        };
        task.setOnSucceeded(event -> {
            SyncService.PushReport report = task.getValue();
            busy.setVisible(false);
            if (report.error() != null) {
                Ui.warning(window(), messages.get("sync.push"), report.error());
            } else {
                Ui.success(window(), messages.get("sync.push"),
                        messages.format("sync.push.result", report.applied(), report.conflicts(), report.failed()));
            }
            refresh();
        });
        task.setOnFailed(event -> {
            busy.setVisible(false);
            Ui.error(window(), messages.get("sync.error.title"), messages.get("sync.error.text"),
                    task.getException());
        });
        DB.submit(task);
    }

    private void retry() {
        Task<Void> task = new Task<>() {
            @Override
            protected Void call() {
                sync.retryFailed();
                return null;
            }
        };
        task.setOnSucceeded(event -> refresh());
        task.setOnFailed(event -> Ui.error(window(), messages.get("sync.error.title"),
                messages.get("sync.error.text"), task.getException()));
        DB.submit(task);
    }

    private void resolve() {
        SyncService.QueueItem selected = queueTable.getSelectionModel().getSelectedItem();
        if (selected == null || !"conflict".equals(selected.status())) {
            Ui.warning(window(), messages.get("sync.resolve"), messages.get("sync.resolve.select"));
            return;
        }
        javafx.scene.control.ChoiceDialog<SyncService.Resolution> dialog =
                new javafx.scene.control.ChoiceDialog<>(SyncService.Resolution.LOCAL,
                        SyncService.Resolution.LOCAL, SyncService.Resolution.SERVER, SyncService.Resolution.MERGE);
        Ui.initOwner(dialog, window());
        dialog.setTitle(messages.get("sync.resolve"));
        dialog.setHeaderText(messages.get("sync.resolve.hint"));
        dialog.showAndWait().ifPresent(resolution -> {
            Task<Void> task = new Task<>() {
                @Override
                protected Void call() {
                    sync.resolve(selected.queueId(), resolution);
                    return null;
                }
            };
            task.setOnSucceeded(event -> refresh());
            task.setOnFailed(event -> Ui.error(window(), messages.get("sync.error.title"),
                    messages.get("sync.error.text"), task.getException()));
            DB.submit(task);
        });
    }

    private void refreshReplica() {
        EntityType type = replicaEntity.getValue();
        Task<Integer> task = new Task<>() {
            @Override
            protected Integer call() {
                return sync.refreshReplica(type);
            }
        };
        task.setOnSucceeded(event -> Ui.success(window(), messages.get("sync.replica"),
                messages.format("sync.replica.result", task.getValue(), type.title(messages.isRussian()))));
        task.setOnFailed(event -> Ui.error(window(), messages.get("sync.error.title"),
                messages.get("sync.error.text"), task.getException()));
        DB.submit(task);
    }

    private void clearCache() {
        Task<Integer> task = new Task<>() {
            @Override
            protected Integer call() {
                return cache.invalidate(null, null);
            }
        };
        task.setOnSucceeded(event -> {
            refresh();
            Ui.success(window(), messages.get("sync.clearCache"),
                    messages.format("sync.cache.cleared", task.getValue()));
        });
        task.setOnFailed(event -> Ui.error(window(), messages.get("sync.error.title"),
                messages.get("sync.error.text"), task.getException()));
        DB.submit(task);
    }

    private String format(Instant instant) {
        if (instant == null) {
            return "—";
        }
        return DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm", messages.locale())
                .withZone(ZoneId.systemDefault()).format(instant);
    }

    private javafx.stage.Window window() {
        return getScene() == null ? null : getScene().getWindow();
    }

    private record Data(java.util.List<SyncService.QueueItem> queue, long pending, long errors,
                        long conflicts, ApiCacheService.CacheStats stats,
                        de.archaeo.db.SyncStatus status, Instant lastCheck) {
    }

    /** Небольшой помощник, чтобы не дублировать ScrollPane в каждом экране. */
    private static final class ScrollPaneBox {
        static void wrap(BorderPane pane, Node content) {
            javafx.scene.control.ScrollPane scroll = new javafx.scene.control.ScrollPane(content);
            scroll.setFitToWidth(true);
            scroll.getStyleClass().add("content-scroll");
            pane.setCenter(scroll);
        }
    }
}
