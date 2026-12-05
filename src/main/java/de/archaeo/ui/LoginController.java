package de.archaeo.ui;

import de.archaeo.AppContext;
import de.archaeo.config.DbMode;
import de.archaeo.i18n.Messages;
import de.archaeo.security.AuthSession;
import de.archaeo.security.LoginOutcome;
import javafx.concurrent.Task;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javafx.stage.Window;
import javafx.util.Duration;
import org.controlsfx.validation.ValidationMessage;
import org.controlsfx.validation.ValidationResult;
import org.controlsfx.validation.ValidationSupport;
import org.controlsfx.validation.Validator;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.util.Arrays;
import java.util.Objects;
import java.util.function.Consumer;

/** Контроллер экрана входа. */
public final class LoginController {
    private static final Logger log = LoggerFactory.getLogger(LoginController.class);

    private final AppContext context;
    private final Messages messages;
    private final ThemeManager themeManager;
    private final Consumer<AuthSession> onLogin;
    private final Consumer<DbMode> onModeChange;
    private final Runnable onLanguageChange;

    @javafx.fxml.FXML private HBox root;
    @javafx.fxml.FXML private StackPane bannerPane;
    @javafx.fxml.FXML private ImageView bannerImage;
    @javafx.fxml.FXML private VBox rightPane;
    @javafx.fxml.FXML private HBox brandRow;
    @javafx.fxml.FXML private StackPane brandMark;
    @javafx.fxml.FXML private Label appTitle;
    @javafx.fxml.FXML private Label appSubtitle;
    @javafx.fxml.FXML private Label versionLabel;
    @javafx.fxml.FXML private VBox loginCard;
    @javafx.fxml.FXML private VBox passwordStep;
    @javafx.fxml.FXML private VBox totpStep;
    @javafx.fxml.FXML private Label loginTitle;
    @javafx.fxml.FXML private Label loginSubtitle;
    @javafx.fxml.FXML private Label loginLabel;
    @javafx.fxml.FXML private Label passwordLabel;
    @javafx.fxml.FXML private TextField loginField;
    @javafx.fxml.FXML private PasswordField passwordField;
    @javafx.fxml.FXML private TextField passwordVisibleField;
    @javafx.fxml.FXML private ToggleButton showPasswordButton;
    @javafx.fxml.FXML private CheckBox rememberCheck;
    @javafx.fxml.FXML private Label errorLabel;
    @javafx.fxml.FXML private Button loginButton;
    @javafx.fxml.FXML private Label forgotHint;
    @javafx.fxml.FXML private Label totpTitle;
    @javafx.fxml.FXML private Label totpHint;
    @javafx.fxml.FXML private Label totpCodeLabel;
    @javafx.fxml.FXML private TextField totpField;
    @javafx.fxml.FXML private Label totpErrorLabel;
    @javafx.fxml.FXML private Button totpSubmitButton;
    @javafx.fxml.FXML private Button totpBackButton;
    @javafx.fxml.FXML private Label modeLabel;
    @javafx.fxml.FXML private ToggleButton onlineModeButton;
    @javafx.fxml.FXML private ToggleButton standaloneModeButton;
    @javafx.fxml.FXML private Region dbStatusDot;
    @javafx.fxml.FXML private Label dbStatusLabel;
    @javafx.fxml.FXML private Button refreshDbButton;
    @javafx.fxml.FXML private Label languageLabel;
    @javafx.fxml.FXML private Button languageButton;
    @javafx.fxml.FXML private Button themeButton;

    private final ValidationSupport validation = new ValidationSupport();
    private boolean busy;
    private boolean modeInitializing = true;
    private LoginOutcome.TotpRequired pendingTotp;

    public LoginController(AppContext context, Messages messages, ThemeManager themeManager,
                           Consumer<AuthSession> onLogin, Consumer<DbMode> onModeChange,
                           Runnable onLanguageChange) {
        this.context = context;
        this.messages = messages;
        this.themeManager = themeManager;
        this.onLogin = onLogin;
        this.onModeChange = onModeChange;
        this.onLanguageChange = onLanguageChange;
    }

    @javafx.fxml.FXML
    private void initialize() {
        loadBanner();
        installIcons();
        applyTexts();

        passwordField.textProperty().bindBidirectional(passwordVisibleField.textProperty());
        passwordVisibleField.setVisible(false);
        passwordVisibleField.setManaged(false);

        loginButton.setMaxWidth(Double.MAX_VALUE);
        totpSubmitButton.setMaxWidth(Double.MAX_VALUE);
        loginCard.setMaxWidth(420);
        bannerPane.prefWidthProperty().bind(root.widthProperty().multiply(0.5));
        rightPane.prefWidthProperty().bind(root.widthProperty().multiply(0.5));

        configureValidation();
        configureModeSelector();
        configureActions();
        restoreRememberedLogin();
        refreshDbStatus();

        loginField.requestFocus();
    }

    private void loadBanner() {
        try (InputStream in = getClass().getResourceAsStream("/images/banner.png")) {
            if (in != null) {
                bannerImage.setImage(new Image(in));
                bannerPane.layoutBoundsProperty().addListener((obs, old, value) -> updateBannerCover());
                updateBannerCover();
            }
        } catch (Exception e) {
            log.warn("Не удалось загрузить banner.png: {}", e.getMessage());
        }
    }

    private void updateBannerCover() {
        Image image = bannerImage.getImage();
        if (image == null || image.getWidth() <= 0 || bannerPane.getWidth() <= 0 || bannerPane.getHeight() <= 0) {
            return;
        }
        double width = bannerPane.getWidth();
        double height = bannerPane.getHeight();
        double scale = Math.max(width / image.getWidth(), height / image.getHeight());
        double viewWidth = width / scale;
        double viewHeight = height / scale;
        double x = (image.getWidth() - viewWidth) / 2;
        double y = (image.getHeight() - viewHeight) / 2;
        bannerImage.setViewport(new Rectangle2D(x, y, viewWidth, viewHeight));
        bannerImage.setFitWidth(width);
        bannerImage.setFitHeight(height);
        bannerImage.setPreserveRatio(false);
        Rectangle clip = new Rectangle(width, height);
        bannerImage.setClip(clip);
    }

    private void installIcons() {
        brandMark.getChildren().setAll(icon(FontAwesomeSolid.LANDMARK, 22));
        showPasswordButton.setGraphic(icon(FontAwesomeSolid.EYE, 15));
        refreshDbButton.setGraphic(icon(FontAwesomeSolid.REDO, 14));
        themeButton.setGraphic(icon(themeManager.isDark() ? FontAwesomeSolid.SUN : FontAwesomeSolid.MOON, 13));
        languageButton.setGraphic(icon(FontAwesomeSolid.GLOBE, 13));
    }

    private FontIcon icon(FontAwesomeSolid icon, int size) {
        FontIcon fontIcon = new FontIcon(icon);
        fontIcon.setIconSize(size);
        fontIcon.setMouseTransparent(true);
        return fontIcon;
    }

    private void configureValidation() {
        validation.setValidationDecorator(null);
        validation.registerValidator(loginField, Validator.createEmptyValidator(
                messages.get("login.required.login")));
        validation.registerValidator(passwordField, Validator.createEmptyValidator(
                messages.get("login.required.password")));
        validation.validationResultProperty().addListener((obs, old, result) -> applyValidationState(result));
        validation.revalidate();
        applyValidationState(validation.getValidationResult());
    }

    private void applyValidationState(ValidationResult result) {
        boolean invalid = result != null && result.getErrors().size() > 0;
        loginField.getStyleClass().remove("field-error");
        passwordField.getStyleClass().remove("field-error");
        if (result != null) {
            for (ValidationMessage message : result.getErrors()) {
                if (message.getTarget() == loginField) {
                    loginField.getStyleClass().add("field-error");
                } else if (message.getTarget() == passwordField) {
                    passwordField.getStyleClass().add("field-error");
                }
            }
        }
        loginButton.setDisable(busy || invalid);
    }

    private void configureModeSelector() {
        ToggleGroup group = new ToggleGroup();
        onlineModeButton.setToggleGroup(group);
        standaloneModeButton.setToggleGroup(group);
        if (context.config().dbMode().usesPostgres()) {
            onlineModeButton.setSelected(true);
        } else {
            standaloneModeButton.setSelected(true);
        }
        group.selectedToggleProperty().addListener((obs, old, selected) -> {
            if (modeInitializing) {
                return;
            }
            if (selected == null) {
                if (old != null) {
                    old.setSelected(true);
                }
                return;
            }
            DbMode next = selected == onlineModeButton ? DbMode.ONLINE : DbMode.STANDALONE;
            if (next != context.config().dbMode()) {
                setBusy(true);
                onModeChange.accept(next);
            }
        });
        modeInitializing = false;
    }

    private void configureActions() {
        loginButton.setOnAction(event -> attemptLogin());
        loginField.setOnAction(event -> passwordField.requestFocus());
        passwordField.setOnAction(event -> attemptLogin());
        passwordVisibleField.setOnAction(event -> attemptLogin());
        totpField.setOnAction(event -> attemptTotp());

        showPasswordButton.selectedProperty().addListener((obs, old, selected) -> {
            if (selected) {
                passwordVisibleField.setText(passwordField.getText());
                passwordVisibleField.setVisible(true);
                passwordVisibleField.setManaged(true);
                passwordField.setVisible(false);
                passwordField.setManaged(false);
                showPasswordButton.setGraphic(icon(FontAwesomeSolid.EYE_SLASH, 15));
                showPasswordButton.setTooltip(new Tooltip(messages.get("login.hide")));
                passwordVisibleField.requestFocus();
            } else {
                passwordField.setText(passwordVisibleField.getText());
                passwordField.setVisible(true);
                passwordField.setManaged(true);
                passwordVisibleField.setVisible(false);
                passwordVisibleField.setManaged(false);
                showPasswordButton.setGraphic(icon(FontAwesomeSolid.EYE, 15));
                showPasswordButton.setTooltip(new Tooltip(messages.get("login.show")));
                passwordField.requestFocus();
            }
        });

        themeButton.setOnAction(event -> {
            themeManager.toggle(root.getScene());
            installIcons();
            applyThemeText();
        });
        languageButton.setOnAction(event -> {
            messages.setLanguage(messages.otherLanguageCode());
            context.settingsService().set("app.language", messages.languageCode());
            onLanguageChange.run();
        });
        refreshDbButton.setOnAction(event -> refreshDbStatus());
        totpBackButton.setOnAction(event -> backToPasswordStep());
        totpSubmitButton.setOnAction(event -> attemptTotp());
    }

    private void restoreRememberedLogin() {
        String remembered = context.settingsService().get("auth.remembered_login", "");
        if (!remembered.isBlank()) {
            loginField.setText(remembered);
            rememberCheck.setSelected(true);
            passwordField.requestFocus();
        }
    }

    private void applyTexts() {
        appTitle.setText(messages.get("app.title"));
        appSubtitle.setText(messages.get("app.subtitle"));
        versionLabel.setText(messages.format("login.version", context.config().appVersion()));
        loginTitle.setText(messages.get("login.title"));
        loginSubtitle.setText(messages.get("login.subtitle"));
        loginLabel.setText(messages.get("login.login"));
        passwordLabel.setText(messages.get("login.password"));
        loginField.setPromptText(messages.get("login.login"));
        passwordField.setPromptText(messages.get("login.password"));
        passwordVisibleField.setPromptText(messages.get("login.password"));
        rememberCheck.setText(messages.get("login.remember"));
        loginButton.setText(messages.get("login.submit"));
        forgotHint.setText(messages.get("login.forgot"));
        totpTitle.setText(messages.get("login.totp.title"));
        totpHint.setText(messages.get("login.totp.hint"));
        totpCodeLabel.setText(messages.get("login.totp.code"));
        totpSubmitButton.setText(messages.get("login.totp.submit"));
        totpBackButton.setText(messages.get("login.totp.back"));
        modeLabel.setText(messages.get("login.mode"));
        onlineModeButton.setText(messages.get("login.mode.online"));
        standaloneModeButton.setText(messages.get("login.mode.standalone"));
        languageLabel.setText(messages.get("login.language"));
        languageButton.setText(messages.isRussian() ? "EN" : "RU");
        languageButton.setTooltip(new Tooltip(messages.get("main.language.toggle")));
        applyThemeText();
        showPasswordButton.setTooltip(new Tooltip(messages.get("login.show")));
        refreshDbButton.setTooltip(new Tooltip(messages.get("login.db.checking")));
    }

    private void applyThemeText() {
        themeButton.setText(messages.get(themeManager.isDark() ? "main.theme.dark" : "main.theme.light"));
    }

    private void setBusy(boolean value) {
        busy = value;
        loginButton.setDisable(value || validation.isInvalid());
        loginButton.setText(value ? messages.get("login.submit") + "…" : messages.get("login.submit"));
        loginButton.setGraphic(value ? new ProgressIndicator(14) : null);
        loginField.setDisable(value);
        passwordField.setDisable(value);
        passwordVisibleField.setDisable(value);
        rememberCheck.setDisable(value);
        onlineModeButton.setDisable(value);
        standaloneModeButton.setDisable(value);
        refreshDbButton.setDisable(value);
        totpField.setDisable(value);
        totpSubmitButton.setDisable(value);
        showPasswordButton.setDisable(value);
    }

    private void attemptLogin() {
        if (busy) {
            return;
        }
        validation.revalidate();
        if (validation.isInvalid()) {
            showError(firstValidationMessage());
            return;
        }
        hideError(errorLabel);
        setBusy(true);

        String login = loginField.getText() == null ? "" : loginField.getText().trim();
        char[] password = passwordField.getText() == null
                ? new char[0]
                : passwordField.getText().toCharArray();
        boolean remember = rememberCheck.isSelected();

        Task<LoginOutcome> task = new Task<>() {
            @Override
            protected LoginOutcome call() {
                try {
                    return context.authService().login(login, password, remember);
                } finally {
                    Arrays.fill(password, '\0');
                }
            }
        };
        task.setOnSucceeded(event -> handleOutcome(task.getValue(), remember));
        task.setOnFailed(event -> {
            log.error("Сбой входа", task.getException());
            setBusy(false);
            showError(messages.get("login.error.unknown"));
        });
        startDaemon(task);
    }

    private void handleOutcome(LoginOutcome outcome, boolean remember) {
        switch (outcome) {
            case LoginOutcome.Success success -> {
                context.settingsService().set("auth.remembered_login",
                        remember ? success.session().login() : "");
                enter(success.session());
            }
            case LoginOutcome.TotpRequired required -> {
                setBusy(false);
                showTotpStep(required);
            }
            case LoginOutcome.Failure failure -> {
                setBusy(false);
                showFailure(failure, errorLabel);
                passwordField.clear();
                passwordVisibleField.clear();
                passwordField.requestFocus();
            }
        }
    }

    private void enter(AuthSession session) {
        if (session.mustChangePassword()) {
            Window owner = root.getScene() == null ? null : root.getScene().getWindow();
            boolean changed = PasswordChangeDialog.show(owner, context.authService(), messages, session.userId());
            if (!changed) {
                context.authService().logout(session.sessionId(), session.userId());
                setBusy(false);
                passwordField.clear();
                passwordVisibleField.clear();
                showError(messages.get("login.change.required"));
                return;
            }
        }
        AuthSession effective = context.authService().currentSession();
        onLogin.accept(effective == null ? session : effective);
    }

    private void showTotpStep(LoginOutcome.TotpRequired required) {
        pendingTotp = required;
        passwordStep.setVisible(false);
        passwordStep.setManaged(false);
        totpStep.setVisible(true);
        totpStep.setManaged(true);
        totpHint.setText(messages.get("login.totp.hint") + "\n" + required.displayName()
                + " · " + required.login());
        totpField.clear();
        hideError(totpErrorLabel);
        totpField.requestFocus();
    }

    private void backToPasswordStep() {
        pendingTotp = null;
        totpStep.setVisible(false);
        totpStep.setManaged(false);
        passwordStep.setVisible(true);
        passwordStep.setManaged(true);
        hideError(totpErrorLabel);
        setBusy(false);
        passwordField.requestFocus();
    }

    private void attemptTotp() {
        if (busy || pendingTotp == null) {
            return;
        }
        String code = totpField.getText() == null ? "" : totpField.getText().trim();
        if (!code.matches("\\d{6}")) {
            showError(totpErrorLabel, messages.get("login.error.totp"));
            return;
        }
        hideError(totpErrorLabel);
        setBusy(true);
        boolean remember = rememberCheck.isSelected();
        Task<LoginOutcome> task = new Task<>() {
            @Override
            protected LoginOutcome call() {
                return context.authService().completeTotp(pendingTotp.userId(), code, remember);
            }
        };
        task.setOnSucceeded(event -> {
            LoginOutcome outcome = task.getValue();
            if (outcome instanceof LoginOutcome.Success success) {
                context.settingsService().set("auth.remembered_login",
                        remember ? success.session().login() : "");
                enter(success.session());
            } else if (outcome instanceof LoginOutcome.Failure failure) {
                setBusy(false);
                showFailure(failure, totpErrorLabel);
                totpField.clear();
                totpField.requestFocus();
            } else {
                setBusy(false);
                showError(totpErrorLabel, messages.get("login.error.unknown"));
            }
        });
        task.setOnFailed(event -> {
            log.error("Сбой проверки TOTP", task.getException());
            setBusy(false);
            showError(totpErrorLabel, messages.get("login.error.unknown"));
        });
        startDaemon(task);
    }

    private void showFailure(LoginOutcome.Failure failure, Label target) {
        String text = switch (failure.reason()) {
            case INVALID_CREDENTIALS -> messages.get("login.error.invalid")
                    + (failure.remainingAttempts() > 0
                    ? "\n" + messages.format("login.error.remaining", failure.remainingAttempts())
                    : "");
            case LOCKED -> messages.format("login.error.locked",
                    Math.max(1, (failure.lockedSeconds() + 59) / 60));
            case ACCOUNT_DISABLED -> messages.get("login.error.disabled");
            case TOTP_INVALID -> messages.get("login.error.totp");
            case INTERNAL_ERROR -> messages.get("login.error.unknown");
        };
        showError(target, text);
    }

    private void showError(String text) {
        showError(errorLabel, text);
    }

    private void showError(Label target, String text) {
        target.setText(text);
        target.setVisible(true);
        target.setManaged(true);
    }

    private void hideError(Label target) {
        target.setVisible(false);
        target.setManaged(false);
        target.setText("");
    }

    private String firstValidationMessage() {
        ValidationResult result = validation.getValidationResult();
        if (result != null && !result.getErrors().isEmpty()) {
            return result.getErrors().stream()
                    .findFirst()
                    .map(ValidationMessage::getText)
                    .orElse(messages.get("login.error.unknown"));
        }
        return messages.get("login.error.unknown");
    }

    private void refreshDbStatus() {
        dbStatusLabel.setText(messages.get("login.db.checking"));
        setDot("dot-checking");
        Task<de.archaeo.db.DataSourceFactory.Health> task = new Task<>() {
            @Override
            protected de.archaeo.db.DataSourceFactory.Health call() {
                return context.dataSources().health();
            }
        };
        task.setOnSucceeded(event -> updateDbStatus(task.getValue()));
        task.setOnFailed(event -> {
            setDot("dot-offline");
            dbStatusLabel.setText(messages.get("login.db.error"));
        });
        startDaemon(task);
    }

    private void updateDbStatus(de.archaeo.db.DataSourceFactory.Health health) {
        if (!health.sqlite()) {
            setDot("dot-offline");
            dbStatusLabel.setText(messages.get("login.db.error"));
            return;
        }
        if (context.config().dbMode().usesPostgres()) {
            if (health.postgres()) {
                setDot("dot-online");
                dbStatusLabel.setText(messages.get("login.db.online"));
            } else {
                setDot("dot-offline");
                dbStatusLabel.setText(messages.get("login.db.offline"));
            }
        } else {
            setDot("dot-online");
            dbStatusLabel.setText(messages.get("login.db.local"));
        }
    }

    private void setDot(String styleClass) {
        dbStatusDot.getStyleClass().removeAll("dot-online", "dot-offline", "dot-checking");
        dbStatusDot.getStyleClass().add(styleClass);
    }

    private static void startDaemon(Task<?> task) {
        Thread thread = new Thread(task, "auth-task");
        thread.setDaemon(true);
        thread.start();
    }
}
