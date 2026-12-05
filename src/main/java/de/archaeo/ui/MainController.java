package de.archaeo.ui;

import de.archaeo.AppContext;
import de.archaeo.i18n.Messages;
import de.archaeo.security.AuthSession;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.EnumMap;
import java.util.Map;

/** Главное окно: сайдбар, навигация, статус БД и временные разделы. */
public final class MainController {
    private static final Logger log = LoggerFactory.getLogger(MainController.class);

    private final AppContext context;
    private final Messages messages;
    private final ThemeManager themeManager;
    private final Runnable onLogout;
    private final Runnable onLanguageChange;
    private final Map<Section, NavItem> navItems = new EnumMap<>(Section.class);

    private AuthSession session;
    private Section currentSection;
    private boolean collapsed;

    @javafx.fxml.FXML private BorderPane root;
    @javafx.fxml.FXML private VBox sidebar;
    @javafx.fxml.FXML private HBox brandRow;
    @javafx.fxml.FXML private StackPane brandMark;
    @javafx.fxml.FXML private VBox brandText;
    @javafx.fxml.FXML private Label brandTitle;
    @javafx.fxml.FXML private Label brandSubtitle;
    @javafx.fxml.FXML private Button collapseButton;
    @javafx.fxml.FXML private VBox navContainer;
    @javafx.fxml.FXML private Region dbStatusDot;
    @javafx.fxml.FXML private Label dbStatusLabel;
    @javafx.fxml.FXML private Button languageButton;
    @javafx.fxml.FXML private Button themeButton;
    @javafx.fxml.FXML private Button logoutButton;
    @javafx.fxml.FXML private Label pageTitle;
    @javafx.fxml.FXML private Label pageSubtitle;
    @javafx.fxml.FXML private TextField searchField;
    @javafx.fxml.FXML private HBox userChip;
    @javafx.fxml.FXML private Label avatarLabel;
    @javafx.fxml.FXML private Label userNameLabel;
    @javafx.fxml.FXML private Label userRoleLabel;
    @javafx.fxml.FXML private StackPane contentHost;

    public MainController(AppContext context, AuthSession session, Messages messages,
                          ThemeManager themeManager, Runnable onLogout, Runnable onLanguageChange) {
        this.context = context;
        this.session = session;
        this.messages = messages;
        this.themeManager = themeManager;
        this.onLogout = onLogout;
        this.onLanguageChange = onLanguageChange;
    }

    @javafx.fxml.FXML
    private void initialize() {
        configIcons();
        buildNavigation();
        configureActions();
        themeButton.setPickOnBounds(true);
        logoutButton.setPickOnBounds(true);
        applyTexts();
        applyCollapsed(context.settingsService().getBoolean("ui.sidebar.collapsed", false));
        updateDatabaseStatus();
        updateUserChip();
        Section initial = currentSection != null ? currentSection : firstAccessible();
        select(initial == null ? Section.PROFILE : initial);
    }

    private void buildNavigation() {
        navContainer.getChildren().clear();
        navItems.clear();
        for (Section section : Section.values()) {
            if (section == Section.ADMIN || section == Section.PROFILE) {
                continue;
            }
            addNavItem(section);
        }
        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);
        navContainer.getChildren().add(spacer);
        if (canAccess(Section.ADMIN)) {
            addNavItem(Section.ADMIN);
        }
        addNavItem(Section.PROFILE);
    }

    private void addNavItem(Section section) {
        if (!canAccess(section)) {
            return;
        }
        NavItem item = new NavItem(messages.get(section.titleKey), section.icon, () -> select(section));
        navItems.put(section, item);
        navContainer.getChildren().add(item);
    }

    private boolean canAccess(Section section) {
        if (section == Section.PROFILE) {
            return true;
        }
        if (section == Section.IMPORT_EXPORT) {
            return session.can("import") || session.can("export");
        }
        return session.can(section.permission);
    }

    private Section firstAccessible() {
        for (Section section : Section.values()) {
            if (canAccess(section)) {
                return section;
            }
        }
        return Section.PROFILE;
    }

    private void configureActions() {
        collapseButton.setOnAction(event -> applyCollapsed(!collapsed));
        themeButton.setOnAction(event -> {
            themeManager.toggle(root.getScene());
            configIcons();
            applyTexts();
        });
        languageButton.setOnAction(event -> {
            messages.setLanguage(messages.otherLanguageCode());
            context.settingsService().set("app.language", messages.languageCode());
            onLanguageChange.run();
        });
        logoutButton.setOnAction(event -> logout());
        searchField.setDisable(true);
        searchField.setTooltip(new Tooltip(messages.get("main.search.disabled")));
    }

    private void select(Section section) {
        if (section == null) {
            return;
        }
        currentSection = section;
        navItems.forEach((candidate, item) -> item.setActive(candidate == section));
        String title = section == Section.PROFILE
                ? messages.get("main.profile.title")
                : messages.get(section.titleKey);
        pageTitle.setText(title);
        pageSubtitle.setText(section == Section.PROFILE
                ? messages.get("main.placeholder.profile")
                : messages.get("main.welcome.subtitle"));
        contentHost.getChildren().setAll(section == Section.PROFILE
                ? buildProfile()
                : buildPlaceholder(section));
    }

    private Node buildPlaceholder(Section section) {
        VBox hero = new VBox(8);
        hero.getStyleClass().add("hero-card");
        Label kicker = new Label("ARCHAEO · " + context.startupReport().activeDatabase().displayName());
        kicker.getStyleClass().add("hero-kicker");
        Label welcome = new Label(messages.format("main.welcome", session.displayName()));
        welcome.getStyleClass().add("hero-title");
        welcome.setWrapText(true);
        Label subtitle = new Label(messages.get("main.welcome.subtitle"));
        subtitle.getStyleClass().add("hero-subtitle");
        Label expires = new Label(messages.format("main.sessionExpires", formatDate(session.expiresAt())));
        expires.getStyleClass().add("muted");
        expires.setStyle("-fx-font-size: 10px;");
        hero.getChildren().addAll(kicker, welcome, subtitle, expires);

        HBox stats = new HBox(12);
        stats.getChildren().addAll(
                statCard(messages.get("main.cards.database"),
                        context.startupReport().activeDatabase().displayName(),
                        databaseHint()),
                statCard(messages.get("main.cards.role"),
                        roleName(),
                        session.login()),
                statCard(messages.get("main.cards.permissions"),
                        Integer.toString(session.permissions().size()),
                        messages.get("main.cards.rights")),
                statCard(messages.get("main.cards.sessions"),
                        "1",
                        formatDate(session.expiresAt()))
        );
        for (Node node : stats.getChildren()) {
            HBox.setHgrow(node, Priority.ALWAYS);
            if (node instanceof Region region) {
                region.setMaxWidth(Double.MAX_VALUE);
            }
        }

        VBox placeholder = new VBox(12);
        placeholder.getStyleClass().add("placeholder-card");
        StackPane iconBox = new StackPane(icon(section.icon, 23));
        iconBox.getStyleClass().add("placeholder-icon");
        Label title = new Label(messages.get("main.placeholder.title"));
        title.getStyleClass().add("placeholder-title");
        Label text = new Label(messages.get(section.descriptionKey));
        text.getStyleClass().add("placeholder-text");
        text.setWrapText(true);
        Label stage = new Label(messages.format("main.stage", section.stage));
        stage.getStyleClass().add("stage-badge");
        HBox stageRow = new HBox(stage);
        stageRow.setAlignment(Pos.CENTER_LEFT);
        placeholder.getChildren().addAll(iconBox, title, text, stageRow);

        VBox content = new VBox(18, hero, stats, placeholder);
        content.setPadding(new Insets(0, 0, 2, 0));
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("content-scroll");
        return scroll;
    }

    private VBox statCard(String label, String value, String hint) {
        VBox card = new VBox(2);
        card.getStyleClass().add("stat-card");
        card.setMaxWidth(Double.MAX_VALUE);
        Label caption = new Label(label.toUpperCase());
        caption.getStyleClass().add("stat-label");
        Label main = new Label(value);
        main.getStyleClass().add("stat-value");
        main.setWrapText(true);
        Label sub = new Label(hint);
        sub.getStyleClass().add("stat-hint");
        sub.setWrapText(true);
        card.getChildren().addAll(caption, main, sub);
        return card;
    }

    private Node buildProfile() {
        VBox page = new VBox(18);

        HBox header = new HBox(18);
        header.getStyleClass().add("content-card");
        header.setAlignment(Pos.CENTER_LEFT);
        Label avatar = new Label(session.initials());
        avatar.getStyleClass().add("profile-avatar");
        VBox identity = new VBox(4);
        Label name = new Label(session.displayName());
        name.getStyleClass().add("placeholder-title");
        Label role = new Label(roleName());
        role.getStyleClass().add("badge");
        Label login = new Label(session.login());
        login.getStyleClass().add("muted");
        identity.getChildren().addAll(name, role, login);
        header.getChildren().addAll(avatar, identity);

        VBox info = new VBox(12);
        info.getStyleClass().add("content-card");
        Label infoTitle = new Label(messages.get("main.profile.title"));
        infoTitle.getStyleClass().add("placeholder-title");
        GridPane grid = new GridPane();
        grid.setHgap(22);
        grid.setVgap(12);
        addField(grid, 0, 0, messages.get("main.profile.login"), session.login());
        addField(grid, 0, 2, messages.get("main.profile.role"), roleName());
        addField(grid, 1, 0, messages.get("main.profile.email"), text(session.email()));
        addField(grid, 1, 2, messages.get("main.profile.created"), formatDate(session.registeredAt()));
        addField(grid, 2, 0, messages.get("main.profile.lastLogin"), formatDate(session.lastLoginAt()));
        addField(grid, 2, 2, messages.get("main.profile.session"), formatDate(session.expiresAt()));
        addField(grid, 3, 0, messages.get("main.profile.researcher"),
                session.researcherId() == null ? "—" : "#" + session.researcherId());
        addField(grid, 3, 2, messages.get("main.cards.permissions"),
                session.permissions().size() + " " + messages.get("main.cards.rights"));
        info.getChildren().addAll(infoTitle, grid);

        HBox actions = new HBox(10);
        Button change = new Button(messages.get("main.profile.changePassword"));
        change.getStyleClass().add("primary-button");
        change.setOnAction(event -> {
            boolean changed = PasswordChangeDialog.show(root.getScene().getWindow(),
                    context.authService(), messages, session.userId());
            if (changed) {
                AuthSession refreshed = context.authService().currentSession();
                if (refreshed != null) {
                    session = refreshed;
                }
                updateUserChip();
                select(Section.PROFILE);
            }
        });
        Button sessions = new Button(messages.get("main.profile.sessions"));
        sessions.getStyleClass().add("secondary-button");
        sessions.setDisable(true);
        sessions.setTooltip(new Tooltip(messages.get("main.profile.notImplemented")));
        actions.getChildren().addAll(change, sessions);

        VBox about = new VBox(6);
        about.getStyleClass().add("content-card");
        Label aboutTitle = new Label(messages.get("main.profile.about"));
        aboutTitle.getStyleClass().add("placeholder-title");
        Label aboutText = new Label(messages.get("main.profile.notImplemented"));
        aboutText.getStyleClass().add("placeholder-text");
        aboutText.setWrapText(true);
        about.getChildren().addAll(aboutTitle, aboutText, actions);

        page.getChildren().addAll(header, info, about);
        ScrollPane scroll = new ScrollPane(page);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("content-scroll");
        return scroll;
    }

    private void addField(GridPane grid, int row, int column, String label, String value) {
        Label caption = new Label(label);
        caption.getStyleClass().add("profile-field-label");
        Label content = new Label(value);
        content.getStyleClass().add("profile-field-value");
        content.setWrapText(true);
        grid.add(caption, column, row);
        grid.add(content, column + 1, row);
    }

    private void updateUserChip() {
        avatarLabel.setText(session.initials());
        userNameLabel.setText(session.displayName());
        userRoleLabel.setText(roleName());
    }

    private void applyTexts() {
        brandTitle.setText(messages.get("main.brand.title"));
        brandSubtitle.setText(messages.get("main.brand.subtitle"));
        languageButton.setText(messages.isRussian() ? "EN" : "RU");
        languageButton.setTooltip(new Tooltip(messages.get("main.language.toggle")));
        themeButton.setText(messages.get("main.theme.button"));
        themeButton.setTooltip(new Tooltip(messages.get(themeManager.isDark()
                ? "main.theme.dark" : "main.theme.light")));
        logoutButton.setText(messages.get("main.logout"));
        logoutButton.setTooltip(new Tooltip(messages.get("main.logout")));
        collapseButton.setTooltip(new Tooltip(messages.get(collapsed ? "main.expand" : "main.collapse")));
        searchField.setPromptText(messages.get("main.search.placeholder"));
        searchField.setTooltip(new Tooltip(messages.get("main.search.disabled")));
        navItems.forEach((section, item) -> item.setText(messages.get(section.titleKey)));
        if (currentSection != null) {
            pageTitle.setText(currentSection == Section.PROFILE
                    ? messages.get("main.profile.title")
                    : messages.get(currentSection.titleKey));
            pageSubtitle.setText(currentSection == Section.PROFILE
                    ? messages.get("main.placeholder.profile")
                    : messages.get("main.welcome.subtitle"));
        }
        if (currentSection != null) {
            contentHost.getChildren().setAll(currentSection == Section.PROFILE
                    ? buildProfile()
                    : buildPlaceholder(currentSection));
        }
        updateUserChip();
    }

    private void applyCollapsed(boolean value) {
        collapsed = value;
        double width = collapsed ? 76 : 250;
        sidebar.setMinWidth(width);
        sidebar.setPrefWidth(width);
        sidebar.setMaxWidth(width);
        brandText.setVisible(!collapsed);
        brandText.setManaged(!collapsed);
        dbStatusLabel.setVisible(!collapsed);
        dbStatusLabel.setManaged(!collapsed);
        languageButton.setVisible(!collapsed);
        languageButton.setManaged(!collapsed);
        themeButton.setVisible(!collapsed);
        themeButton.setManaged(!collapsed);
        logoutButton.setText(collapsed ? messages.get("main.logout.short") : messages.get("main.logout"));
        navItems.values().forEach(item -> item.setCollapsed(collapsed));
        collapseButton.setTooltip(new Tooltip(messages.get(collapsed ? "main.expand" : "main.collapse")));
        configIcons();
        context.settingsService().setBoolean("ui.sidebar.collapsed", collapsed);
    }

    private void configIcons() {
        brandMark.getChildren().setAll(icon(FontAwesomeSolid.LANDMARK, 18));
        collapseButton.setGraphic(icon(collapsed ? FontAwesomeSolid.CHEVRON_RIGHT : FontAwesomeSolid.CHEVRON_LEFT, 14));
        themeButton.setGraphic(icon(themeManager.isDark() ? FontAwesomeSolid.SUN : FontAwesomeSolid.MOON, 12));
        logoutButton.setGraphic(icon(FontAwesomeSolid.SIGN_OUT_ALT, 12));
    }

    private FontIcon icon(FontAwesomeSolid icon, int size) {
        FontIcon fontIcon = new FontIcon(icon);
        fontIcon.setIconSize(size);
        fontIcon.setMouseTransparent(true);
        return fontIcon;
    }

    private void updateDatabaseStatus() {
        AppContext.StartupReport report = context.startupReport();
        dbStatusDot.getStyleClass().removeAll("dot-online", "dot-offline", "dot-checking");
        if (!report.sqliteReady()) {
            dbStatusDot.getStyleClass().add("dot-offline");
            dbStatusLabel.setText(messages.get("login.db.error"));
        } else if (report.mode().usesPostgres() && report.postgresReady()) {
            dbStatusDot.getStyleClass().add("dot-online");
            dbStatusLabel.setText(messages.get("main.status.online"));
        } else if (report.mode().usesPostgres()) {
            dbStatusDot.getStyleClass().add("dot-offline");
            dbStatusLabel.setText(messages.get("main.status.offline"));
        } else {
            dbStatusDot.getStyleClass().add("dot-online");
            dbStatusLabel.setText(messages.get("main.status.local"));
        }
    }

    private void logout() {
        logoutButton.setDisable(true);
        Task<Void> task = new Task<>() {
            @Override
            protected Void call() {
                context.authService().logout(session.sessionId(), session.userId());
                return null;
            }
        };
        task.setOnSucceeded(event -> onLogout.run());
        task.setOnFailed(event -> {
            log.warn("Ошибка при выходе: {}", task.getException() == null ? "?" : task.getException().getMessage());
            onLogout.run();
        });
        Thread thread = new Thread(task, "logout");
        thread.setDaemon(true);
        thread.start();
    }

    private String databaseHint() {
        AppContext.StartupReport report = context.startupReport();
        if (report.mode().usesPostgres() && report.postgresReady()) {
            return messages.get("main.status.online");
        }
        if (report.mode().usesPostgres()) {
            return messages.get("main.status.offline");
        }
        return messages.get("main.status.local");
    }

    private String roleName() {
        return switch (session.roleCode()) {
            case "admin" -> messages.get("main.role.admin");
            case "manager" -> messages.get("main.role.manager");
            case "operator" -> messages.get("main.role.operator");
            default -> messages.get("main.role.guest");
        };
    }

    private String formatDate(Instant instant) {
        if (instant == null) {
            return "—";
        }
        return DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm", messages.locale())
                .withZone(ZoneId.systemDefault())
                .format(instant);
    }

    private static String text(String value) {
        return value == null || value.isBlank() ? "—" : value;
    }

    private enum Section {
        MONUMENTS("main.nav.monuments", FontAwesomeSolid.LANDMARK,
                "entity.monument.read", "main.placeholder.monuments", 4),
        EXCAVATIONS("main.nav.excavations", FontAwesomeSolid.DRAFTING_COMPASS,
                "entity.excavation.read", "main.placeholder.excavations", 3),
        ARTIFACTS("main.nav.artifacts", FontAwesomeSolid.CUBES,
                "entity.artifact.read", "main.placeholder.artifacts", 3),
        MAP("main.nav.map", FontAwesomeSolid.MAP,
                "entity.monument.read", "main.placeholder.map", 8),
        REPORTS("main.nav.reports", FontAwesomeSolid.CHART_BAR,
                "export", "main.placeholder.reports", 10),
        IMPORT_EXPORT("main.nav.importExport", FontAwesomeSolid.FILE_IMPORT,
                "import", "main.placeholder.importExport", 9),
        SYNC("main.nav.sync", FontAwesomeSolid.SYNC,
                "api.sync", "main.placeholder.sync", 7),
        ADMIN("main.nav.admin", FontAwesomeSolid.SHIELD_ALT,
                "admin.panel", "main.placeholder.admin", 11),
        PROFILE("main.nav.profile", FontAwesomeSolid.USER,
                null, "main.placeholder.profile", 5);

        private final String titleKey;
        private final FontAwesomeSolid icon;
        private final String permission;
        private final String descriptionKey;
        private final int stage;

        Section(String titleKey, FontAwesomeSolid icon, String permission,
                String descriptionKey, int stage) {
            this.titleKey = titleKey;
            this.icon = icon;
            this.permission = permission;
            this.descriptionKey = descriptionKey;
            this.stage = stage;
        }
    }
}
