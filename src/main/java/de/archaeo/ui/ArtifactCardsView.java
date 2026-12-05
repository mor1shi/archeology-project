package de.archaeo.ui;

import de.archaeo.AppContext;
import de.archaeo.domain.dto.CrudQuery;
import de.archaeo.domain.dto.CrudRow;
import de.archaeo.domain.dto.PageResult;
import de.archaeo.domain.meta.EntityType;
import de.archaeo.i18n.Messages;
import de.archaeo.security.AuthSession;
import de.archaeo.service.CrudService;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;

import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Карточный каталог артефактов с переключением на таблицу. */
public final class ArtifactCardsView extends BorderPane {
    private static final ExecutorService DB = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "archaeo-artifact-cards");
        thread.setDaemon(true);
        return thread;
    });

    private final AppContext context;
    private final AuthSession session;
    private final Messages messages;
    private final CrudService crud;
    private final FlowPane cards = new FlowPane(14, 14);
    private final TextField search = new TextField();
    private final Label counter = new Label();
    private final StackPane host = new StackPane();
    private final Button toggle;
    private CrudView table;
    private boolean cardsVisible = true;
    private CrudQuery query = new CrudQuery("", Map.of(), false, 0, 24, "name", true);

    public ArtifactCardsView(AppContext context, AuthSession session, Messages messages) {
        this.context = context;
        this.session = session;
        this.messages = messages;
        this.crud = new CrudService(context.activeDataSource(), context.activeKind(),
                context.auditService(), session, context.syncService(session));
        this.toggle = Ui.button(messages.get("cards.table"), FontAwesomeSolid.TABLE, "secondary-button");
        toggle.setTooltip(new Tooltip(messages.get("cards.table")));
        toggle.setText("");
        setTop(header());
        setCenter(host);
        showCards();
        reload();
    }

    private Node header() {
        VBox header = new VBox(8);
        search.setPromptText(messages.get("artifacts.search"));
        search.getStyleClass().add("search-pill");
        search.setMinWidth(320);
        search.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(search, Priority.ALWAYS);
        search.textProperty().addListener((observable, oldValue, value) -> {
            query = new CrudQuery(value, query.filters(), false, 0,
                    query.pageSize(), query.sortColumn(), query.ascending());
            reload();
        });
        toggle.setOnAction(event -> {
            if (cardsVisible) {
                showTable();
            } else {
                showCards();
            }
        });
        HBox row = Ui.toolbar(search, Ui.spacer(), counter, toggle);
        header.getChildren().add(row);
        return header;
    }

    private void showCards() {
        cardsVisible = true;
        cards.getStyleClass().add("card-grid");
        ScrollPane scroll = new ScrollPane(cards);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("content-scroll");
        cards.prefWrapLengthProperty().bind(scroll.widthProperty().subtract(24));
        VBox.setVgrow(scroll, Priority.ALWAYS);
        VBox content = new VBox(10, scroll, pager());
        host.getChildren().setAll(content);
        toggle.setGraphic(Ui.icon(FontAwesomeSolid.TABLE, 14));
    }

    private void showTable() {
        cardsVisible = false;
        if (table == null) {
            table = new CrudView(context, session, EntityType.ARTIFACT);
        }
        host.getChildren().setAll(table);
        toggle.setGraphic(Ui.icon(FontAwesomeSolid.TH_LARGE, 14));
        table.refresh();
    }

    private Node pager() {
        HBox pager = new HBox(8, Ui.spacer(), counter);
        pager.setAlignment(Pos.CENTER_RIGHT);
        return pager;
    }

    private void reload() {
        Task<PageResult<CrudRow>> task = new Task<>() {
            @Override
            protected PageResult<CrudRow> call() {
                return crud.list(EntityType.ARTIFACT, query);
            }
        };
        task.setOnSucceeded(event -> {
            PageResult<CrudRow> page = task.getValue();
            cards.getChildren().clear();
            if (page.items().isEmpty()) {
                Label empty = new Label(messages.get("cards.empty"));
                empty.getStyleClass().add("muted");
                cards.getChildren().add(empty);
            } else {
                page.items().forEach(row -> cards.getChildren().add(card(row)));
            }
            counter.setText(messages.format("cards.total", page.total()));
        });
        task.setOnFailed(event -> Ui.error(getScene() == null ? null : getScene().getWindow(),
                messages.get("cards.error"), messages.get("cards.error.text"), task.getException()));
        DB.submit(task);
    }

    private Node card(CrudRow row) {
        VBox card = new VBox();
        card.getStyleClass().add("monument-card");
        card.setMinWidth(300);
        card.setPrefWidth(300);
        card.setMaxWidth(300);
        StackPane preview = new StackPane();
        preview.getStyleClass().add("monument-preview");
        preview.setMinHeight(160);
        preview.getChildren().add(placeholder(row));
        VBox bottom = new VBox(3);
        bottom.getStyleClass().add("monument-card-bottom");
        Label name = new Label(Ui.text(row.get("name")));
        name.getStyleClass().add("monument-card-title");
        name.setWrapText(true);
        Label inventory = new Label(Ui.text(row.get("inventory_no")));
        inventory.getStyleClass().add("monument-card-meta");
        HBox meta = new HBox(6, new Label(Ui.text(row.get("material"))),
                new Label("·"), new Label(Ui.text(row.get("artifact_type"))));
        meta.getStyleClass().add("monument-card-meta");
        bottom.getChildren().addAll(name, inventory, meta);
        card.getChildren().addAll(preview, bottom);
        card.setOnMouseClicked(event -> {
            if (event.getClickCount() == 1) {
                showDetails(row);
            }
        });
        return card;
    }

    private Node placeholder(CrudRow row) {
        VBox box = new VBox(6);
        box.setAlignment(Pos.CENTER);
        box.getStyleClass().add("monument-placeholder");
        box.getChildren().addAll(Ui.icon(FontAwesomeSolid.CUBES, 34),
                new Label(Ui.text(row.get("artifact_type"))));
        return box;
    }

    private void showDetails(CrudRow row) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.initOwner(getScene() == null ? null : getScene().getWindow());
        dialog.setTitle(messages.get("main.nav.artifacts"));
        dialog.getDialogPane().getButtonTypes().add(javafx.scene.control.ButtonType.CLOSE);
        VBox box = new VBox(8);
        box.setPadding(new Insets(8));
        for (Map.Entry<String, Object> entry : row.values().entrySet()) {
            if (entry.getValue() != null && !String.valueOf(entry.getValue()).isBlank()) {
                Label label = new Label(entry.getKey() + ": " + entry.getValue());
                label.setWrapText(true);
                box.getChildren().add(label);
            }
        }
        dialog.getDialogPane().setContent(box);
        dialog.showAndWait();
    }
}
