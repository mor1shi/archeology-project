package de.archaeo.ui;

import de.archaeo.AppContext;
import de.archaeo.domain.meta.EntityType;
import de.archaeo.i18n.Messages;
import de.archaeo.security.AuthSession;
import de.archaeo.service.ReportService;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Отчёты и дашборд: графики, агрегаты и экспорт. */
public final class ReportsView extends BorderPane {
    private static final ExecutorService DB = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "archaeo-reports");
        thread.setDaemon(true);
        return thread;
    });

    private final AppContext context;
    private final Messages messages;
    private final ReportService reports;
    private final ComboBox<ReportService.ReportKind> kind = new ComboBox<>();
    private final BarChart<String, Number> chart = new BarChart<>(new CategoryAxis(), new NumberAxis());
    private final TableView<ReportService.ChartPoint> table = new TableView<>();
    private final GridPane stats = new GridPane();
    private final TableView<Map<String, Object>> activity = new TableView<>();
    private ReportService.ReportData current;

    public ReportsView(AppContext context, AuthSession session, Messages messages) {
        this.context = context;
        this.messages = messages;
        this.reports = new ReportService(context.activeDataSource());
        VBox content = new VBox(14);
        content.setPadding(new Insets(0));
        content.getChildren().addAll(statsCard(), reportCard(), activityCard());
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("content-scroll");
        setCenter(scroll);
        buildStats();
        load();
    }

    private Node statsCard() {
        VBox card = new VBox(10);
        card.getStyleClass().add("content-card");
        Label title = new Label(messages.get("reports.dashboard"));
        title.getStyleClass().add("card-heading");
        stats.setHgap(12);
        stats.setVgap(12);
        card.getChildren().addAll(title, stats);
        return card;
    }

    private void buildStats() {
        stats.getChildren().clear();
        Task<Map<String, Long>> task = new Task<>() {
            @Override
            protected Map<String, Long> call() {
                return reports.dashboardCounts();
            }
        };
        task.setOnSucceeded(event -> {
            int index = 0;
            for (Map.Entry<String, Long> entry : task.getValue().entrySet()) {
                VBox box = new VBox(2, new Label(metricLabel(entry.getKey()).toUpperCase()),
                        new Label(String.valueOf(entry.getValue())));
                box.getStyleClass().add("stat-card");
                box.setMaxWidth(Double.MAX_VALUE);
                stats.add(box, index % 4, index / 4);
                GridPane.setHgrow(box, Priority.ALWAYS);
                index++;
            }
        });
        DB.submit(task);
    }

    private String metricLabel(String key) {
        return switch (key) {
            case "audit_log" -> messages.get("admin.logs.audit");
            case "sync_pending" -> messages.get("sync.pending");
            default -> EntityType.crudEntities().stream()
                    .filter(type -> type.table().equals(key))
                    .findFirst().map(type -> type.title(messages.isRussian()))
                    .orElse(key);
        };
    }

    private Node reportCard() {
        VBox card = new VBox(10);
        card.getStyleClass().add("content-card");
        kind.getItems().setAll(ReportService.ReportKind.values());
        kind.setValue(ReportService.ReportKind.MONUMENTS_EPOCH);
        kind.setCellFactory(view -> new javafx.scene.control.ListCell<>() {
            @Override
            protected void updateItem(ReportService.ReportKind item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "" : messages.get(item.titleKey()));
            }
        });
        kind.setButtonCell(new javafx.scene.control.ListCell<>() {
            @Override
            protected void updateItem(ReportService.ReportKind item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "" : messages.get(item.titleKey()));
            }
        });
        kind.setOnAction(event -> loadReport());
        Button pdf = Ui.button(messages.get("reports.pdf"), FontAwesomeSolid.FILE_PDF, "secondary-button");
        pdf.setOnAction(event -> exportPdf());
        Button csv = Ui.button(messages.get("reports.csv"), FontAwesomeSolid.FILE_CSV, "secondary-button");
        csv.setOnAction(event -> exportCsv());
        HBox toolbar = Ui.toolbar(new Label(messages.get("reports.kind")), kind, Ui.spacer(), pdf, csv);
        chart.setPrefHeight(300);
        chart.setLegendVisible(false);
        chart.setAnimated(false);
        table.getStyleClass().add("data-table");
        TableColumn<ReportService.ChartPoint, String> label = new TableColumn<>(messages.get("reports.label"));
        label.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                data.getValue().label()));
        TableColumn<ReportService.ChartPoint, String> value = new TableColumn<>(messages.get("reports.value"));
        value.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                String.valueOf(data.getValue().value())));
        table.getColumns().addAll(label, value);
        table.setPrefHeight(210);
        card.getChildren().addAll(new Label(messages.get("reports.charts")), toolbar, chart, table);
        return card;
    }

    private Node activityCard() {
        VBox card = new VBox(8);
        card.getStyleClass().add("content-card");
        Label title = new Label(messages.get("reports.activity"));
        title.getStyleClass().add("card-heading");
        activity.getStyleClass().add("data-table");
        activity.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        for (String key : java.util.List.of("ts", "user_id", "action", "entity", "entity_id")) {
            TableColumn<Map<String, Object>, String> column = new TableColumn<>(key);
            column.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(
                    Ui.text(data.getValue().get(key))));
            activity.getColumns().add(column);
        }
        activity.setPrefHeight(210);
        card.getChildren().addAll(title, activity);
        return card;
    }

    private void load() {
        loadReport();
        Task<java.util.List<Map<String, Object>>> task = new Task<>() {
            @Override
            protected java.util.List<Map<String, Object>> call() {
                return reports.recentActivity(80);
            }
        };
        task.setOnSucceeded(event -> activity.getItems().setAll(task.getValue()));
        DB.submit(task);
    }

    private void loadReport() {
        Task<ReportService.ReportData> task = new Task<>() {
            @Override
            protected ReportService.ReportData call() {
                return reports.report(kind.getValue());
            }
        };
        task.setOnSucceeded(event -> {
            current = task.getValue();
            table.getItems().setAll(current.points());
            chart.getData().clear();
            XYChart.Series<String, Number> series = new XYChart.Series<>();
            current.points().forEach(point -> series.getData().add(
                    new XYChart.Data<>(point.label(), point.value())));
            chart.getData().add(series);
        });
        task.setOnFailed(event -> Ui.error(window(), messages.get("reports.error"),
                messages.get("reports.error.text"), task.getException()));
        DB.submit(task);
    }

    private void exportPdf() {
        if (current == null) {
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setInitialFileName("report.pdf");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("PDF", "*.pdf"));
        var file = Ui.showSaveDialog(chooser, window());
        if (file == null) {
            return;
        }
        try {
            reports.exportPdf(current, file.toPath(), messages.get(current.kind().titleKey()));
            Ui.success(window(), messages.get("reports.pdf"), file.toString());
        } catch (Exception e) {
            Ui.error(window(), messages.get("reports.error"), messages.get("reports.error.text"), e);
        }
    }

    private void exportCsv() {
        if (current == null) {
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setInitialFileName("report.csv");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV", "*.csv"));
        var file = Ui.showSaveDialog(chooser, window());
        if (file == null) {
            return;
        }
        try {
            reports.exportCsv(current, file.toPath());
            Ui.success(window(), messages.get("reports.csv"), file.toString());
        } catch (Exception e) {
            Ui.error(window(), messages.get("reports.error"), messages.get("reports.error.text"), e);
        }
    }

    private javafx.stage.Window window() {
        return getScene() == null ? null : getScene().getWindow();
    }
}
