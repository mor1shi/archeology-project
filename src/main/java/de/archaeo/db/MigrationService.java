package de.archaeo.db;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.output.MigrateResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Применение миграций и собственный откат версий.
 *
 * <p>Flyway Community не умеет undo, поэтому для каждой версии хранится
 * парный скрипт {@code U<version>__<description>.sql}. Откат выполняется
 * вручную в транзакции, после чего строка версии удаляется из
 * {@code flyway_schema_history}; следующая миграция применит её заново.</p>
 */
public final class MigrationService {
    private static final Logger log = LoggerFactory.getLogger(MigrationService.class);
    private static final String HISTORY_TABLE = "flyway_schema_history";

    private final DataSource dataSource;
    private final DatabaseKind kind;
    private final String location;

    public MigrationService(DataSource dataSource, DatabaseKind kind) {
        this.dataSource = dataSource;
        this.kind = kind;
        this.location = "classpath:db/migration/" + kind.migrationFolder();
    }

    private Flyway flyway() {
        return Flyway.configure()
                .dataSource(dataSource)
                .locations(location)
                .encoding(StandardCharsets.UTF_8)
                .cleanDisabled(true)
                .validateMigrationNaming(true)
                .load();
    }

    public int migrate() {
        log.info("Применение миграций {} из {}", kind.displayName(), location);
        MigrateResult result = flyway().migrate();
        log.info("{}: применено миграций — {}", kind.displayName(), result.migrationsExecuted);
        return result.migrationsExecuted;
    }

    public void validate() {
        flyway().validate();
    }

    public List<Status> statuses() {
        List<Status> result = new ArrayList<>();
        for (MigrationInfo info : flyway().info().all()) {
            result.add(new Status(
                    info.getVersion() == null ? "" : info.getVersion().getVersion(),
                    info.getDescription(),
                    info.getState() == null ? "" : info.getState().name(),
                    info.getInstalledOn() == null ? "" : info.getInstalledOn().toInstant().toString()
            ));
        }
        return result;
    }

    public List<String> appliedVersions() {
        List<String> versions = new ArrayList<>();
        for (MigrationInfo info : flyway().info().applied()) {
            if (info.getVersion() != null) {
                versions.add(info.getVersion().getVersion());
            }
        }
        return versions;
    }

    /**
     * Откатывает все применённые версии, которые выше {@code targetVersion}.
     *
     * @param targetVersion версия, которую нужно оставить; {@code null}, пустая
     *                      строка или {@code "0"} означают полный откат.
     * @return версии в порядке фактического отката.
     */
    public List<String> rollbackTo(String targetVersion) {
        MigrationVersion target = parseTarget(targetVersion);
        List<MigrationInfo> applied = new ArrayList<>();
        for (MigrationInfo info : flyway().info().applied()) {
            if (info.getVersion() != null) {
                applied.add(info);
            }
        }
        applied.sort(Comparator.comparing(MigrationInfo::getVersion).reversed());

        List<MigrationInfo> toUndo = applied.stream()
                .filter(info -> target == null || info.getVersion().compareTo(target) > 0)
                .toList();

        if (toUndo.isEmpty()) {
            log.info("{}: откат не требуется (целевая версия {})", kind.displayName(), targetVersion);
            return List.of();
        }

        // Сначала читаем все скрипты: отсутствие файла не должно оставить БД
        // в полуоткаченном состоянии.
        Map<MigrationInfo, String> scripts = new LinkedHashMap<>();
        for (MigrationInfo info : toUndo) {
            scripts.put(info, readUndoScript(info));
        }

        List<String> rolledBack = new ArrayList<>();
        for (Map.Entry<MigrationInfo, String> entry : scripts.entrySet()) {
            MigrationInfo info = entry.getKey();
            String version = info.getVersion().getVersion();
            log.warn("{}: откат версии {} ({})", kind.displayName(), version, info.getDescription());
            executeUndo(version, entry.getValue());
            rolledBack.add(version);
        }
        log.info("{}: откат завершён, версии {}", kind.displayName(), rolledBack);
        return rolledBack;
    }

    private static MigrationVersion parseTarget(String targetVersion) {
        if (targetVersion == null || targetVersion.isBlank() || targetVersion.trim().equals("0")) {
            return null;
        }
        return MigrationVersion.fromVersion(targetVersion.trim());
    }

    private String readUndoScript(MigrationInfo info) {
        String script = info.getScript();
        if (script == null || !script.startsWith("V")) {
            throw new MigrationException("Не удалось определить undo-скрипт для версии "
                    + info.getVersion() + ": " + script);
        }
        String undoName = "U" + script.substring(1);
        String resource = "db/migration/undo/" + kind.migrationFolder() + "/" + undoName;
        try (InputStream in = MigrationService.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                throw new MigrationException("Не найден undo-скрипт " + resource);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new MigrationException("Не удалось прочитать " + resource, e);
        }
    }

    private void executeUndo(String version, String script) {
        List<String> statements = SqlScript.split(script);
        if (statements.isEmpty()) {
            throw new MigrationException("Undo-скрипт версии " + version + " пуст");
        }
        try (Connection connection = dataSource.getConnection()) {
            boolean autoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                try (Statement statement = connection.createStatement()) {
                    for (String sql : statements) {
                        statement.execute(sql);
                    }
                }
                try (PreparedStatement delete = connection.prepareStatement(
                        "DELETE FROM " + HISTORY_TABLE + " WHERE version = ?")) {
                    delete.setString(1, version);
                    int deleted = delete.executeUpdate();
                    if (deleted == 0) {
                        throw new MigrationException("В " + HISTORY_TABLE + " нет версии " + version);
                    }
                }
                connection.commit();
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw new MigrationException("Откат версии " + version + " не выполнен", e);
            } finally {
                connection.setAutoCommit(autoCommit);
            }
        } catch (SQLException e) {
            throw new MigrationException("Ошибка соединения при откате версии " + version, e);
        }
    }

    public DatabaseKind kind() {
        return kind;
    }

    public record Status(String version, String description, String state, String installedOn) {
        public boolean applied() {
            return "SUCCESS".equals(state);
        }

        public boolean pending() {
            return "PENDING".equals(state);
        }

        public String display() {
            return version + " — " + description + " [" + state + "]";
        }
    }

    public static final class MigrationException extends RuntimeException {
        public MigrationException(String message) {
            super(message);
        }

        public MigrationException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
