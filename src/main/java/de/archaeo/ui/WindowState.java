package de.archaeo.ui;

import de.archaeo.service.SettingsService;
import javafx.geometry.Rectangle2D;
import javafx.stage.Screen;
import javafx.stage.Stage;

/** Сохранение позиции, размера и монитора окна с проверкой видимости. */
public final class WindowState {
    private static final double MIN_WIDTH = 1024;
    private static final double MIN_HEIGHT = 768;

    private WindowState() {
    }

    public static void apply(Stage stage, SettingsService settings) {
        double width = Math.max(MIN_WIDTH, settings.getDouble("window.width", 1440));
        double height = Math.max(MIN_HEIGHT, settings.getDouble("window.height", 900));
        double x = settings.getDouble("window.x", Double.NaN);
        double y = settings.getDouble("window.y", Double.NaN);

        stage.setWidth(width);
        stage.setHeight(height);
        if (isVisible(x, y, width, height)) {
            stage.setX(x);
            stage.setY(y);
        } else {
            Rectangle2D bounds = Screen.getPrimary().getVisualBounds();
            stage.setX(bounds.getMinX() + (bounds.getWidth() - width) / 2);
            stage.setY(bounds.getMinY() + (bounds.getHeight() - height) / 2);
        }
        if (settings.getBoolean("window.maximized", false)) {
            stage.setMaximized(true);
        }
    }

    public static void save(Stage stage, SettingsService settings) {
        if (stage == null || !stage.isShowing()) {
            return;
        }
        settings.setBoolean("window.maximized", stage.isMaximized());
        if (!stage.isMaximized()) {
            settings.set("window.width", Double.toString(stage.getWidth()));
            settings.set("window.height", Double.toString(stage.getHeight()));
            settings.set("window.x", Double.toString(stage.getX()));
            settings.set("window.y", Double.toString(stage.getY()));
        }
    }

    private static boolean isVisible(double x, double y, double width, double height) {
        if (Double.isNaN(x) || Double.isNaN(y)) {
            return false;
        }
        for (Screen screen : Screen.getScreens()) {
            Rectangle2D bounds = screen.getVisualBounds();
            double overlapW = Math.min(x + width, bounds.getMaxX()) - Math.max(x, bounds.getMinX());
            double overlapH = Math.min(y + height, bounds.getMaxY()) - Math.max(y, bounds.getMinY());
            if (overlapW >= 80 && overlapH >= 80) {
                return true;
            }
        }
        return false;
    }
}
