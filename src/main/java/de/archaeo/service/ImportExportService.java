package de.archaeo.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import de.archaeo.db.DatabaseKind;
import de.archaeo.db.SqlScript;
import de.archaeo.domain.dto.CrudRow;
import de.archaeo.domain.meta.EntityType;
import de.archaeo.domain.meta.FieldDef;
import de.archaeo.domain.meta.FieldKind;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;
import org.apache.commons.csv.CSVRecord;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import javax.sql.DataSource;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Импорт CSV/XLSX/JSON/SQL и экспорт CSV/XLSX/JSON/PDF.
 *
 * <p>Импорт выполняется в одной транзакции; ошибка в режиме ERROR откатывает
 * весь набор. Для больших файлов прогресс сообщается через callback, а
 * UI-задача может быть отменена. CSV-экспорт защищён от формул Excel.</p>
 */
public final class ImportExportService {
    private static final ObjectMapper JSON = new ObjectMapper();

    private final DataSource dataSource;
    private final DatabaseKind kind;

    public ImportExportService(DataSource dataSource, DatabaseKind kind) {
        this.dataSource = dataSource;
        this.kind = kind;
    }

    public TableData read(Path file, Format format, Charset charset, char delimiter) throws IOException {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        if (format == null) {
            format = name.endsWith(".xlsx") ? Format.XLSX
                    : name.endsWith(".json") ? Format.JSON
                    : name.endsWith(".sql") ? Format.SQL : Format.CSV;
        }
        return switch (format) {
            case CSV -> readCsv(file, charset, delimiter);
            case XLSX -> readXlsx(file);
            case JSON -> readJson(file, charset);
            case SQL -> new TableData(List.of("sql"), List.of(Map.of("sql", Files.readString(file, charset))), List.of());
            case PDF -> throw new IOException("PDF не поддерживается для импорта");
        };
    }

    private TableData readCsv(Path file, Charset charset, char delimiter) throws IOException {
        CSVFormat format = CSVFormat.DEFAULT.builder()
                .setDelimiter(delimiter)
                .setHeader()
                .setSkipHeaderRecord(true)
                .setIgnoreEmptyLines(true)
                .setTrim(true)
                .build();
        try (InputStream in = Files.newInputStream(file);
             CSVParser parser = CSVParser.parse(in, charset, format)) {
            List<String> headers = new ArrayList<>(parser.getHeaderNames());
            List<Map<String, String>> rows = new ArrayList<>();
            List<RowError> errors = new ArrayList<>();
            long line = 1;
            for (CSVRecord record : parser) {
                line++;
                Map<String, String> values = new LinkedHashMap<>();
                for (String header : headers) {
                    values.put(header, record.isSet(header) ? record.get(header) : "");
                }
                rows.add(values);
                if (rows.size() > 100_000) {
                    errors.add(new RowError(line, "", "Файл больше 100 000 строк; импорт остановлен"));
                    break;
                }
            }
            return new TableData(headers, rows, errors);
        }
    }

    private TableData readXlsx(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file);
             Workbook workbook = WorkbookFactory.create(in)) {
            Sheet sheet = workbook.getSheetAt(0);
            DataFormatter formatter = new DataFormatter();
            List<String> headers = new ArrayList<>();
            List<Map<String, String>> rows = new ArrayList<>();
            if (sheet.getPhysicalNumberOfRows() == 0) {
                return new TableData(headers, rows, List.of());
            }
            Row headerRow = sheet.getRow(sheet.getFirstRowNum());
            for (Cell cell : headerRow) {
                headers.add(formatter.formatCellValue(cell).trim());
            }
            for (int r = sheet.getFirstRowNum() + 1; r <= sheet.getLastRowNum(); r++) {
                Row row = sheet.getRow(r);
                if (row == null) {
                    continue;
                }
                Map<String, String> values = new LinkedHashMap<>();
                for (int c = 0; c < headers.size(); c++) {
                    Cell cell = row.getCell(c);
                    values.put(headers.get(c), cell == null ? "" : formatter.formatCellValue(cell).trim());
                }
                rows.add(values);
            }
            return new TableData(headers, rows, List.of());
        }
    }

    private TableData readJson(Path file, Charset charset) throws IOException {
        String text = Files.readString(file, charset);
        try {
            com.fasterxml.jackson.databind.JsonNode root = JSON.readTree(text);
            com.fasterxml.jackson.databind.JsonNode rowsNode;
            if (root.isArray()) {
                rowsNode = root;
            } else if (root.isObject() && root.path("rows").isArray()) {
                int version = root.path("version").asInt(1);
                if (version > 1) {
                    throw new IOException("Неподдерживаемая версия формата: " + version);
                }
                rowsNode = root.path("rows");
            } else {
                throw new IOException("Ожидается массив объектов или объект с полем rows");
            }
            List<Map<String, Object>> raw = JSON.convertValue(rowsNode, new TypeReference<>() {
            });
            Set<String> headerSet = new LinkedHashSet<>();
            for (Map<String, Object> row : raw) {
                headerSet.addAll(row.keySet());
            }
            List<String> headers = new ArrayList<>(headerSet);
            List<Map<String, String>> rows = new ArrayList<>();
            for (Map<String, Object> row : raw) {
                Map<String, String> values = new LinkedHashMap<>();
                for (String header : headers) {
                    Object value = row.get(header);
                    values.put(header, value == null ? "" : String.valueOf(value));
                }
                rows.add(values);
            }
            return new TableData(headers, rows, List.of());
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("JSON должен быть массивом объектов", e);
        }
    }

    public Map<String, String> autoMap(TableData data, EntityType type, boolean russian) {
        Map<String, String> mapping = new LinkedHashMap<>();
        for (String header : data.headers()) {
            String normalized = normalize(header);
            for (FieldDef field : type.formFields()) {
                if (normalize(field.column()).equals(normalized)
                        || normalize(field.labelRu()).equals(normalized)
                        || normalize(field.labelEn()).equals(normalized)) {
                    mapping.put(header, field.column());
                    break;
                }
            }
        }
        return mapping;
    }

    public ImportReport importRows(EntityType type, TableData data, Map<String, String> headerToColumn,
                                   DuplicateMode duplicateMode, ProgressListener progress,
                                   Cancelled cancelled) {
        List<FieldDef> fields = type.formFields().stream()
                .filter(field -> !field.readOnly() && field.kind() != FieldKind.TIMESTAMP)
                .toList();
        Map<String, FieldDef> byColumn = new LinkedHashMap<>();
        fields.forEach(field -> byColumn.put(field.column(), field));
        List<String> targetColumns = new ArrayList<>();
        for (String header : data.headers()) {
            String column = headerToColumn.get(header);
            if (column != null && byColumn.containsKey(column) && !targetColumns.contains(column)) {
                targetColumns.add(column);
            }
        }
        if (targetColumns.isEmpty()) {
            throw new IllegalArgumentException("Не выбрано ни одного сопоставления колонок");
        }
        for (FieldDef field : fields) {
            if (field.required() && !targetColumns.contains(field.column())
                    && !(type == EntityType.EXCAVATION && field.column().equals("status"))) {
                throw new IllegalArgumentException("Не сопоставлено обязательное поле «"
                        + field.label(true) + "»");
            }
        }
        int total = data.rows().size();
        int imported = 0;
        int skipped = 0;
        List<RowError> errors = new ArrayList<>(data.errors());
        Map<String, Map<String, Object>> lookupCache = new LinkedHashMap<>();
        for (String column : targetColumns) {
            FieldDef field = byColumn.get(column);
            if (field != null && field.kind() == FieldKind.FK && field.relation() != null
                    && !lookupCache.containsKey(field.relation().name())) {
                lookupCache.put(field.relation().name(), loadLookup(field.relation()));
            }
        }
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                for (int rowIndex = 0; rowIndex < data.rows().size(); rowIndex++) {
                    if (cancelled != null && cancelled.isCancelled()) {
                        connection.rollback();
                        return new ImportReport(total, imported, skipped, errors, true);
                    }
                    Map<String, String> source = data.rows().get(rowIndex);
                    Map<String, Object> values = new LinkedHashMap<>();
                    try {
                        for (String column : targetColumns) {
                            String header = headerToColumn.entrySet().stream()
                                    .filter(entry -> column.equals(entry.getValue()))
                                    .map(Map.Entry::getKey).findFirst().orElse(null);
                            FieldDef field = byColumn.get(column);
                            Object value = convert(field, source.get(header));
                            if (field.kind() == FieldKind.FK && value != null) {
                                value = resolveForeignKey(field.relation(), String.valueOf(value), lookupCache);
                            }
                            values.put(column, value);
                        }
                        for (FieldDef field : fields) {
                            if (field.required() && values.get(field.column()) == null) {
                                if (type == EntityType.EXCAVATION && field.column().equals("status")) {
                                    values.put("status", "new");
                                    continue;
                                }
                                throw new IllegalArgumentException("Не заполнено обязательное поле: "
                                        + field.label(true));
                            }
                        }
                        if (type == EntityType.EXCAVATION && values.get("status") == null) {
                            values.put("status", "new");
                        }
                        Object existing = findExisting(connection, type, values);
                        if (existing != null) {
                            if (duplicateMode == DuplicateMode.SKIP) {
                                skipped++;
                                continue;
                            }
                            if (duplicateMode == DuplicateMode.UPDATE
                                    || duplicateMode == DuplicateMode.MERGE) {
                                updateExisting(connection, type, existing, values, targetColumns,
                                        duplicateMode == DuplicateMode.MERGE);
                                imported++;
                                continue;
                            }
                            throw new IllegalArgumentException("Дубль: запись уже существует");
                        }
                        int changed = insertRow(connection, type, values, targetColumns);
                        if (changed == 0) {
                            skipped++;
                        } else {
                            imported++;
                        }
                    } catch (SQLException e) {
                        String message = e.getMessage() == null ? "SQL error" : e.getMessage();
                        boolean duplicate = message.toLowerCase(Locale.ROOT).contains("unique")
                                || message.toLowerCase(Locale.ROOT).contains("duplicate");
                        if (duplicate && duplicateMode == DuplicateMode.SKIP) {
                            skipped++;
                        } else if (duplicate && (duplicateMode == DuplicateMode.UPDATE
                                || duplicateMode == DuplicateMode.MERGE)) {
                            errors.add(new RowError(rowIndex + 2, "",
                                    "Не удалось определить дубль для обновления: " + message));
                        } else {
                            errors.add(new RowError(rowIndex + 2, "", message));
                            if (duplicateMode == DuplicateMode.ERROR) {
                                throw e;
                            }
                        }
                    } catch (RuntimeException e) {
                        errors.add(new RowError(rowIndex + 2, "", e.getMessage()));
                        if (duplicateMode == DuplicateMode.ERROR) {
                            throw e;
                        }
                    }
                    if (progress != null && (rowIndex % 100 == 0 || rowIndex == total - 1)) {
                        progress.progress(rowIndex + 1, total);
                    }
                }
                connection.commit();
                return new ImportReport(total, imported, skipped, errors, false);
            } catch (Exception e) {
                connection.rollback();
                throw new IllegalStateException("Импорт отменён, изменения не сохранены: "
                        + e.getMessage(), e);
            } finally {
                connection.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Ошибка импорта: " + e.getMessage(), e);
        }
    }

    private Object findExisting(Connection connection, EntityType type, Map<String, Object> values)
            throws SQLException {
        String key1;
        String key2 = null;
        switch (type) {
            case EPOCH -> key1 = "name";
            case RESEARCHER -> key1 = "email";
            case COLLECTION -> {
                key1 = "source_api";
                key2 = "external_collection_id";
            }
            case EXCAVATION -> key1 = "register_no";
            case ARTIFACT -> key1 = "inventory_no";
            case MONUMENT -> {
                if (values.get("wikidata_id") != null) {
                    key1 = "wikidata_id";
                } else if (values.get("osm_id") != null) {
                    key1 = "osm_id";
                } else {
                    return null;
                }
            }
            default -> {
                return null;
            }
        }
        Object first = values.get(key1);
        if (first == null || String.valueOf(first).isBlank()) {
            return null;
        }
        if (key2 != null && values.get(key2) == null) {
            return null;
        }
        String sql = "SELECT " + type.primaryKey() + " FROM " + type.table() + " WHERE " + key1 + " = ?"
                + (key2 == null ? "" : " AND " + key2 + " = ?");
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, first);
            if (key2 != null) {
                statement.setObject(2, values.get(key2));
            }
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() ? rs.getObject(1) : null;
            }
        }
    }

    private void updateExisting(Connection connection, EntityType type, Object id,
                                Map<String, Object> values, List<String> mappedColumns,
                                boolean mergeOnlyNonEmpty) throws SQLException {
        List<String> columns = new ArrayList<>();
        for (String column : mappedColumns) {
            if (values.containsKey(column)) {
                Object value = values.get(column);
                if (mergeOnlyNonEmpty && (value == null || String.valueOf(value).isBlank())) {
                    continue;
                }
                columns.add(column);
            }
        }
        if (columns.isEmpty()) {
            return;
        }
        String sql = "UPDATE " + type.table() + " SET "
                + String.join(", ", columns.stream().map(column -> column + " = ?").toList())
                + ", row_version = COALESCE(row_version, 1) + 1 WHERE " + type.primaryKey() + " = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            int index = 1;
            for (String column : columns) {
                Object value = values.get(column);
                if (value instanceof LocalDate date) {
                    statement.setDate(index++, java.sql.Date.valueOf(date));
                } else {
                    statement.setObject(index++, value);
                }
            }
            statement.setObject(index, id);
            statement.executeUpdate();
        }
    }

    private int insertRow(Connection connection, EntityType type, Map<String, Object> values,
                          List<String> mappedColumns) throws SQLException {
        Set<String> unique = new LinkedHashSet<>(mappedColumns);
        if (values.containsKey("status")) {
            unique.add("status");
        }
        unique.add("sync_uuid");
        unique.add("row_version");
        List<String> columns = new ArrayList<>(unique);
        values.putIfAbsent("sync_uuid", UUID.randomUUID().toString());
        values.putIfAbsent("row_version", 1);
        String sql = "INSERT INTO " + type.table() + " (" + String.join(", ", columns)
                + ") VALUES (" + String.join(", ", columns.stream().map(c -> "?").toList()) + ")";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            int index = 1;
            for (String column : columns) {
                Object value = values.get(column);
                if (value instanceof LocalDate date) {
                    statement.setDate(index++, java.sql.Date.valueOf(date));
                } else {
                    statement.setObject(index++, value);
                }
            }
            return statement.executeUpdate();
        }
    }

    private Object convert(FieldDef field, String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim();
        return switch (field.kind()) {
            case INTEGER, FK -> Integer.parseInt(value);
            case DECIMAL -> new BigDecimal(value.replace(',', '.'));
            case DATE -> LocalDate.parse(value);
            case BOOLEAN -> value.equalsIgnoreCase("true") || value.equals("1")
                    || value.equalsIgnoreCase("да") || value.equalsIgnoreCase("yes");
            default -> value;
        };
    }

    private Map<String, Object> loadLookup(EntityType relation) {
        Map<String, Object> map = new LinkedHashMap<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT " + relation.primaryKey() + " AS id, "
                             + relation.optionLabelSql() + " AS label FROM " + relation.table()
                             + " WHERE " + (relation.softDelete() ? "deleted_at IS NULL" : "1=1"))) {
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    map.put(rs.getString(2).toLowerCase(Locale.ROOT), rs.getObject(1));
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось разрешить внешний ключ", e);
        }
        return map;
    }

    private Object resolveForeignKey(EntityType relation, String raw, Map<String, Map<String, Object>> cache) {
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException ignored) {
            Map<String, Object> values = cache.get(relation.name());
            Object id = values == null ? null : values.get(raw.toLowerCase(Locale.ROOT));
            if (id == null) {
                throw new IllegalArgumentException("Не найдено значение «" + raw + "» в "
                        + relation.title(true));
            }
            return id;
        }
    }

    public void importSql(String sql) {
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                for (String part : SqlScript.split(sql)) {
                    if (!part.isBlank() && !part.trim().startsWith("--")) {
                        statement.execute(part);
                    }
                }
                connection.commit();
            } catch (SQLException e) {
                connection.rollback();
                throw e;
            } finally {
                connection.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("SQL-импорт отменён: " + e.getMessage(), e);
        }
    }

    public void export(EntityType type, List<CrudRow> rows, List<FieldDef> columns, Format format,
                       Path target, Charset charset, char delimiter, String title) throws IOException {
        switch (format) {
            case CSV -> exportCsv(rows, columns, target, charset, delimiter);
            case XLSX -> exportXlsx(rows, columns, target);
            case JSON -> exportJson(type, rows, columns, target, charset);
            case PDF -> exportPdf(rows, columns, target, title);
            case SQL -> throw new IOException("SQL используется только для импорта");
        }
    }

    private void exportCsv(List<CrudRow> rows, List<FieldDef> columns, Path target, Charset charset,
                           char delimiter) throws IOException {
        Files.createDirectories(target.toAbsolutePath().getParent());
        try (BufferedWriter writer = Files.newBufferedWriter(target, charset);
             CSVPrinter printer = new CSVPrinter(writer, CSVFormat.DEFAULT.builder()
                     .setDelimiter(delimiter).setHeader(columns.stream().map(FieldDef::column)
                             .toArray(String[]::new)).build())) {
            for (CrudRow row : rows) {
                List<String> values = new ArrayList<>();
                for (FieldDef column : columns) {
                    values.add(safeCsv(row.display(column)));
                }
                printer.printRecord(values);
            }
        }
    }

    private void exportXlsx(List<CrudRow> rows, List<FieldDef> columns, Path target) throws IOException {
        try (Workbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet("Archaeo");
            Row header = sheet.createRow(0);
            for (int i = 0; i < columns.size(); i++) {
                header.createCell(i).setCellValue(columns.get(i).column());
                sheet.setColumnWidth(i, Math.min(255 * 256, (int) (columns.get(i).width() * 256)));
            }
            int rowIndex = 1;
            for (CrudRow row : rows) {
                Row excelRow = sheet.createRow(rowIndex++);
                for (int i = 0; i < columns.size(); i++) {
                    excelRow.createCell(i).setCellValue(row.display(columns.get(i)));
                }
            }
            try (OutputStream out = Files.newOutputStream(target)) {
                workbook.write(out);
            }
        }
    }

    private void exportJson(EntityType type, List<CrudRow> rows, List<FieldDef> columns, Path target, Charset charset)
            throws IOException {
        List<Map<String, Object>> result = new ArrayList<>();
        for (CrudRow row : rows) {
            Map<String, Object> item = new LinkedHashMap<>();
            for (FieldDef column : columns) {
                item.put(column.column(), row.get(column.column()));
            }
            result.add(item);
        }
        com.fasterxml.jackson.databind.node.ObjectNode envelope = JSON.createObjectNode();
        envelope.put("format", "archaeo");
        envelope.put("version", 1);
        envelope.put("entity", type.table());
        envelope.put("exportedAt", java.time.Instant.now().toString());
        envelope.set("rows", JSON.valueToTree(result));
        Files.writeString(target, JSON.writerWithDefaultPrettyPrinter().writeValueAsString(envelope), charset);
    }

    private void exportPdf(List<CrudRow> rows, List<FieldDef> columns, Path target, String title)
            throws IOException {
        if (target.toAbsolutePath().getParent() != null) {
            Files.createDirectories(target.toAbsolutePath().getParent());
        }
        Document document = new Document(PageSize.A4.rotate(), 28, 28, 30, 30);
        try {
            PdfWriter.getInstance(document, Files.newOutputStream(target));
            document.open();
            BaseFont baseFont = pdfFont();
            Font heading = new Font(baseFont, 18, Font.BOLD);
            Font header = new Font(baseFont, 9, Font.BOLD);
            Font cell = new Font(baseFont, 8);
            document.add(new Paragraph(title == null ? "Archaeo export" : title, heading));
            document.add(new Paragraph(" "));
            PdfPTable table = new PdfPTable(columns.size());
            table.setWidthPercentage(100);
            for (FieldDef column : columns) {
                PdfPCell pdfCell = new PdfPCell(new Phrase(column.column(), header));
                pdfCell.setHorizontalAlignment(Element.ALIGN_LEFT);
                table.addCell(pdfCell);
            }
            for (CrudRow row : rows) {
                for (FieldDef column : columns) {
                    table.addCell(new PdfPCell(new Phrase(row.display(column), cell)));
                }
            }
            document.add(table);
        } catch (Exception e) {
            throw e instanceof IOException io ? io : new IOException(e);
        } finally {
            document.close();
        }
    }

    private static BaseFont pdfFont() throws IOException {
        try (InputStream in = ImportExportService.class.getResourceAsStream("/fonts/DejaVuSans.ttf")) {
            if (in != null) {
                return BaseFont.createFont("DejaVuSans.ttf", BaseFont.IDENTITY_H,
                        BaseFont.EMBEDDED, true, in.readAllBytes(), null);
            }
        }
        for (String path : new String[]{"/usr/share/fonts/TTF/DejaVuSans.ttf",
                "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
                "C:\\Windows\\Fonts\\arial.ttf"}) {
            if (Files.isRegularFile(Path.of(path))) {
                return BaseFont.createFont(path, BaseFont.IDENTITY_H, BaseFont.EMBEDDED);
            }
        }
        return BaseFont.createFont(BaseFont.HELVETICA, BaseFont.WINANSI, BaseFont.NOT_EMBEDDED);
    }

    private static String safeCsv(String value) {
        if (value == null) {
            return "";
        }
        return value.matches("^[=+\\-@].*") ? "'" + value : value;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).replaceAll("[^a-zа-я0-9]", "");
    }

    public enum Format {CSV, XLSX, JSON, PDF, SQL}

    public enum DuplicateMode {SKIP, ERROR, UPDATE, MERGE}

    public record TableData(List<String> headers, List<Map<String, String>> rows, List<RowError> errors) {
    }

    public record RowError(long row, String column, String message) {
    }

    public record ImportReport(int total, int imported, int skipped, List<RowError> errors,
                               boolean cancelled) {
    }

    @FunctionalInterface
    public interface ProgressListener {
        void progress(int current, int total);
    }

    @FunctionalInterface
    public interface Cancelled {
        boolean isCancelled();
    }
}
