package de.archaeo.ui;

import de.archaeo.AppContext;
import de.archaeo.domain.dto.CrudRow;
import de.archaeo.domain.meta.EntityType;
import de.archaeo.domain.meta.FieldDef;
import de.archaeo.i18n.Messages;
import de.archaeo.security.AuthSession;
import de.archaeo.service.CrudService;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Карточка артефакта: описание, фотографии и история изменений. */
public final class ArtifactDetailView extends BorderPane {
    private static final ExecutorService DB = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "archaeo-artifact-detail");
        thread.setDaemon(true);
        return thread;
    });

    private final AppContext context;
    private final AuthSession session;
    private final Messages messages;
    private final long artifactId;
    private final CrudService crud;
    private final Runnable onBack;
    private final Consumer<CrudRow> onEdit;
    private final VBox content = new VBox(14);

    public ArtifactDetailView(AppContext context, AuthSession session, Messages messages,
                              long artifactId, Runnable onBack, Consumer<CrudRow> onEdit) {
        this.context = context;
        this.session = session;
        this.messages = messages;
        this.artifactId = artifactId;
        this.onBack = onBack;
        this.onEdit = onEdit;
        this.crud = new CrudService(context.activeDataSource(), context.activeKind(),
                context.auditService(), session, context.syncService(session));
        getStyleClass().add("detail-page");
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("content-scroll");
        setCenter(scroll);
        load();
    }

    private void load() {
        Task<DetailData> task = new Task<>() {
            @Override
            protected DetailData call() {
                CrudRow row = crud.get(EntityType.ARTIFACT, artifactId);
                if (row == null) {
                    return null;
                }
                return new DetailData(row,
                        context.auditService().forEntity("artifact", String.valueOf(artifactId), 100));
            }
        };
        task.setOnSucceeded(event -> {
            DetailData data = task.getValue();
            if (data == null) {
                Label empty = new Label(messages.get("detail.notFound"));
                empty.getStyleClass().add("muted");
                content.getChildren().setAll(empty);
                return;
            }
            render(data);
        });
        task.setOnFailed(event -> Ui.error(window(), messages.get("detail.error"),
                messages.get("detail.error.text"), task.getException()));
        DB.submit(task);
    }

    private void render(DetailData data) {
        CrudRow row = data.row();
        HBox header = new HBox(16);
        header.getStyleClass().add("content-card");
        header.setAlignment(Pos.CENTER_LEFT);
        Button back = Ui.button(messages.get("common.back"), FontAwesomeSolid.ARROW_LEFT, "secondary-button");
        back.setOnAction(event -> onBack.run());
        VBox title = new VBox(4);
        Label name = new Label(Ui.text(row.get("name")));
        name.getStyleClass().add("detail-title");
        Label meta = new Label(Ui.text(row.get("inventory_no")) + " · "
                + Ui.text(row.get("artifact_type")) + " · " + Ui.text(row.get("material")));
        meta.getStyleClass().add("muted");
        title.getChildren().addAll(name, meta);
        header.getChildren().addAll(back, title, Ui.spacer(),
                sourceBadge(row), loadFromApiButton(), editButton(row));
        content.setPadding(new Insets(0));
        content.getChildren().add(header);

        TabPane tabs = new TabPane();
        tabs.getStyleClass().add("detail-tabs");
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabs.getTabs().addAll(
                tab(messages.get("detail.tab.description"), descriptionTab(row)),
                tab(messages.get("detail.tab.photos"), new PhotoGallery(context, session, messages,
                        "artifact", artifactId, text(row.get("image_url")))),
                tab(messages.get("detail.tab.history"), historyTable(data.history()))
        );
        VBox.setVgrow(tabs, Priority.ALWAYS);
        content.getChildren().add(tabs);
    }

    private Button loadFromApiButton() {
        Button load = Ui.button(messages.get("api.button"), FontAwesomeSolid.CLOUD_DOWNLOAD_ALT,
                "secondary-button");
        load.setDisable(!session.can("api.sync"));
        load.setOnAction(event -> {
            ApiCatalogDialog dialog = new ApiCatalogDialog(context, session, messages,
                    EntityType.ARTIFACT, artifactId, this::load);
            Ui.initOwner(dialog, window());
            dialog.showAndWait();
            load();
        });
        return load;
    }

    private Button editButton(CrudRow row) {
        Button edit = Ui.button(messages.get("detail.editInTable"), FontAwesomeSolid.PEN, "primary-button");
        edit.setDisable(!session.can("entity.artifact.update"));
        edit.setOnAction(event -> {
            if (onEdit != null) {
                onEdit.accept(row);
            }
        });
        return edit;
    }

    private Label sourceBadge(CrudRow row) {
        String source = row.get("source_api") != null ? "Wikidata" : "Local";
        Label badge = new Label(source);
        badge.getStyleClass().add("source-badge");
        return badge;
    }

    private Node descriptionTab(CrudRow row) {
        VBox box = new VBox(14);
        box.setPadding(new Insets(18));
        box.getStyleClass().add("content-card");
        GridPane grid = new GridPane();
        grid.setHgap(28);
        grid.setVgap(12);
        int index = 0;
        for (FieldDef field : EntityType.ARTIFACT.formFields()) {
            if (field.column().equals("description") || field.column().equals("image_url")) {
                continue;
            }
            Object value = row.get(field.column());
            if (value == null || String.valueOf(value).isBlank()) {
                continue;
            }
            Label caption = new Label(field.label(messages.isRussian()));
            caption.getStyleClass().add("profile-field-label");
            Label text = new Label(formatValue(field, row));
            text.getStyleClass().add("profile-field-value");
            text.setWrapText(true);
            grid.add(caption, index % 2, (index / 2) * 2);
            grid.add(text, index % 2, (index / 2) * 2 + 1);
            index++;
        }
        box.getChildren().add(grid);
        if (row.get("description") != null) {
            Label heading = new Label(messages.get("detail.description"));
            heading.getStyleClass().add("card-heading");
            Label description = new Label(String.valueOf(row.get("description")));
            description.setWrapText(true);
            description.getStyleClass().add("placeholder-text");
            box.getChildren().addAll(heading, description);
        }
        return box;
    }

    private String formatValue(FieldDef field, CrudRow row) {
        if (field.kind() == de.archaeo.domain.meta.FieldKind.FK) {
            return Ui.text(row.labels().get(field.column()));
        }
        if (field.kind() == de.archaeo.domain.meta.FieldKind.TIMESTAMP) {
            Object value = row.get(field.column());
            if (value == null) {
                return "—";
            }
            try {
                return formatDate(Instant.parse(String.valueOf(value)));
            } catch (RuntimeException e) {
                return String.valueOf(value);
            }
        }
        return row.display(field);
    }

    private Node historyTable(List<de.archaeo.service.AuditService.AuditEntry> entries) {
        TableView<de.archaeo.service.AuditService.AuditEntry> table = new TableView<>();
        table.getStyleClass().add("data-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        javafx.scene.control.TableColumn<de.archaeo.service.AuditService.AuditEntry, String> time =
                new javafx.scene.control.TableColumn<>(messages.get("detail.history.time"));
        time.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                formatDate(data.getValue().ts())));
        javafx.scene.control.TableColumn<de.archaeo.service.AuditService.AuditEntry, String> action =
                new javafx.scene.control.TableColumn<>(messages.get("detail.history.action"));
        action.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                data.getValue().action()));
        javafx.scene.control.TableColumn<de.archaeo.service.AuditService.AuditEntry, String> user =
                new javafx.scene.control.TableColumn<>(messages.get("detail.history.user"));
        user.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                data.getValue().userId() == null ? "—" : String.valueOf(data.getValue().userId())));
        table.getColumns().addAll(time, action, user);
        table.getItems().setAll(entries);
        table.setPlaceholder(new Label(messages.get("detail.empty")));
        table.setPrefHeight(320);
        return table;
    }

    private Tab tab(String title, Node node) {
        return new Tab(title, node);
    }

    private String formatDate(Instant instant) {
        if (instant == null) {
            return "—";
        }
        return DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm", messages.locale())
                .withZone(ZoneId.systemDefault()).format(instant);
    }

    private javafx.stage.Window window() {
        return getScene() == null ? null : getScene().getWindow();
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private record DetailData(CrudRow row,
                              List<de.archaeo.service.AuditService.AuditEntry> history) {
    }
}
