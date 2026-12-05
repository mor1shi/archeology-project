package de.archaeo.ui;

import de.archaeo.service.SettingsService;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Настраиваемые горячие клавиши, хранящиеся в app_setting. */
public final class HotkeyManager {
    public static final String SAVE = "hotkey.save";
    public static final String SEARCH = "hotkey.search";
    public static final String NEW = "hotkey.new";
    public static final String DELETE = "hotkey.delete";
    public static final String REFRESH = "hotkey.refresh";
    public static final String SYNC = "hotkey.sync";

    public static final Map<String, String> DEFAULTS = Map.of(
            SAVE, "Ctrl+S",
            SEARCH, "Ctrl+F",
            NEW, "Ctrl+N",
            DELETE, "Delete",
            REFRESH, "F5",
            SYNC, "Ctrl+Shift+S"
    );

    private final SettingsService settings;

    public HotkeyManager(SettingsService settings) {
        this.settings = settings;
    }

    public String value(String key) {
        return settings.get(key, DEFAULTS.getOrDefault(key, ""));
    }

    public void set(String key, String value) {
        settings.set(key, normalize(value));
    }

    public void install(Scene scene, Map<String, Runnable> actions) {
        if (scene == null) {
            return;
        }
        actions.forEach((key, action) -> {
            KeyCodeCombination combination = parse(value(key));
            if (combination != null) {
                scene.getAccelerators().put(combination, action);
            }
        });
    }

    public static KeyCodeCombination parse(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String[] parts = text.trim().split("\\+");
        KeyCode code = null;
        boolean control = false;
        boolean shift = false;
        boolean alt = false;
        boolean meta = false;
        for (String part : parts) {
            String token = part.trim().toUpperCase(Locale.ROOT);
            switch (token) {
                case "CTRL", "CONTROL" -> control = true;
                case "SHIFT" -> shift = true;
                case "ALT" -> alt = true;
                case "META", "WIN", "CMD" -> meta = true;
                default -> {
                    try {
                        code = KeyCode.valueOf(token);
                    } catch (IllegalArgumentException e) {
                        return null;
                    }
                }
            }
        }
        if (code == null) {
            return null;
        }
        java.util.List<KeyCombination.Modifier> modifiers = new java.util.ArrayList<>();
        if (control) {
            modifiers.add(KeyCombination.SHORTCUT_DOWN);
        }
        if (shift) {
            modifiers.add(KeyCombination.SHIFT_DOWN);
        }
        if (alt) {
            modifiers.add(KeyCombination.ALT_DOWN);
        }
        if (meta) {
            modifiers.add(KeyCombination.META_DOWN);
        }
        return new KeyCodeCombination(code, modifiers.toArray(KeyCombination.Modifier[]::new));
    }

    public Map<String, String> snapshot() {
        Map<String, String> result = new LinkedHashMap<>();
        DEFAULTS.keySet().stream().sorted().forEach(key -> result.put(key, value(key)));
        return result;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().replace(" ", "");
    }
}
