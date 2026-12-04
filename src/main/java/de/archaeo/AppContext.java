package de.archaeo;

import de.archaeo.config.AppConfig;
import de.archaeo.db.DataSourceFactory;
import de.archaeo.db.DatabaseKind;
import de.archaeo.db.MigrationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * Ручной DI-контейнер приложения.
 *
 * <p>Выбран вместо Guice, чтобы не усложнять сборку и запуск: зависимости
 * немногочисленны и создаются один раз на процесс.</p>
 */
public final class AppContext implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(AppContext.class);

    private final AppConfig config;
    private final DataSourceFactory dataSources;
    private final MigrationService sqliteMigrations;
    private final MigrationService postgresMigrations;
    private volatile StartupReport startupReport;
    private volatile boolean closed;

    private AppContext(AppConfig config) {
        this.config = config;
        this.dataSources = new DataSourceFactory(config);
        this.sqliteMigrations = new MigrationService(dataSources.sqliteDataSource(), DatabaseKind.SQLITE);
        this.postgresMigrations = config.dbMode().usesPostgres()
                ? new MigrationService(dataSources.postgresDataSource(), DatabaseKind.POSTGRES)
                : null;
    }

    public static AppContext create(AppConfig config) {
        return new AppContext(config);
    }

    public synchronized StartupReport initializeDatabase() {
        if (startupReport != null) {
            return startupReport;
        }
        log.info("Запуск БД: {}", config.summary());

        // SQLite нужен всегда — и как основная БД, и как локальная реплика.
        int sqliteApplied;
        try {
            sqliteApplied = sqliteMigrations.migrate();
            sqliteMigrations.validate();
        } catch (RuntimeException e) {
            throw new IllegalStateException("Не удалось инициализировать локальную БД SQLite: "
                    + dataSources.sqlitePath(), e);
        }

        boolean postgresReady = false;
        String postgresError = null;
        int postgresApplied = 0;
        List<MigrationService.Status> postgresStatuses = List.of();

        if (postgresMigrations != null) {
            try {
                postgresApplied = postgresMigrations.migrate();
                postgresMigrations.validate();
                postgresReady = true;
                postgresStatuses = postgresMigrations.statuses();
            } catch (RuntimeException e) {
                postgresError = rootMessage(e);
                log.warn("PostgreSQL недоступен, продолжаем на SQLite: {}", postgresError);
            }
        }

        StartupReport report = new StartupReport(
                config.dbMode(),
                true,
                dataSources.sqlitePath(),
                sqliteApplied,
                sqliteMigrations.statuses(),
                postgresReady,
                postgresApplied,
                postgresStatuses,
                postgresError
        );
        startupReport = report;
        log.info("БД готова: {}", report.summary());
        return report;
    }

    private static String rootMessage(Throwable throwable) {
        Throwable current = throwable;
        while (current.getCause() != null) {
            current = current.getCause();
        }
        return current.getMessage() == null ? current.getClass().getSimpleName() : current.getMessage();
    }

    public AppConfig config() {
        return config;
    }

    public DataSourceFactory dataSources() {
        return dataSources;
    }

    public MigrationService sqliteMigrations() {
        return sqliteMigrations;
    }

    public MigrationService postgresMigrations() {
        if (postgresMigrations == null) {
            throw new IllegalStateException("PostgreSQL не используется в режиме " + config.dbMode().id());
        }
        return postgresMigrations;
    }

    public StartupReport startupReport() {
        return startupReport;
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        dataSources.close();
    }

    public record StartupReport(
            de.archaeo.config.DbMode mode,
            boolean sqliteReady,
            java.nio.file.Path sqlitePath,
            int sqliteMigrationsApplied,
            List<MigrationService.Status> sqliteMigrations,
            boolean postgresReady,
            int postgresMigrationsApplied,
            List<MigrationService.Status> postgresMigrations,
            String postgresError
    ) {
        public String summary() {
            StringBuilder sb = new StringBuilder();
            sb.append("режим=").append(mode.id())
                    .append(", SQLite=").append(sqlitePath)
                    .append(", применено=").append(sqliteMigrationsApplied)
                    .append(", версия=").append(lastApplied(sqliteMigrations));
            if (mode.usesPostgres()) {
                sb.append(", PostgreSQL=").append(postgresReady ? "доступен" : "недоступен");
                if (postgresError != null) {
                    sb.append(" (").append(postgresError).append(')');
                }
            }
            return sb.toString();
        }

        public static String lastApplied(List<MigrationService.Status> statuses) {
            String version = "—";
            for (MigrationService.Status status : statuses) {
                if (status.applied()) {
                    version = status.version();
                }
            }
            return version;
        }
    }
}
