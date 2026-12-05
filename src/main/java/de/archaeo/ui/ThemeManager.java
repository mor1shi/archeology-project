package de.archaeo.ui;

import de.archaeo.service.SettingsService;
import javafx.application.Application;
import javafx.scene.Scene;
import atlantafx.base.theme.PrimerDark;
import atlantafx.base.theme.PrimerLight;

import java.net.URL;
import java.util.Objects;

/** Применение AtlantaFX-базы и собственных CSS-переменных. */
public final class ThemeManager {
    private static final URL BASE = resource("/css/base.css");
    private static final URL LIGHT = resource("/css/light.css");
    private static final URL DARK = resource("/css/dark.css");

    private final SettingsService settings;
    private boolean dark;

    public ThemeManager(SettingsService settings) {
        this.settings = settings;
        this.dark = "dark".equalsIgnoreCase(settings.get("app.theme", "light"));
    }

    public boolean isDark() {
        return dark;
    }

    public void apply(Scene scene) {
        if (scene == null) {
            return;
        }
        Application.setUserAgentStylesheet(dark
                ? new PrimerDark().getUserAgentStylesheet()
                : new PrimerLight().getUserAgentStylesheet());
        scene.getStylesheets().setAll(BASE.toExternalForm(),
                (dark ? DARK : LIGHT).toExternalForm());
    }

    public void toggle(Scene scene) {
        dark = !dark;
        settings.set("app.theme", dark ? "dark" : "light");
        apply(scene);
    }

    /** Светлая тема для splash до готовности настроек. */
    public static void applySplash(Scene scene) {
        Application.setUserAgentStylesheet(new PrimerLight().getUserAgentStylesheet());
        scene.getStylesheets().setAll(BASE.toExternalForm(), LIGHT.toExternalForm());
    }

    private static URL resource(String path) {
        return Objects.requireNonNull(ThemeManager.class.getResource(path),
                "Не найден CSS-ресурс " + path);
    }
}
