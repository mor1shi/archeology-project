package de.archaeo.ui.component;

import de.archaeo.i18n.Messages;
import javafx.scene.control.CheckBox;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;

/** Поле пароля с чекбоксом «Показывать пароль» и общим текстом для обоих режимов. */
public final class PasswordInput extends VBox {
    private final PasswordField hidden = new PasswordField();
    private final TextField visible = new TextField();
    private final CheckBox show = new CheckBox();

    public PasswordInput(Messages messages) {
        super(4);
        getStyleClass().add("password-input");
        hidden.setPromptText(messages.get("login.password"));
        visible.setPromptText(messages.get("login.password"));
        visible.setManaged(false);
        visible.setVisible(false);
        show.setText(messages.get("login.showPassword"));
        show.selectedProperty().addListener((observable, oldValue, selected) -> toggle(selected));
        hidden.textProperty().bindBidirectional(visible.textProperty());
        hidden.setMaxWidth(Double.MAX_VALUE);
        visible.setMaxWidth(Double.MAX_VALUE);
        getChildren().addAll(hidden, visible, show);
    }

    private void toggle(boolean selected) {
        String text = hidden.getText();
        hidden.setVisible(!selected);
        hidden.setManaged(!selected);
        visible.setVisible(selected);
        visible.setManaged(selected);
        visible.setText(text);
        if (selected) {
            visible.requestFocus();
            visible.positionCaret(Math.min(visible.getCaretPosition(), text.length()));
        } else {
            hidden.requestFocus();
            hidden.positionCaret(Math.min(hidden.getCaretPosition(), text.length()));
        }
    }

    public PasswordField hiddenField() {
        return hidden;
    }

    public TextField visibleField() {
        return visible;
    }

    public String getText() {
        return hidden.getText();
    }

    public void setText(String text) {
        hidden.setText(text);
        visible.setText(text);
    }

    public void clear() {
        hidden.clear();
        visible.clear();
    }

    public void setPromptText(String text) {
        hidden.setPromptText(text);
        visible.setPromptText(text);
    }

    public void requestInputFocus() {
        (hidden.isVisible() ? hidden : visible).requestFocus();
    }
}
