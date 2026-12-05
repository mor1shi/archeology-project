package de.archaeo.service;

import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import de.archaeo.domain.meta.EntityType;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Аналитические отчёты и агрегаты для дашборда. */
public final class ReportService {
    private final DataSource dataSource;

    public ReportService(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public Map<String, Long> dashboardCounts() {
        Map<String, Long> result = new LinkedHashMap<>();
        for (EntityType type : EntityType.crudEntities()) {
            result.put(type.table(), count("SELECT COUNT(*) FROM " + type.table()
                    + (type.softDelete() ? " WHERE deleted_at IS NULL" : "")));
        }
        result.put("audit_log", count("SELECT COUNT(*) FROM audit_log"));
        result.put("sync_pending", count("SELECT COUNT(*) FROM sync_queue WHERE status = 'pending'"));
        return result;
    }

    public ReportData report(ReportKind kind) {
        return switch (kind) {
            case MONUMENTS_EPOCH -> aggregate(kind, "SELECT e.name AS label, COUNT(*) AS amount "
                    + "FROM monument m JOIN epoch e ON e.epoch_id = m.epoch_id "
                    + "WHERE m.deleted_at IS NULL GROUP BY e.name ORDER BY amount DESC");
            case MONUMENTS_DISTRICT -> aggregate(kind, "SELECT COALESCE(district, '—') AS label, COUNT(*) AS amount "
                    + "FROM monument WHERE deleted_at IS NULL GROUP BY district ORDER BY amount DESC");
            case EXCAVATIONS_YEAR -> aggregate(kind, "SELECT CAST(year_start AS TEXT) AS label, COUNT(*) AS amount "
                    + "FROM excavation WHERE deleted_at IS NULL GROUP BY year_start ORDER BY year_start");
            case ARTIFACTS_MATERIAL -> aggregate(kind, "SELECT COALESCE(material, '—') AS label, COUNT(*) AS amount "
                    + "FROM artifact WHERE deleted_at IS NULL GROUP BY material ORDER BY amount DESC");
            case RESEARCHER_ACTIVITY -> aggregate(kind, "SELECT r.full_name AS label, COUNT(e.excavation_id) AS amount "
                    + "FROM researcher r LEFT JOIN excavation e ON e.supervisor_id = r.researcher_id "
                    + "AND e.deleted_at IS NULL WHERE r.deleted_at IS NULL GROUP BY r.full_name "
                    + "ORDER BY amount DESC, r.full_name");
        };
    }

    private ReportData aggregate(ReportKind kind, String sql) {
        List<ChartPoint> points = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet rs = statement.executeQuery()) {
            while (rs.next()) {
                points.add(new ChartPoint(rs.getString(1), rs.getLong(2)));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось построить отчёт: " + e.getMessage(), e);
        }
        return new ReportData(kind, points);
    }

    public List<Map<String, Object>> recentActivity(int limit) {
        String sql = "SELECT ts, user_id, action, entity, entity_id FROM audit_log "
                + "ORDER BY ts DESC LIMIT ?";
        List<Map<String, Object>> result = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, Math.max(1, Math.min(limit, 500)));
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("ts", rs.getObject(1));
                    row.put("user_id", rs.getObject(2));
                    row.put("action", rs.getString(3));
                    row.put("entity", rs.getString(4));
                    row.put("entity_id", rs.getString(5));
                    result.add(row);
                }
            }
        } catch (SQLException ignored) {
            // Пустой журнал лучше падения.
        }
        return result;
    }

    public void exportCsv(ReportData data, Path target) throws IOException {
        StringBuilder sb = new StringBuilder("label,value\n");
        for (ChartPoint point : data.points()) {
            sb.append('"').append(point.label().replace("\"", "\"\"")).append("\",")
                    .append(point.value()).append('\n');
        }
        Files.writeString(target, sb.toString(), StandardCharsets.UTF_8);
    }

    public void exportPdf(ReportData data, Path target, String title) throws IOException {
        Document document = new Document(PageSize.A4);
        try {
            PdfWriter.getInstance(document, Files.newOutputStream(target));
            document.open();
            BaseFont baseFont;
            try {
                baseFont = BaseFont.createFont("/usr/share/fonts/TTF/DejaVuSans.ttf",
                        BaseFont.IDENTITY_H, BaseFont.EMBEDDED);
            } catch (Exception e) {
                baseFont = BaseFont.createFont(BaseFont.HELVETICA, BaseFont.WINANSI, BaseFont.NOT_EMBEDDED);
            }
            Font heading = new Font(baseFont, 18, Font.BOLD);
            Font cell = new Font(baseFont, 10);
            document.add(new Paragraph(title, heading));
            document.add(new Paragraph(" "));
            PdfPTable table = new PdfPTable(2);
            table.setWidthPercentage(100);
            table.addCell(new PdfPCell(new Phrase("Категория", cell)));
            table.addCell(new PdfPCell(new Phrase("Количество", cell)));
            for (ChartPoint point : data.points()) {
                table.addCell(new PdfPCell(new Phrase(point.label(), cell)));
                table.addCell(new PdfPCell(new Phrase(String.valueOf(point.value()), cell)));
            }
            document.add(table);
        } catch (Exception e) {
            throw e instanceof IOException io ? io : new IOException(e);
        } finally {
            document.close();
        }
    }

    private long count(String sql) {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet rs = statement.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (SQLException e) {
            return 0;
        }
    }

    public enum ReportKind {
        MONUMENTS_EPOCH("report.monuments.epoch"),
        MONUMENTS_DISTRICT("report.monuments.district"),
        EXCAVATIONS_YEAR("report.excavations.year"),
        ARTIFACTS_MATERIAL("report.artifacts.material"),
        RESEARCHER_ACTIVITY("report.researchers.activity");

        private final String titleKey;

        ReportKind(String titleKey) {
            this.titleKey = titleKey;
        }

        public String titleKey() {
            return titleKey;
        }
    }

    public record ChartPoint(String label, long value) {
    }

    public record ReportData(ReportKind kind, List<ChartPoint> points) {
        public ReportData {
            points = List.copyOf(points);
        }

        public long total() {
            return points.stream().mapToLong(ChartPoint::value).sum();
        }
    }
}
