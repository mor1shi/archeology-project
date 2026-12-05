package de.archaeo.ui;

import de.archaeo.AppContext;
import de.archaeo.db.DatabaseKind;
import de.archaeo.domain.dto.CrudQuery;
import de.archaeo.domain.dto.CrudRow;
import de.archaeo.domain.meta.EntityType;
import de.archaeo.domain.meta.FieldDef;
import de.archaeo.i18n.Messages;
import de.archaeo.security.AuthSession;
import de.archaeo.service.ApiCacheService;
import de.archaeo.service.ApiConfigService;
import de.archaeo.service.AuditService;
import de.archaeo.service.BackupService;
import de.archaeo.service.CrudService;
import de.archaeo.service.ReportService;
import de.archaeo.service.UpdateService;
import de.archaeo.service.UserAdminService;
import de.archaeo.ui.component.PasswordInput;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.ListView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.VBox;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Административная панель: пользователи, API, кеш, журналы, корзина, backup, БД. */
public final class AdminView extends BorderPane {
    private static final ExecutorService WORK = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "archaeo-admin");
        thread.setDaemon(true);
        return thread;
    });

    private final AppContext context;
    private final AuthSession session;
    private final Messages messages;
    private final Consumer<Long> openMonument;
    private final UserAdminService users;
    private final ApiConfigService apiConfigs;
    private final ApiCacheService cache;
    private final BackupService backups;
    private final ReportService reports;
    private final UpdateService updates;
    private final CrudService crud;

    public AdminView(AppContext context, AuthSession session, Messages messages,
                     Consumer<Long> openMonument) {
        this.context = context;
        this.session = session;
        this.messages = messages;
        this.openMonument = openMonument;
        this.users = new UserAdminService(context.activeDataSource(), context.activeKind());
        this.apiConfigs = context.apiConfigService();
        this.cache = context.apiCacheService();
        this.backups = new BackupService(context.config(), context.dataSources(), context.activeKind());
        this.reports = new ReportService(context.activeDataSource());
        this.updates = new UpdateService(context.settingsService());
        this.crud = new CrudService(context.activeDataSource(), context.activeKind(),
                context.auditService(), session, context.syncService(session));
        getStyleClass().add("admin-page");
        List<Tab> tabs = new java.util.ArrayList<>(List.of(
                tab("admin.tab.dashboard", dashboardTab()),
                tab("admin.tab.users", usersTab()),
                tab("admin.tab.content", contentTab()),
                tab("admin.tab.api", apiTab()),
                tab("admin.tab.cache", cacheTab()),
                tab("admin.tab.logs", logsTab()),
                tab("admin.tab.trash", trashTab()),
                tab("admin.tab.backups", backupsTab()),
                tab("admin.tab.database", databaseTab()),
                tab("admin.tab.updates", updatesTab())
        ));
        if (!session.can("users.manage")) {
            tabs.removeIf(tab -> tab.getText().equals(messages.get("admin.tab.users")));
        }
        ListView<String> navigation = new ListView<>();
        navigation.getItems().setAll(tabs.stream().map(Tab::getText).toList());
        navigation.setPrefWidth(200);
        navigation.setMinWidth(180);
        navigation.getStyleClass().add("admin-navigation");
        navigation.getSelectionModel().selectedIndexProperty().addListener((observable, oldValue, value) -> {
            if (value != null && value.intValue() >= 0) {
                setCenter(tabs.get(value.intValue()).getContent());
            }
        });
        setLeft(new VBox(navigation));
        navigation.getSelectionModel().selectFirst();
    }

    private Tab tab(String key, Node content) {
        Tab tab = new Tab(messages.get(key), content);
        return tab;
    }

    private Node dashboardTab() {
        VBox content = new VBox(14);
        content.setPadding(new Insets(14));
        HBox cards = new HBox(12);
        cards.getChildren().addAll(
                statCard(messages.get("admin.dashboard.monuments"), "monument"),
                statCard(messages.get("admin.dashboard.excavations"), "excavation"),
                statCard(messages.get("admin.dashboard.artifacts"), "artifact"),
                statCard(messages.get("admin.dashboard.audit"), "audit_log"),
                statCard(messages.get("admin.dashboard.pending"), "sync_pending")
        );
        cards.getChildren().forEach(node -> HBox.setHgrow(node, Priority.ALWAYS));
        content.getChildren().add(cards);
        Label apiTitle = new Label(messages.get("admin.dashboard.apiErrors"));
        apiTitle.getStyleClass().add("card-heading");
        content.getChildren().add(apiTitle);
        TableView<ApiCacheService.RequestLogEntry> requests = new TableView<>();
        requests.getStyleClass().add("data-table");
        requests.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        TableColumn<ApiCacheService.RequestLogEntry, String> source = new TableColumn<>(messages.get("sync.source"));
        source.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                data.getValue().source()));
        TableColumn<ApiCacheService.RequestLogEntry, String> status = new TableColumn<>("HTTP");
        status.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                Ui.text(data.getValue().status())));
        TableColumn<ApiCacheService.RequestLogEntry, String> error = new TableColumn<>(messages.get("sync.error"));
        error.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                Ui.text(data.getValue().error())));
        TableColumn<ApiCacheService.RequestLogEntry, String> time = new TableColumn<>(messages.get("sync.time"));
        time.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                format(data.getValue().requestedAt())));
        requests.getColumns().addAll(time, source, status, error);
        requests.setPlaceholder(new Label(messages.get("sync.cache.empty")));
        requests.setPrefHeight(280);
        async(() -> cache.recentRequests(100), requests.getItems()::setAll);
        content.getChildren().add(requests);
        return scroll(content);
    }

    private Node statCard(String title, String key) {
        VBox box = new VBox(2, new Label(title), new Label("…"));
        box.getStyleClass().add("stat-card");
        box.setMaxWidth(Double.MAX_VALUE);
        async(() -> reports.dashboardCounts().getOrDefault(key, 0L),
                value -> ((Label) box.getChildren().get(1)).setText(String.valueOf(value)));
        return box;
    }

    private Node usersTab() {
        VBox content = new VBox(10);
        content.setPadding(new Insets(14));
        TableView<UserAdminService.UserRow> table = new TableView<>();
        table.getStyleClass().add("data-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.getColumns().addAll(
                userColumn(messages.get("admin.user.login"), UserAdminService.UserRow::login),
                userColumn(messages.get("admin.user.name"), UserAdminService.UserRow::fullName),
                userColumn(messages.get("admin.user.email"), UserAdminService.UserRow::email),
                userColumn(messages.get("admin.user.role"), UserAdminService.UserRow::roleCode),
                userColumn(messages.get("admin.user.active"), row -> row.active() ? "✓" : "—"),
                userColumn(messages.get("admin.user.blocked"), row -> row.blocked() ? "✓" : "—"),
                userColumn(messages.get("admin.user.totp"), row -> row.totpEnabled() ? "✓" : "—"),
                userColumn(messages.get("admin.user.lastLogin"), row -> format(row.lastLoginAt()))
        );
        table.setPrefHeight(350);
        Button create = Ui.button(messages.get("admin.user.create"), FontAwesomeSolid.USER_PLUS, "primary-button");
        create.setOnAction(event -> createUser());
        Button role = Ui.button(messages.get("admin.user.role"), FontAwesomeSolid.USER_TAG, "secondary-button");
        role.setOnAction(event -> changeRole(table.getSelectionModel().getSelectedItem()));
        Button block = Ui.button(messages.get("admin.user.block"), FontAwesomeSolid.BAN, "secondary-button");
        block.setOnAction(event -> {
            UserAdminService.UserRow selected = table.getSelectionModel().getSelectedItem();
            if (selected != null) {
                async(() -> {
                    users.setBlocked(selected.id(), !selected.blocked());
                    return null;
                }, ignored -> refreshUsers(table));
            }
        });
        Button reset = Ui.button(messages.get("admin.user.reset"), FontAwesomeSolid.KEY, "secondary-button");
        reset.setOnAction(event -> {
            UserAdminService.UserRow selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) {
                return;
            }
            Dialog<ButtonType> dialog = new Dialog<>();
            dialog.initOwner(window());
            dialog.setTitle(messages.get("admin.user.reset"));
            dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
            PasswordInput password = new PasswordInput(messages);
            VBox box = new VBox(8, new Label(messages.get("admin.user.newPassword")), password);
            box.setPadding(new Insets(8));
            dialog.getDialogPane().setContent(box);
            dialog.showAndWait().filter(ButtonType.OK::equals).ifPresent(button -> {
                String value = password.getText();
                if (value.length() < 4) {
                    Ui.warning(window(), messages.get("admin.user.reset"),
                            messages.get("registration.passwordTooShort"));
                    return;
                }
                async(() -> {
                    users.resetPassword(selected.id(), value);
                    return null;
                }, ignored -> {
                    Ui.success(window(), messages.get("admin.user.reset"), "");
                    refreshUsers(table);
                });
            });
        });
        Button revoke = Ui.button(messages.get("profile.revokeOthers"), FontAwesomeSolid.SIGN_OUT_ALT,
                "secondary-button");
        revoke.setOnAction(event -> {
            UserAdminService.UserRow selected = table.getSelectionModel().getSelectedItem();
            if (selected != null) {
                async(() -> {
                    users.revokeSessions(selected.id());
                    return null;
                }, ignored -> Ui.success(window(), messages.get("profile.sessions"), ""));
            }
        });
        HBox toolbar = Ui.toolbar(create, role, block, reset, revoke);
        content.getChildren().addAll(toolbar, table);
        refreshUsers(table);
        return scroll(content);
    }

    private void refreshUsers(TableView<UserAdminService.UserRow> table) {
        async(users::list, table.getItems()::setAll);
    }

    private void createUser() {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.initOwner(window());
        dialog.setTitle(messages.get("admin.user.create"));
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        TextField login = new TextField();
        TextField name = new TextField();
        TextField email = new TextField();
        ComboBox<String> role = new ComboBox<>();
        role.getItems().addAll("guest", "operator", "manager", "admin");
        role.setValue("operator");
        PasswordInput password = new PasswordInput(messages);
        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(8);
        grid.add(new Label(messages.get("admin.user.login")), 0, 0);
        grid.add(login, 1, 0);
        grid.add(new Label(messages.get("admin.user.name")), 0, 1);
        grid.add(name, 1, 1);
        grid.add(new Label(messages.get("admin.user.email")), 0, 2);
        grid.add(email, 1, 2);
        grid.add(new Label(messages.get("admin.user.role")), 0, 3);
        grid.add(role, 1, 3);
        grid.add(new Label(messages.get("admin.user.password")), 0, 4);
        grid.add(password, 1, 4);
        dialog.getDialogPane().setContent(grid);
        dialog.showAndWait().filter(ButtonType.OK::equals).ifPresent(button -> {
            async(() -> users.create(login.getText(), name.getText(), email.getText(),
                    role.getValue(), password.getText()), id -> {
                Ui.success(window(), messages.get("admin.user.created"),
                        messages.format("admin.user.tempPasswordValue", password.getText()));
            });
        });
    }

    private void changeRole(UserAdminService.UserRow selected) {
        if (selected == null) {
            return;
        }
        ChoiceDialog<String> dialog = new ChoiceDialog<>(selected.roleCode(),
                "guest", "operator", "manager", "admin");
        dialog.initOwner(window());
        dialog.setTitle(messages.get("admin.user.role"));
        dialog.showAndWait().ifPresent(role -> async(() -> {
            users.updateRole(selected.id(), role);
            return null;
        }, ignored -> Ui.success(window(), messages.get("admin.user.role"), role)));
    }

    private Node contentTab() {
        VBox content = new VBox(10);
        content.setPadding(new Insets(14));
        ComboBox<EntityType> type = new ComboBox<>();
        type.getItems().setAll(EntityType.crudEntities());
        type.setValue(EntityType.MONUMENT);
        type.setCellFactory(view -> new javafx.scene.control.ListCell<>() {
            @Override
            protected void updateItem(EntityType item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "" : item.title(messages.isRussian()));
            }
        });
        type.setButtonCell(new javafx.scene.control.ListCell<>() {
            @Override
            protected void updateItem(EntityType item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "" : item.title(messages.isRussian()));
            }
        });
        javafx.scene.layout.StackPane host = new javafx.scene.layout.StackPane();
        Runnable rebuild = () -> host.getChildren().setAll(new CrudView(context, session, type.getValue()));
        type.setOnAction(event -> rebuild.run());
        rebuild.run();
        VBox.setVgrow(host, Priority.ALWAYS);
        content.getChildren().addAll(new HBox(8, new Label(messages.get("io.entity")), type), host);
        return content;
    }

    private Node apiTab() {
        VBox content = new VBox(10);
        content.setPadding(new Insets(14));
        TableView<ApiConfigService.ApiConfig> table = new TableView<>();
        table.getStyleClass().add("data-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.getColumns().addAll(
                apiColumn(messages.get("sync.source"), ApiConfigService.ApiConfig::source),
                apiColumn("Base URL", config -> Ui.text(config.baseUrl())),
                apiColumn("Key", config -> config.keyConfigured() ? "••••" : "—"),
                apiColumn(messages.get("admin.api.timeout"), config -> String.valueOf(config.timeoutSeconds())),
                apiColumn(messages.get("admin.api.retries"), config -> String.valueOf(config.retries())),
                apiColumn(messages.get("admin.api.rate"), config -> String.valueOf(config.rateLimitPerMinute())),
                apiColumn(messages.get("admin.api.enabled"), config -> config.enabled() ? "✓" : "—")
        );
        Button edit = Ui.button(messages.get("admin.api.edit"), FontAwesomeSolid.PEN, "primary-button");
        edit.setOnAction(event -> editApi(table.getSelectionModel().getSelectedItem()));
        Button test = Ui.button(messages.get("admin.api.test"), FontAwesomeSolid.PLUG, "secondary-button");
        test.setOnAction(event -> {
            ApiConfigService.ApiConfig selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) {
                return;
            }
            if (selected.baseUrl() == null || selected.baseUrl().isBlank()) {
                Ui.warning(window(), messages.get("admin.api.test"), messages.get("admin.api.noUrl"));
                return;
            }
            async(() -> {
                context.httpApiClient().get(selected.source(), "connect:" + System.nanoTime(),
                        java.net.URI.create(selected.baseUrl()), java.util.Map.of(), 1);
                return true;
            }, ok -> Ui.info(window(), messages.get("admin.api.test"), messages.get("admin.api.reachable")));
        });
        content.getChildren().addAll(new HBox(8, edit, test), table);
        async(apiConfigs::list, table.getItems()::setAll);
        return scroll(content);
    }

    private void editApi(ApiConfigService.ApiConfig config) {
        if (config == null) {
            return;
        }
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.initOwner(window());
        dialog.setTitle(messages.get("admin.api.edit"));
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        TextField base = new TextField(Ui.text(config.baseUrl()));
        TextField key = new TextField();
        key.setPromptText(messages.get("admin.api.keyHint"));
        TextField timeout = new TextField(String.valueOf(config.timeoutSeconds()));
        TextField retries = new TextField(String.valueOf(config.retries()));
        TextField rate = new TextField(String.valueOf(config.rateLimitPerMinute()));
        CheckBox enabled = new CheckBox(messages.get("admin.api.enabled"));
        enabled.setSelected(config.enabled());
        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(8);
        int row = 0;
        for (Node node : List.of(new Label("Base URL"), base,
                new Label("API key"), key,
                new Label(messages.get("admin.api.timeout")), timeout,
                new Label(messages.get("admin.api.retries")), retries,
                new Label(messages.get("admin.api.rate")), rate,
                new Label(), enabled)) {
            grid.add(node, row % 2, row / 2);
            row++;
        }
        dialog.getDialogPane().setContent(grid);
        dialog.showAndWait().filter(ButtonType.OK::equals).ifPresent(button -> async(() -> {
            apiConfigs.update(config.source(), base.getText(), key.getText(),
                    Integer.parseInt(timeout.getText()), Integer.parseInt(retries.getText()),
                    Integer.parseInt(rate.getText()), enabled.isSelected());
            return null;
        }, ignored -> Ui.success(window(), messages.get("admin.api.edit"), "")));
    }

    private Node cacheTab() {
        VBox content = new VBox(10);
        content.setPadding(new Insets(14));
        TableView<ApiCacheService.SourceStats> table = new TableView<>();
        table.getStyleClass().add("data-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        TableColumn<ApiCacheService.SourceStats, String> source = new TableColumn<>(messages.get("sync.source"));
        source.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                data.getValue().source()));
        TableColumn<ApiCacheService.SourceStats, String> total = new TableColumn<>(messages.get("sync.cache.total"));
        total.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                String.valueOf(data.getValue().total())));
        TableColumn<ApiCacheService.SourceStats, String> fresh = new TableColumn<>(messages.get("sync.cache.fresh"));
        fresh.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                String.valueOf(data.getValue().fresh())));
        TableColumn<ApiCacheService.SourceStats, String> stale = new TableColumn<>(messages.get("sync.cache.stale"));
        stale.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                String.valueOf(data.getValue().stale())));
        table.getColumns().addAll(source, total, fresh, stale);
        Button invalidate = Ui.button(messages.get("sync.clearCache"), FontAwesomeSolid.ERASER, "primary-button");
        invalidate.setOnAction(event -> async(() -> cache.invalidate(null, null), count -> {
            refreshCache(table);
            Ui.success(window(), messages.get("sync.clearCache"),
                    messages.format("sync.cache.cleared", count));
        }));
        Button cleanup = Ui.button(messages.get("admin.cache.cleanup"), FontAwesomeSolid.BROOM, "secondary-button");
        cleanup.setOnAction(event -> async(cache::cleanupExpired, count -> refreshCache(table)));
        content.getChildren().addAll(new HBox(8, invalidate, cleanup), table);
        refreshCache(table);
        return scroll(content);
    }

    private void refreshCache(TableView<ApiCacheService.SourceStats> table) {
        async(() -> cache.stats().bySource(), table.getItems()::setAll);
    }

    private Node logsTab() {
        VBox content = new VBox(10);
        content.setPadding(new Insets(14));
        TableView<AuditService.AuditEntry> table = new TableView<>();
        table.getStyleClass().add("data-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        TableColumn<AuditService.AuditEntry, String> time = new TableColumn<>(messages.get("detail.history.time"));
        time.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                format(data.getValue().ts())));
        TableColumn<AuditService.AuditEntry, String> user = new TableColumn<>(messages.get("detail.history.user"));
        user.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                Ui.text(data.getValue().userId())));
        TableColumn<AuditService.AuditEntry, String> action = new TableColumn<>(messages.get("detail.history.action"));
        action.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                data.getValue().action()));
        TableColumn<AuditService.AuditEntry, String> entity = new TableColumn<>(messages.get("sync.entity"));
        entity.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                Ui.text(data.getValue().entity()) + " #" + Ui.text(data.getValue().entityId())));
        table.getColumns().addAll(time, user, action, entity);
        table.setPrefHeight(330);
        TextArea fileLog = new TextArea();
        fileLog.setEditable(false);
        fileLog.setPrefRowCount(12);
        Button refreshLog = Ui.button(messages.get("common.refresh"), FontAwesomeSolid.SYNC_ALT, "secondary-button");
        refreshLog.setOnAction(event -> async(this::tailLog, fileLog::setText));
        content.getChildren().addAll(new Label(messages.get("admin.logs.audit")), table,
                new Label(messages.get("admin.logs.file")), refreshLog, fileLog);
        async(() -> context.auditService().recent(500), table.getItems()::setAll);
        async(this::tailLog, fileLog::setText);
        return scroll(content);
    }

    private String tailLog() {
        Path file = context.config().loggingDir().resolve("archaeo.log");
        if (!Files.isRegularFile(file)) {
            return messages.get("admin.logs.missing");
        }
        try {
            List<String> lines = Files.readAllLines(file);
            int from = Math.max(0, lines.size() - 150);
            return String.join("\n", lines.subList(from, lines.size()));
        } catch (Exception e) {
            return e.getMessage();
        }
    }

    private Node trashTab() {
        VBox content = new VBox(10);
        content.setPadding(new Insets(14));
        ComboBox<EntityType> type = new ComboBox<>();
        type.getItems().setAll(EntityType.crudEntities());
        type.setValue(EntityType.MONUMENT);
        TableView<CrudRow> table = new TableView<>();
        table.getStyleClass().add("data-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        Button restore = Ui.button(messages.get("crud.restore"), FontAwesomeSolid.UNDO_ALT, "primary-button");
        Runnable load = () -> async(() -> {
            EntityType selected = type.getValue();
            return crud.list(selected, new CrudQuery("", Map.of(), true, 0, 200,
                    selected.defaultSort(), true)).items();
        }, rows -> {
            table.getColumns().clear();
            EntityType selected = type.getValue();
            for (FieldDef field : selected.tableFields()) {
                TableColumn<CrudRow, String> column = new TableColumn<>(field.label(messages.isRussian()));
                column.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                        data.getValue().display(field)));
                table.getColumns().add(column);
            }
            table.getItems().setAll(rows);
        });
        type.setOnAction(event -> load.run());
        restore.setOnAction(event -> {
            CrudRow selected = table.getSelectionModel().getSelectedItem();
            if (selected != null) {
                async(() -> {
                    crud.restore(type.getValue(), selected.id(type.getValue()));
                    return null;
                }, ignored -> {
                    load.run();
                    Ui.success(window(), messages.get("crud.restored"), "");
                });
            }
        });
        HBox toolbar = Ui.toolbar(type, restore, Ui.button(messages.get("common.refresh"),
                FontAwesomeSolid.SYNC_ALT, "secondary-button"));
        ((Button) toolbar.getChildren().get(2)).setOnAction(event -> load.run());
        table.setPrefHeight(400);
        content.getChildren().addAll(toolbar, table);
        load.run();
        return scroll(content);
    }

    private Node backupsTab() {
        VBox content = new VBox(10);
        content.setPadding(new Insets(14));
        TableView<BackupService.BackupFile> table = new TableView<>();
        table.getStyleClass().add("data-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        TableColumn<BackupService.BackupFile, String> name = new TableColumn<>(messages.get("admin.backup.file"));
        name.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                data.getValue().path().getFileName().toString()));
        TableColumn<BackupService.BackupFile, String> size = new TableColumn<>(messages.get("admin.backup.size"));
        size.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                String.valueOf(data.getValue().bytes() / 1024) + " KB"));
        TableColumn<BackupService.BackupFile, String> modified = new TableColumn<>(messages.get("admin.backup.date"));
        modified.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                format(data.getValue().modified())));
        table.getColumns().addAll(name, size, modified);
        Button create = Ui.button(messages.get("admin.backup.create"), FontAwesomeSolid.SAVE, "primary-button");
        create.setOnAction(event -> async(backups::create, path -> {
            refreshBackups(table);
            Ui.success(window(), messages.get("admin.backup.create"), path.toString());
        }));
        Button verify = Ui.button(messages.get("admin.backup.verify"), FontAwesomeSolid.CHECK, "secondary-button");
        verify.setOnAction(event -> {
            BackupService.BackupFile selected = table.getSelectionModel().getSelectedItem();
            if (selected != null) {
                async(() -> backups.verify(selected.path()), verification ->
                        Ui.info(window(), messages.get("admin.backup.verify"),
                                verification.valid() ? verification.details() : "ОШИБКА: " + verification.details()));
            }
        });
        Button delete = Ui.button(messages.get("crud.delete"), FontAwesomeSolid.TRASH_ALT, "secondary-button");
        delete.setOnAction(event -> {
            BackupService.BackupFile selected = table.getSelectionModel().getSelectedItem();
            if (selected != null) {
                async(() -> {
                    backups.delete(selected.path());
                    return null;
                }, ignored -> refreshBackups(table));
            }
        });
        Label dir = new Label(backups.directory().toString());
        dir.getStyleClass().add("muted");
        content.getChildren().addAll(new HBox(8, create, verify, delete), dir, table);
        refreshBackups(table);
        return scroll(content);
    }

    private void refreshBackups(TableView<BackupService.BackupFile> table) {
        async(backups::list, table.getItems()::setAll);
    }

    private Node databaseTab() {
        VBox content = new VBox(10);
        content.setPadding(new Insets(14));
        AppContext.StartupReport report = context.startupReport();
        content.getChildren().addAll(
                infoRow(messages.get("admin.db.mode"), report.mode().id()),
                infoRow(messages.get("admin.db.active"), report.activeDatabase().displayName()),
                infoRow(messages.get("admin.db.sqlite"), report.sqlitePath().toString()),
                infoRow("PostgreSQL", report.postgresReady() ? messages.get("admin.db.ready")
                        : messages.get("admin.db.unavailable") + " " + Ui.text(report.postgresError())),
                infoRow(messages.get("admin.db.applied"), String.valueOf(report.sqliteMigrationsApplied())),
                infoRow(messages.get("admin.db.version"), report.sqliteMigrations().isEmpty() ? "—"
                        : report.sqliteMigrations().get(report.sqliteMigrations().size() - 1).version())
        );
        Button check = Ui.button(messages.get("admin.db.check"), FontAwesomeSolid.PLUG, "secondary-button");
        check.setOnAction(event -> async(() -> context.dataSources().postgresAvailable(),
                ok -> Ui.info(window(), messages.get("admin.db.check"),
                        ok ? messages.get("admin.db.pgOk") : messages.get("admin.db.pgFail"))));
        content.getChildren().add(check);
        return scroll(content);
    }

    private Node updatesTab() {
        VBox content = new VBox(10);
        content.setPadding(new Insets(14));
        TextField url = new TextField(context.settingsService().get("update.url", ""));
        url.setPromptText("https://example.org/version.json");
        Button save = Ui.button(messages.get("common.save"), FontAwesomeSolid.SAVE, "secondary-button");
        save.setOnAction(event -> context.settingsService().set("update.url", url.getText()));
        Button check = Ui.button(messages.get("admin.update.check"), FontAwesomeSolid.DOWNLOAD, "primary-button");
        Label result = new Label();
        check.setOnAction(event -> async(() -> updates.check(context.config().appVersion()), info -> {
            if (info.notes() != null && !info.notes().isBlank() && !info.available()) {
                result.setText(info.notes());
            } else if (info.available()) {
                result.setText(messages.format("admin.update.available", info.latestVersion()));
                if (!info.url().isBlank()) {
                    Button download = Ui.button(messages.get("admin.update.download"), FontAwesomeSolid.DOWNLOAD,
                            "secondary-button");
                    download.setOnAction(e -> async(() -> updates.download(info.url(),
                                    context.config().dataDir().resolve("updates")),
                            path -> Ui.success(window(), messages.get("admin.update.download"), path.toString())));
                    if (!content.getChildren().contains(download)) {
                        content.getChildren().add(download);
                    }
                }
            } else {
                result.setText(messages.get("admin.update.current"));
            }
        }));
        content.getChildren().addAll(new Label(messages.get("admin.update.url")), url, save, check, result);
        return scroll(content);
    }

    private Node infoRow(String title, String value) {
        HBox row = new HBox(12, new Label(title), new Label(value));
        row.getChildren().get(1).getStyleClass().add("muted");
        row.getChildren().get(0).setStyle("-fx-font-weight: bold;");
        return row;
    }

    private Node scroll(Node content) {
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("content-scroll");
        return scroll;
    }

    private TableColumn<UserAdminService.UserRow, String> userColumn(
            String title, java.util.function.Function<UserAdminService.UserRow, String> getter) {
        TableColumn<UserAdminService.UserRow, String> column = new TableColumn<>(title);
        column.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                Ui.text(getter.apply(data.getValue()))));
        return column;
    }

    private TableColumn<ApiConfigService.ApiConfig, String> apiColumn(
            String title, java.util.function.Function<ApiConfigService.ApiConfig, String> getter) {
        TableColumn<ApiConfigService.ApiConfig, String> column = new TableColumn<>(title);
        column.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                getter.apply(data.getValue())));
        return column;
    }

    private String format(Instant instant) {
        if (instant == null) {
            return "—";
        }
        return DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm", messages.locale())
                .withZone(ZoneId.systemDefault()).format(instant);
    }

    private <T> void async(java.util.concurrent.Callable<T> work, Consumer<T> success) {
        Task<T> task = new Task<>() {
            @Override
            protected T call() throws Exception {
                return work.call();
            }
        };
        task.setOnSucceeded(event -> success.accept(task.getValue()));
        task.setOnFailed(event -> Ui.error(window(), messages.get("admin.error"),
                messages.get("admin.error.text"), task.getException()));
        WORK.submit(task);
    }

    private javafx.stage.Window window() {
        return getScene() == null ? null : getScene().getWindow();
    }
}
