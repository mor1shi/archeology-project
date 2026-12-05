package de.archaeo.ui;

import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

/** Пункт бокового меню с иконкой, подписью и активным состоянием. */
public final class NavItem extends HBox {
    private final FontIcon icon;
    private final Label label;
    private final String text;
    private final Tooltip tooltip;

    public NavItem(String text, FontAwesomeSolid glyph, Runnable action) {
        this.text = text;
        this.icon = new FontIcon(glyph);
        this.icon.getStyleClass().add("font-icon");
        this.icon.setIconSize(16);
        this.icon.setMouseTransparent(true);
        this.label = new Label(text);
        this.label.getStyleClass().add("nav-label");
        this.tooltip = new Tooltip(text);
        tooltip.setShowDelay(javafx.util.Duration.millis(200));
        Tooltip.install(this, tooltip);

        getStyleClass().add("nav-item");
        setSpacing(11);
        setFocusTraversable(true);
        getChildren().addAll(icon, label);
        setOnMouseClicked(event -> action.run());
        setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER || event.getCode() == KeyCode.SPACE) {
                action.run();
                event.consume();
            }
        });
        HBox.setHgrow(label, Priority.ALWAYS);
    }

    public void setActive(boolean active) {
        if (active && !getStyleClass().contains("active")) {
            getStyleClass().add("active");
        } else if (!active) {
            getStyleClass().remove("active");
        }
    }

    public void setCollapsed(boolean collapsed) {
        label.setVisible(!collapsed);
        label.setManaged(!collapsed);
        if (collapsed && !getStyleClass().contains("collapsed")) {
            getStyleClass().add("collapsed");
        } else if (!collapsed) {
            getStyleClass().remove("collapsed");
        }
    }

    public void setText(String text) {
        label.setText(text);
        tooltip.setText(text);
    }

    public String text() {
        return text;
    }
}
