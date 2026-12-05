package de.archaeo;

import de.archaeo.config.AppConfig;
import de.archaeo.config.DbMode;
import de.archaeo.db.ConnectivityMonitor;
import de.archaeo.db.DataSourceFactory;
import de.archaeo.db.DatabaseKind;
import de.archaeo.db.JpaFactory;
import de.archaeo.db.MigrationService;
import de.archaeo.db.SyncService;
import de.archaeo.integration.DemoMuseumProvider;
import de.archaeo.integration.EuropeanaProvider;
import de.archaeo.integration.HttpApiClient;
import de.archaeo.integration.OsmClient;
import de.archaeo.integration.WikidataClient;
import de.archaeo.repository.AuditRepository;
import de.archaeo.repository.SessionRepository;
import de.archaeo.repository.UserRepository;
import de.archaeo.security.PasswordHasher;
import de.archaeo.security.SecretVault;
import de.archaeo.security.TotpService;
import de.archaeo.service.ApiCacheService;
import de.archaeo.service.ApiConfigService;
import de.archaeo.service.AuditService;
import de.archaeo.service.AuthService;
import de.archaeo.service.DemoAccountInitializer;
import de.archaeo.service.NotificationService;
import de.archaeo.service.PhotoService;
import de.archaeo.service.RegistrationService;
import de.archaeo.service.SavedFilterService;
import de.archaeo.service.SettingsService;
import de.archaeo.service.UserProfileService;
import de.archaeo.security.AuthSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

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
    private UserProfileService userProfileService;
    private SavedFilterService savedFilterService;
    private NotificationService notificationService;
    private RegistrationService registrationService;
    private SyncService backgroundSyncService;
    private ConnectivityMonitor connectivityMonitor;
    private ApiCacheService apiCacheService;
    private ApiConfigService apiConfigService;
    private HttpApiClient httpApiClient;
    private WikidataClient wikidataClient;
    private OsmClient osmClient;
    private DemoMuseumProvider demoMuseumProvider;
    private EuropeanaProvider europeanaProvider;
    private ScheduledExecutorService scheduler;

    private volatile StartupReport startupReport;
    private volatile boolean closed;

    private AppContext(AppConfig config) {
        this.config = config;
        System.setProperty("archaeo.data.dir", config.dataDir().toString());
        System.setProperty("archaeo.logs.dir", config.loggingDir().toString());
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

        // Offline-first: интерфейс и CRUD всегда работают с локальной SQLite.
        // PostgreSQL проверяется/мигрируется только SyncService и admin-действиями.
        boolean postgresReady = dataSources.postgresConfigured() && dataSources.postgresAvailable();
        String postgresError = postgresReady ? null : dataSources.lastPostgresError();
        int postgresApplied = 0;
        List<MigrationService.Status> postgresStatuses = List.of();
        boolean offlineFallback = false;
        activeKind = DatabaseKind.SQLITE;
        DataSource activeDataSource = dataSources.sqliteDataSource();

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
            userProfileService = new UserProfileService(jpa, users, secretVault,
                    new TotpService(), activeDataSource);
            savedFilterService = new SavedFilterService(activeDataSource, activeKind);
            notificationService = new NotificationService(activeDataSource, activeKind);
            apiCacheService = new ApiCacheService(activeDataSource, activeKind);
            apiConfigService = new ApiConfigService(activeDataSource, activeKind, secretVault);
            httpApiClient = new HttpApiClient(apiConfigService, apiCacheService);
            wikidataClient = new WikidataClient(httpApiClient);
            osmClient = new OsmClient(httpApiClient);
            demoMuseumProvider = new DemoMuseumProvider();
            europeanaProvider = new EuropeanaProvider(httpApiClient, apiConfigService);
            settingsService = new SettingsService(activeDataSource, activeKind);
            migrateServerSettings();
            registrationService = new RegistrationService(jpa, users, passwordHasher,
                    settingsService, auditService, notificationService);
            backgroundSyncService = new SyncService(config, dataSources, activeKind, null, settingsService, secretVault);
            registrationService.setSyncService(backgroundSyncService);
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
        startScheduler();
        log.info("БД готова: {}", report.summary());
        return report;
    }

    private void migrateServerSettings() {
        if (!config.dbMode().usesPostgres()
                || settingsService.getBoolean("sync.config_migrated", false)
                || config.postgres() == null) {
            return;
        }
        try {
            String url = config.postgres().url();
            java.net.URI uri = java.net.URI.create(url.substring("jdbc:".length()));
            if (uri.getHost() != null) {
                settingsService.set("sync.pg.host", uri.getHost());
            }
            if (uri.getPort() > 0) {
                settingsService.set("sync.pg.port", String.valueOf(uri.getPort()));
            }
            String path = uri.getPath();
            if (path != null && path.length() > 1) {
                settingsService.set("sync.pg.database", path.substring(1));
            }
            settingsService.set("sync.pg.user", config.postgres().user());
            if (config.postgres().password() != null && !config.postgres().password().isBlank()) {
                settingsService.set("sync.pg.password_enc",
                        secretVault.encrypt(config.postgres().password()));
            }
            settingsService.setBoolean("sync.enabled", true);
            settingsService.setBoolean("sync.config_migrated", true);
        } catch (RuntimeException e) {
            log.warn("Не удалось перенести параметры PostgreSQL в настройки: {}", e.getMessage());
        }
    }

    private void startScheduler() {
        scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "archaeo-scheduler");
            thread.setDaemon(true);
            return thread;
        });
        // Ежечасное обслуживание: устаревший кеш и автоматическая резервная
        // копия SQLite. Полные окна расписаний настраиваются в админ-панели.
        scheduler.scheduleAtFixedRate(() -> {
            try {
                apiCacheService.cleanupExpired();
                if (settingsService.getBoolean("backup.auto", true)) {
                    var backup = new de.archaeo.service.BackupService(config, dataSources, activeKind);
                    backup.create();
                }
                new de.archaeo.service.ExportScheduleService(activeDataSource(), activeKind,
                        config.dataDir().resolve("exports"), auditService).runDue();
            } catch (RuntimeException e) {
                log.warn("Плановая задача обслуживания не выполнена: {}", e.getMessage());
            }
        }, 1, 6, TimeUnit.HOURS);
        connectivityMonitor = new ConnectivityMonitor(backgroundSyncService, settingsService, scheduler);
        connectivityMonitor.start();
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

    public SyncService syncService() {
        return requireInitialized(backgroundSyncService, "синхронизация");
    }

    public SyncService syncService(AuthSession session) {
        return new SyncService(config, dataSources, activeKind, session, settingsService, secretVault);
    }

    public ConnectivityMonitor connectivityMonitor() {
        return connectivityMonitor;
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

    public UserProfileService userProfileService() {
        return requireInitialized(userProfileService, "профиль пользователя");
    }

    public SavedFilterService savedFilterService() {
        return requireInitialized(savedFilterService, "сохранённые фильтры");
    }

    public NotificationService notificationService() {
        return requireInitialized(notificationService, "уведомления");
    }

    public PhotoService photoService(AuthSession session) {
        return new PhotoService(dataSources.sqliteDataSource(), config.dataDir(), auditService, session);
    }

    public RegistrationService registrationService() {
        return requireInitialized(registrationService, "регистрация");
    }

    public ApiCacheService apiCacheService() {
        return requireInitialized(apiCacheService, "кеш API");
    }

    public ApiConfigService apiConfigService() {
        return requireInitialized(apiConfigService, "настройки API");
    }

    public HttpApiClient httpApiClient() {
        return requireInitialized(httpApiClient, "HTTP-клиент");
    }

    public WikidataClient wikidataClient() {
        return requireInitialized(wikidataClient, "Wikidata");
    }

    public OsmClient osmClient() {
        return requireInitialized(osmClient, "OpenStreetMap");
    }

    public DemoMuseumProvider demoMuseumProvider() {
        return requireInitialized(demoMuseumProvider, "демо-музей");
    }

    public EuropeanaProvider europeanaProvider() {
        return requireInitialized(europeanaProvider, "Europeana");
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
            if (scheduler != null) {
                scheduler.shutdownNow();
            }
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
