package de.archaeo.ui;

import de.archaeo.domain.dto.Option;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import de.archaeo.i18n.Messages;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.animation.PauseTransition;
import javafx.util.Duration;
import javafx.stage.Popup;
import javafx.stage.Screen;
import javafx.stage.Window;
import javafx.stage.FileChooser;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Optional;

/** Небольшие общие элементы JavaFX, чтобы экраны выглядели одинаково. */
public final class Ui {
    private static final Logger log = LoggerFactory.getLogger(Ui.class);
    private static final java.util.List<Popup> ACTIVE_TOASTS = new java.util.ArrayList<>();

    private Ui() {
    }

    public static FontIcon icon(FontAwesomeSolid icon, int size) {
        FontIcon result = new FontIcon(icon);
        result.setIconSize(size);
        result.setMouseTransparent(true);
        return result;
    }

    public static Button button(String text, FontAwesomeSolid icon, String styleClass) {
        Button button = new Button(text);
        if (icon != null) {
            button.setGraphic(icon(icon, 13));
        }
        if (styleClass != null) {
            button.getStyleClass().add(styleClass);
        }
        button.setMaxWidth(Double.MAX_VALUE);
        return button;
    }

    public static Label label(String text, String styleClass) {
        Label label = new Label(text);
        if (styleClass != null) {
            label.getStyleClass().add(styleClass);
        }
        return label;
    }

    /** Привязывает диалог к окну как отдельное модальное окно. */
    public static void initOwner(javafx.scene.control.Dialog<?> dialog, Window owner) {
        dialog.initOwner(owner);
        if (owner != null) {
            dialog.initModality(javafx.stage.Modality.WINDOW_MODAL);
        }
    }

    /** Обрезает узел по скруглённым только верхним углам. */
    public static void clipTopRounded(Region node, double radius) {
        javafx.scene.shape.MoveTo move = new javafx.scene.shape.MoveTo(0, radius);
        javafx.scene.shape.QuadCurveTo topLeft =
                new javafx.scene.shape.QuadCurveTo(0, 0, radius, 0);
        javafx.scene.shape.LineTo topRightStart = new javafx.scene.shape.LineTo();
        topRightStart.xProperty().bind(node.widthProperty().subtract(radius));
        topRightStart.yProperty().set(0);
        javafx.scene.shape.QuadCurveTo topRight = new javafx.scene.shape.QuadCurveTo();
        topRight.controlXProperty().bind(node.widthProperty());
        topRight.controlYProperty().set(0);
        topRight.xProperty().bind(node.widthProperty());
        topRight.yProperty().set(radius);
        javafx.scene.shape.LineTo bottomRight = new javafx.scene.shape.LineTo();
        bottomRight.xProperty().bind(node.widthProperty());
        bottomRight.yProperty().bind(node.heightProperty());
        javafx.scene.shape.LineTo bottomLeft = new javafx.scene.shape.LineTo();
        bottomLeft.xProperty().set(0);
        bottomLeft.yProperty().bind(node.heightProperty());
        javafx.scene.shape.Path path = new javafx.scene.shape.Path(
                move, topLeft, topRightStart, topRight, bottomRight, bottomLeft,
                new javafx.scene.shape.ClosePath());
        path.setFill(javafx.scene.paint.Color.BLACK);
        node.setClip(path);
    }

    public static void filterPrompt(javafx.scene.control.ComboBox<Option> combo, String prompt) {
        combo.setPromptText(prompt);
        combo.setButtonCell(new javafx.scene.control.ListCell<>() {
            @Override
            protected void updateItem(Option item, boolean empty) {
                super.updateItem(item, empty);
                setText(item == null ? prompt : item.label());
            }
        });
    }

    public static HBox toolbar(Node... nodes) {
        HBox box = new HBox(8, nodes);
        box.setAlignment(Pos.CENTER_LEFT);
        box.getStyleClass().add("data-toolbar");
        return box;
    }

    public static Region spacer() {
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        return spacer;
    }

    public static void info(Window owner, String title, String text) {
        toast(owner, title, text, "#6F8FAF", 5);
    }

    public static void success(Window owner, String title, String text) {
        toast(owner, title, text, "#6F7F5E", 4);
    }

    public static void warning(Window owner, String title, String text) {
        toast(owner, title, text, "#BF9959", 6);
    }

    private static void toast(Window owner, String title, String text, String accent, int seconds) {
        boolean dark = owner != null && owner.getScene() != null
                && owner.getScene().getStylesheets().toString().contains("dark.css");
        String foreground = dark ? "#FFFFFF" : "#2E2B22";
        String background = dark ? "#2B2820" : "#F8F6EF";
        String border = dark ? "#4A4538" : "#C9C4B4";

        Popup popup = new Popup();
        popup.setAutoHide(true);
        Label titleLabel = new Label(title);
        titleLabel.setStyle("-fx-font-weight: bold; -fx-font-size: 13px; "
                + "-fx-text-fill: " + foreground + "; -fx-effect: null;");
        Label textLabel = new Label(text == null ? "" : text);
        textLabel.setWrapText(true);
        textLabel.setMaxWidth(320);
        textLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + foreground
                + "; -fx-effect: null;");
        VBox card = new VBox(3, titleLabel, textLabel);
        card.setPadding(new javafx.geometry.Insets(12, 16, 12, 16));
        card.setMaxWidth(360);
        card.setStyle("-fx-background-color: " + background + ";"
                + "-fx-background-radius: 12; -fx-border-color: " + border + ";"
                + "-fx-border-radius: 12; -fx-border-width: 0 0 0 4;"
                + "-fx-border-color: " + accent + " " + border + " " + border + " " + accent + ";"
                + "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.25), 18, 0.1, 0, 6);");
        card.setOnMouseClicked(event -> popup.hide());
        popup.getContent().add(card);
        popup.setOnHidden(event -> ACTIVE_TOASTS.remove(popup));

        int offset = ACTIVE_TOASTS.size() * 82;
        double x;
        double y;
        if (owner != null && owner.isShowing()) {
            x = owner.getX() + owner.getWidth() - 384;
            y = owner.getY() + 96 + offset;
        } else {
            javafx.geometry.Rectangle2D bounds = Screen.getPrimary().getVisualBounds();
            x = bounds.getMaxX() - 384;
            y = bounds.getMinY() + 96 + offset;
        }
        ACTIVE_TOASTS.add(popup);
        popup.show(owner, Math.max(8, x), y);
        PauseTransition pause = new PauseTransition(Duration.seconds(seconds));
        pause.setOnFinished(event -> popup.hide());
        pause.play();
    }

    public static void previewImage(Window owner, String location, Messages messages) {
        if (location != null && (location.startsWith("http://") || location.startsWith("https://"))) {
            ImageLoader.load(location, image -> showImage(owner, image, messages),
                    error -> error(owner, messages.get("photo.preview"), error.getMessage(), error));
            return;
        }
        try {
            javafx.scene.image.Image image = new javafx.scene.image.Image(
                    java.nio.file.Path.of(location).toUri().toString(), false);
            showImage(owner, image, messages);
        } catch (RuntimeException e) {
            error(owner, messages.get("photo.preview"), e.getMessage(), e);
        }
    }

    private static void showImage(Window owner, javafx.scene.image.Image image, Messages messages) {
        javafx.scene.image.ImageView view = new javafx.scene.image.ImageView(image);
        view.setPreserveRatio(true);
        view.setFitWidth(Math.min(1100, image.getWidth()));
        view.setFitHeight(Math.min(760, image.getHeight()));
        javafx.scene.layout.StackPane pane = new javafx.scene.layout.StackPane(view);
        pane.setStyle("-fx-background-color: #1F1D19; -fx-padding: 8;");
        javafx.scene.control.Dialog<Void> dialog = new javafx.scene.control.Dialog<>();
        initOwner(dialog, owner);
        dialog.setTitle(messages.get("photo.preview"));
        dialog.getDialogPane().setContent(pane);
        dialog.getDialogPane().getButtonTypes().add(new ButtonType(messages.get("common.close"),
                javafx.scene.control.ButtonBar.ButtonData.CANCEL_CLOSE));
        dialog.showAndWait();
    }

    /** Показывает файловый диалог, не сжимая окно-владелец. */
    public static java.io.File showOpenDialog(FileChooser chooser, Window owner) {
        return withWindowGuard(owner, () -> chooser.showOpenDialog(null));
    }

    public static java.io.File showSaveDialog(FileChooser chooser, Window owner) {
        return withWindowGuard(owner, () -> chooser.showSaveDialog(null));
    }

    public static java.util.List<java.io.File> showOpenMultipleDialog(FileChooser chooser, Window owner) {
        return withWindowGuard(owner, () -> chooser.showOpenMultipleDialog(null));
    }

    private static <T> T withWindowGuard(Window owner, java.util.function.Supplier<T> action) {
        if (!(owner instanceof javafx.stage.Stage stage)) {
            return action.get();
        }
        double width = stage.getWidth();
        double height = stage.getHeight();
        boolean maximized = stage.isMaximized();
        boolean fullScreen = stage.isFullScreen();
        try {
            return action.get();
        } finally {
            if (fullScreen) {
                stage.setFullScreen(true);
            } else if (maximized) {
                stage.setMaximized(true);
            } else {
                stage.setWidth(width);
                stage.setHeight(height);
            }
        }
    }

    /** Некритичная ошибка: запись в лог + toast, без модального окна. */
    public static void nonCritical(Window owner, String title, String text, Throwable error) {
        log.warn("{}: {}", title, error == null ? text : rootMessage(error), error);
        warning(owner, title, text == null ? "" : text);
    }

    public static void openLog() {
        try {
            String dir = System.getProperty("archaeo.logs.dir");
            java.nio.file.Path logFile = java.nio.file.Path.of(dir == null || dir.isBlank()
                    ? System.getProperty("user.home") + "/.archaeo/logs" : dir, "archaeo.log");
            if (!java.nio.file.Files.exists(logFile)) {
                logFile = java.nio.file.Path.of(System.getProperty("user.home"),
                        ".archaeo", "logs", "archaeo.log");
            }
            if (java.awt.Desktop.isDesktopSupported()
                    && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
                java.awt.Desktop.getDesktop().open(logFile.toFile());
            }
        } catch (Exception e) {
            log.warn("Не удалось открыть лог: {}", e.getMessage());
        }
    }

    public static void error(Window owner, String title, String text, Throwable error) {
        log.error("{}: {}", title, text, error);
        Alert alert = new Alert(Alert.AlertType.ERROR);
        initOwner(alert, owner);
        styleDialog(alert, owner);
        alert.setTitle(title);
        alert.setHeaderText(title);
        alert.setContentText(text + (error == null ? "" : "\n\n" + rootMessage(error)));
        boolean russian = java.util.Locale.getDefault().getLanguage().startsWith("ru");
        javafx.scene.control.ButtonType openLog = new javafx.scene.control.ButtonType(
                russian ? "Показать лог" : "Show log",
                javafx.scene.control.ButtonBar.ButtonData.LEFT);
        alert.getButtonTypes().add(openLog);
        javafx.scene.control.ButtonType detailsButton = null;
        String trace = error == null ? null : stackTrace(error);
        if (trace != null) {
            detailsButton = new javafx.scene.control.ButtonType(
                    russian ? "Подробности" : "Details",
                    javafx.scene.control.ButtonBar.ButtonData.LEFT);
            alert.getButtonTypes().add(detailsButton);
        }
        final javafx.scene.control.ButtonType detailsRef = detailsButton;
        alert.showAndWait().ifPresent(button -> {
            if (button == openLog) {
                openLog();
            } else if (button == detailsRef) {
                showDetails(owner, title, trace);
            }
        });
    }

    private static void showDetails(Window owner, String title, String text) {
        javafx.scene.control.Dialog<Void> dialog = new javafx.scene.control.Dialog<>();
        initOwner(dialog, owner);
        dialog.setTitle(title);
        TextArea area = new TextArea(text);
        area.setEditable(false);
        area.setWrapText(false);
        area.setPrefWidth(760);
        area.setPrefHeight(420);
        dialog.getDialogPane().setContent(area);
        String closeText = java.util.Locale.getDefault().getLanguage().startsWith("ru")
                ? "Закрыть" : "Close";
        dialog.getDialogPane().getButtonTypes().add(new javafx.scene.control.ButtonType(
                closeText, javafx.scene.control.ButtonBar.ButtonData.CANCEL_CLOSE));
        if (owner != null && owner.getScene() != null) {
            dialog.getDialogPane().getStylesheets().addAll(owner.getScene().getStylesheets());
        }
        dialog.showAndWait();
    }

    private static void styleDialog(Alert alert, Window owner) {
        alert.getDialogPane().getStyleClass().add("app-dialog");
        if (owner != null && owner.getScene() != null) {
            alert.getDialogPane().getStylesheets().addAll(owner.getScene().getStylesheets());
        }
    }

    public static boolean confirm(Window owner, String title, String text, Messages messages) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        initOwner(alert, owner);
        styleDialog(alert, owner);
        alert.setTitle(title);
        alert.setHeaderText(title);
        alert.setContentText(text);
        ButtonType ok = new ButtonType(messages.get("common.ok"),
                javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        ButtonType cancel = new ButtonType(messages.get("common.cancel"),
                javafx.scene.control.ButtonBar.ButtonData.CANCEL_CLOSE);
        alert.getButtonTypes().setAll(cancel, ok);
        Optional<ButtonType> result = alert.showAndWait();
        return result.isPresent() && result.get() == ok;
    }

    public static String rootMessage(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null) {
            current = current.getCause();
        }
        return current.getMessage() == null ? current.getClass().getSimpleName() : current.getMessage();
    }

    public static String stackTrace(Throwable error) {
        StringWriter writer = new StringWriter();
        error.printStackTrace(new PrintWriter(writer));
        return writer.toString();
    }

    public static String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
