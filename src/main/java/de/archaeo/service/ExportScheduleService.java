package de.archaeo.service;

import de.archaeo.db.DatabaseKind;
import de.archaeo.domain.dto.CrudQuery;
import de.archaeo.domain.meta.EntityType;
import de.archaeo.security.AuthSession;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Расписания автоэкспорта. Планировщик вызывает {@link #runDue()} не чаще раза в час. */
public final class ExportScheduleService {
    private final DataSource dataSource;
    private final DatabaseKind kind;
    private final Path exportDir;
    private final AuditService audit;
    private final ImportExportService exporter;

    public ExportScheduleService(DataSource dataSource, DatabaseKind kind, Path exportDir,
                                 AuditService audit) {
        this.dataSource = dataSource;
        this.kind = kind;
        this.exportDir = exportDir;
        this.audit = audit;
        this.exporter = new ImportExportService(dataSource, kind);
    }

    public List<Schedule> list() {
        String sql = "SELECT schedule_id, name, entity, format, interval_minutes, enabled, "
                + "last_run_at, next_run_at FROM export_schedule ORDER BY name";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet rs = statement.executeQuery()) {
            List<Schedule> result = new ArrayList<>();
            while (rs.next()) {
                result.add(new Schedule(rs.getLong(1), rs.getString(2), rs.getString(3),
                        rs.getString(4), rs.getInt(5), rs.getInt(6) == 1,
                        instant(rs.getObject(7)), instant(rs.getObject(8))));
            }
            return result;
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось прочитать расписания экспорта", e);
        }
    }

    public long create(String name, EntityType entity, ImportExportService.Format format, int intervalMinutes) {
        String sql = "INSERT INTO export_schedule (name, entity, format, interval_minutes, enabled, "
                + "next_run_at, created_at) VALUES (?, ?, ?, ?, 1, ?, "
                + (kind == DatabaseKind.POSTGRES ? "CURRENT_TIMESTAMP" : "strftime('%Y-%m-%dT%H:%M:%fZ', 'now')")
                + ")";
        Instant next = Instant.now().plus(intervalMinutes, ChronoUnit.MINUTES);
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql,
                     java.sql.Statement.RETURN_GENERATED_KEYS)) {
            statement.setString(1, name);
            statement.setString(2, entity.table());
            statement.setString(3, format.name().toLowerCase());
            statement.setInt(4, Math.max(1, intervalMinutes));
            bindInstant(statement, 5, next);
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                return keys.next() ? keys.getLong(1) : 0;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось создать расписание: " + e.getMessage(), e);
        }
    }

    public void setEnabled(long id, boolean enabled) {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE export_schedule SET enabled = ? WHERE schedule_id = ?")) {
            statement.setBoolean(1, enabled);
            statement.setLong(2, id);
            statement.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось изменить расписание", e);
        }
    }

    public int runDue() {
        int count = 0;
        Instant now = Instant.now();
        for (Schedule schedule : list()) {
            if (!schedule.enabled() || (schedule.nextRunAt() != null && schedule.nextRunAt().isAfter(now))) {
                continue;
            }
            EntityType type = EntityType.crudEntities().stream()
                    .filter(candidate -> candidate.table().equals(schedule.entity()))
                    .findFirst().orElse(null);
            if (type == null) {
                continue;
            }
            try {
                Files.createDirectories(exportDir);
                ImportExportService.Format format = ImportExportService.Format.valueOf(
                        schedule.format().toUpperCase());
                String extension = format == ImportExportService.Format.XLSX ? ".xlsx"
                        : format == ImportExportService.Format.JSON ? ".json"
                        : format == ImportExportService.Format.PDF ? ".pdf" : ".csv";
                Path file = exportDir.resolve(safe(schedule.name()) + "-" + schedule.id() + extension);
                CrudService crud = new CrudService(dataSource, kind, audit, systemSession());
                exporter.export(type, crud.exportRows(type, CrudQuery.firstPage(), 100_000),
                        type.tableFields(), format, file, StandardCharsets.UTF_8, ',', schedule.name());
                Instant next = now.plus(schedule.intervalMinutes(), ChronoUnit.MINUTES);
                markRun(schedule.id(), next);
                count++;
            } catch (Exception e) {
                markRun(schedule.id(), now.plus(10, ChronoUnit.MINUTES));
            }
        }
        return count;
    }

    private void markRun(long id, Instant next) {
        String sql = "UPDATE export_schedule SET last_run_at = ?, next_run_at = ? WHERE schedule_id = ?";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            bindInstant(statement, 1, Instant.now());
            bindInstant(statement, 2, next);
            statement.setLong(3, id);
            statement.executeUpdate();
        } catch (SQLException ignored) {
        }
    }

    private void bindInstant(PreparedStatement statement, int index, Instant value) throws SQLException {
        if (kind == DatabaseKind.POSTGRES) {
            statement.setObject(index, java.time.OffsetDateTime.ofInstant(value, java.time.ZoneOffset.UTC));
        } else {
            statement.setString(index, value.toString());
        }
    }

    private static Instant instant(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Timestamp timestamp) {
            return timestamp.toInstant();
        }
        try {
            return Instant.parse(value.toString());
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String safe(String value) {
        return value.replaceAll("[^a-zA-Zа-яА-Я0-9_-]+", "_");
    }

    private static AuthSession systemSession() {
        Set<String> permissions = Set.of(
                "entity.monument.read", "entity.excavation.read", "entity.artifact.read",
                "entity.researcher.read", "entity.epoch.read", "entity.collection.read", "export");
        Instant now = Instant.now();
        return new AuthSession(0, "scheduler", "Scheduler", "scheduler@local",
                "manager", "Менеджер", "Manager", null, null, now, null,
                "scheduler", now, now.plusSeconds(3600), false, permissions);
    }

    public record Schedule(long id, String name, String entity, String format, int intervalMinutes,
                           boolean enabled, Instant lastRunAt, Instant nextRunAt) {
    }
}
