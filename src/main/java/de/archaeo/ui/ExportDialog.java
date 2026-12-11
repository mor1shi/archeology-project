package de.archaeo.ui;

import de.archaeo.AppContext;
import de.archaeo.domain.dto.CrudQuery;
import de.archaeo.domain.dto.CrudRow;
import de.archaeo.domain.meta.EntityType;
import de.archaeo.domain.meta.FieldDef;
import de.archaeo.i18n.Messages;
import de.archaeo.security.AuthSession;
import de.archaeo.service.CrudService;
import de.archaeo.service.ImportExportService;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Экспорт выбранных колонок в CSV/XLSX/JSON/PDF с фоновой задачей. */
public final class ExportDialog extends Dialog<Void> {
    private static final ExecutorService WORK = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "archaeo-export");
        thread.setDaemon(true);
        return thread;
    });

    private final AppContext context;
    private final AuthSession session;
    private final Messages messages;
    private final EntityType type;
    private final CrudService crud;
    private final ImportExportService service;
    private final List<CrudRow> selectedRows;
    private final ComboBox<ImportExportService.Format> format = new ComboBox<>();
    private final FlowPane columns = new FlowPane(12, 6);
    private final List<CheckBox> columnChecks = new ArrayList<>();
    private final ProgressBar progress = new ProgressBar(0);
    private final Label status = new Label();
    private java.nio.file.Path target;
    private final Label targetLabel = new Label();
    private final ComboBox<String> encoding = new ComboBox<>();
    private final ComboBox<String> delimiter = new ComboBox<>();

    public ExportDialog(AppContext context, AuthSession session, Messages messages, EntityType type,
                        List<CrudRow> selectedRows) {
        this.context = context;
        this.session = session;
        this.messages = messages;
        this.type = type;
        this.selectedRows = selectedRows == null ? List.of() : List.copyOf(selectedRows);
        this.crud = new CrudService(context.activeDataSource(), context.activeKind(),
                context.auditService(), session, context.syncService(session));
        this.service = new ImportExportService(context.activeDataSource(), context.activeKind());
        setTitle(messages.get("io.export.title"));
        ButtonType cancel = new ButtonType(messages.get("common.cancel"),
                javafx.scene.control.ButtonBar.ButtonData.CANCEL_CLOSE);
        ButtonType ok = new ButtonType(messages.get("common.ok"),
                javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        getDialogPane().getButtonTypes().addAll(cancel, ok);
        VBox content = new VBox(10);
        content.setPadding(new Insets(8));
        content.setPrefWidth(620);
        format.getItems().addAll(ImportExportService.Format.CSV, ImportExportService.Format.XLSX,
                ImportExportService.Format.JSON, ImportExportService.Format.PDF);
        format.setValue(ImportExportService.Format.CSV);
        encoding.getItems().addAll("UTF-8", "Windows-1251");
        encoding.setValue("UTF-8");
        delimiter.getItems().addAll(",", ";", "TAB");
        delimiter.setValue(",");
        for (FieldDef field : type.tableFields()) {
            CheckBox check = new CheckBox(field.label(messages.isRussian()));
            check.setSelected(true);
            columnChecks.add(check);
            columns.getChildren().add(check);
        }
        Button choose = Ui.button(messages.get("io.chooseTarget"),
                org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.FOLDER_OPEN, "secondary-button");
        choose.setOnAction(event -> chooseTarget());
        Label count = new Label(selectedRows.isEmpty()
                ? messages.get("io.export.allRows")
                : messages.format("io.export.rows", selectedRows.size()));
        count.getStyleClass().add("muted");
        content.getChildren().addAll(
                new Label(messages.get("io.export.format")), format,
                new Label(messages.get("io.export.columns")), columns,
                new Label(messages.get("io.export.encoding")), encoding,
                new Label(messages.get("io.export.delimiter")), delimiter,
                new HBox(10, choose, targetLabel),
                count, status, progress);
        getDialogPane().setContent(content);
        setResultConverter(button -> button == ok ? runExport() : null);
    }

    private Void runExport() {
        Window owner = getDialogPane().getScene() == null
                ? getOwner() : getDialogPane().getScene().getWindow();
        if (target == null) {
            Ui.warning(owner, messages.get("io.export.title"), messages.get("io.export.noTarget"));
            return null;
        }
        List<FieldDef> selectedColumns = new ArrayList<>();
        for (int i = 0; i < columnChecks.size(); i++) {
            if (columnChecks.get(i).isSelected()) {
                selectedColumns.add(type.tableFields().get(i));
            }
        }
        if (selectedColumns.isEmpty()) {
            Ui.warning(owner, messages.get("io.export.title"), messages.get("io.export.noColumns"));
            return null;
        }
        final Path exportTarget = target;
        final ImportExportService.Format exportFormat = format.getValue();
        final java.nio.charset.Charset exportCharset = java.nio.charset.Charset.forName(encoding.getValue());
        final char exportDelimiter = delimiter.getValue().equals("TAB")
                ? '\t' : delimiter.getValue().charAt(0);
        final List<FieldDef> columns = List.copyOf(selectedColumns);
        status.setText(messages.get("io.export.running"));
        Task<Void> task = new Task<>() {
            @Override
            protected Void call() throws Exception {
                List<CrudRow> rows = selectedRows.isEmpty()
                        ? crud.exportRows(type, CrudQuery.firstPage(), 100_000)
                        : selectedRows;
                service.export(type, rows, columns, exportFormat, exportTarget,
                        exportCharset, exportDelimiter, type.title(messages.isRussian()));
                return null;
            }
        };
        task.setOnSucceeded(event -> Ui.success(owner, messages.get("io.export.done"),
                exportTarget.toString()));
        task.setOnFailed(event -> Ui.error(owner,
                messages.get("io.export.title"), messages.get("io.export.failed"), task.getException()));
        WORK.submit(task);
        return null;
    }

    private void chooseTarget() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(messages.get("io.chooseTarget"));
        String extension = switch (format.getValue()) {
            case XLSX -> ".xlsx";
            case JSON -> ".json";
            case PDF -> ".pdf";
            default -> ".csv";
        };
        chooser.setInitialFileName(type.table() + extension);
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("*" + extension, "*" + extension));
        File file = Ui.showSaveDialog(chooser, getOwner());
        if (file != null) {
            target = file.toPath();
            targetLabel.setText(target.toString());
        }
    }
}
