package de.archaeo.ui;

import de.archaeo.AppContext;
import de.archaeo.domain.dto.CrudRow;
import de.archaeo.i18n.Messages;
import de.archaeo.security.AuthSession;
import de.archaeo.service.NotificationService;
import de.archaeo.service.UserProfileService;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javafx.stage.FileChooser;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Полный профиль: данные, аватар, пароль, 2FA, сессии, статистика и журнал. */
public final class ProfileView extends BorderPane {
    private static final ExecutorService DB = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "archaeo-profile");
        thread.setDaemon(true);
        return thread;
    });

    private final AppContext context;
    private final Messages messages;
    private final UserProfileService profileService;
    private final Consumer<AuthSession> sessionChanged;
    private final VBox content = new VBox(14);
    private AuthSession session;
    private UserProfileService.UserProfile profile;
    private final TextField fullName = new TextField();
    private final TextField email = new TextField();
    private final TextArea about = new TextArea();
    private final StackPane avatar = new StackPane();
    private String avatarPath;
    private Label totpStatus;

    public ProfileView(AppContext context, AuthSession session, Messages messages,
                       Consumer<AuthSession> sessionChanged) {
        this.context = context;
        this.session = session;
        this.messages = messages;
        this.sessionChanged = sessionChanged;
        this.profileService = context.userProfileService();
        getStyleClass().add("profile-page");
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("content-scroll");
        setCenter(scroll);
        load();
    }

    private void load() {
        Task<ProfileData> task = new Task<>() {
            @Override
            protected ProfileData call() {
                return new ProfileData(profileService.profile(session.userId()),
                        profileService.sessions(session.userId(), session.sessionId()),
                        profileService.actionStats(session.userId()),
                        context.notificationService().list(session.userId(), false, 100));
            }
        };
        task.setOnSucceeded(event -> {
            profile = task.getValue().profile();
            statsCache = task.getValue().stats();
            render(task.getValue());
        });
        task.setOnFailed(event -> Ui.error(window(), messages.get("profile.error"),
                messages.get("profile.error.text"), task.getException()));
        DB.submit(task);
    }

    private void render(ProfileData data) {
        content.setPadding(new Insets(0));
        content.getChildren().setAll(buildHeader(), buildTabs(data));
    }

    private Node buildHeader() {
        HBox header = new HBox(18);
        header.getStyleClass().add("content-card");
        header.setAlignment(Pos.CENTER_LEFT);
        avatar.getStyleClass().add("profile-avatar-large");
        avatar.setMinSize(92, 92);
        avatar.setMaxSize(92, 92);
        avatarPath = profile.avatarPath();
        renderAvatar();
        Button upload = Ui.button(messages.get("profile.avatar"), FontAwesomeSolid.CAMERA, "secondary-button");
        upload.setOnAction(event -> chooseAvatar());
        VBox title = new VBox(4);
        Label name = new Label(profile.fullName());
        name.getStyleClass().add("detail-title");
        Label role = new Label(messages.isRussian() ? profile.roleNameRu() : profile.roleNameEn());
        role.getStyleClass().add("badge");
        Label login = new Label(profile.login());
        login.getStyleClass().add("muted");
        title.getChildren().addAll(name, role, login);
        VBox right = new VBox(6, upload,
                new Label(messages.get("profile.memberSince") + " " + formatDate(profile.createdAt())));
        right.setAlignment(Pos.CENTER_RIGHT);
        right.getStyleClass().add("muted");
        header.getChildren().addAll(avatar, title, Ui.spacer(), right);
        return header;
    }

    private void renderAvatar() {
        avatar.getChildren().clear();
        if (avatarPath != null && !avatarPath.isBlank()) {
            try {
                Image image = new Image(Path.of(avatarPath).toUri().toString(), true);
                ImageView view = new ImageView(image);
                view.setFitWidth(92);
                view.setFitHeight(92);
                view.setPreserveRatio(false);
                Rectangle clip = new Rectangle(92, 92);
                clip.setArcWidth(24);
                clip.setArcHeight(24);
                view.setClip(clip);
                avatar.getChildren().add(view);
                return;
            } catch (RuntimeException ignored) {
                // Ниже используется запасной вариант с инициалами.
            }
        }
        Label initials = new Label(session.initials());
        initials.getStyleClass().add("profile-avatar-initials");
        avatar.getChildren().add(initials);
    }

    private Node buildTabs(ProfileData data) {
        TabPane tabs = new TabPane();
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabs.getTabs().addAll(
                new Tab(messages.get("profile.tab.main"), profileTab()),
                new Tab(messages.get("profile.tab.security"), securityTab(data)),
                new Tab(messages.get("profile.tab.notifications"), notificationsTab(data.notifications()))
        );
        return tabs;
    }

    private Node profileTab() {
        VBox card = new VBox(14);
        card.getStyleClass().add("content-card");
        Label heading = new Label(messages.get("profile.edit"));
        heading.getStyleClass().add("card-heading");
        GridPane grid = new GridPane();
        grid.setHgap(18);
        grid.setVgap(10);
        fullName.setText(profile.fullName());
        email.setText(profile.email() == null ? "" : profile.email());
        about.setText(profile.about() == null ? "" : profile.about());
        about.setPrefRowCount(5);
        about.setWrapText(true);
        grid.add(fieldLabel(messages.get("profile.fullName")), 0, 0);
        grid.add(fullName, 1, 0);
        grid.add(fieldLabel(messages.get("profile.email")), 0, 1);
        grid.add(email, 1, 1);
        grid.add(fieldLabel(messages.get("profile.about")), 0, 2);
        grid.add(about, 1, 2);
        GridPane.setHgrow(fullName, Priority.ALWAYS);
        GridPane.setHgrow(email, Priority.ALWAYS);
        GridPane.setHgrow(about, Priority.ALWAYS);
        Button save = Ui.button(messages.get("common.save"), FontAwesomeSolid.SAVE, "primary-button");
        save.setOnAction(event -> saveProfile());
        HBox actions = new HBox(8, save);
        actions.setAlignment(Pos.CENTER_RIGHT);
        card.getChildren().addAll(heading, grid, actions);

        VBox stats = new VBox(8);
        stats.getStyleClass().add("content-card");
        Label statsTitle = new Label(messages.get("profile.stats"));
        statsTitle.getStyleClass().add("card-heading");
        GridPane statGrid = new GridPane();
        statGrid.setHgap(28);
        statGrid.setVgap(8);
        int row = 0;
        for (Map.Entry<String, Long> entry : dataStatsEntries().entrySet()) {
            Label name = new Label(entry.getKey());
            name.getStyleClass().add("profile-field-label");
            Label value = new Label(String.valueOf(entry.getValue()));
            value.getStyleClass().add("stat-value-small");
            statGrid.add(name, 0, row);
            statGrid.add(value, 1, row++);
        }
        stats.getChildren().addAll(statsTitle, statGrid);
        VBox wrapper = new VBox(14, card, stats);
        wrapper.setPadding(new Insets(14));
        return wrapper;
    }

    private Map<String, Long> statsCache = Map.of();

    private Map<String, Long> dataStatsEntries() {
        return statsCache;
    }

    private Node securityTab(ProfileData data) {
        VBox card = new VBox(14);
        card.getStyleClass().add("content-card");
        Label heading = new Label(messages.get("profile.security"));
        heading.getStyleClass().add("card-heading");
        HBox passwordRow = new HBox(10);
        passwordRow.setAlignment(Pos.CENTER_LEFT);
        Button change = Ui.button(messages.get("profile.changePassword"), FontAwesomeSolid.KEY, "secondary-button");
        change.setOnAction(event -> {
            boolean changed = PasswordChangeDialog.show(window(), context.authService(), messages, session.userId());
            if (changed) {
                refreshSession();
                Ui.success(window(), messages.get("profile.passwordChanged"), "");
            }
        });
        passwordRow.getChildren().addAll(change, new Label(messages.get("profile.passwordHint")));

        HBox totpRow = new HBox(10);
        totpRow.setAlignment(Pos.CENTER_LEFT);
        totpStatus = new Label(profile.totpEnabled() ? messages.get("profile.totp.on") : messages.get("profile.totp.off"));
        totpStatus.getStyleClass().add(profile.totpEnabled() ? "status-ok" : "muted");
        Button totpButton = Ui.button(profile.totpEnabled() ? messages.get("profile.totp.disable")
                : messages.get("profile.totp.enable"), FontAwesomeSolid.SHIELD_ALT, "secondary-button");
        totpButton.setOnAction(event -> {
            if (profile.totpEnabled()) {
                disableTotp();
            } else {
                enableTotp();
            }
        });
        totpRow.getChildren().addAll(totpStatus, totpButton);

        Label sessionsTitle = new Label(messages.get("profile.sessions"));
        sessionsTitle.getStyleClass().add("card-heading");
        TableView<UserProfileService.SessionInfo> sessionTable = sessionTable(data.sessions());
        Button revokeOthers = Ui.button(messages.get("profile.revokeOthers"), FontAwesomeSolid.SIGN_OUT_ALT,
                "secondary-button");
        revokeOthers.setOnAction(event -> revokeOthers());
        card.getChildren().addAll(heading, passwordRow, totpRow, sessionsTitle, sessionTable, revokeOthers);
        return new VBox(card);
    }

    private TableView<UserProfileService.SessionInfo> sessionTable(List<UserProfileService.SessionInfo> sessions) {
        TableView<UserProfileService.SessionInfo> table = new TableView<>();
        table.getStyleClass().add("data-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        javafx.scene.control.TableColumn<UserProfileService.SessionInfo, String> created =
                new javafx.scene.control.TableColumn<>(messages.get("profile.session.created"));
        created.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                formatDate(data.getValue().createdAt())));
        javafx.scene.control.TableColumn<UserProfileService.SessionInfo, String> expires =
                new javafx.scene.control.TableColumn<>(messages.get("profile.session.expires"));
        expires.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                formatDate(data.getValue().expiresAt())));
        javafx.scene.control.TableColumn<UserProfileService.SessionInfo, String> ip =
                new javafx.scene.control.TableColumn<>("IP");
        ip.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                Ui.text(data.getValue().ip())));
        javafx.scene.control.TableColumn<UserProfileService.SessionInfo, String> state =
                new javafx.scene.control.TableColumn<>(messages.get("profile.session.state"));
        state.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                data.getValue().current() ? messages.get("profile.session.current")
                        : data.getValue().active() ? messages.get("profile.session.active")
                        : messages.get("profile.session.closed")));
        table.getColumns().addAll(created, expires, ip, state);
        table.getItems().setAll(sessions);
        table.setPrefHeight(220);
        return table;
    }

    private Node notificationsTab(List<NotificationService.Notification> notifications) {
        VBox card = new VBox(12);
        card.getStyleClass().add("content-card");
        Label heading = new Label(messages.get("notifications.title"));
        heading.getStyleClass().add("card-heading");
        TableView<NotificationService.Notification> table = new TableView<>();
        table.getStyleClass().add("data-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        javafx.scene.control.TableColumn<NotificationService.Notification, String> time =
                new javafx.scene.control.TableColumn<>(messages.get("notifications.time"));
        time.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                formatDate(data.getValue().createdAt())));
        javafx.scene.control.TableColumn<NotificationService.Notification, String> title =
                new javafx.scene.control.TableColumn<>(messages.get("notifications.subject"));
        title.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                data.getValue().title()));
        javafx.scene.control.TableColumn<NotificationService.Notification, String> message =
                new javafx.scene.control.TableColumn<>(messages.get("notifications.message"));
        message.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                data.getValue().message() == null ? "" : data.getValue().message()));
        table.getColumns().addAll(time, title, message);
        table.getItems().setAll(notifications);
        table.setPrefHeight(320);
        Button read = Ui.button(messages.get("notifications.readAll"), FontAwesomeSolid.CHECK, "secondary-button");
        read.setOnAction(event -> {
            new Thread(() -> {
                context.notificationService().markAllRead(session.userId());
                Platform.runLater(() -> Ui.success(window(), messages.get("notifications.readAll"), ""));
            }).start();
        });
        card.getChildren().addAll(heading, table, read);
        return new VBox(card);
    }

    private Label fieldLabel(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("field-label");
        return label;
    }

    private void saveProfile() {
        String oldAvatar = avatarPath;
        UserProfileService service = profileService;
        Task<Void> task = new Task<>() {
            @Override
            protected Void call() {
                service.updateProfile(session.userId(), fullName.getText(), email.getText(),
                        about.getText(), oldAvatar);
                return null;
            }
        };
        task.setOnSucceeded(event -> {
            refreshSession();
            Ui.success(window(), messages.get("profile.saved"), "");
            reload();
        });
        task.setOnFailed(event -> Ui.error(window(), messages.get("profile.error"),
                messages.get("profile.error.text"), task.getException()));
        DB.submit(task);
    }

    private void refreshSession() {
        AuthSession refreshed = context.authService().refreshCurrentSession();
        if (refreshed != null) {
            session = refreshed;
            if (sessionChanged != null) {
                sessionChanged.accept(refreshed);
            }
        }
    }

    private void reload() {
        content.getChildren().clear();
        load();
    }

    private void chooseAvatar() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(messages.get("profile.avatar"));
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("PNG/JPG", "*.png", "*.jpg", "*.jpeg"));
        File file = chooser.showOpenDialog(window());
        if (file == null) {
            return;
        }
        try {
            Path dir = context.config().dataDir().resolve("avatars");
            Files.createDirectories(dir);
            String extension = file.getName().contains(".")
                    ? file.getName().substring(file.getName().lastIndexOf('.')) : ".png";
            Path target = dir.resolve("user-" + session.userId() + extension);
            Files.copy(file.toPath(), target, StandardCopyOption.REPLACE_EXISTING);
            avatarPath = target.toString();
            renderAvatar();
        } catch (Exception e) {
            Ui.error(window(), messages.get("profile.error"), messages.get("profile.avatar.error"), e);
        }
    }

    private void enableTotp() {
        Task<UserProfileService.TotpSetup> task = new Task<>() {
            @Override
            protected UserProfileService.TotpSetup call() {
                return profileService.beginTotpSetup(session.userId());
            }
        };
        task.setOnSucceeded(event -> {
            UserProfileService.TotpSetup setup = task.getValue();
            Dialog<Void> dialog = new Dialog<>();
            dialog.initOwner(window());
            dialog.setTitle(messages.get("profile.totp.setup"));
            dialog.getDialogPane().getButtonTypes().add(javafx.scene.control.ButtonType.CANCEL);
            VBox box = new VBox(10);
            box.setPadding(new Insets(12));
            Label hint = new Label(messages.get("profile.totp.hint"));
            hint.setWrapText(true);
            ImageView qr = new ImageView(new Image(new java.io.ByteArrayInputStream(setup.qrPng())));
            qr.setFitWidth(230);
            qr.setFitHeight(230);
            Label secret = new Label(setup.secret());
            secret.getStyleClass().add("detail-coordinates");
            TextField code = new TextField();
            code.setPromptText(messages.get("profile.totp.code"));
            Button confirm = Ui.button(messages.get("profile.totp.confirm"), FontAwesomeSolid.CHECK,
                    "primary-button");
            confirm.setOnAction(e -> {
                try {
                    profileService.finishTotpSetup(session.userId(), code.getText().trim());
                    dialog.close();
                    refreshSession();
                    reload();
                    Ui.success(window(), messages.get("profile.totp.enabled"), "");
                } catch (RuntimeException error) {
                    Ui.error(window(), messages.get("profile.totp.error"), error.getMessage(), error);
                }
            });
            box.getChildren().addAll(hint, qr, secret, code, confirm);
            dialog.getDialogPane().setContent(box);
            dialog.showAndWait();
        });
        task.setOnFailed(event -> Ui.error(window(), messages.get("profile.error"),
                messages.get("profile.error.text"), task.getException()));
        DB.submit(task);
    }

    private void disableTotp() {
        TextField code = new TextField();
        Dialog<Void> dialog = new Dialog<>();
        dialog.initOwner(window());
        dialog.setTitle(messages.get("profile.totp.disable"));
        dialog.getDialogPane().getButtonTypes().add(javafx.scene.control.ButtonType.CANCEL);
        VBox box = new VBox(10, new Label(messages.get("profile.totp.disableHint")), code);
        box.setPadding(new Insets(12));
        Button confirm = Ui.button(messages.get("profile.totp.confirm"), FontAwesomeSolid.SHIELD_ALT,
                "primary-button");
        confirm.setOnAction(event -> {
            try {
                profileService.disableTotp(session.userId(), code.getText().trim());
                dialog.close();
                refreshSession();
                reload();
                Ui.success(window(), messages.get("profile.totp.disabled"), "");
            } catch (RuntimeException error) {
                Ui.error(window(), messages.get("profile.totp.error"), error.getMessage(), error);
            }
        });
        box.getChildren().add(confirm);
        dialog.getDialogPane().setContent(box);
        dialog.showAndWait();
    }

    private void revokeOthers() {
        Task<Void> task = new Task<>() {
            @Override
            protected Void call() {
                profileService.revokeOtherSessions(session.userId(), session.sessionId());
                return null;
            }
        };
        task.setOnSucceeded(event -> {
            Ui.success(window(), messages.get("profile.revokedOthers"), "");
            reload();
        });
        task.setOnFailed(event -> Ui.error(window(), messages.get("profile.error"),
                messages.get("profile.error.text"), task.getException()));
        DB.submit(task);
    }

    private String formatDate(Instant instant) {
        if (instant == null) {
            return "—";
        }
        return DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm", messages.locale())
                .withZone(ZoneId.systemDefault()).format(instant);
    }

    private javafx.stage.Window window() {
        return getScene() == null ? null : getScene().getWindow();
    }

    private record ProfileData(UserProfileService.UserProfile profile,
                               List<UserProfileService.SessionInfo> sessions,
                               Map<String, Long> stats,
                               List<NotificationService.Notification> notifications) {
    }
}
