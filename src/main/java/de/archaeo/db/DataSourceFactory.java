package de.archaeo.db;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import de.archaeo.config.AppConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.sqlite.SQLiteConfig;
import org.sqlite.SQLiteDataSource;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Set;

/**
 * Создаёт и хранит пулы соединений.
 *
 * <p>SQLite настроен на WAL, внешние ключи и один писатель. Пул PostgreSQL
 * создаётся лениво и не мешает запуску в автономном режиме; при недоступном
 * сервере приложение продолжает работать на SQLite.</p>
 */
public final class DataSourceFactory implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(DataSourceFactory.class);

    private final AppConfig config;
    private final HikariDataSource sqlite;
    private final HikariDataSource sqliteMigrations;
    private final HikariDataSource postgres;
    private volatile String lastPostgresError;
    private volatile boolean closed;

    public DataSourceFactory(AppConfig config) {
        this.config = config;
        prepareSqliteFile(config.sqlite().file());
        this.sqlite = createSqlitePool(config, true, "archaeo-sqlite", config.sqlite().poolMax());
        // Отдельный пул для Flyway: её служебная таблица хранит время в формате
        // SQLite CURRENT_TIMESTAMP, а приложение — в ISO-8601 UTC.
        this.sqliteMigrations = createSqlitePool(config, false, "archaeo-sqlite-migrations", 1);
        this.postgres = config.dbMode().usesPostgres() ? createPostgresPool(config) : null;
        log.info("Пулы БД инициализированы: {}", config.summary());
    }

    private static void prepareSqliteFile(Path file) {
        try {
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            if (!Files.exists(file)) {
                Files.createFile(file);
                try {
                    Set<PosixFilePermission> permissions = PosixFilePermissions.fromString("rw-------");
                    Files.setPosixFilePermissions(file, permissions);
                } catch (UnsupportedOperationException ignored) {
                    // Windows: права выставляются ACL, отдельная настройка не нужна.
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("Не удалось подготовить файл SQLite: " + file, e);
        }
    }

    private static HikariDataSource createSqlitePool(AppConfig config, boolean isoDates,
                                                     String poolName, int maxPoolSize) {
        SQLiteConfig sqliteConfig = new SQLiteConfig();
        sqliteConfig.enforceForeignKeys(true);
        sqliteConfig.setJournalMode(SQLiteConfig.JournalMode.WAL);
        sqliteConfig.setSynchronous(SQLiteConfig.SynchronousMode.NORMAL);
        sqliteConfig.setBusyTimeout(config.sqlite().busyTimeoutMs());
        sqliteConfig.setTempStore(SQLiteConfig.TempStore.MEMORY);
        if (isoDates) {
            // Единый ISO-8601 UTC-формат совпадает с миграциями и JPA.
            sqliteConfig.setDateClass("TEXT");
            sqliteConfig.setDateStringFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'");
        }

        SQLiteDataSource sqliteDataSource = new SQLiteDataSource(sqliteConfig);
        sqliteDataSource.setUrl("jdbc:sqlite:" + config.sqlite().file());

        HikariConfig hikari = new HikariConfig();
        hikari.setPoolName(poolName);
        hikari.setDataSource(sqliteDataSource);
        hikari.setMaximumPoolSize(maxPoolSize);
        hikari.setMinimumIdle(maxPoolSize);
        hikari.setConnectionTimeout(10_000);
        hikari.setValidationTimeout(5_000);
        hikari.setInitializationFailTimeout(10_000);
        hikari.setConnectionInitSql("PRAGMA foreign_keys=ON");
        hikari.setAutoCommit(true);
        return new HikariDataSource(hikari);
    }

    private static HikariDataSource createPostgresPool(AppConfig config) {
        HikariConfig hikari = new HikariConfig();
        hikari.setPoolName("archaeo-postgres");
        hikari.setJdbcUrl(config.postgres().url());
        hikari.setUsername(config.postgres().user());
        hikari.setPassword(config.postgres().password());
        hikari.setDriverClassName("org.postgresql.Driver");
        hikari.setMaximumPoolSize(config.postgres().poolMax());
        hikari.setMinimumIdle(config.postgres().poolMinIdle());
        hikari.setConnectionTimeout(config.postgres().connectionTimeoutMs());
        hikari.setValidationTimeout(config.postgres().validationTimeoutMs());
        hikari.setIdleTimeout(600_000);
        hikari.setMaxLifetime(1_800_000);
        hikari.setKeepaliveTime(60_000);
        // Не валим запуск приложения, если сервер недоступен: работаем на SQLite.
        hikari.setInitializationFailTimeout(-1);
        return new HikariDataSource(hikari);
    }

    public DataSource primaryDataSource() {
        return config.dbMode().usesPostgres() ? postgresDataSource() : sqliteDataSource();
    }

    public DataSource sqliteDataSource() {
        return sqlite;
    }

    /** Отдельный пул для Flyway и отката: служебные timestamp в формате SQLite. */
    public DataSource sqliteMigrationDataSource() {
        return sqliteMigrations;
    }

    public DataSource postgresDataSource() {
        if (postgres == null) {
            throw new IllegalStateException("PostgreSQL не настроен в режиме " + config.dbMode().id());
        }
        return postgres;
    }

    public boolean postgresConfigured() {
        return postgres != null;
    }

    public boolean postgresAvailable() {
        if (postgres == null) {
            return false;
        }
        try (Connection connection = postgres.getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("SELECT 1");
            lastPostgresError = null;
            return true;
        } catch (SQLException e) {
            lastPostgresError = e.getMessage();
            return false;
        }
    }

    public boolean sqliteAvailable() {
        try (Connection connection = sqlite.getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("SELECT 1");
            return true;
        } catch (SQLException e) {
            log.error("SQLite недоступен: {}", e.getMessage());
            return false;
        }
    }

    public String lastPostgresError() {
        return lastPostgresError;
    }

    public Path sqlitePath() {
        return config.sqlite().file();
    }

    public Health health() {
        return new Health(sqliteAvailable(), postgresAvailable(), lastPostgresError);
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        if (postgres != null) {
            postgres.close();
        }
        sqliteMigrations.close();
        sqlite.close();
        log.info("Пулы БД закрыты");
    }

    public record Health(boolean sqlite, boolean postgres, String postgresError) {
    }
}
