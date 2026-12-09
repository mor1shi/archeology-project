package de.archaeo.ui;

import de.archaeo.AppContext;
import de.archaeo.domain.meta.EntityType;
import de.archaeo.i18n.Messages;
import de.archaeo.security.AuthSession;
import de.archaeo.service.ExportScheduleService;
import de.archaeo.service.ImportExportService;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;

import java.util.List;

/** Мастера импорта и экспорта, шаблоны и расписания. */
public final class ImportExportView extends BorderPane {
    private final AppContext context;
    private final AuthSession session;
    private final Messages messages;
    private final ComboBox<EntityType> entity = new ComboBox<>();
    private final ExportScheduleService schedules;

    public ImportExportView(AppContext context, AuthSession session, Messages messages) {
        this.context = context;
        this.session = session;
        this.messages = messages;
        this.schedules = new ExportScheduleService(context.activeDataSource(), context.activeKind(),
                context.config().dataDir().resolve("exports"), context.auditService());
        VBox content = new VBox(14);
        content.setPadding(new Insets(0));
        content.getChildren().addAll(header(), cards(), schedulesCard());
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("content-scroll");
        setCenter(scroll);
    }

    private Node header() {
        VBox box = new VBox(8);
        box.getStyleClass().add("content-card");
        Label title = new Label(messages.get("io.title"));
        title.getStyleClass().add("page-heading");
        Label hint = new Label(messages.get("io.hint"));
        hint.getStyleClass().add("page-subheading");
        hint.setWrapText(true);
        entity.getItems().setAll(EntityType.crudEntities());
        entity.setValue(EntityType.MONUMENT);
        entity.setCellFactory(view -> new javafx.scene.control.ListCell<>() {
            @Override
            protected void updateItem(EntityType item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? "" : item.title(messages.isRussian()));
            }
        });
        entity.setButtonCell(new javafx.scene.control.ListCell<>() {
            @Override
            protected void updateItem(EntityType item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? "" : item.title(messages.isRussian()));
            }
        });
        Button importButton = Ui.button(messages.get("io.import"), FontAwesomeSolid.FILE_IMPORT, "primary-button");
        importButton.setDisable(!session.can("import"));
        importButton.setOnAction(event -> {
            ImportWizardDialog dialog = new ImportWizardDialog(context, session, messages, entity.getValue());
            Ui.initOwner(dialog, getScene() == null ? null : getScene().getWindow());
            dialog.showAndWait();
        });
        Button exportButton = Ui.button(messages.get("io.export"), FontAwesomeSolid.FILE_EXPORT, "secondary-button");
        exportButton.setDisable(!session.can("export"));
        exportButton.setOnAction(event -> {
            ExportDialog dialog = new ExportDialog(context, session, messages, entity.getValue(), List.of());
            Ui.initOwner(dialog, getScene() == null ? null : getScene().getWindow());
            dialog.showAndWait();
        });
        HBox actions = new HBox(8, new Label(messages.get("io.entity")), entity, importButton, exportButton);
        actions.setAlignment(Pos.CENTER_LEFT);
        box.getChildren().addAll(title, hint, actions);
        return box;
    }

    private Node cards() {
        HBox row = new HBox(12);
        row.getChildren().addAll(
                card(FontAwesomeSolid.FILE_CSV, messages.get("io.csv"), messages.get("io.csv.text")),
                card(FontAwesomeSolid.FILE_EXCEL, messages.get("io.xlsx"), messages.get("io.xlsx.text")),
                card(FontAwesomeSolid.FILE_CODE, messages.get("io.json"), messages.get("io.json.text")),
                card(FontAwesomeSolid.FILE_PDF, messages.get("io.pdf"), messages.get("io.pdf.text"))
        );
        row.getChildren().forEach(node -> HBox.setHgrow(node, javafx.scene.layout.Priority.ALWAYS));
        return row;
    }

    private Node schedulesCard() {
        VBox card = new VBox(10);
        card.getStyleClass().add("content-card");
        javafx.scene.control.TableView<ExportScheduleService.Schedule> table = new javafx.scene.control.TableView<>();
        table.getStyleClass().add("data-table");
        table.setColumnResizePolicy(javafx.scene.control.TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        javafx.scene.control.TableColumn<ExportScheduleService.Schedule, String> name =
                new javafx.scene.control.TableColumn<>(messages.get("io.schedule.name"));
        name.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(data.getValue().name()));
        javafx.scene.control.TableColumn<ExportScheduleService.Schedule, String> type =
                new javafx.scene.control.TableColumn<>(messages.get("io.entity"));
        type.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(data.getValue().entity()));
        javafx.scene.control.TableColumn<ExportScheduleService.Schedule, String> format =
                new javafx.scene.control.TableColumn<>(messages.get("io.export.format"));
        format.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(data.getValue().format()));
        javafx.scene.control.TableColumn<ExportScheduleService.Schedule, String> interval =
                new javafx.scene.control.TableColumn<>(messages.get("io.schedule.interval"));
        interval.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                String.valueOf(data.getValue().intervalMinutes())));
        javafx.scene.control.TableColumn<ExportScheduleService.Schedule, String> next =
                new javafx.scene.control.TableColumn<>(messages.get("io.schedule.next"));
        next.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                Ui.text(data.getValue().nextRunAt())));
        table.getColumns().addAll(name, type, format, interval, next);
        table.setPlaceholder(new Label(messages.get("io.schedule.empty")));
        table.setPrefHeight(170);
        Button create = Ui.button(messages.get("io.schedule.create"), FontAwesomeSolid.CLOCK, "secondary-button");
        create.setDisable(!session.can("export"));
        create.setOnAction(event -> createSchedule(table));
        Button run = Ui.button(messages.get("io.schedule.run"), FontAwesomeSolid.PLAY, "secondary-button");
        run.setOnAction(event -> new Thread(() -> {
            int count = schedules.runDue();
            javafx.application.Platform.runLater(() -> {
                refreshSchedules(table);
                Ui.success(getScene() == null ? null : getScene().getWindow(),
                        messages.get("io.schedule.run"), String.valueOf(count));
            });
        }, "export-schedule").start());
        card.getChildren().addAll(new Label(messages.get("io.schedules")), table,
                new javafx.scene.layout.HBox(8, create, run));
        refreshSchedules(table);
        return card;
    }

    private void refreshSchedules(javafx.scene.control.TableView<ExportScheduleService.Schedule> table) {
        new Thread(() -> {
            var rows = schedules.list();
            javafx.application.Platform.runLater(() -> table.getItems().setAll(rows));
        }, "schedules-read").start();
    }

    private void createSchedule(javafx.scene.control.TableView<ExportScheduleService.Schedule> table) {
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dialog = new javafx.scene.control.Dialog<>();
        Ui.initOwner(dialog, getScene() == null ? null : getScene().getWindow());
        dialog.setTitle(messages.get("io.schedule.create"));
        dialog.getDialogPane().getButtonTypes().addAll(
                javafx.scene.control.ButtonType.OK, javafx.scene.control.ButtonType.CANCEL);
        javafx.scene.control.TextField name = new javafx.scene.control.TextField();
        ComboBox<EntityType> type = new ComboBox<>();
        type.getItems().setAll(EntityType.crudEntities());
        type.setValue(entity.getValue());
        ComboBox<ImportExportService.Format> form = new ComboBox<>();
        form.getItems().addAll(ImportExportService.Format.CSV, ImportExportService.Format.XLSX,
                ImportExportService.Format.JSON, ImportExportService.Format.PDF);
        form.setValue(ImportExportService.Format.CSV);
        javafx.scene.control.TextField interval = new javafx.scene.control.TextField("1440");
        VBox box = new VBox(8,
                new Label(messages.get("io.schedule.name")), name,
                new Label(messages.get("io.entity")), type,
                new Label(messages.get("io.export.format")), form,
                new Label(messages.get("io.schedule.interval")), interval);
        box.setPadding(new Insets(8));
        dialog.getDialogPane().setContent(box);
        dialog.showAndWait().filter(javafx.scene.control.ButtonType.OK::equals).ifPresent(button -> {
            new Thread(() -> {
                schedules.create(name.getText(), type.getValue(), form.getValue(),
                        Integer.parseInt(interval.getText().trim()));
                javafx.application.Platform.runLater(() -> {
                    refreshSchedules(table);
                    Ui.success(getScene() == null ? null : getScene().getWindow(),
                            messages.get("io.schedule.created"), name.getText());
                });
            }, "schedule-create").start();
        });
    }

    private Node card(FontAwesomeSolid icon, String title, String text) {
        VBox card = new VBox(8, Ui.icon(icon, 26), new Label(title), new Label(text));
        card.getStyleClass().add("content-card");
        card.setMaxWidth(Double.MAX_VALUE);
        card.getChildren().get(1).getStyleClass().add("card-heading");
        ((Label) card.getChildren().get(2)).setWrapText(true);
        ((Label) card.getChildren().get(2)).getStyleClass().add("muted");
        return card;
    }
}
