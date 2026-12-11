package de.archaeo;

import de.archaeo.config.AppConfig;
import de.archaeo.i18n.Messages;
import de.archaeo.security.AuthSession;
import de.archaeo.ui.LoginController;
import de.archaeo.ui.MainController;
import de.archaeo.ui.RegistrationView;
import de.archaeo.ui.ThemeManager;
import de.archaeo.ui.WindowState;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.image.Image;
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
import javafx.stage.Screen;
import javafx.geometry.Rectangle2D;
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
    private javafx.scene.control.ProgressBar splashProgress;
    private Label splashSubtitle;
    private long splashShownAt;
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
        applyIcon(stage);
        stage.setMinWidth(1024);
        stage.setMinHeight(768);
        stage.setFullScreenExitHint("");
        stage.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == javafx.scene.input.KeyCode.F11) {
                stage.setFullScreen(!stage.isFullScreen());
                event.consume();
            }
        });
        stage.fullScreenProperty().addListener((observable, oldValue, fullScreen) ->
                Platform.runLater(() -> {
                    if (stage.getScene() != null) {
                        stage.getScene().getRoot().requestLayout();
                    }
                }));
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
                updateProgress(0.12, 1);
                updateMessage("Открытие локальной базы…");
                AppContext created = AppContext.create(nextConfig);
                updateProgress(0.32, 1);
                updateMessage("Применение миграций…");
                created.initializeDatabase();
                updateProgress(0.82, 1);
                updateMessage("Загрузка интерфейса…");
                return created;
            }
        };
        task.progressProperty().addListener((observable, oldValue, value) ->
                Platform.runLater(() -> {
                    if (splashProgress != null) {
                        splashProgress.setProgress(value.doubleValue());
                    }
                }));
        task.messageProperty().addListener((observable, oldValue, value) ->
                Platform.runLater(() -> {
                    if (splashSubtitle != null) {
                        splashSubtitle.setText(value);
                    }
                }));
        task.setOnSucceeded(event -> {
            context = task.getValue();
            config = nextConfig;
            messages = new Messages(context.settingsService().get("app.language", config.locale()));
            themeManager = new ThemeManager(context.settingsService());
            long wait = Math.max(0, 800 - (System.currentTimeMillis() - splashShownAt));
            javafx.animation.PauseTransition pause = new javafx.animation.PauseTransition(
                    javafx.util.Duration.millis(wait));
            pause.setOnFinished(done -> {
                closeSplash();
                if (currentSession != null) {
                showMain(currentSession);
                } else {
                    showLogin();
                }
            });
            pause.play();
        });
        task.setOnFailed(event -> {
            startupError = task.getException();
            log.error("Не удалось инициализировать приложение", task.getException());
            closeSplash();
            showError(task.getException());
        });
        startDaemon(task, "startup");
    }

    private double[] sceneSize(double width, double height) {
        if (primaryStage.isFullScreen()) {
            Rectangle2D bounds = Screen.getPrimary().getVisualBounds();
            return new double[]{bounds.getWidth(), bounds.getHeight()};
        }
        double actualWidth = primaryStage.getWidth();
        double actualHeight = primaryStage.getHeight();
        // Оконный менеджер может перевести окно в полноэкранный режим без
        // изменения JavaFX-свойства fullScreen. При пересоздании Scene
        // сохраняем фактический размер, иначе появляются чёрные полосы.
        if (actualWidth > width && actualHeight > height) {
            return new double[]{actualWidth, actualHeight};
        }
        return new double[]{width, height};
    }

    /**
     * Переиспользует существующую Scene. Смена языка перестраивает только корень
     * сцены, поэтому окно не выходит из полноэкранного режима и не меняет размер.
     */
    private Scene showRoot(Parent root, double[] size) {
        Scene scene = primaryStage.getScene();
        if (scene == null) {
            scene = new Scene(root, size[0], size[1]);
        } else {
            scene.setRoot(root);
        }
        primaryStage.setScene(scene);
        return scene;
    }

    private void showLogin() {
        try {
            FXMLLoader loader = new FXMLLoader(App.class.getResource("/fxml/login.fxml"));
            LoginController controller = new LoginController(
                    context, messages, themeManager,
                    this::onLoggedIn,
                    this::showRegistration,
                    this::rebuildLogin
            );
            loader.setController(controller);
            double[] size = sceneSize(1280, 800);
            Scene scene = showRoot(loader.load(), size);
            themeManager.apply(scene);
            primaryStage.setTitle(messages.get("login.title"));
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


    private void showRegistration() {
        try {
            RegistrationView view = new RegistrationView(context, messages, this::showLogin);
            double[] size = sceneSize(1280, 800);
            Scene scene = showRoot(view, size);
            themeManager.apply(scene);
            primaryStage.setTitle(messages.get("register.title"));
            primaryStage.show();
        } catch (RuntimeException e) {
            log.error("Не удалось загрузить экран регистрации", e);
            showError(e);
        }
    }

    private void showMain(AuthSession session) {
        currentSession = session;
        long mainStarted = System.nanoTime();
        try {
            FXMLLoader loader = new FXMLLoader(App.class.getResource("/fxml/main.fxml"));
            MainController controller = new MainController(
                    context, session, messages, themeManager,
                    this::onLoggedOut,
                    this::rebuildMain,
                    refreshed -> currentSession = refreshed
            );
            loader.setController(controller);
            double[] size = sceneSize(1440, 900);
            Scene scene = showRoot(loader.load(), size);
            themeManager.apply(scene);
            scene.getAccelerators().clear();
            controller.installHotkeys(scene);
            primaryStage.setTitle(messages.get("main.nav.monuments"));
            if (!mainWindowInitialized) {
                if (!isFullWindow()) {
                    WindowState.apply(primaryStage, context.settingsService());
                }
                mainWindowInitialized = true;
            }
            primaryStage.show();
            log.info("Главное окно загружено за {} мс",
                    (System.nanoTime() - mainStarted) / 1_000_000);
        } catch (IOException | RuntimeException e) {
            log.error("Не удалось загрузить главное окно", e);
            showError(e);
        }
    }

    private boolean isFullWindow() {
        if (primaryStage.isMaximized() || primaryStage.isFullScreen()) {
            return true;
        }
        Rectangle2D bounds = Screen.getPrimary().getVisualBounds();
        return primaryStage.getWidth() >= bounds.getWidth() - 8
                && primaryStage.getHeight() >= bounds.getHeight() - 8;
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

    private void showSplash(String status) {
        if (primaryStage.isShowing()) {
            primaryStage.hide();
        }
        closeSplash();
        splashShownAt = System.currentTimeMillis();
        splashStage = new Stage(StageStyle.TRANSPARENT);
        applyIcon(splashStage);
        StackPane card = new StackPane();
        card.setPrefSize(760, 460);
        card.setMaxSize(760, 460);
        card.setStyle("-fx-background-color: #1F1D19; -fx-background-radius: 24; "
                + "-fx-border-color: #34312A; -fx-border-radius: 24; -fx-border-width: 1; "
                + "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.45), 32, 0.2, 0, 12);");
        VBox box = new VBox(14);
        box.setAlignment(Pos.CENTER);
        StackPane mark = new StackPane();
        mark.setPrefSize(72, 72);
        mark.setMaxSize(72, 72);
        mark.setStyle("-fx-background-color: #BF9959; -fx-background-radius: 18;");
        Label icon = new Label("A");
        icon.setStyle("-fx-font-family: Georgia; -fx-font-size: 38px; -fx-text-fill: #1F1D19;");
        mark.getChildren().add(icon);
        Label title = new Label(config == null ? "Археология Германии" : config.appName());
        title.setStyle("-fx-font-size: 30px; -fx-font-weight: bold; -fx-text-fill: #EDEBE3;");
        Label subtitle = new Label("Каталог памятников, раскопов и находок");
        subtitle.setStyle("-fx-font-size: 14px; -fx-text-fill: #A59E88;");
        splashSubtitle = new Label(status);
        splashSubtitle.setStyle("-fx-font-size: 12px; -fx-text-fill: #A59E88;");
        splashProgress = new javafx.scene.control.ProgressBar(0.05);
        splashProgress.setPrefWidth(360);
        splashProgress.setStyle("-fx-accent: #BF9959; -fx-control-inner-background: #34312A;");
        Label version = new Label(config == null ? "v1.4.0" : "v" + config.appVersion());
        version.setStyle("-fx-font-size: 11px; -fx-text-fill: #A59E88;");
        StackPane.setAlignment(version, Pos.BOTTOM_RIGHT);
        StackPane.setMargin(version, new Insets(0, 20, 16, 0));
        box.getChildren().addAll(mark, title, subtitle, splashProgress, splashSubtitle);
        card.getChildren().addAll(box, version);
        StackPane root = new StackPane(card);
        root.setPadding(new Insets(20));
        root.setStyle("-fx-background-color: transparent;");
        Scene scene = new Scene(root, 800, 500, javafx.scene.paint.Color.TRANSPARENT);
        splashStage.setScene(scene);
        splashStage.initStyle(StageStyle.TRANSPARENT);
        splashStage.centerOnScreen();
        splashStage.show();
    }

    private static void applyIcon(Stage target) {
        try (java.io.InputStream icon = App.class.getResourceAsStream("/images/app-icon.png")) {
            if (icon != null) {
                target.getIcons().add(new Image(icon));
            }
        } catch (java.io.IOException ignored) {
            // Иконка не критична для запуска.
        }
    }

    private void closeSplash() {
        if (splashStage != null) {
            splashStage.close();
            splashStage = null;
        }
    }

    private void showError(Throwable throwable) {
        String titleText = messages == null ? "Ошибка" : messages.get("error.title");
        String errorTitle = titleText;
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
        Button log = new Button(messages == null ? "Показать лог" : "Показать лог");
        log.getStyleClass().add("secondary-button");
        log.setOnAction(event -> de.archaeo.ui.Ui.openLog());
        Button close = new Button(messages == null ? "Закрыть" : messages.get("common.close"));
        close.getStyleClass().add("primary-button");
        close.setOnAction(event -> primaryStage.close());
        HBox actions = new HBox(10, log, copy, close);
        actions.setAlignment(Pos.CENTER_RIGHT);
        VBox box = new VBox(14, title, hint, details, actions);
        box.getStyleClass().add("error-root");
        VBox.setVgrow(details, Priority.ALWAYS);

        closeSplash();
        double[] size = sceneSize(1024, 768);
        Scene scene = new Scene(box, size[0], size[1]);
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
