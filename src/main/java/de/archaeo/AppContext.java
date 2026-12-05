package de.archaeo;

import de.archaeo.config.AppConfig;
import de.archaeo.config.DbMode;
import de.archaeo.db.DataSourceFactory;
import de.archaeo.db.DatabaseKind;
import de.archaeo.db.JpaFactory;
import de.archaeo.db.MigrationService;
import de.archaeo.repository.AuditRepository;
import de.archaeo.repository.SessionRepository;
import de.archaeo.repository.UserRepository;
import de.archaeo.security.PasswordHasher;
import de.archaeo.security.SecretVault;
import de.archaeo.security.TotpService;
import de.archaeo.service.AuditService;
import de.archaeo.service.AuthService;
import de.archaeo.service.DemoAccountInitializer;
import de.archaeo.service.SettingsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.nio.file.Path;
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

    private JpaFactory jpa;
    private DatabaseKind activeKind;
    private SettingsService settingsService;
    private SecretVault secretVault;
    private AuthService authService;
    private AuditService auditService;
    private DemoAccountInitializer demoAccountInitializer;

    private volatile StartupReport startupReport;
    private volatile boolean closed;

    private AppContext(AppConfig config) {
        this.config = config;
        this.dataSources = new DataSourceFactory(config);
        this.sqliteMigrations = new MigrationService(dataSources.sqliteMigrationDataSource(), DatabaseKind.SQLITE);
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

        boolean offlineFallback = config.dbMode().usesPostgres() && !postgresReady;
        activeKind = config.dbMode().usesPostgres() && postgresReady
                ? DatabaseKind.POSTGRES
                : DatabaseKind.SQLITE;
        DataSource activeDataSource = activeKind == DatabaseKind.POSTGRES
                ? dataSources.postgresDataSource()
                : dataSources.sqliteDataSource();

        try {
            jpa = new JpaFactory(activeDataSource, activeKind);
            secretVault = new SecretVault(config.dataDir());
            UserRepository users = new UserRepository();
            SessionRepository sessions = new SessionRepository();
            AuditRepository auditRepository = new AuditRepository();
            PasswordHasher passwordHasher = new PasswordHasher();
            authService = new AuthService(jpa, users, sessions, auditRepository,
                    passwordHasher, new TotpService(), secretVault);
            auditService = new AuditService(jpa, auditRepository);
            settingsService = new SettingsService(activeDataSource, activeKind);
            demoAccountInitializer = new DemoAccountInitializer(jpa, users, passwordHasher);
            if (config.demoData()) {
                demoAccountInitializer.initializeIfNeeded();
            }
        } catch (RuntimeException e) {
            log.error("Ошибка инициализации сервисов", e);
            close();
            throw new IllegalStateException("Не удалось инициализировать сервисы приложения", e);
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
                postgresError,
                activeKind,
                offlineFallback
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

    public JpaFactory jpa() {
        return requireInitialized(jpa, "JPA");
    }

    public DatabaseKind activeKind() {
        return requireInitialized(activeKind, "активная СУБД");
    }

    public DataSource activeDataSource() {
        return activeKind() == DatabaseKind.POSTGRES
                ? dataSources.postgresDataSource()
                : dataSources.sqliteDataSource();
    }

    public SettingsService settingsService() {
        return requireInitialized(settingsService, "настройки");
    }

    public AuthService authService() {
        return requireInitialized(authService, "аутентификация");
    }

    public AuditService auditService() {
        return requireInitialized(auditService, "аудит");
    }

    public SecretVault secretVault() {
        return requireInitialized(secretVault, "хранилище секретов");
    }

    public DemoAccountInitializer demoAccountInitializer() {
        return requireInitialized(demoAccountInitializer, "демо-учётки");
    }

    public StartupReport startupReport() {
        return startupReport;
    }

    public boolean offlineFallback() {
        StartupReport report = startupReport;
        return report != null && report.offlineFallback();
    }

    private static <T> T requireInitialized(T value, String what) {
        if (value == null) {
            throw new IllegalStateException("Приложение ещё не инициализировано: " + what);
        }
        return value;
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        try {
            if (settingsService != null) {
                settingsService.close();
            }
            if (jpa != null) {
                jpa.close();
            }
        } finally {
            dataSources.close();
        }
    }

    public record StartupReport(
            DbMode mode,
            boolean sqliteReady,
            Path sqlitePath,
            int sqliteMigrationsApplied,
            List<MigrationService.Status> sqliteMigrations,
            boolean postgresReady,
            int postgresMigrationsApplied,
            List<MigrationService.Status> postgresMigrations,
            String postgresError,
            DatabaseKind activeDatabase,
            boolean offlineFallback
    ) {
        public String summary() {
            StringBuilder sb = new StringBuilder();
            sb.append("режим=").append(mode.id())
                    .append(", активная=").append(activeDatabase.displayName())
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
