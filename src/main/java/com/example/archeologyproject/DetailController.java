package com.example.archeologyproject;

import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.TextField;
import javafx.stage.Stage;

import java.sql.Connection;
import java.sql.PreparedStatement;

public class DetailController {

    @FXML private TextField nameField;
    @FXML private TextField typeField;
    @FXML private TextField epochField;
    @FXML private TextField districtField;
    @FXML private TextField latField;
    @FXML private TextField lonField;
    @FXML private TextField descField;

    private Monument monument;
    private boolean saved = false;

    public void setMonument(Monument m) {
        this.monument = m;
        nameField.setText(m.getName());
        typeField.setText(m.getType());
        epochField.setText(String.valueOf(m.getEpochId()));
        districtField.setText(m.getDistrict());
        latField.setText(m.getLatitude() == 0 ? "" : String.valueOf(m.getLatitude()));
        lonField.setText(m.getLongitude() == 0 ? "" : String.valueOf(m.getLongitude()));
        descField.setText(m.getDescription());
    }

    public boolean isSaved() { return saved; }

    @FXML
    private void onSave() {
        try (Connection c = db.get()) {
            if (monument.getId() == 0) {
                String sql = "INSERT INTO monument " +
                        "(name, type, epoch_id, district, latitude, longitude, description) " +
                        "VALUES (?,?,?,?,?,?,?)";
                try (PreparedStatement ps = c.prepareStatement(sql)) {
                    fill(ps);
                    ps.executeUpdate();
                }
            } else {
                String sql = "UPDATE monument SET name=?, type=?, epoch_id=?, " +
                        "district=?, latitude=?, longitude=?, description=? " +
                        "WHERE monument_id=?";
                try (PreparedStatement ps = c.prepareStatement(sql)) {
                    fill(ps);
                    ps.setInt(8, monument.getId());
                    ps.executeUpdate();
                }
            }
            saved = true;
            close();
        } catch (Exception ex) {
            new Alert(Alert.AlertType.ERROR, ex.getMessage()).showAndWait();
        }
    }

    private void fill(PreparedStatement ps) throws Exception {
        ps.setString(1, nameField.getText());
        ps.setString(2, typeField.getText());
        ps.setInt   (3, parseInt(epochField.getText()));
        ps.setString(4, districtField.getText());
        ps.setDouble(5, parseDouble(latField.getText()));
        ps.setDouble(6, parseDouble(lonField.getText()));
        ps.setString(7, descField.getText());
    }

    private int parseInt(String s) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return 1; }
    }
    private double parseDouble(String s) {
        try { return Double.parseDouble(s.trim()); } catch (Exception e) { return 0; }
    }

    @FXML private void onClose() { close(); }

    private void close() {
        ((Stage) nameField.getScene().getWindow()).close();
    }
}