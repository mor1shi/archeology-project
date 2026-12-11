package de.archaeo.ui;

import de.archaeo.AppContext;
import de.archaeo.domain.meta.EntityType;
import de.archaeo.ui.map.StaticMapView;
import de.archaeo.i18n.Messages;
import de.archaeo.security.AuthSession;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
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
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/** Главное окно: сайдбар, навигация, статус БД и временные разделы. */
public final class MainController {
    private static final Logger log = LoggerFactory.getLogger(MainController.class);

    private final AppContext context;
    private final Messages messages;
    private final ThemeManager themeManager;
    private final Runnable onLogout;
    private final Runnable onLanguageChange;
    private final Consumer<AuthSession> onSessionChanged;
    private final Map<Section, NavItem> navItems = new EnumMap<>(Section.class);

    private AuthSession session;
    private Section currentSection;
    private boolean collapsed;
    private Node currentView;
    private MonumentsView monumentsView;
    private ArtifactCardsView artifactView;
    private int avatarGeneration;
    private CrudView crudView;

    @javafx.fxml.FXML private BorderPane root;
    @javafx.fxml.FXML private VBox sidebar;
    @javafx.fxml.FXML private HBox brandRow;
    @javafx.fxml.FXML private StackPane brandMark;
    @javafx.fxml.FXML private VBox brandText;
    @javafx.fxml.FXML private Region brandSpacer;
    @javafx.fxml.FXML private Label brandTitle;
    @javafx.fxml.FXML private Label brandSubtitle;
    @javafx.fxml.FXML private Button collapseButton;
    @javafx.fxml.FXML private VBox navContainer;
    @javafx.fxml.FXML private HBox statusChip;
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
                          ThemeManager themeManager, Runnable onLogout, Runnable onLanguageChange,
                          Consumer<AuthSession> onSessionChanged) {
        this.context = context;
        this.session = session;
        this.messages = messages;
        this.themeManager = themeManager;
        this.onLogout = onLogout;
        this.onLanguageChange = onLanguageChange;
        this.onSessionChanged = onSessionChanged;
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
        context.syncService().statusProperty().addListener((observable, oldValue, newValue) ->
                javafx.application.Platform.runLater(this::updateDatabaseStatus));
        statusChip.setOnMouseClicked(event -> {
            if (canAccess(Section.SYNC)) {
                select(Section.SYNC);
            }
        });
        updateUserChip();
        Section initial = currentSection != null ? currentSection : firstAccessible();
        select(initial == null ? Section.PROFILE : initial);
    }

    private void buildNavigation() {
        navContainer.getChildren().clear();
        navItems.clear();
        for (Section section : Section.values()) {
            if (section == Section.ADMIN || section == Section.PROFILE || section == Section.SETTINGS) {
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
        addNavItem(Section.SETTINGS);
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
        if (section == Section.PROFILE || section == Section.SETTINGS) {
            return true;
        }
        if (section == Section.IMPORT_EXPORT) {
            return session.can("import") || session.can("export");
        }
        return section.permission == null || session.can(section.permission);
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
        searchField.setVisible(false);
        searchField.setManaged(false);
    }

    private void select(Section section) {
        if (section == null) {
            return;
        }
        currentSection = section;
        navItems.forEach((candidate, item) -> item.setActive(candidate == section));
        String title = section.titleKey == null ? messages.get("main.profile.title")
                : messages.get(section.titleKey);
        pageTitle.setText(title);
        if (root.getScene() != null && root.getScene().getWindow() instanceof javafx.stage.Stage stage) {
            stage.setTitle(title);
        }
        pageSubtitle.setText(switch (section) {
            case MONUMENTS -> messages.get("cards.subtitle");
            case ARTIFACTS -> messages.get("artifacts.subtitle");
            case EXCAVATIONS, RESEARCHERS, EPOCHS, COLLECTIONS -> messages.get("crud.subtitle.short");
            case PROFILE -> messages.get("main.placeholder.profile");
            case SETTINGS -> messages.get("settings.subtitle");
            case MAP -> messages.get("map.subtitle");
            case REPORTS -> messages.get("reports.subtitle");
            case IMPORT_EXPORT -> messages.get("io.hint");
            case SYNC -> messages.get("sync.subtitle");
            case ADMIN -> messages.get("admin.subtitle");
            default -> messages.get("main.welcome.subtitle");
        });
        Node view = switch (section) {
            case MONUMENTS -> {
                MonumentsView cards = new MonumentsView(context, session, messages, this::openMonument);
                monumentsView = cards;
                yield cards;
            }
            case EXCAVATIONS -> crudView = new CrudView(context, session, EntityType.EXCAVATION);
            case ARTIFACTS -> {
                ArtifactCardsView cards = new ArtifactCardsView(context, session, messages,
                        this::openArtifact);
                artifactView = cards;
                yield cards;
            }
            case RESEARCHERS -> crudView = new CrudView(context, session, EntityType.RESEARCHER);
            case EPOCHS -> crudView = new CrudView(context, session, EntityType.EPOCH);
            case COLLECTIONS -> crudView = new CrudView(context, session, EntityType.COLLECTION);
            case PROFILE -> new ProfileView(context, session, messages, this::onSessionRefreshed);
            case SETTINGS -> new SettingsView(context, messages, themeManager,
                    onLanguageChange, this::applyTexts);
            case MAP -> new StaticMapView(context, session, messages, this::openMonument);
            case REPORTS -> new ReportsView(context, session, messages);
            case IMPORT_EXPORT -> new ImportExportView(context, session, messages);
            case SYNC -> new SyncView(context, session, messages);
            case ADMIN -> openAdmin();
        };
        currentView = view;
        contentHost.getChildren().setAll(view);
    }

    private void openMonument(long monumentId) {
        pageTitle.setText(messages.get("cards.detail.title"));
        pageSubtitle.setText(messages.get("cards.detail.subtitle"));
        currentView = new MonumentDetailView(context, session, messages, monumentId,
                () -> select(Section.MONUMENTS),
                row -> selectCrud(EntityType.MONUMENT),
                id -> openCreate(EntityType.EXCAVATION, Map.of("monument_id", id)),
                (monument, excavation) -> openCreate(EntityType.ARTIFACT,
                        Map.of("excavation_id", excavation)));
        contentHost.getChildren().setAll(currentView);
    }

    private void openCreate(EntityType type, Map<String, Object> preset) {
        if (type == EntityType.EXCAVATION) {
            select(Section.EXCAVATIONS);
            if (crudView != null) {
                crudView.newRecord(preset);
            }
        } else if (type == EntityType.ARTIFACT) {
            select(Section.ARTIFACTS);
            if (artifactView != null) {
                artifactView.newRecord(preset);
            }
        }
    }

    private void openArtifact(long artifactId) {
        pageTitle.setText(messages.get("artifacts.detail.title"));
        pageSubtitle.setText(messages.get("artifacts.detail.subtitle"));
        currentView = new ArtifactDetailView(context, session, messages, artifactId,
                () -> select(Section.ARTIFACTS),
                row -> selectCrud(EntityType.ARTIFACT));
        contentHost.getChildren().setAll(currentView);
    }

    private void selectCrud(EntityType type) {
        Section section = switch (type) {
            case MONUMENT -> Section.MONUMENTS;
            case EXCAVATION -> Section.EXCAVATIONS;
            case ARTIFACT -> Section.ARTIFACTS;
            case RESEARCHER -> Section.RESEARCHERS;
            case EPOCH -> Section.EPOCHS;
            case COLLECTION -> Section.COLLECTIONS;
            default -> Section.MONUMENTS;
        };
        if (type == EntityType.MONUMENT) {
            select(section);
            if (monumentsView != null) {
                monumentsView.newRecord();
            }
        } else if (type == EntityType.ARTIFACT) {
            select(section);
            if (artifactView != null) {
                artifactView.newRecord();
            }
        } else {
            select(section);
        }
    }

    private Node openAdmin() {
        return new AdminView(context, session, messages, this::openMonument);
    }

    private javafx.stage.Window primaryWindow() {
        return contentHost.getScene() == null ? null : contentHost.getScene().getWindow();
    }

    private void onSessionRefreshed(AuthSession refreshed) {
        session = refreshed;
        if (onSessionChanged != null) {
            onSessionChanged.accept(refreshed);
        }
        updateUserChip();
    }

    /** Устанавливает переназначаемые горячие клавиши после создания Scene. */
    public void installHotkeys(Scene scene) {
        HotkeyManager hotkeys = new HotkeyManager(context.settingsService());
        Map<String, Runnable> actions = new LinkedHashMap<>();
        actions.put(HotkeyManager.SEARCH, this::focusSearch);
        actions.put(HotkeyManager.REFRESH, this::refreshCurrent);
        actions.put(HotkeyManager.SYNC, () -> select(Section.SYNC));
        actions.put(HotkeyManager.NEW, () -> {
            if (currentView instanceof CrudView crud) {
                crud.newRecord();
            } else if (currentView instanceof MonumentsView cards) {
                cards.newRecord();
            } else if (currentView instanceof ArtifactCardsView cards) {
                cards.newRecord();
            }
        });
        actions.put(HotkeyManager.SAVE, () -> {
            if (currentView instanceof CrudView crud) {
                crud.saveRecord();
            }
        });
        actions.put(HotkeyManager.DELETE, () -> {
            if (currentView instanceof CrudView crud) {
                crud.deleteSelected();
            }
        });
        hotkeys.install(scene, actions);
    }

    private void focusSearch() {
        if (currentView instanceof CrudView crud) {
            crud.focusSearch();
        } else if (currentView instanceof MonumentsView cards) {
            cards.focusSearch();
        } else if (currentView instanceof ArtifactCardsView cards) {
            cards.focusSearch();
        } else {
            searchField.requestFocus();
        }
    }

    private void refreshCurrent() {
        if (currentView instanceof CrudView crud) {
            crud.refresh();
        } else if (currentView instanceof MonumentsView cards) {
            cards.refresh();
        } else if (currentView instanceof ArtifactCardsView cards) {
            cards.refresh();
        } else if (currentSection != null) {
            select(currentSection);
        }
    }

    private void updateUserChip() {
        avatarLabel.setGraphic(null);
        avatarLabel.getStyleClass().remove("avatar-image");
        avatarLabel.setText(session.initials());
        String avatarPath = session.avatarPath();
        int generation = ++avatarGeneration;
        if (avatarPath != null && !avatarPath.isBlank()) {
            try {
                java.nio.file.Path file = java.nio.file.Path.of(avatarPath);
                ImageLoader.loadFile(file, image -> {
                    if (generation != avatarGeneration) {
                        return;
                    }
                    javafx.scene.image.ImageView view = new javafx.scene.image.ImageView(image);
                    ImageFit.cover(view, image, 34, 34);
                    view.setClip(new javafx.scene.shape.Circle(17, 17, 17));
                    avatarLabel.setText("");
                    avatarLabel.setGraphic(view);
                    avatarLabel.getStyleClass().add("avatar-image");
                }, error -> log.debug("Не удалось загрузить аватар: {}", error.getMessage()));
            } catch (RuntimeException e) {
                log.debug("Некорректный путь к аватару: {}", avatarPath);
            }
        }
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
        if (session != null) {
            updateUserChip();
        }
        searchField.setTooltip(new Tooltip(messages.get("main.search.disabled")));
        navItems.forEach((section, item) -> item.setText(messages.get(section.titleKey)));
        if (currentSection != null) {
            pageTitle.setText(messages.get(currentSection.titleKey));
            if (root.getScene() != null && root.getScene().getWindow() instanceof javafx.stage.Stage stage) {
                stage.setTitle(messages.get(currentSection.titleKey));
            }
        }
        updateUserChip();
    }

    private void applyCollapsed(boolean value) {
        collapsed = value;
        double width = collapsed ? 72 : 240;
        sidebar.setMinWidth(width);
        sidebar.setPrefWidth(width);
        sidebar.setMaxWidth(width);
        brandRow.setAlignment(collapsed ? Pos.CENTER : Pos.CENTER_LEFT);
        brandMark.setVisible(!collapsed);
        brandMark.setManaged(!collapsed);
        brandText.setVisible(!collapsed);
        brandText.setManaged(!collapsed);
        brandSpacer.setVisible(!collapsed);
        brandSpacer.setManaged(!collapsed);
        statusChip.setVisible(true);
        statusChip.setManaged(true);
        statusChip.setAlignment(collapsed ? Pos.CENTER : Pos.CENTER_LEFT);
        statusChip.setMaxWidth(collapsed ? 36 : Double.MAX_VALUE);
        dbStatusLabel.setVisible(!collapsed);
        dbStatusLabel.setManaged(!collapsed);
        languageButton.setVisible(!collapsed);
        languageButton.setManaged(!collapsed);
        themeButton.setVisible(!collapsed);
        themeButton.setManaged(!collapsed);
        logoutButton.setText(collapsed ? "" : messages.get("main.logout"));
        logoutButton.setTooltip(new Tooltip(messages.get("main.logout")));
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
        var sync = context.syncService();
        dbStatusDot.getStyleClass().removeAll("dot-online", "dot-offline", "dot-checking");
        long pending = sync.pendingCount();
        String text;
        switch (sync.status()) {
            case DISABLED -> {
                dbStatusDot.getStyleClass().add("dot-checking");
                text = messages.get("sync.chip.local");
            }
            case OFFLINE -> {
                dbStatusDot.getStyleClass().add("dot-checking");
                text = messages.get("sync.chip.offline");
            }
            case SYNCING -> {
                dbStatusDot.getStyleClass().add("dot-checking");
                text = messages.get("sync.chip.syncing");
            }
            case CONFLICT, ERROR -> {
                dbStatusDot.getStyleClass().add("dot-offline");
                text = messages.get(sync.status() == de.archaeo.db.SyncStatus.CONFLICT
                        ? "sync.chip.conflict" : "sync.chip.error");
            }
            case PENDING -> {
                dbStatusDot.getStyleClass().add("dot-pending");
                text = messages.format("sync.chip.pending", pending);
            }
            default -> {
                dbStatusDot.getStyleClass().add("dot-online");
                text = messages.get("sync.chip.synced");
            }
        }
        dbStatusLabel.setText(text);
        Tooltip.install(statusChip, new Tooltip(messages.get("sync.chip.tooltip")
                + (sync.lastCheck() == null ? "" : "\n" + messages.format("sync.lastCheck",
                sync.lastCheck().toString()))));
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
        MONUMENTS("main.nav.monuments", FontAwesomeSolid.LANDMARK, "entity.monument.read"),
        ARTIFACTS("main.nav.artifacts", FontAwesomeSolid.CUBES, "entity.artifact.read"),
        EXCAVATIONS("main.nav.excavations", FontAwesomeSolid.DRAFTING_COMPASS, "entity.excavation.read"),
        RESEARCHERS("main.nav.researchers", FontAwesomeSolid.USER_GRADUATE, "entity.researcher.read"),
        EPOCHS("main.nav.epochs", FontAwesomeSolid.HOURGLASS_HALF, "entity.epoch.read"),
        COLLECTIONS("main.nav.collections", FontAwesomeSolid.ARCHWAY, "entity.collection.read"),
        MAP("main.nav.map", FontAwesomeSolid.MAP, "entity.monument.read"),
        REPORTS("main.nav.reports", FontAwesomeSolid.CHART_BAR, "export"),
        IMPORT_EXPORT("main.nav.importExport", FontAwesomeSolid.FILE_IMPORT, "import"),
        SYNC("main.nav.sync", FontAwesomeSolid.SYNC, "api.sync"),
        ADMIN("main.nav.admin", FontAwesomeSolid.SHIELD_ALT, "admin.panel"),
        PROFILE("main.nav.profile", FontAwesomeSolid.USER, null),
        SETTINGS("main.nav.settings", FontAwesomeSolid.COG, null);

        private final String titleKey;
        private final FontAwesomeSolid icon;
        private final String permission;

        Section(String titleKey, FontAwesomeSolid icon, String permission) {
            this.titleKey = titleKey;
            this.icon = icon;
            this.permission = permission;
        }
    }
}
