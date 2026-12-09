package de.archaeo.ui;

import de.archaeo.i18n.Messages;
import de.archaeo.security.PasswordChangeResult;
import de.archaeo.security.PasswordPolicy;
import de.archaeo.service.AuthService;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.event.ActionEvent;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import de.archaeo.ui.component.PasswordInput;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.Arrays;

/** Модальная смена пароля; обязательна для demo-администратора. */
public final class PasswordChangeDialog {
    private PasswordChangeDialog() {
    }

    public static boolean show(Window owner, AuthService authService, Messages messages, int userId) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(messages.get("login.change.title"));
        if (owner != null) {
            Ui.initOwner(dialog, owner);
        }
        dialog.setResizable(false);

        Label hint = new Label(messages.get("login.change.hint"));
        hint.setWrapText(true);
        hint.setMaxWidth(Double.MAX_VALUE);
        hint.getStyleClass().add("muted");

        PasswordInput current = new PasswordInput(messages);
        current.setPromptText(messages.get("login.change.current"));
        PasswordInput replacement = new PasswordInput(messages);
        replacement.setPromptText(messages.get("login.change.new"));
        PasswordInput confirmation = new PasswordInput(messages);
        confirmation.setPromptText(messages.get("login.change.confirm"));

        Label error = new Label();
        error.getStyleClass().add("error-label");
        error.setWrapText(true);
        error.setManaged(false);
        error.setVisible(false);

        VBox content = new VBox(10,
                hint,
                fieldLabel(messages.get("login.change.current")), current,
                fieldLabel(messages.get("login.change.new")), replacement,
                fieldLabel(messages.get("login.change.confirm")), confirmation,
                error);
        content.setPadding(new Insets(8, 4, 4, 4));
        content.setPrefWidth(380);

        ButtonType submitType = new ButtonType(messages.get("login.change.submit"), ButtonBar.ButtonData.OK_DONE);
        ButtonType cancelType = new ButtonType(messages.get("login.change.cancel"), ButtonBar.ButtonData.CANCEL_CLOSE);
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().addAll(submitType, cancelType);
        if (owner != null && owner.getScene() != null) {
            dialog.getDialogPane().getStylesheets().addAll(owner.getScene().getStylesheets());
        }
        dialog.getDialogPane().getStyleClass().add("app-dialog");
        dialog.getDialogPane().setPrefWidth(430);

        Node submit = dialog.getDialogPane().lookupButton(submitType);
        Node cancel = dialog.getDialogPane().lookupButton(cancelType);
        if (submit instanceof javafx.scene.control.Button button) {
            button.getStyleClass().add("primary-button");
            button.setDefaultButton(true);
            button.setMinWidth(130);
        }
        if (cancel instanceof javafx.scene.control.Button button) {
            button.getStyleClass().add("secondary-button");
            button.setCancelButton(true);
            button.setMinWidth(100);
        }
        submit.addEventFilter(ActionEvent.ACTION, event -> {
            // Кнопка закрывает диалог только после успешной смены пароля.
            event.consume();
            hide(error);
            String currentValue = current.getText() == null ? "" : current.getText();
            String newValue = replacement.getText() == null ? "" : replacement.getText();
            String repeatValue = confirmation.getText() == null ? "" : confirmation.getText();
            if (currentValue.isEmpty()) {
                show(error, messages.get("login.change.currentWrong"));
                return;
            }
            if (!newValue.trim().equals(repeatValue.trim())) {
                show(error, messages.get("login.change.mismatch"));
                return;
            }
            char[] policyCheck = newValue.trim().toCharArray();
            boolean strong = PasswordPolicy.isValid(policyCheck);
            Arrays.fill(policyCheck, '\0');
            if (!strong) {
                show(error, messages.get("login.change.weak"));
                return;
            }
            submit.setDisable(true);
            Task<PasswordChangeResult> task = new Task<>() {
                @Override
                protected PasswordChangeResult call() {
                    return authService.changePassword(userId,
                            currentValue.toCharArray(), newValue.toCharArray());
                }
            };
            task.setOnSucceeded(done -> {
                submit.setDisable(false);
                PasswordChangeResult result = task.getValue();
                if (result == PasswordChangeResult.SUCCESS) {
                    dialog.setResult(submitType);
                    dialog.close();
                } else if (result == PasswordChangeResult.CURRENT_PASSWORD_WRONG) {
                    show(error, messages.get("login.change.currentWrong"));
                } else if (result == PasswordChangeResult.WEAK_PASSWORD) {
                    show(error, messages.get("login.change.weak"));
                } else {
                    show(error, messages.get("login.change.failed"));
                }
            });
            task.setOnFailed(done -> {
                submit.setDisable(false);
                show(error, messages.get("login.change.failed"));
            });
            Thread thread = new Thread(task, "password-change");
            thread.setDaemon(true);
            thread.start();
        });

        Platform.runLater(current::requestFocus);
        return dialog.showAndWait().filter(submitType::equals).isPresent();
    }

    private static Label fieldLabel(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("field-label");
        return label;
    }

    private static void show(Label label, String text) {
        label.setText(text);
        label.setManaged(true);
        label.setVisible(true);
    }

    private static void hide(Label label) {
        label.setManaged(false);
        label.setVisible(false);
    }
}
