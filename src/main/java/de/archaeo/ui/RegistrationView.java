package de.archaeo.ui;

import de.archaeo.AppContext;
import de.archaeo.i18n.Messages;
import de.archaeo.service.RegistrationService;
import de.archaeo.ui.component.PasswordInput;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;

import java.io.InputStream;

/** Экран самостоятельной регистрации. */
public final class RegistrationView extends HBox {
    private final AppContext context;
    private final Messages messages;
    private final Runnable onBack;
    private final TextField fullName = new TextField();
    private final TextField login = new TextField();
    private final TextField email = new TextField();
    private final PasswordInput password;
    private final PasswordInput confirmation;
    private final Label error = new Label();
    private final Button submit = new Button();

    public RegistrationView(AppContext context, Messages messages, Runnable onBack) {
        this.context = context;
        this.messages = messages;
        this.onBack = onBack;
        this.password = new PasswordInput(messages);
        this.confirmation = new PasswordInput(messages);
        getStyleClass().add("login-root");
        getChildren().addAll(banner(), form());
    }

    private Node banner() {
        StackPane pane = new StackPane();
        pane.getStyleClass().add("login-left");
        pane.setMinWidth(0);
        HBox.setHgrow(pane, Priority.ALWAYS);
        try (InputStream in = getClass().getResourceAsStream("/images/banner.jpg")) {
            if (in != null) {
                Image source = new Image(in);
                ImageView image = new ImageView(source);
                image.fitWidthProperty().bind(pane.widthProperty());
                image.fitHeightProperty().bind(pane.heightProperty());
                image.setPreserveRatio(false);
                Runnable update = () -> ImageFit.cover(image, source,
                        pane.getWidth(), pane.getHeight());
                pane.layoutBoundsProperty().addListener((observable, oldValue, newValue) -> update.run());
                update.run();
                pane.getChildren().add(image);
            }
        } catch (java.io.IOException | RuntimeException ignored) {
            // Без баннера форма остаётся рабочей.
        }
        return pane;
    }

    private Node form() {
        VBox right = new VBox(14);
        right.getStyleClass().add("login-right");
        right.setAlignment(Pos.TOP_CENTER);
        right.setPadding(new Insets(26, 46, 24, 46));
        right.setPrefWidth(640);
        right.setMinWidth(420);
        HBox.setHgrow(right, Priority.ALWAYS);

        HBox brand = new HBox(12);
        brand.setAlignment(Pos.CENTER_LEFT);
        StackPane mark = new StackPane(Ui.icon(FontAwesomeSolid.LANDMARK, 20));
        mark.getStyleClass().addAll("brand-mark", "small");
        VBox titles = new VBox(2, new Label(messages.get("app.title")), new Label(messages.get("app.subtitle")));
        titles.getChildren().get(0).getStyleClass().add("brand-title");
        titles.getChildren().get(1).getStyleClass().add("brand-subtitle");
        brand.getChildren().addAll(mark, titles, Ui.spacer(), new Label(messages.format(
                "login.version", context.config().appVersion())));

        VBox card = new VBox(12);
        card.getStyleClass().add("login-card");
        card.setMaxWidth(460);
        Label title = new Label(messages.get("register.title"));
        title.getStyleClass().add("login-title");
        Label subtitle = new Label(messages.get("register.subtitle"));
        subtitle.getStyleClass().add("muted");
        subtitle.setWrapText(true);

        fullName.setPromptText(messages.get("register.fullName"));
        login.setPromptText(messages.get("register.login"));
        email.setPromptText(messages.get("register.email"));
        password.setPromptText(messages.get("register.password"));
        confirmation.setPromptText(messages.get("register.confirm"));
        error.getStyleClass().add("error-label");
        error.setVisible(false);
        error.setManaged(false);
        error.setWrapText(true);

        submit.setText(messages.get("register.submit"));
        submit.getStyleClass().add("primary-button");
        submit.setMaxWidth(Double.MAX_VALUE);
        submit.setOnAction(event -> submit());
        Button back = new Button(messages.get("register.back"));
        back.getStyleClass().add("link-button");
        back.setOnAction(event -> onBack.run());

        card.getChildren().addAll(title, subtitle,
                label(messages.get("register.fullName")), fullName,
                label(messages.get("register.login")), login,
                label(messages.get("register.email")), email,
                label(messages.get("register.password")), password,
                label(messages.get("register.confirm")), confirmation,
                error, submit, back);
        Ui.spacer();
        right.getChildren().addAll(brand, Ui.spacer(), card, Ui.spacer());
        return right;
    }

    private Label label(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("field-label");
        return label;
    }

    private void submit() {
        submit.setDisable(true);
        error.setVisible(false);
        error.setManaged(false);
        RegistrationService service = context.registrationService();
        Task<RegistrationService.RegistrationResult> task = new Task<>() {
            @Override
            protected RegistrationService.RegistrationResult call() {
                return service.register(fullName.getText(), login.getText(), email.getText(),
                        password.getText().toCharArray(), confirmation.getText().toCharArray(),
                        "local");
            }
        };
        task.setOnSucceeded(event -> {
            submit.setDisable(false);
            RegistrationService.RegistrationResult result = task.getValue();
            if (result.success()) {
                Platform.runLater(() -> {
                    Ui.success(getScene() == null ? null : getScene().getWindow(),
                            messages.get("register.done"),
                            messages.get(result.pendingApproval() ? "register.pending" : "register.done.text"));
                    onBack.run();
                });
            } else {
                error.setText(messages.get(result.errorKey()));
                error.setVisible(true);
                error.setManaged(true);
            }
        });
        task.setOnFailed(event -> {
            submit.setDisable(false);
            error.setText(messages.get("register.error"));
            error.setVisible(true);
            error.setManaged(true);
        });
        Thread thread = new Thread(task, "register-task");
        thread.setDaemon(true);
        thread.start();
    }
}
