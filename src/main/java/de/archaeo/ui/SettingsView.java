package de.archaeo.ui;

import de.archaeo.AppContext;
import de.archaeo.i18n.Messages;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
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
        content.getChildren().addAll(appearanceCard(), hotkeysCard(), notificationCard(), aboutCard());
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
