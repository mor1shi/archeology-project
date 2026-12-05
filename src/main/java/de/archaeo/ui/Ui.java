package de.archaeo.ui;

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
import javafx.stage.Window;
import org.controlsfx.control.Notifications;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Optional;

/** Небольшие общие элементы JavaFX, чтобы экраны выглядели одинаково. */
public final class Ui {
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
        Notifications.create().title(title).text(text).owner(owner)
                .position(Pos.TOP_RIGHT).hideAfter(javafx.util.Duration.seconds(5))
                .showInformation();
    }

    public static void success(Window owner, String title, String text) {
        Notifications.create().title(title).text(text).owner(owner)
                .position(Pos.TOP_RIGHT).hideAfter(javafx.util.Duration.seconds(4))
                .showConfirm();
    }

    public static void warning(Window owner, String title, String text) {
        Notifications.create().title(title).text(text).owner(owner)
                .position(Pos.TOP_RIGHT).hideAfter(javafx.util.Duration.seconds(6))
                .showWarning();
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
        dialog.initOwner(owner);
        dialog.setTitle(messages.get("photo.preview"));
        dialog.getDialogPane().setContent(pane);
        dialog.getDialogPane().getButtonTypes().add(javafx.scene.control.ButtonType.CLOSE);
        dialog.showAndWait();
    }

    public static void error(Window owner, String title, String text, Throwable error) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.initOwner(owner);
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
        alert.initOwner(owner);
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
