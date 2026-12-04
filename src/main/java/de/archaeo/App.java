package de.archaeo;

import de.archaeo.config.AppConfig;
import de.archaeo.config.ConfigException;
import de.archaeo.db.MigrationService;
import javafx.application.Application;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.PrintWriter;
import java.io.StringWriter;

/**
 * Точка входа.
 *
 * <p>Этап 1: проверка схемы и запуск каркаса. Экран входа и рабочее место
 * появятся на следующем этапе.</p>
 */
public class App extends Application {
    private static final Logger log = LoggerFactory.getLogger(App.class);

    private AppConfig config;
    private AppContext context;
    private AppContext.StartupReport startup;
    private Throwable startupError;

    public static void main(String[] args) {
        launch(args);
    }

    @Override
    public void init() {
        try {
            config = AppConfig.load();
            log.info("Запуск {} {}; {}", config.appName(), config.appVersion(), config.summary());
            context = AppContext.create(config);
            startup = context.initializeDatabase();
        } catch (ConfigException e) {
            startupError = e;
            log.error("Ошибка конфигурации: {}", e.getMessage(), e);
        } catch (RuntimeException e) {
            startupError = e;
            log.error("Ошибка запуска приложения: {}", e.getMessage(), e);
        }
    }

    @Override
    public void start(Stage stage) {
        stage.setTitle(config == null ? "Археология Германии" : config.appName());
        stage.setMinWidth(1024);
        stage.setMinHeight(768);

        Scene scene = startupError != null
                ? new Scene(buildErrorView(), 1024, 768)
                : new Scene(buildStatusView(), 1280, 800);
        scene.getRoot().setStyle("-fx-font-family: 'Segoe UI', 'Noto Sans', sans-serif;");
        stage.setScene(scene);
        stage.show();

        if (startupError != null) {
            log.error("Приложение запущено в режиме ошибки: {}", startupError.getMessage());
        }
    }

    private VBox buildErrorView() {
        Label title = new Label("Не удалось запустить приложение");
        title.setFont(Font.font("Georgia", 28));
        title.setStyle("-fx-text-fill: #2E2B22;");

        Label hint = new Label("Проверьте конфигурацию и доступ к папке данных. Подробности ниже.");
        hint.setStyle("-fx-text-fill: #6F6A5A; -fx-font-size: 14px;");

        TextArea details = new TextArea(stackTrace(startupError));
        details.setEditable(false);
        details.setWrapText(true);
        details.setStyle("-fx-control-inner-background: #E1DED5; -fx-font-family: monospace;");
        VBox.setVgrow(details, Priority.ALWAYS);

        VBox box = new VBox(16, title, hint, details);
        box.setPadding(new Insets(40));
        box.setStyle("-fx-background-color: #EDEBE3;");
        return box;
    }

    private VBox buildStatusView() {
        Label title = new Label(config.appName());
        title.setFont(Font.font("Georgia", 32));
        title.setStyle("-fx-text-fill: #2E2B22;");

        Label subtitle = new Label("Этап 1 — каркас приложения, схема БД и миграции");
        subtitle.setStyle("-fx-text-fill: #6F7A5E; -fx-font-size: 15px;");

        HBox badges = new HBox(10);
        badges.setAlignment(Pos.CENTER_LEFT);
        badges.getChildren().addAll(
                badge("Режим: " + startup.mode().id().toUpperCase(), "#BF9959"),
                badge("SQLite: готов", "#6F7F5E"),
                badge(startup.mode().usesPostgres()
                                ? (startup.postgresReady() ? "PostgreSQL: доступен" : "PostgreSQL: офлайн")
                                : "PostgreSQL: не используется",
                        startup.postgresReady() || !startup.mode().usesPostgres() ? "#6F7F5E" : "#B5533C")
        );

        Label dbInfo = new Label("Локальная БД: " + startup.sqlitePath()
                + "\nВерсия схемы: " + AppContext.StartupReport.lastApplied(startup.sqliteMigrations())
                + "\nКонфигурация: " + (config.configFile() == null ? "встроенная" : config.configFile()));
        dbInfo.setStyle("-fx-text-fill: #4A4638; -fx-font-size: 13px;");

        VBox infoBox = new VBox(6, dbInfo);
        if (startup.postgresError() != null) {
            Label pgError = new Label("PostgreSQL: " + startup.postgresError());
            pgError.setStyle("-fx-text-fill: #B5533C; -fx-font-size: 12px;");
            pgError.setWrapText(true);
            infoBox.getChildren().add(pgError);
        }
        return layoutStatus(title, subtitle, badges, infoBox, startup);
    }

    private VBox layoutStatus(Label title, Label subtitle, HBox badges, javafx.scene.Node dbInfo,
                              AppContext.StartupReport report) {
        TableView<MigrationService.Status> table = new TableView<>();
        table.setStyle("-fx-background-radius: 16; -fx-background-color: #E1DED5;");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);

        TableColumn<MigrationService.Status, String> version = new TableColumn<>("Версия");
        version.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().version()));
        version.setPrefWidth(90);
        TableColumn<MigrationService.Status, String> description = new TableColumn<>("Описание");
        description.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().description()));
        description.setPrefWidth(260);
        TableColumn<MigrationService.Status, String> state = new TableColumn<>("Состояние");
        state.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().state()));
        state.setPrefWidth(140);
        TableColumn<MigrationService.Status, String> installed = new TableColumn<>("Применена");
        installed.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().installedOn()));
        installed.setPrefWidth(230);
        table.getColumns().addAll(version, description, state, installed);
        table.getItems().addAll(report.sqliteMigrations());
        VBox.setVgrow(table, Priority.ALWAYS);

        Label footnote = new Label("Данные: SQLite " + startup.sqlitePath()
                + (startup.mode().usesPostgres() ? "  ·  PostgreSQL " : "")
                + (startup.mode().usesPostgres() && startup.postgresReady() ? "подключён" : ""));
        footnote.setStyle("-fx-text-fill: #8A8474; -fx-font-size: 11px;");

        VBox box = new VBox(18, title, subtitle, badges, dbInfo, table, footnote);
        box.setPadding(new Insets(36));
        box.setStyle("-fx-background-color: linear-gradient(to bottom, #F4F1E8, #EDEBE3);");
        return box;
    }

    private Label badge(String text, String color) {
        Label label = new Label(text);
        label.setPadding(new Insets(6, 14, 6, 14));
        label.setStyle("-fx-background-color: " + color + "; -fx-text-fill: white;"
                + "-fx-background-radius: 999; -fx-font-size: 12px;");
        return label;
    }

    private static String stackTrace(Throwable throwable) {
        if (throwable == null) {
            return "Причина не указана.";
        }
        StringWriter writer = new StringWriter();
        throwable.printStackTrace(new PrintWriter(writer));
        return writer.toString();
    }

    @Override
    public void stop() {
        if (context != null) {
            context.close();
        }
    }
}
