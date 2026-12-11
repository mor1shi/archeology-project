package de.archaeo.service;

import de.archaeo.AppContext;
import de.archaeo.config.AppConfig;
import de.archaeo.domain.dto.CrudQuery;
import de.archaeo.domain.dto.CrudRow;
import de.archaeo.domain.meta.EntityType;
import de.archaeo.security.AuthSession;
import de.archaeo.security.LoginOutcome;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ImportExportServiceTest {
    @TempDir
    Path tempDir;
    private AppContext context;
    private ImportExportService service;
    private CrudService crud;
    private AuthSession session;

    @BeforeEach
    void setUp() {
        context = AppContext.create(AppConfig.load(tempDir.resolve("none.properties"),
                Map.of("ARCHAEO_DATA_DIR", tempDir.toString(),
                        "ARCHAEO_LOGS_DIR", tempDir.resolve("logs").toString()),
                System.getProperties()));
        context.initializeDatabase();
        LoginOutcome outcome = context.authService().login("manager", "manager".toCharArray(), false);
        session = ((LoginOutcome.Success) outcome).session();
        crud = new CrudService(context.activeDataSource(), context.activeKind(),
                context.auditService(), session, context.syncService(session));
        service = new ImportExportService(context.activeDataSource(), context.activeKind());
    }

    @AfterEach
    void tearDown() {
        context.close();
    }

    @Test
    void readsCsvImportsTransactionallyAndExportsCsvJsonAndXlsx() throws Exception {
        Path csv = tempDir.resolve("epochs.csv");
        Files.writeString(csv, "Название,Начало,Конец\nИмпортная эпоха,100,200\nВторая эпоха,201,300\n",
                StandardCharsets.UTF_8);
        ImportExportService.TableData data = service.read(csv, ImportExportService.Format.CSV,
                StandardCharsets.UTF_8, ',');
        assertThat(data.headers()).containsExactly("Название", "Начало", "Конец");
        Map<String, String> mapping = new LinkedHashMap<>();
        mapping.put("Название", "name");
        mapping.put("Начало", "year_start");
        mapping.put("Конец", "year_end");
        ImportExportService.ImportReport report = service.importRows(EntityType.EPOCH, data, mapping,
                ImportExportService.DuplicateMode.SKIP, (a, b) -> {
                }, () -> false);
        assertThat(report.imported()).isEqualTo(2);
        assertThat(report.errors()).isEmpty();
        assertThat(crud.list(EntityType.EPOCH, new CrudQuery("Импортная", Map.of(), false, 0, 20, "name", true))
                .total()).isEqualTo(1);

        ImportExportService.ImportReport updated = service.importRows(EntityType.EPOCH, data, mapping,
                ImportExportService.DuplicateMode.UPDATE, (a, b) -> {
                }, () -> false);
        assertThat(updated.imported()).isEqualTo(2);
        assertThat(crud.list(EntityType.EPOCH, new CrudQuery("", Map.of(), false, 0, 100, "name", true))
                .total()).isEqualTo(7); // 5 seed + 2 imported, without duplicates

        Path csvOut = tempDir.resolve("out.csv");
        service.export(EntityType.EPOCH, crud.exportRows(EntityType.EPOCH, CrudQuery.firstPage(), 100),
                EntityType.EPOCH.tableFields(), ImportExportService.Format.CSV, csvOut,
                StandardCharsets.UTF_8, ';', "Эпохи");
        assertThat(Files.readString(csvOut)).contains("name;year_start").contains("Неолит");

        Path jsonOut = tempDir.resolve("out.json");
        service.export(EntityType.MONUMENT, crud.exportRows(EntityType.MONUMENT, CrudQuery.firstPage(), 100),
                EntityType.MONUMENT.tableFields(), ImportExportService.Format.JSON, jsonOut,
                StandardCharsets.UTF_8, ',', "Памятники");
        assertThat(Files.readString(jsonOut))
                .contains("Ahlhorner Kellersteine")
                .contains("\"version\"")
                .contains("\"rows\"");

        Path xlsxOut = tempDir.resolve("out.xlsx");
        service.export(EntityType.ARTIFACT, crud.exportRows(EntityType.ARTIFACT, CrudQuery.firstPage(), 100),
                EntityType.ARTIFACT.tableFields(), ImportExportService.Format.XLSX, xlsxOut,
                StandardCharsets.UTF_8, ',', "Артефакты");
        assertThat(Files.size(xlsxOut)).isGreaterThan(1000);

        Path pdfOut = tempDir.resolve("out.pdf");
        service.export(EntityType.MONUMENT, crud.exportRows(EntityType.MONUMENT, CrudQuery.firstPage(), 100),
                EntityType.MONUMENT.tableFields(), ImportExportService.Format.PDF, pdfOut,
                StandardCharsets.UTF_8, ',', "Памятники");
        assertThat(Files.size(pdfOut)).isGreaterThan(1000);
    }

    @Test
    void importsXlsxJsonSqlAndDelimitedCsv() throws Exception {
        Path xlsx = tempDir.resolve("epochs.xlsx");
        try (org.apache.poi.xssf.usermodel.XSSFWorkbook workbook =
                     new org.apache.poi.xssf.usermodel.XSSFWorkbook();
             java.io.OutputStream out = Files.newOutputStream(xlsx)) {
            org.apache.poi.ss.usermodel.Sheet sheet = workbook.createSheet("Epochs");
            org.apache.poi.ss.usermodel.Row header = sheet.createRow(0);
            header.createCell(0).setCellValue("name");
            header.createCell(1).setCellValue("year_start");
            org.apache.poi.ss.usermodel.Row row = sheet.createRow(1);
            row.createCell(0).setCellValue("XLSX эпоха");
            row.createCell(1).setCellValue(400);
            workbook.write(out);
        }
        ImportExportService.TableData xlsxData = service.read(xlsx,
                ImportExportService.Format.XLSX, StandardCharsets.UTF_8, ',');
        assertThat(xlsxData.headers()).containsExactly("name", "year_start");
        assertThat(service.importRows(EntityType.EPOCH, xlsxData,
                Map.of("name", "name", "year_start", "year_start"),
                ImportExportService.DuplicateMode.SKIP, (a, b) -> {
                }, () -> false).imported()).isEqualTo(1);

        Path json = tempDir.resolve("epochs.json");
        Files.writeString(json, "[{\"name\":\"JSON эпоха\",\"year_start\":500}]",
                StandardCharsets.UTF_8);
        ImportExportService.TableData jsonData = service.read(json,
                ImportExportService.Format.JSON, StandardCharsets.UTF_8, ',');
        assertThat(service.importRows(EntityType.EPOCH, jsonData,
                Map.of("name", "name", "year_start", "year_start"),
                ImportExportService.DuplicateMode.SKIP, (a, b) -> {
                }, () -> false).imported()).isEqualTo(1);

        service.importSql("INSERT INTO epoch (name, year_start) VALUES ('SQL эпоха', 600);");
        assertThat(crud.list(EntityType.EPOCH,
                new CrudQuery("SQL эпоха", Map.of(), false, 0, 20, "name", true)).total())
                .isEqualTo(1);

        Path csv = tempDir.resolve("epochs-cp1251.csv");
        Files.writeString(csv, "Название;Начало\nCSV эпоха;700\n", Charset.forName("Windows-1251"));
        ImportExportService.TableData csvData = service.read(csv,
                ImportExportService.Format.CSV, Charset.forName("Windows-1251"), ';');
        assertThat(service.importRows(EntityType.EPOCH, csvData,
                Map.of("Название", "name", "Начало", "year_start"),
                ImportExportService.DuplicateMode.SKIP, (a, b) -> {
                }, () -> false).imported()).isEqualTo(1);
    }

    @Test
    void rejectsFutureJsonFormatVersion() throws Exception {
        Path json = tempDir.resolve("future.json");
        Files.writeString(json, "{\"format\":\"archaeo\",\"version\":2,\"rows\":[]}",
                StandardCharsets.UTF_8);
        assertThatThrownBy(() -> service.read(json, ImportExportService.Format.JSON,
                StandardCharsets.UTF_8, ','))
                .isInstanceOf(java.io.IOException.class)
                .hasMessageContaining("Неподдерживаемая версия");
    }

    @Test
    void readsVersionedJsonMergesOnlyNonEmptyFieldsAndSplitsSqlQuotes() throws Exception {
        Path json = tempDir.resolve("envelope.json");
        Files.writeString(json, """
                {"format":"archaeo","version":1,"entity":"epoch","rows":[
                  {"name":"Envelope эпоха","year_start":801}
                ]}
                """, StandardCharsets.UTF_8);
        ImportExportService.TableData data = service.read(json,
                ImportExportService.Format.JSON, StandardCharsets.UTF_8, ',');
        assertThat(data.rows()).hasSize(1);
        assertThat(service.importRows(EntityType.EPOCH, data,
                Map.of("name", "name", "year_start", "year_start"),
                ImportExportService.DuplicateMode.SKIP, (a, b) -> {
                }, () -> false).imported()).isEqualTo(1);

        ImportExportService.TableData merge = new ImportExportService.TableData(
                List.of("name", "year_start"),
                List.of(Map.of("name", "Envelope эпоха", "year_start", "802")),
                List.of());
        assertThat(service.importRows(EntityType.EPOCH, merge,
                Map.of("name", "name", "year_start", "year_start"),
                ImportExportService.DuplicateMode.MERGE, (a, b) -> {
                }, () -> false).imported()).isEqualTo(1);
        assertThat(epochYear("Envelope эпоха")).isEqualTo("802");

        ImportExportService.TableData mergeBlank = new ImportExportService.TableData(
                List.of("name", "year_start"),
                List.of(Map.of("name", "Envelope эпоха", "year_start", "")),
                List.of());
        service.importRows(EntityType.EPOCH, mergeBlank,
                Map.of("name", "name", "year_start", "year_start"),
                ImportExportService.DuplicateMode.MERGE, (a, b) -> {
                }, () -> false);
        assertThat(epochYear("Envelope эпоха")).isEqualTo("802");

        service.importSql("INSERT INTO epoch (name, year_start) VALUES ('SQL; эпоха', 900);");
        assertThat(crud.list(EntityType.EPOCH,
                new CrudQuery("SQL; эпоха", Map.of(), false, 0, 20, "name", true)).total())
                .isEqualTo(1);
    }

    @Test
    void invalidRequiredValueRollsBackWholeImport() {
        ImportExportService.TableData data = new ImportExportService.TableData(
                List.of("name", "year_start"),
                List.of(Map.of("name", "Хорошая", "year_start", "1"),
                        Map.of("name", "", "year_start", "2")),
                List.of());
        Map<String, String> mapping = Map.of("name", "name", "year_start", "year_start");
        try {
            service.importRows(EntityType.EPOCH, data, mapping,
                    ImportExportService.DuplicateMode.ERROR, (a, b) -> {
                    }, () -> false);
        } catch (RuntimeException expected) {
            assertThat(expected.getMessage()).contains("отменён");
        }
        long count = crud.list(EntityType.EPOCH,
                new CrudQuery("Хорошая", Map.of(), false, 0, 20, "name", true)).total();
        assertThat(count).isZero();
    }

    @Test
    void csvCellsAreProtectedFromFormulaInjection() throws Exception {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("name", "=HYPERLINK(\"x\")");
        values.put("year_start", 1);
        crud.create(EntityType.EPOCH, values);
        Path out = tempDir.resolve("formula.csv");
        service.export(EntityType.EPOCH, crud.exportRows(EntityType.EPOCH,
                        new CrudQuery("HYPERLINK", Map.of(), false, 0, 20, "name", true), 20),
                EntityType.EPOCH.tableFields(), ImportExportService.Format.CSV, out,
                StandardCharsets.UTF_8, ',', "test");
        assertThat(Files.readString(out)).contains("'=HYPERLINK");
    }

    private String epochYear(String name) {
        CrudRow row = crud.list(EntityType.EPOCH,
                new CrudQuery(name, Map.of(), false, 0, 20, "name", true)).items().get(0);
        return String.valueOf(row.get("year_start"));
    }
}
