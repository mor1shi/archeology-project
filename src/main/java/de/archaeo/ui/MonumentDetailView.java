package de.archaeo.ui;

import de.archaeo.AppContext;
import de.archaeo.domain.dto.CrudQuery;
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
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.layout.FlowPane;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.stage.FileChooser;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;

import java.awt.Desktop;
import java.net.URI;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Карточка памятника с вкладками и историей изменений. */
public final class MonumentDetailView extends BorderPane {
    private static final ExecutorService DB = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "archaeo-detail");
        thread.setDaemon(true);
        return thread;
    });

    private final AppContext context;
    private final AuthSession session;
    private final Messages messages;
    private final long monumentId;
    private final CrudService crud;
    private final Runnable onBack;
    private final Consumer<CrudRow> onEdit;
    private final VBox content = new VBox(14);
    private CrudRow monument;
    private TabPane tabs;

    public MonumentDetailView(AppContext context, AuthSession session, Messages messages,
                              long monumentId, Runnable onBack, Consumer<CrudRow> onEdit) {
        this.context = context;
        this.session = session;
        this.messages = messages;
        this.monumentId = monumentId;
        this.onBack = onBack;
        this.onEdit = onEdit;
        this.crud = new CrudService(context.activeDataSource(), context.activeKind(),
                context.auditService(), session, context.syncService(session));
        getStyleClass().add("detail-page");
        setPadding(new Insets(0, 0, 0, 0));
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
                CrudRow row = crud.get(EntityType.MONUMENT, monumentId);
                if (row == null) {
                    return null;
                }
                List<CrudRow> excavations = crud.exportRows(EntityType.EXCAVATION,
                        new CrudQuery("", Map.of("monument_id", String.valueOf(monumentId)),
                                false, 0, 500, "year_start", false), 500);
                List<CrudRow> artifacts = crud.exportRows(EntityType.ARTIFACT,
                        new CrudQuery("", Map.of(), false, 0, 1000, "name", true), 1000);
                List<CrudRow> relatedArtifacts = new ArrayList<>();
                Set<Object> excavationIds = new LinkedHashSet<>();
                excavations.forEach(ex -> excavationIds.add(ex.get("excavation_id")));
                for (CrudRow artifact : artifacts) {
                    if (excavationIds.contains(artifact.get("excavation_id"))) {
                        relatedArtifacts.add(artifact);
                    }
                }
                var history = context.auditService().forEntity("monument", String.valueOf(monumentId), 100);
                return new DetailData(row, excavations, relatedArtifacts, history);
            }
        };
        task.setOnSucceeded(event -> {
            DetailData data = task.getValue();
            if (data == null) {
                showEmpty();
                return;
            }
            monument = data.row();
            render(data);
        });
        task.setOnFailed(event -> Ui.error(getScene() == null ? null : getScene().getWindow(),
                messages.get("detail.error"), messages.get("detail.error.text"), task.getException()));
        DB.submit(task);
    }

    private void showEmpty() {
        VBox empty = new VBox(10, Ui.icon(FontAwesomeSolid.UNLINK, 30),
                new Label(messages.get("detail.notFound")));
        empty.setAlignment(Pos.CENTER);
        empty.getStyleClass().add("empty-state");
        content.getChildren().setAll(empty);
    }

    private void render(DetailData data) {
        content.setPadding(new Insets(0));
        HBox header = new HBox(16);
        header.getStyleClass().add("content-card");
        header.setAlignment(Pos.CENTER_LEFT);
        Button back = Ui.button(messages.get("common.back"), FontAwesomeSolid.ARROW_LEFT, "secondary-button");
        back.setOnAction(event -> onBack.run());
        VBox title = new VBox(4);
        Label name = new Label(Ui.text(data.row().get("name")));
        name.getStyleClass().add("detail-title");
        Label meta = new Label(Ui.text(data.row().labels().get("epoch_id"))
                + " · " + Ui.text(data.row().get("district"))
                + " · " + Ui.text(data.row().get("site_type")));
        meta.getStyleClass().add("muted");
        title.getChildren().addAll(name, meta);
        Button enrich = Ui.button(messages.get("detail.enrich"), FontAwesomeSolid.GLOBE,
                "secondary-button");
        enrich.setDisable(!session.can("api.sync"));
        enrich.setOnAction(event -> {
            EnrichmentDialog dialog = new EnrichmentDialog(context, session, messages, monumentId,
                    Ui.text(data.row().get("name")));
            dialog.initOwner(getScene() == null ? null : getScene().getWindow());
            dialog.showAndWait();
            load();
        });
        header.getChildren().addAll(back, title, Ui.spacer(), sourceBadge(data.row()), enrich,
                editButton(data.row()));
        content.getChildren().add(header);

        tabs = new TabPane();
        tabs.getStyleClass().add("detail-tabs");
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabs.getTabs().addAll(
                tab(messages.get("detail.tab.description"), descriptionTab(data.row())),
                tab(messages.get("detail.tab.excavations"), rowsTable(EntityType.EXCAVATION, data.excavations())),
                tab(messages.get("detail.tab.artifacts"), rowsTable(EntityType.ARTIFACT, data.artifacts())),
                tab(messages.get("detail.tab.map"), mapTab(data.row())),
                tab(messages.get("detail.tab.photos"), photosTab(data.row())),
                tab(messages.get("detail.tab.history"), historyTable(data.history()))
        );
        VBox.setVgrow(tabs, Priority.ALWAYS);
        content.getChildren().add(tabs);
    }

    private Button editButton(CrudRow row) {
        Button edit = Ui.button(messages.get("detail.editInTable"), FontAwesomeSolid.PEN, "primary-button");
        edit.setDisable(!session.can("entity.monument.update"));
        edit.setOnAction(event -> {
            if (onEdit != null) {
                onEdit.accept(row);
            }
        });
        return edit;
    }

    private Label sourceBadge(CrudRow row) {
        String source = row.get("wikidata_id") != null ? "Wikidata"
                : row.get("osm_id") != null ? "OSM" : "Local";
        Label badge = new Label(source);
        badge.getStyleClass().add("source-badge");
        return badge;
    }

    private Node photosTab(CrudRow row) {
        long id = ((Number) row.get("monument_id")).longValue();
        de.archaeo.service.PhotoService photos = context.photoService(session);
        VBox box = new VBox(12);
        box.setPadding(new Insets(18));
        box.getStyleClass().add("content-card");
        FlowPane grid = new FlowPane(12, 12);
        Label empty = new Label(messages.get("photo.empty"));
        empty.getStyleClass().add("muted");
        Runnable[] reload = new Runnable[1];
        reload[0] = () -> {
            grid.getChildren().clear();
            List<de.archaeo.service.PhotoService.Photo> list = photos.list("monument", id);
            if (list.isEmpty()) {
                grid.getChildren().add(empty);
            }
            for (de.archaeo.service.PhotoService.Photo photo : list) {
                VBox cell = new VBox(4);
                ImageView view = new ImageView();
                view.setFitWidth(170);
                view.setFitHeight(110);
                view.setPreserveRatio(true);
                try {
                    view.setImage(new Image(Path.of(photo.thumbPath()).toUri().toString(), true));
                } catch (RuntimeException ignored) {
                    // Битое превью не должно ломать вкладку.
                }
                Label caption = new Label(photo.caption() == null || photo.caption().isBlank()
                        ? photo.filePath().substring(photo.filePath().lastIndexOf('/') + 1)
                        : photo.caption());
                caption.getStyleClass().add("muted");
                if (photo.cover()) {
                    caption.setText("★ " + caption.getText());
                }
                cell.getChildren().addAll(view, caption);
                cell.setOnMouseClicked(event -> {
                    if (event.getButton() == javafx.scene.input.MouseButton.PRIMARY) {
                        Ui.previewImage(getScene() == null ? null : getScene().getWindow(),
                                photo.filePath(), messages);
                    }
                });
                ContextMenu menu = new ContextMenu();
                MenuItem cover = new MenuItem(messages.get("photo.cover"));
                cover.setOnAction(event -> {
                    photos.setCover(photo.id());
                    reload[0].run();
                });
                MenuItem remove = new MenuItem(messages.get("photo.delete"));
                remove.setOnAction(event -> {
                    photos.delete(photo.id());
                    reload[0].run();
                });
                menu.getItems().addAll(cover, remove);
                cell.setOnContextMenuRequested(event -> menu.show(cell, event.getScreenX(), event.getScreenY()));
                grid.getChildren().add(cell);
            }
        };
        Button add = Ui.button(messages.get("photo.add"), FontAwesomeSolid.CAMERA, "secondary-button");
        add.setOnAction(event -> {
            FileChooser chooser = new FileChooser();
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(
                    "JPG / PNG / WebP", "*.jpg", "*.jpeg", "*.png", "*.webp"));
            List<java.io.File> files = chooser.showOpenMultipleDialog(
                    getScene() == null ? null : getScene().getWindow());
            if (files != null) {
                upload(photos, "monument", id, files);
                reload[0].run();
            }
        });
        Button addFromClipboard = Ui.button(messages.get("photo.clipboard"),
                FontAwesomeSolid.PASTE, "secondary-button");
        addFromClipboard.setOnAction(event -> {
            javafx.scene.image.Image image = javafx.scene.input.Clipboard.getSystemClipboard().getImage();
            if (image == null) {
                return;
            }
            try {
                Path temp = java.nio.file.Files.createTempFile("archaeo-clip-", ".png");
                java.awt.image.BufferedImage buffered = javafx.embed.swing.SwingFXUtils.fromFXImage(image, null);
                javax.imageio.ImageIO.write(buffered, "png", temp.toFile());
                upload(photos, "monument", id, List.of(temp.toFile()));
                java.nio.file.Files.deleteIfExists(temp);
                reload[0].run();
            } catch (java.io.IOException e) {
                Ui.error(getScene() == null ? null : getScene().getWindow(),
                        messages.get("photo.add"), e.getMessage(), e);
            }
        });
        box.getChildren().addAll(new HBox(8, add, addFromClipboard), grid);
        box.setOnDragOver(event -> {
            if (event.getDragboard().hasFiles()) {
                event.acceptTransferModes(javafx.scene.input.TransferMode.COPY);
            }
            event.consume();
        });
        box.setOnDragDropped(event -> {
            if (event.getDragboard().hasFiles()) {
                upload(photos, "monument", id, event.getDragboard().getFiles());
                reload[0].run();
                event.setDropCompleted(true);
            }
            event.consume();
        });
        reload[0].run();
        return box;
    }

    private void upload(de.archaeo.service.PhotoService photos, String entity, long id,
                        List<java.io.File> files) {
        for (java.io.File file : files) {
            try {
                photos.add(entity, id, file.toPath(), null);
            } catch (RuntimeException e) {
                Ui.error(getScene() == null ? null : getScene().getWindow(),
                        messages.get("photo.add"), e.getMessage(), e);
            }
        }
    }

    private Tab tab(String title, Node node) {
        Tab tab = new Tab(title, node);
        return tab;
    }

    private Node descriptionTab(CrudRow row) {
        VBox box = new VBox(14);
        box.setPadding(new Insets(18));
        box.getStyleClass().add("content-card");
        GridPane grid = new GridPane();
        grid.setHgap(28);
        grid.setVgap(12);
        int rowIndex = 0;
        for (FieldDef field : EntityType.MONUMENT.formFields()) {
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
            grid.add(caption, rowIndex % 2, (rowIndex / 2) * 2);
            grid.add(text, rowIndex % 2, (rowIndex / 2) * 2 + 1);
            rowIndex++;
        }
        box.getChildren().add(grid);
        if (row.get("description") != null) {
            Label title = new Label(messages.get("detail.description"));
            title.getStyleClass().add("card-heading");
            Label description = new Label(String.valueOf(row.get("description")));
            description.setWrapText(true);
            description.getStyleClass().add("placeholder-text");
            box.getChildren().addAll(title, description);
        }
        return box;
    }

    private String formatValue(FieldDef field, CrudRow row) {
        if (field.kind() == de.archaeo.domain.meta.FieldKind.FK) {
            return Ui.text(row.labels().get(field.column()));
        }
        if (field.kind() == de.archaeo.domain.meta.FieldKind.BOOLEAN) {
            Object value = row.get(field.column());
            boolean yes = value instanceof Boolean bool ? bool
                    : "1".equals(String.valueOf(value)) || "true".equalsIgnoreCase(String.valueOf(value));
            return messages.get(yes ? "common.yes" : "common.no");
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

    private Node rowsTable(EntityType type, List<CrudRow> rows) {
        TableView<CrudRow> table = new TableView<>();
        table.getStyleClass().add("data-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        for (FieldDef field : type.tableFields()) {
            javafx.scene.control.TableColumn<CrudRow, String> column =
                    new javafx.scene.control.TableColumn<>(field.label(messages.isRussian()));
            column.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                    data.getValue().display(field)));
            column.setPrefWidth(field.width());
            table.getColumns().add(column);
        }
        table.getItems().setAll(rows);
        table.setPlaceholder(new Label(messages.get("detail.empty")));
        table.setPrefHeight(320);
        return table;
    }

    private Node mapTab(CrudRow row) {
        VBox box = new VBox(12);
        box.setPadding(new Insets(18));
        box.getStyleClass().add("content-card");
        double lat = number(row.get("latitude"));
        double lon = number(row.get("longitude"));
        Label coords = new Label(String.format(java.util.Locale.ROOT, "%.6f, %.6f", lat, lon));
        coords.getStyleClass().add("detail-coordinates");
        if (lat == 0 && lon == 0) {
            box.getChildren().add(new Label(messages.get("detail.noCoordinates")));
            return box;
        }
        de.archaeo.ui.map.StaticMapCanvas map = new de.archaeo.ui.map.StaticMapCanvas();
        map.setHeight(420);
        map.widthProperty().bind(javafx.beans.binding.Bindings.min(1800, box.widthProperty().subtract(36)));
        map.setMarkers(List.of(new de.archaeo.ui.map.MapMarker(monumentId,
                Ui.text(row.get("name")), lat, lon,
                Ui.text(row.get("site_type")), "", Ui.text(row.get("district")))));
        map.setSelectedId(monumentId);
        Button external = Ui.button(messages.get("detail.openOsm"), FontAwesomeSolid.EXTERNAL_LINK_ALT,
                "secondary-button");
        external.setOnAction(event -> openOsm(lat, lon));
        box.getChildren().addAll(coords, map, external);
        return box;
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

    private String formatDate(Instant instant) {
        if (instant == null) {
            return "—";
        }
        return DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm", messages.locale())
                .withZone(ZoneId.systemDefault()).format(instant);
    }

    private static double number(Object value) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        try {
            return value == null ? 0 : Double.parseDouble(value.toString());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private void openOsm(double lat, double lon) {
        try {
            Desktop.getDesktop().browse(URI.create("https://www.openstreetmap.org/?mlat="
                    + lat + "&mlon=" + lon + "#map=15/" + lat + "/" + lon));
        } catch (Exception e) {
            Ui.error(getScene() == null ? null : getScene().getWindow(),
                    messages.get("detail.error"), messages.get("detail.openOsm.error"), e);
        }
    }

    private record DetailData(CrudRow row, List<CrudRow> excavations, List<CrudRow> artifacts,
                              List<de.archaeo.service.AuditService.AuditEntry> history) {
    }
}
