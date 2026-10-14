package com.example.archeologyproject;

import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.stage.Modality;
import javafx.stage.Stage;

import java.sql.*;

public class MainController {

    @FXML private TableView<Monument> table;
    @FXML private TableColumn<Monument, Integer> colId;
    @FXML private TableColumn<Monument, String>  colName;
    @FXML private TableColumn<Monument, String>  colType;
    @FXML private TableColumn<Monument, String>  colDistrict;

    private final ObservableList<Monument> data = FXCollections.observableArrayList();

    @FXML
    public void initialize() {
        colId.setCellValueFactory(new PropertyValueFactory<>("id"));
        colName.setCellValueFactory(new PropertyValueFactory<>("name"));
        colType.setCellValueFactory(new PropertyValueFactory<>("type"));
        colDistrict.setCellValueFactory(new PropertyValueFactory<>("district"));
        table.setItems(data);

        loadData();
    }

    private void loadData() {
        data.clear();
        String sql = "SELECT monument_id, name, type, epoch_id, district, " +
                "latitude, longitude, description FROM monument ORDER BY monument_id";
        try (Connection c = db.get();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery(sql)) {
            while (rs.next()) {
                data.add(new Monument(
                        rs.getInt("monument_id"),
                        rs.getString("name"),
                        rs.getString("type"),
                        rs.getInt("epoch_id"),
                        rs.getString("district"),
                        rs.getDouble("latitude"),
                        rs.getDouble("longitude"),
                        rs.getString("description")));
            }
        } catch (SQLException ex) {
            showError(ex.getMessage());
        }
    }

    @FXML private void onAdd() {
        if (openDetail(new Monument())) loadData();
    }

    @FXML private void onEdit() {
        Monument m = table.getSelectionModel().getSelectedItem();
        if (m == null) { showError("Выберите артефакт"); return; }
        if (openDetail(m)) loadData();
    }

    @FXML private void onDelete() {
        Monument m = table.getSelectionModel().getSelectedItem();
        if (m == null) { showError("Выберите артефакт"); return; }

        Alert a = new Alert(Alert.AlertType.CONFIRMATION,
                "Удалить \"" + m.getName() + "\"?");
        a.showAndWait().ifPresent(btn -> {
            if (btn == ButtonType.OK) {
                try (Connection c = db.get();
                     PreparedStatement ps = c.prepareStatement(
                             "DELETE FROM monument WHERE monument_id = ?")) {
                    ps.setInt(1, m.getId());
                    ps.executeUpdate();
                    loadData();
                } catch (SQLException ex) {
                    showError(ex.getMessage());
                }
            }
        });
    }

    private boolean openDetail(Monument m) {
        try {
            FXMLLoader loader = new FXMLLoader(
                    getClass().getResource("/com/example/archeologyproject/detail.fxml"));
            Scene scene = new Scene(loader.load(), 420, 380);
            DetailController c = loader.getController();
            c.setMonument(m);

            Stage stage = new Stage();
            stage.initModality(Modality.APPLICATION_MODAL);
            stage.setTitle(m.getId() == 0 ? "Новый артефакт"
                    : "Артефакт #" + m.getId());
            stage.setScene(scene);
            stage.showAndWait();
            return c.isSaved();
        } catch (Exception ex) {
            showError(ex.getMessage());
            return false;
        }
    }

    private void showError(String msg) {
        new Alert(Alert.AlertType.ERROR, msg).showAndWait();
    }
}
