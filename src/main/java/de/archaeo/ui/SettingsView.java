package de.archaeo.ui;

import de.archaeo.AppContext;
import de.archaeo.i18n.Messages;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.PasswordField;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;

import java.util.LinkedHashMap;
import java.util.Map;

/** Настройки интерфейса, горячих клавиш и уведомлений. */
public final class SettingsView extends BorderPane {
    private final AppContext context;
    private final Messages messages;
    private final ThemeManager themeManager;
    private final Runnable onLanguageChange;
    private final Runnable onThemeChange;
    private final Map<String, TextField> hotkeys = new LinkedHashMap<>();

    public SettingsView(AppContext context, Messages messages, ThemeManager themeManager,
                        Runnable onLanguageChange, Runnable onThemeChange) {
        this.context = context;
        this.messages = messages;
        this.themeManager = themeManager;
        this.onLanguageChange = onLanguageChange;
        this.onThemeChange = onThemeChange;
        VBox content = new VBox(14);
        content.setPadding(new Insets(0));
        content.getChildren().addAll(appearanceCard(), hotkeysCard(), notificationCard(),
                syncCard(), aboutCard());
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("content-scroll");
        setCenter(scroll);
    }

    private Node appearanceCard() {
        VBox card = new VBox(12);
        card.getStyleClass().add("content-card");
        Label title = new Label(messages.get("settings.appearance"));
        title.getStyleClass().add("card-heading");
        HBox themeRow = new HBox(10);
        themeRow.setAlignment(Pos.CENTER_LEFT);
        Label themeText = new Label(messages.get("main.theme") + ":");
        Button theme = Ui.button(themeManager.isDark() ? messages.get("main.theme.dark")
                : messages.get("main.theme.light"), FontAwesomeSolid.MOON, "secondary-button");
        theme.setOnAction(event -> {
            themeManager.toggle(getScene());
            theme.setText(themeManager.isDark() ? messages.get("main.theme.dark")
                    : messages.get("main.theme.light"));
            if (onThemeChange != null) {
                onThemeChange.run();
            }
        });
        HBox languageRow = new HBox(10);
        languageRow.setAlignment(Pos.CENTER_LEFT);
        Label languageText = new Label(messages.get("main.language") + ":");
        Button language = Ui.button(messages.isRussian() ? "Русский → English" : "English → Русский",
                FontAwesomeSolid.GLOBE, "secondary-button");
        language.setOnAction(event -> {
            messages.setLanguage(messages.otherLanguageCode());
            context.settingsService().set("app.language", messages.languageCode());
            onLanguageChange.run();
        });
        themeRow.getChildren().addAll(themeText, theme);
        languageRow.getChildren().addAll(languageText, language);
        card.getChildren().addAll(title, themeRow, languageRow);
        return card;
    }

    private Node hotkeysCard() {
        VBox card = new VBox(12);
        card.getStyleClass().add("content-card");
        Label title = new Label(messages.get("settings.hotkeys"));
        title.getStyleClass().add("card-heading");
        Label hint = new Label(messages.get("settings.hotkeys.hint"));
        hint.getStyleClass().add("muted");
        GridPane grid = new GridPane();
        grid.setHgap(18);
        grid.setVgap(8);
        int row = 0;
        for (Map.Entry<String, String> entry : HotkeyManager.DEFAULTS.entrySet()) {
            Label label = new Label(hotkeyLabel(entry.getKey()));
            TextField field = new TextField(context.settingsService().get(entry.getKey(), entry.getValue()));
            field.setPrefWidth(180);
            hotkeys.put(entry.getKey(), field);
            grid.add(label, 0, row);
            grid.add(field, 1, row++);
        }
        Button save = Ui.button(messages.get("common.save"), FontAwesomeSolid.SAVE, "primary-button");
        save.setOnAction(event -> saveHotkeys());
        Button reset = Ui.button(messages.get("settings.reset"), FontAwesomeSolid.UNDO, "secondary-button");
        reset.setOnAction(event -> {
            hotkeys.forEach((key, field) -> field.setText(HotkeyManager.DEFAULTS.get(key)));
        });
        card.getChildren().addAll(title, hint, grid, new HBox(8, save, reset));
        return card;
    }

    private String hotkeyLabel(String key) {
        return switch (key) {
            case HotkeyManager.SAVE -> messages.get("settings.hotkey.save");
            case HotkeyManager.SEARCH -> messages.get("settings.hotkey.search");
            case HotkeyManager.NEW -> messages.get("settings.hotkey.new");
            case HotkeyManager.DELETE -> messages.get("settings.hotkey.delete");
            case HotkeyManager.REFRESH -> messages.get("settings.hotkey.refresh");
            default -> messages.get("settings.hotkey.sync");
        };
    }

    private void saveHotkeys() {
        hotkeys.forEach((key, field) -> {
            String value = field.getText();
            if (HotkeyManager.parse(value) != null) {
                context.settingsService().set(key, value);
            }
        });
        Ui.success(window(), messages.get("settings.saved"), messages.get("settings.hotkeys.hint"));
    }

    private Node notificationCard() {
        VBox card = new VBox(10);
        card.getStyleClass().add("content-card");
        Label title = new Label(messages.get("settings.notifications"));
        title.getStyleClass().add("card-heading");
        CheckBox login = check("settings.notify.login");
        CheckBox imports = check("settings.notify.import");
        CheckBox errors = check("settings.notify.errors");
        CheckBox system = check("settings.notify.system");
        card.getChildren().addAll(title, login, imports, errors, system);
        return card;
    }

    private CheckBox check(String key) {
        CheckBox check = new CheckBox(messages.get(key));
        check.setSelected(context.settingsService().getBoolean(key, true));
        check.selectedProperty().addListener((observable, oldValue, newValue) ->
                context.settingsService().setBoolean(key, newValue));
        return check;
    }

    private Node syncCard() {
        if (context.authService().currentSession() == null
                || !context.authService().currentSession().can("users.manage")) {
            return new VBox();
        }
        VBox card = new VBox(10);
        card.getStyleClass().add("content-card");
        Label title = new Label(messages.get("sync.settings.title"));
        title.getStyleClass().add("card-heading");
        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(8);
        TextField host = new TextField(context.settingsService().get("sync.pg.host", "localhost"));
        TextField port = new TextField(context.settingsService().get("sync.pg.port", "5432"));
        TextField database = new TextField(context.settingsService().get("sync.pg.database", "archaeo"));
        TextField schema = new TextField(context.settingsService().get("sync.pg.schema", ""));
        schema.setPromptText("public");
        TextField user = new TextField(context.settingsService().get("sync.pg.user", "archaeo"));
        PasswordField password = new PasswordField();
        password.setPromptText(messages.get("sync.settings.passwordHint"));
        ComboBox<String> ssl = new ComboBox<>();
        ssl.getItems().addAll("disable", "require", "verify-full");
        ssl.setValue(context.settingsService().get("sync.pg.sslmode", "disable"));
        ComboBox<String> policy = new ComboBox<>();
        policy.getItems().addAll("manual", "local_wins", "server_wins");
        policy.setValue(context.settingsService().get("sync.conflict_policy", "manual"));
        CheckBox enabled = new CheckBox(messages.get("sync.settings.enabled"));
        enabled.setSelected(context.settingsService().getBoolean("sync.enabled", false));
        CheckBox pull = new CheckBox(messages.get("sync.settings.pull"));
        pull.setSelected(context.settingsService().getBoolean("sync.pull.enabled", true));
        CheckBox onExit = new CheckBox(messages.get("sync.settings.onExit"));
        onExit.setSelected(context.settingsService().getBoolean("sync.on_exit", false));
        ComboBox<String> interval = new ComboBox<>();
        interval.getItems().addAll("0", "1", "5", "10", "30", "60");
        interval.setValue(context.settingsService().get("sync.interval_minutes", "10"));
        int row = 0;
        grid.add(new Label(messages.get("sync.settings.host")), 0, row); grid.add(host, 1, row++);
        grid.add(new Label(messages.get("sync.settings.port")), 0, row); grid.add(port, 1, row++);
        grid.add(new Label(messages.get("sync.settings.database")), 0, row); grid.add(database, 1, row++);
        grid.add(new Label(messages.get("sync.settings.schema")), 0, row); grid.add(schema, 1, row++);
        grid.add(new Label(messages.get("sync.settings.user")), 0, row); grid.add(user, 1, row++);
        grid.add(new Label(messages.get("sync.settings.password")), 0, row); grid.add(password, 1, row++);
        grid.add(new Label(messages.get("sync.settings.ssl")), 0, row); grid.add(ssl, 1, row++);
        grid.add(new Label(messages.get("sync.settings.interval")), 0, row); grid.add(interval, 1, row++);
        grid.add(new Label(messages.get("sync.settings.policy")), 0, row); grid.add(policy, 1, row);
        Button save = Ui.button(messages.get("common.save"), FontAwesomeSolid.SAVE, "primary-button");
        save.setOnAction(event -> {
            context.settingsService().set("sync.pg.host", host.getText());
            context.settingsService().set("sync.pg.port", port.getText());
            context.settingsService().set("sync.pg.database", database.getText());
            context.settingsService().set("sync.pg.schema", schema.getText());
            context.settingsService().set("sync.pg.user", user.getText());
            context.settingsService().set("sync.pg.sslmode", ssl.getValue());
            context.settingsService().set("sync.interval_minutes", interval.getValue());
            context.settingsService().set("sync.conflict_policy", policy.getValue());
            context.settingsService().setBoolean("sync.enabled", enabled.isSelected());
            context.settingsService().setBoolean("sync.pull.enabled", pull.isSelected());
            context.settingsService().setBoolean("sync.on_exit", onExit.isSelected());
            if (!password.getText().isBlank()) {
                context.settingsService().set("sync.pg.password_enc",
                        context.secretVault().encrypt(password.getText()));
                password.clear();
            }
            context.syncService().resetServerSchema();
            Ui.success(window(), messages.get("settings.saved"), messages.get("sync.settings.saved"));
        });
        Button check = Ui.button(messages.get("sync.check"), FontAwesomeSolid.PLUG, "secondary-button");
        check.setOnAction(event -> {
            var result = context.syncService().checkConnection();
            Ui.info(window(), messages.get("sync.check"),
                    result.online() ? messages.get("sync.settings.online")
                            : messages.get("sync.settings.offline"));
        });
        Button disable = Ui.button(messages.get("sync.settings.disable"), FontAwesomeSolid.POWER_OFF,
                "secondary-button");
        disable.setOnAction(event -> {
            context.settingsService().setBoolean("sync.enabled", false);
            Ui.info(window(), messages.get("sync.settings.disable"), messages.get("sync.settings.disabled"));
        });
        card.getChildren().addAll(title, grid, new HBox(8, save, check, disable), enabled, pull, onExit);
        return card;
    }

    private Node aboutCard() {
        VBox card = new VBox(6);
        card.getStyleClass().add("content-card");
        Label title = new Label(messages.get("settings.about"));
        title.getStyleClass().add("card-heading");
        Label version = new Label(messages.format("settings.version", context.config().appVersion()));
        Label db = new Label(context.startupReport().summary());
        db.setWrapText(true);
        db.getStyleClass().add("muted");
        card.getChildren().addAll(title, version, db);
        return card;
    }

    private javafx.stage.Window window() {
        return getScene() == null ? null : getScene().getWindow();
    }
}
