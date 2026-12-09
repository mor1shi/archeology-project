package de.archaeo.ui;

import de.archaeo.domain.dto.Option;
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
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Optional;

/** Небольшие общие элементы JavaFX, чтобы экраны выглядели одинаково. */
public final class Ui {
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

    /** Привязывает диалог к окну и не даёт KDE/JavaFX сжать развёрнутое окно. */
    public static void initOwner(javafx.scene.control.Dialog<?> dialog, Window owner) {
        dialog.initOwner(owner);
        if (!(owner instanceof javafx.stage.Stage stage)) {
            return;
        }
        double width = stage.getWidth();
        double height = stage.getHeight();
        boolean maximized = stage.isMaximized();
        boolean fullScreen = stage.isFullScreen();
        boolean[] restoring = {false};
        Runnable restore = () -> {
            if (restoring[0]) {
                return;
            }
            restoring[0] = true;
            try {
                if (fullScreen) {
                    stage.setFullScreen(true);
                } else {
                    if (maximized) {
                        stage.setMaximized(false);
                    }
                    stage.setWidth(width);
                    stage.setHeight(height);
                }
            } finally {
                javafx.application.Platform.runLater(() -> restoring[0] = false);
            }
        };
        javafx.beans.value.ChangeListener<Number> sizeGuard = (observable, oldValue, newValue) -> {
            if (dialog.isShowing() && !restoring[0]
                    && (Math.abs(stage.getWidth() - width) > 2
                    || Math.abs(stage.getHeight() - height) > 2)) {
                restore.run();
            }
        };
        dialog.setOnShown(event -> {
            restore.run();
            stage.widthProperty().addListener(sizeGuard);
            stage.heightProperty().addListener(sizeGuard);
            javafx.animation.PauseTransition delay =
                    new javafx.animation.PauseTransition(javafx.util.Duration.millis(120));
            delay.setOnFinished(finished -> restore.run());
            delay.play();
        });
        dialog.setOnHidden(event -> {
            stage.widthProperty().removeListener(sizeGuard);
            stage.heightProperty().removeListener(sizeGuard);
            restore.run();
        });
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
        dialog.getDialogPane().getButtonTypes().add(javafx.scene.control.ButtonType.CLOSE);
        dialog.showAndWait();
    }

    public static void error(Window owner, String title, String text, Throwable error) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        initOwner(alert, owner);
        styleDialog(alert, owner);
        alert.setTitle(title);
        alert.setHeaderText(title);
        alert.setContentText(text + (error == null ? "" : "\n\n" + rootMessage(error)));
        if (error != null) {
            TextArea details = new TextArea(stackTrace(error));
            details.setEditable(false);
            details.setWrapText(false);
            details.setMaxWidth(Double.MAX_VALUE);
            details.setMaxHeight(260);
            alert.getDialogPane().setExpandableContent(details);
        }
        alert.showAndWait();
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
        Optional<ButtonType> result = alert.showAndWait();
        return result.isPresent() && result.get() == ButtonType.OK;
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
