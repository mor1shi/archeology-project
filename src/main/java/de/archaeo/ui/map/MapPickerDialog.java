package de.archaeo.ui.map;

import de.archaeo.i18n.Messages;
import javafx.geometry.Insets;
import javafx.scene.control.ButtonType;
import de.archaeo.ui.Ui;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.List;

/** Диалог выбора координат на статичной карте. */
public final class MapPickerDialog {
    private MapPickerDialog() {
    }

    public static double[] show(Window owner, Messages messages, Double latitude, Double longitude) {
        Dialog<double[]> dialog = new Dialog<>();
        Ui.initOwner(dialog, owner);
        dialog.setTitle(messages.get("map.picker.title"));
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        StaticMapCanvas canvas = new StaticMapCanvas();
        canvas.setWidth(760);
        canvas.setHeight(480);
        double lat = latitude == null ? 51.1 : latitude;
        double lon = longitude == null ? 10.3 : longitude;
        double[] selected = {lat, lon};
        Label coords = new Label();
        Label warning = new Label(messages.get("map.picker.outside"));
        warning.getStyleClass().add("muted");
        warning.setVisible(!MapProjection.insideGermany(lat, lon));
        canvas.setMarkers(List.of(new MapMarker(0, messages.get("map.picker.point"), lat, lon, "", "", "")));
        canvas.setOnMouseClicked(event -> {
            double[] geo = canvas.viewport().toGeo(event.getX(), event.getY(),
                    canvas.getWidth(), canvas.getHeight());
            double pickedLat = Math.round(geo[0] * 100000.0) / 100000.0;
            double pickedLon = Math.round(geo[1] * 100000.0) / 100000.0;
            canvas.setMarkers(List.of(new MapMarker(0, messages.get("map.picker.point"),
                    pickedLat, pickedLon, "", "", "")));
            coords.setText(String.format(java.util.Locale.ROOT, "%.5f, %.5f", pickedLat, pickedLon));
            warning.setVisible(!MapProjection.insideGermany(pickedLat, pickedLon));
            selected[0] = pickedLat;
            selected[1] = pickedLon;
        });
        coords.setText(String.format(java.util.Locale.ROOT, "%.5f, %.5f", lat, lon));
        dialog.setResultConverter(button -> button == ButtonType.OK ? selected.clone() : null);
        BorderPane pane = new BorderPane(canvas);
        VBox bottom = new VBox(4, coords, warning,
                new Label(messages.get("map.picker.hint")));
        bottom.setPadding(new Insets(8, 0, 0, 0));
        pane.setBottom(bottom);
        dialog.getDialogPane().setContent(pane);
        return dialog.showAndWait().orElse(null);
    }
}
