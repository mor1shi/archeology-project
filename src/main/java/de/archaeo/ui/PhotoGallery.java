package de.archaeo.ui;

import de.archaeo.AppContext;
import de.archaeo.i18n.Messages;
import de.archaeo.security.AuthSession;
import de.archaeo.service.PhotoService;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.image.ImageView;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Галерея фотографий сущности: локальные файлы из PhotoService и внешнее
 * изображение из API (например, Wikimedia Commons).
 */
public final class PhotoGallery extends VBox {
    private static final int PREVIEW_WIDTH = 180;
    private static final int PREVIEW_HEIGHT = 120;

    private final AppContext context;
    private final AuthSession session;
    private final Messages messages;
    private final String entity;
    private final long entityId;
    private final String externalUrl;
    private final FlowPane grid = new FlowPane(12, 12);

    public PhotoGallery(AppContext context, AuthSession session, Messages messages,
                        String entity, long entityId, String externalUrl) {
        super(12);
        this.context = context;
        this.session = session;
        this.messages = messages;
        this.entity = entity;
        this.entityId = entityId;
        this.externalUrl = externalUrl == null ? "" : externalUrl.trim();
        setPadding(new Insets(18));
        getStyleClass().add("content-card");
        setOnDragOver(event -> {
            if (event.getDragboard().hasFiles()) {
                event.acceptTransferModes(TransferMode.COPY);
            }
            event.consume();
        });
        setOnDragDropped(event -> {
            if (event.getDragboard().hasFiles()) {
                upload(event.getDragboard().getFiles());
                event.setDropCompleted(true);
            }
            event.consume();
        });
        getChildren().addAll(actions(), grid);
        reload();
    }

    private Node actions() {
        PhotoService photos = context.photoService(session);
        Button add = Ui.button(messages.get("photo.add"), FontAwesomeSolid.CAMERA, "secondary-button");
        add.setOnAction(event -> {
            FileChooser chooser = new FileChooser();
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(
                    "JPG / PNG / WebP", "*.jpg", "*.jpeg", "*.png", "*.webp"));
            List<File> files = chooser.showOpenMultipleDialog(window());
            if (files != null) {
                upload(files);
            }
        });
        Button clipboard = Ui.button(messages.get("photo.clipboard"),
                FontAwesomeSolid.PASTE, "secondary-button");
        clipboard.setOnAction(event -> {
            javafx.scene.image.Image image = javafx.scene.input.Clipboard.getSystemClipboard().getImage();
            if (image == null) {
                return;
            }
            try {
                Path temp = Files.createTempFile("archaeo-clip-", ".png");
                java.awt.image.BufferedImage buffered =
                        javafx.embed.swing.SwingFXUtils.fromFXImage(image, null);
                javax.imageio.ImageIO.write(buffered, "png", temp.toFile());
                photos.add(entity, entityId, temp, null);
                Files.deleteIfExists(temp);
                reload();
            } catch (Exception e) {
                Ui.error(window(), messages.get("photo.add"), e.getMessage(), e);
            }
        });
        HBox box = new HBox(8, add, clipboard);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    private void upload(List<File> files) {
        PhotoService photos = context.photoService(session);
        for (File file : files) {
            try {
                photos.add(entity, entityId, file.toPath(), null);
            } catch (RuntimeException e) {
                Ui.error(window(), messages.get("photo.add"), e.getMessage(), e);
            }
        }
        reload();
    }

    private void reload() {
        grid.getChildren().clear();
        List<PhotoService.Photo> photos = context.photoService(session).list(entity, entityId);
        if (!externalUrl.isBlank()) {
            grid.getChildren().add(externalCell());
        }
        for (PhotoService.Photo photo : photos) {
            grid.getChildren().add(localCell(photo));
        }
        if (grid.getChildren().isEmpty()) {
            Label empty = new Label(messages.get("photo.empty"));
            empty.getStyleClass().add("muted");
            grid.getChildren().add(empty);
        }
    }

    private Node localCell(PhotoService.Photo photo) {
        StackPane preview = preview();
        ImageView view = imageView(photo.thumbPath());
        preview.getChildren().add(view);

        Label caption = new Label(photo.caption() == null || photo.caption().isBlank()
                ? Path.of(photo.filePath()).getFileName().toString()
                : photo.caption());
        caption.getStyleClass().add("muted");
        if (photo.cover()) {
            caption.setText("★ " + caption.getText());
        }
        VBox cell = new VBox(4, preview, caption);
        cell.setOnMouseClicked(event -> {
            if (event.getButton() == javafx.scene.input.MouseButton.PRIMARY) {
                Ui.previewImage(window(), photo.filePath(), messages);
            }
        });
        ContextMenu menu = new ContextMenu();
        MenuItem cover = new MenuItem(messages.get("photo.cover"));
        cover.setOnAction(event -> {
            context.photoService(session).setCover(photo.id());
            reload();
        });
        MenuItem remove = new MenuItem(messages.get("photo.delete"));
        remove.setOnAction(event -> {
            context.photoService(session).delete(photo.id());
            reload();
        });
        menu.getItems().addAll(cover, remove);
        cell.setOnContextMenuRequested(event -> menu.show(cell, event.getScreenX(), event.getScreenY()));
        return cell;
    }

    private Node externalCell() {
        StackPane preview = preview();
        Node fallback = new VBox(4, Ui.icon(FontAwesomeSolid.GLOBE, 24),
                new Label(messages.get("photo.external")));
        ((VBox) fallback).setAlignment(Pos.CENTER);
        fallback.getStyleClass().add("monument-placeholder");
        preview.getChildren().add(fallback);
        ImageLoader.load(externalUrl, image -> {
            preview.getChildren().remove(fallback);
            ImageView view = new ImageView(image);
            view.setFitWidth(PREVIEW_WIDTH);
            view.setFitHeight(PREVIEW_HEIGHT);
            view.setPreserveRatio(false);
            view.setSmooth(true);
            preview.getChildren().add(0, view);
        }, error -> {
            // Плейсхолдер уже показан.
        });
        Label caption = new Label("Wikimedia Commons");
        caption.getStyleClass().add("muted");
        VBox cell = new VBox(4, preview, caption);
        cell.setOnMouseClicked(event -> {
            if (event.getButton() == javafx.scene.input.MouseButton.PRIMARY) {
                Ui.previewImage(window(), externalUrl, messages);
            }
        });
        return cell;
    }

    private StackPane preview() {
        StackPane preview = new StackPane();
        preview.getStyleClass().add("photo-preview");
        preview.setMinSize(PREVIEW_WIDTH, PREVIEW_HEIGHT);
        preview.setPrefSize(PREVIEW_WIDTH, PREVIEW_HEIGHT);
        preview.setMaxSize(PREVIEW_WIDTH, PREVIEW_HEIGHT);
        javafx.scene.shape.Rectangle clip = new javafx.scene.shape.Rectangle(
                PREVIEW_WIDTH, PREVIEW_HEIGHT);
        clip.setArcWidth(12);
        clip.setArcHeight(12);
        preview.setClip(clip);
        return preview;
    }

    private ImageView imageView(String path) {
        ImageView view = new ImageView();
        view.setFitWidth(PREVIEW_WIDTH);
        view.setFitHeight(PREVIEW_HEIGHT);
        view.setPreserveRatio(false);
        view.setSmooth(true);
        try {
            javafx.scene.image.Image image = new javafx.scene.image.Image(
                    Path.of(path).toUri().toString(), true);
            image.errorProperty().addListener((observable, oldValue, failed) -> {
                if (Boolean.TRUE.equals(failed)) {
                    view.setImage(null);
                }
            });
            view.setImage(image);
        } catch (RuntimeException ignored) {
            view.setImage(null);
        }
        return view;
    }

    private javafx.stage.Window window() {
        return getScene() == null ? null : getScene().getWindow();
    }
}
