package de.archaeo;

import de.archaeo.config.AppConfig;
import de.archaeo.config.DbMode;
import de.archaeo.i18n.Messages;
import de.archaeo.security.AuthSession;
import de.archaeo.ui.LoginController;
import de.archaeo.ui.MainController;
import de.archaeo.ui.ThemeManager;
import de.archaeo.ui.WindowState;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TextArea;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.fxml.FXMLLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;

/**
 * Точка входа JavaFX.
 *
 * <p>Инициализация БД выполняется в фоновом Task, чтобы splash оставался
 * отзывчивым. После готовности показывается экран входа, затем главное окно.</p>
 */
public class App extends Application {
    static {
        // Logback инициализируется до первого Logger; передаём ему каталог
        // данных из окружения как можно раньше, чтобы не писать в ~/.archaeo
        // при запуске с ARCHAEO_DATA_DIR.
        if (System.getProperty("archaeo.logs.dir") == null) {
            String explicit = System.getenv("ARCHAEO_LOGS_DIR");
            String data = System.getenv("ARCHAEO_DATA_DIR");
            if (explicit != null && !explicit.isBlank()) {
                System.setProperty("archaeo.logs.dir", explicit);
            } else if (data != null && !data.isBlank()) {
                System.setProperty("archaeo.logs.dir", java.nio.file.Path.of(data, "logs").toString());
            }
        }
    }

    private static final Logger log = LoggerFactory.getLogger(App.class);

    private AppConfig config;
    private AppContext context;
    private Messages messages;
    private ThemeManager themeManager;
    private Stage primaryStage;
    private Stage splashStage;
    private AuthSession currentSession;
    private boolean mainWindowInitialized;
    private boolean firstWindow = true;
    private Throwable startupError;

    public static void main(String[] args) {
        launch(args);
    }

    @Override
    public void start(Stage stage) {
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            log.error("Необработанное исключение в потоке {}", thread.getName(), error);
            Runnable show = () -> showError(error);
            if (Platform.isFxApplicationThread()) {
                show.run();
            } else {
                Platform.runLater(show);
            }
        });
        this.primaryStage = stage;
        stage.setMinWidth(1024);
        stage.setMinHeight(768);
        stage.setOnCloseRequest(event -> {
            if (context != null) {
                WindowState.save(stage, context.settingsService());
                context.settingsService().flush();
            }
        });

        try {
            config = AppConfig.load();
            stage.setTitle(config.appName());
            showSplash("Подготовка базы данных…");
            initializeContext(config, false);
        } catch (RuntimeException e) {
            startupError = e;
            showError(e);
        }
    }

    private void initializeContext(AppConfig nextConfig, boolean replaceExisting) {
        showSplash("Подключение к базе данных…");
        Task<AppContext> task = new Task<>() {
            @Override
            protected AppContext call() {
                if (replaceExisting && context != null) {
                    context.close();
                }
                AppContext created = AppContext.create(nextConfig);
                created.initializeDatabase();
                return created;
            }
        };
        task.setOnSucceeded(event -> {
            context = task.getValue();
            config = nextConfig;
            messages = new Messages(context.settingsService().get("app.language", config.locale()));
            themeManager = new ThemeManager(context.settingsService());
            closeSplash();
            if (currentSession != null) {
                showMain(currentSession);
            } else {
                showLogin();
            }
        });
        task.setOnFailed(event -> {
            startupError = task.getException();
            log.error("Не удалось инициализировать приложение", task.getException());
            closeSplash();
            showError(task.getException());
        });
        startDaemon(task, "startup");
    }

    private void showLogin() {
        try {
            FXMLLoader loader = new FXMLLoader(App.class.getResource("/fxml/login.fxml"));
            LoginController controller = new LoginController(
                    context, messages, themeManager,
                    this::onLoggedIn,
                    this::switchMode,
                    this::rebuildLogin
            );
            loader.setController(controller);
            Scene scene = new Scene(loader.load(), 1280, 800);
            themeManager.apply(scene);
            primaryStage.setScene(scene);
            primaryStage.setTitle(messages.get("app.title") + " — " + messages.get("login.title"));
            if (firstWindow) {
                primaryStage.setWidth(1280);
                primaryStage.setHeight(800);
                primaryStage.centerOnScreen();
                firstWindow = false;
            }
            primaryStage.show();
        } catch (IOException | RuntimeException e) {
            log.error("Не удалось загрузить экран входа", e);
            showError(e);
        }
    }

    private void showMain(AuthSession session) {
        currentSession = session;
        try {
            FXMLLoader loader = new FXMLLoader(App.class.getResource("/fxml/main.fxml"));
            MainController controller = new MainController(
                    context, session, messages, themeManager,
                    this::onLoggedOut,
                    this::rebuildMain,
                    refreshed -> currentSession = refreshed
            );
            loader.setController(controller);
            Scene scene = new Scene(loader.load(), 1440, 900);
            themeManager.apply(scene);
            controller.installHotkeys(scene);
            primaryStage.setScene(scene);
            primaryStage.setTitle(messages.get("app.title") + " — " + session.displayName());
            if (!mainWindowInitialized) {
                WindowState.apply(primaryStage, context.settingsService());
                mainWindowInitialized = true;
            }
            primaryStage.show();
        } catch (IOException | RuntimeException e) {
            log.error("Не удалось загрузить главное окно", e);
            showError(e);
        }
    }

    private void onLoggedIn(AuthSession session) {
        showMain(session);
    }

    private void onLoggedOut() {
        currentSession = null;
        showLogin();
    }

    private void rebuildLogin() {
        if (messages == null) {
            return;
        }
        showLogin();
    }

    private void rebuildMain() {
        if (currentSession != null) {
            AuthSession refreshed = context.authService().currentSession();
            if (refreshed != null) {
                currentSession = refreshed;
            }
            showMain(currentSession);
        } else {
            showLogin();
        }
    }

    private void switchMode(DbMode mode) {
        if (config == null || mode == config.dbMode()) {
            return;
        }
        AppConfig next = config.withDbMode(mode);
        currentSession = null;
        initializeContext(next, true);
    }

    private void showSplash(String status) {
        if (primaryStage.isShowing()) {
            primaryStage.hide();
        }
        closeSplash();
        splashStage = new Stage(StageStyle.UNDECORATED);
        StackPane card = new StackPane();
        card.getStyleClass().add("splash-card");
        VBox box = new VBox(12);
        box.setAlignment(Pos.CENTER);
        StackPane mark = new StackPane();
        mark.getStyleClass().add("brand-mark");
        Label icon = new Label("A");
        icon.setStyle("-fx-font-family: Georgia; -fx-font-size: 22px; -fx-text-fill: #FFF8EC;");
        mark.getChildren().add(icon);
        Label title = new Label(config == null ? "Археология Германии" : config.appName());
        title.getStyleClass().add("splash-title");
        Label subtitle = new Label(status);
        subtitle.getStyleClass().add("splash-subtitle");
        ProgressIndicator progress = new ProgressIndicator();
        progress.setPrefSize(26, 26);
        box.getChildren().addAll(mark, title, subtitle, progress);
        card.getChildren().add(box);
        StackPane root = new StackPane(card);
        root.getStyleClass().add("splash-root");
        root.setPadding(new Insets(28));
        Scene scene = new Scene(root, 520, 340);
        if (themeManager != null) {
            themeManager.apply(scene);
        } else {
            ThemeManager.applySplash(scene);
        }
        splashStage.setScene(scene);
        splashStage.centerOnScreen();
        splashStage.show();
    }

    private void closeSplash() {
        if (splashStage != null) {
            splashStage.close();
            splashStage = null;
        }
    }

    private void showError(Throwable throwable) {
        String titleText = messages == null ? "Археология Германии" : messages.get("app.title");
        String errorTitle = messages == null ? "Не удалось запустить приложение" : messages.get("error.title");
        String errorHint = messages == null
                ? "Проверьте конфигурацию и доступ к папке данных."
                : messages.get("error.hint");

        Label title = new Label(errorTitle);
        title.getStyleClass().add("error-title");
        Label hint = new Label(errorHint);
        hint.getStyleClass().add("muted");
        hint.setWrapText(true);
        TextArea details = new TextArea(stackTrace(throwable));
        details.setEditable(false);
        details.setWrapText(true);
        details.getStyleClass().add("details-area");
        VBox.setVgrow(details, Priority.ALWAYS);
        Button copy = new Button(messages == null ? "Копировать детали" : messages.get("common.copy"));
        copy.getStyleClass().add("secondary-button");
        copy.setOnAction(event -> {
            ClipboardContent content = new ClipboardContent();
            content.putString(details.getText());
            Clipboard.getSystemClipboard().setContent(content);
        });
        Button close = new Button(messages == null ? "Закрыть" : messages.get("common.close"));
        close.getStyleClass().add("primary-button");
        close.setOnAction(event -> primaryStage.close());
        HBox actions = new HBox(10, copy, close);
        actions.setAlignment(Pos.CENTER_RIGHT);
        VBox box = new VBox(14, title, hint, details, actions);
        box.getStyleClass().add("error-root");
        VBox.setVgrow(details, Priority.ALWAYS);

        closeSplash();
        Scene scene = new Scene(box, 1024, 768);
        if (themeManager != null) {
            themeManager.apply(scene);
        } else {
            ThemeManager.applySplash(scene);
        }
        primaryStage.setTitle(titleText);
        primaryStage.setScene(scene);
        primaryStage.show();
    }

    private static String stackTrace(Throwable throwable) {
        if (throwable == null) {
            return "Причина не указана.";
        }
        StringWriter writer = new StringWriter();
        throwable.printStackTrace(new PrintWriter(writer));
        return writer.toString();
    }

    private static void startDaemon(Task<?> task, String name) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        thread.start();
    }

    @Override
    public void stop() {
        closeSplash();
        if (context != null) {
            try {
                if (currentSession != null && primaryStage != null) {
                    WindowState.save(primaryStage, context.settingsService());
                }
                context.close();
            } catch (RuntimeException e) {
                log.warn("Ошибка при завершении приложения: {}", e.getMessage());
            }
        }
    }
}
