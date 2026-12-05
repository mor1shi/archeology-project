package de.archaeo.ui;

import javafx.geometry.Rectangle2D;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;

/** Вписывание изображения без искажений: заполнение области с обрезкой краёв. */
public final class ImageFit {
    private ImageFit() {
    }

    public static void cover(ImageView view, double width, double height) {
        cover(view, view.getImage(), width, height);
    }

    public static void cover(ImageView view, Image image, double width, double height) {
        if (view == null) {
            return;
        }
        view.setFitWidth(width);
        view.setFitHeight(height);
        view.setPreserveRatio(false);
        if (image == null || image.getWidth() <= 0 || image.getHeight() <= 0
                || width <= 0 || height <= 0) {
            view.setViewport(null);
            return;
        }
        double targetRatio = width / height;
        double sourceRatio = image.getWidth() / image.getHeight();
        double viewWidth = image.getWidth();
        double viewHeight = image.getHeight();
        if (sourceRatio > targetRatio) {
            viewWidth = image.getHeight() * targetRatio;
        } else if (sourceRatio < targetRatio) {
            viewHeight = image.getWidth() / targetRatio;
        }
        view.setViewport(new Rectangle2D(
                (image.getWidth() - viewWidth) / 2,
                (image.getHeight() - viewHeight) / 2,
                viewWidth, viewHeight));
    }
}
