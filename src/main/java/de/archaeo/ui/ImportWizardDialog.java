package de.archaeo.ui;

import de.archaeo.AppContext;
import de.archaeo.domain.meta.EntityType;
import de.archaeo.domain.meta.FieldDef;
import de.archaeo.i18n.Messages;
import de.archaeo.security.AuthSession;
import de.archaeo.service.ImportExportService;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Мастер импорта из пяти шагов с предпросмотром и откатом. */
public final class ImportWizardDialog extends Dialog<ImportExportService.ImportReport> {
    private static final ExecutorService WORK = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "archaeo-import");
        thread.setDaemon(true);
        return thread;
    });

    private final AppContext context;
    private final AuthSession session;
    private final Messages messages;
    private final EntityType type;
    private final ImportExportService service;
    private final VBox content = new VBox(12);
    private final Button back = Ui.button("‹", null, "secondary-button");
    private final Button next = Ui.button("›", null, "primary-button");
    private final Label stepLabel = new Label();
    private final AtomicBoolean cancelRequested = new AtomicBoolean();
    private int step;
    private Path file;
    private ImportExportService.Format format = ImportExportService.Format.CSV;
    private Charset charset = StandardCharsets.UTF_8;
    private char delimiter = ',';
    private ImportExportService.TableData data;
    private ImportExportService.DuplicateMode duplicateMode = ImportExportService.DuplicateMode.SKIP;
    private final Map<String, ComboBox<FieldDef>> mapping = new LinkedHashMap<>();
    private ImportExportService.ImportReport report;

    public ImportWizardDialog(AppContext context, AuthSession session, Messages messages, EntityType type) {
        this.context = context;
        this.session = session;
        this.messages = messages;
        this.type = type;
        this.service = new ImportExportService(context.activeDataSource(), context.activeKind());
        setTitle(messages.get("io.import.title") + " — " + type.title(messages.isRussian()));
        ButtonType close = new ButtonType(messages.get("common.close"),
                javafx.scene.control.ButtonBar.ButtonData.CANCEL_CLOSE);
        getDialogPane().getButtonTypes().add(close);
        content.setPadding(new Insets(8));
        content.setPrefWidth(680);
        getDialogPane().setContent(content);
        back.setOnAction(event -> {
            if (step > 0) {
                step--;
                render();
            }
        });
        next.setOnAction(event -> next());
        setOnShowing(event -> render());
        setResultConverter(button -> button == close ? report : null);
    }

    private void render() {
        content.getChildren().clear();
        stepLabel.setText(messages.format("io.import.step", step + 1, 5));
        stepLabel.getStyleClass().add("card-heading");
        content.getChildren().add(stepLabel);
        switch (step) {
            case 0 -> renderFile();
            case 1 -> renderOptions();
            case 2 -> renderMapping();
            case 3 -> renderPreview();
            default -> renderImport();
        }
        HBox buttons = new HBox(8, back, Ui.spacer(), next);
        buttons.setAlignment(Pos.CENTER_RIGHT);
        back.setDisable(step == 0 || step == 4);
        next.setDisable(step == 4);
        next.setText(step == 3 ? messages.get("io.import.run") : messages.get("io.next"));
        content.getChildren().add(buttons);
    }

    private void renderFile() {
        Label hint = new Label(messages.get("io.import.fileHint"));
        hint.setWrapText(true);
        Label path = new Label(file == null ? messages.get("io.import.noFile") : file.toString());
        path.getStyleClass().add("muted");
        Button choose = Ui.button(messages.get("io.chooseFile"), org.kordamp.ikonli.fontawesome5.FontAwesomeSolid.FOLDER_OPEN,
                "secondary-button");
        choose.setOnAction(event -> {
            FileChooser chooser = new FileChooser();
            chooser.setTitle(messages.get("io.chooseFile"));
            chooser.getExtensionFilters().addAll(
                    new FileChooser.ExtensionFilter("CSV / Excel / JSON / SQL", "*.csv", "*.xlsx", "*.json", "*.sql"),
                    new FileChooser.ExtensionFilter("*.*", "*.*"));
            File selected = Ui.showOpenDialog(chooser, getOwner());
            if (selected != null) {
                file = selected.toPath();
                format = detect(selected.getName());
                path.setText(file.toString());
            }
        });
        content.getChildren().addAll(hint, new HBox(10, choose, path));
    }

    private ImportExportService.Format detect(String name) {
        String lower = name.toLowerCase(java.util.Locale.ROOT);
        if (lower.endsWith(".xlsx")) {
            return ImportExportService.Format.XLSX;
        }
        if (lower.endsWith(".json")) {
            return ImportExportService.Format.JSON;
        }
        if (lower.endsWith(".sql")) {
            return ImportExportService.Format.SQL;
        }
        return ImportExportService.Format.CSV;
    }

    private void renderOptions() {
        ComboBox<String> encoding = new ComboBox<>();
        encoding.getItems().addAll("UTF-8", "Windows-1251", "ISO-8859-1");
        encoding.setValue(charset.name());
        ComboBox<String> delimiterCombo = new ComboBox<>();
        delimiterCombo.getItems().addAll(",", ";", "TAB");
        delimiterCombo.setValue(delimiter == ';' ? ";" : delimiter == '\t' ? "TAB" : ",");
        ComboBox<ImportExportService.Format> formatCombo = new ComboBox<>();
        formatCombo.getItems().addAll(ImportExportService.Format.values());
        formatCombo.setValue(format);
        ComboBox<ImportExportService.DuplicateMode> duplicates = new ComboBox<>();
        duplicates.getItems().addAll(ImportExportService.DuplicateMode.values());
        duplicates.setValue(ImportExportService.DuplicateMode.SKIP);
        duplicates.setConverter(new javafx.util.StringConverter<>() {
            @Override
            public String toString(ImportExportService.DuplicateMode mode) {
                return mode == null ? "" : messages.get("io.import.mode." + mode.name());
            }

            @Override
            public ImportExportService.DuplicateMode fromString(String string) {
                return null;
            }
        });
        content.getChildren().addAll(
                new Label(messages.get("io.import.encoding")), encoding,
                new Label(messages.get("io.import.delimiter")), delimiterCombo,
                new Label(messages.get("io.import.format")), formatCombo,
                new Label(messages.get("io.import.duplicates")), duplicates);
        next.setOnAction(event -> {
            charset = Charset.forName(encoding.getValue());
            delimiter = delimiterCombo.getValue().equals("TAB") ? '\t' : delimiterCombo.getValue().charAt(0);
            format = formatCombo.getValue();
            duplicateMode = duplicates.getValue();
            loadFile(duplicates.getValue());
        });
    }

    private void loadFile(ImportExportService.DuplicateMode duplicateMode) {
        if (file == null) {
            Ui.warning(getOwner(), messages.get("io.import.title"),
                    messages.get("io.import.noFile"));
            return;
        }
        next.setDisable(true);
        Task<ImportExportService.TableData> task = new Task<>() {
            @Override
            protected ImportExportService.TableData call() throws Exception {
                return service.read(file, format, charset, delimiter);
            }
        };
        task.setOnSucceeded(event -> {
            data = task.getValue();
            next.setDisable(false);
            step = format == ImportExportService.Format.SQL ? 4 : 2;
            render();
        });
        task.setOnFailed(event -> {
            next.setDisable(false);
            Ui.error(getOwner(), messages.get("io.import.title"),
                    messages.get("io.import.readError"), task.getException());
        });
        WORK.submit(task);
    }

    private void renderMapping() {
        Label hint = new Label(messages.get("io.import.mappingHint"));
        hint.setWrapText(true);
        VBox rows = new VBox(5);
        Map<String, String> auto = service.autoMap(data, type, messages.isRussian());
        for (String header : data.headers()) {
            ComboBox<FieldDef> combo = new ComboBox<>();
            combo.getItems().add(null);
            combo.getItems().addAll(type.formFields());
            combo.setCellFactory(view -> new javafx.scene.control.ListCell<>() {
                @Override
                protected void updateItem(FieldDef item, boolean empty) {
                    super.updateItem(item, empty);
                    setText(empty ? "" : item == null ? "—" : item.label(messages.isRussian()));
                }
            });
            combo.setButtonCell(new javafx.scene.control.ListCell<>() {
                @Override
                protected void updateItem(FieldDef item, boolean empty) {
                    super.updateItem(item, empty);
                    setText(empty ? "" : item == null ? "—" : item.label(messages.isRussian()));
                }
            });
            String mapped = auto.get(header);
            if (mapped != null) {
                type.formFields().stream().filter(field -> field.column().equals(mapped))
                        .findFirst().ifPresent(combo::setValue);
            }
            combo.setPrefWidth(260);
            mapping.put(header, combo);
            Label label = new Label(header);
            label.setPrefWidth(230);
            rows.getChildren().add(new HBox(10, label, combo));
        }
        ScrollPane scroll = new ScrollPane(rows);
        scroll.setFitToWidth(true);
        scroll.setPrefHeight(330);
        content.getChildren().addAll(hint, scroll);
        next.setOnAction(event -> {
            step = 3;
            render();
        });
    }

    private void renderPreview() {
        Label hint = new Label(messages.get("io.import.previewHint"));
        hint.setWrapText(true);
        TableView<Map<String, String>> table = new TableView<>();
        for (String header : data.headers()) {
            javafx.scene.control.TableColumn<Map<String, String>, String> column =
                    new javafx.scene.control.TableColumn<>(header);
            column.setCellValueFactory(cell -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                    cell.getValue().get(header)));
            column.setPrefWidth(140);
            table.getColumns().add(column);
        }
        table.getItems().setAll(data.rows().stream().limit(15).toList());
        table.setPrefHeight(300);
        long mapped = mapping.values().stream().filter(combo -> combo.getValue() != null).count();
        Label stats = new Label(messages.format("io.import.stats", data.rows().size(), mapped));
        stats.getStyleClass().add("muted");
        content.getChildren().addAll(hint, stats, table);
        next.setOnAction(event -> {
            step = 4;
            render();
            runImport();
        });
    }

    private void renderImport() {
        ProgressBar progress = new ProgressBar(0);
        progress.setMaxWidth(Double.MAX_VALUE);
        Label status = new Label(messages.get("io.import.running"));
        Button cancel = Ui.button(messages.get("common.cancel"), null, "secondary-button");
        cancel.setOnAction(event -> cancelRequested.set(true));
        content.getChildren().addAll(status, progress, cancel);
        content.getProperties().put("progress", progress);
        content.getProperties().put("status", status);
    }

    private void runImport() {
        if (format == ImportExportService.Format.SQL) {
            if (!"admin".equals(session.roleCode())) {
                Ui.error(getOwner(), messages.get("io.import.title"),
                        messages.get("io.import.sqlAdmin"), null);
                step = 0;
                render();
                return;
            }
            Task<Void> task = new Task<>() {
                @Override
                protected Void call() throws Exception {
                    service.importSql(java.nio.file.Files.readString(file, charset));
                    return null;
                }
            };
            task.setOnSucceeded(event -> {
                report = new ImportExportService.ImportReport(1, 1, 0, List.of(), false);
                setResult(report);
                close();
                Ui.success(getOwner(), messages.get("io.import.done"), "");
            });
            task.setOnFailed(event -> showFailure(task.getException()));
            WORK.submit(task);
            return;
        }
        Map<String, String> mappingValues = new LinkedHashMap<>();
        mapping.forEach((header, combo) -> {
            if (combo.getValue() != null) {
                mappingValues.put(header, combo.getValue().column());
            }
        });
        ProgressBar progress = (ProgressBar) content.getProperties().get("progress");
        Label status = (Label) content.getProperties().get("status");
        Task<ImportExportService.ImportReport> task = new Task<>() {
            @Override
            protected ImportExportService.ImportReport call() {
                return service.importRows(type, data, mappingValues, duplicateMode,
                        (current, total) -> Platform.runLater(() -> {
                            progress.setProgress(total == 0 ? 0 : (double) current / total);
                            status.setText(messages.format("io.import.progress", current, total));
                        }),
                        cancelRequested::get);
            }
        };
        task.setOnSucceeded(event -> {
            report = task.getValue();
            setResult(report);
            close();
            String text = messages.format("io.import.result", report.imported(), report.skipped(),
                    report.errors().size());
            if (report.errors().isEmpty()) {
                Ui.success(getOwner(), messages.get("io.import.done"), text);
            } else {
                Ui.warning(getOwner(), messages.get("io.import.done"), text
                        + "\n" + report.errors().get(0).message());
            }
        });
        task.setOnFailed(event -> showFailure(task.getException()));
        WORK.submit(task);
    }

    private void showFailure(Throwable error) {
        Ui.error(getOwner(), messages.get("io.import.title"),
                messages.get("io.import.failed"), error);
        step = 0;
        render();
    }

    private void next() {
        if (step == 0) {
            if (file == null) {
                Ui.warning(getOwner(), messages.get("io.import.title"),
                        messages.get("io.import.noFile"));
                return;
            }
            step = 1;
            render();
        }
    }
}
