package com.example.archeologyproject;

import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.stage.Stage;

public class main extends Application {
    @Override
    public void start(Stage stage) throws Exception {
        FXMLLoader loader = new FXMLLoader(
                main.class.getResource("/com/example/archeologyproject/main.fxml"));
        Scene scene = new Scene(loader.load(), 800, 500);
        stage.setTitle("Археология");
        stage.setScene(scene);
        stage.show();
    }

    public static void main(String[] args) {
        launch(args);
    }
}