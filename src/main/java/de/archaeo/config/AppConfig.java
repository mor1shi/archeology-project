package de.archaeo.config;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Конфигурация приложения.
 *
 * <p>Порядок наложения слоёв (последний побеждает):
 * classpath:application.properties → внешний config.properties →
 * системные свойства {@code -Darchaeo.<key>=...} → переменные окружения
 * {@code ARCHAEO_*}.</p>
 */
public final class AppConfig {
    public static final String VERSION = "1.0.0";

    private static final String DEFAULT_RESOURCE = "/application.properties";
    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([^}]+)}");
    private static final int MAX_EXPANSION_DEPTH = 8;

    private static final Map<String, String> ENV_KEYS = Map.ofEntries(
            Map.entry("app.data.dir", "ARCHAEO_DATA_DIR"),
            Map.entry("app.locale", "ARCHAEO_LOCALE"),
            Map.entry("app.theme", "ARCHAEO_THEME"),
            Map.entry("app.demo.data", "ARCHAEO_DEMO_DATA"),
            Map.entry("db.mode", "ARCHAEO_DB_MODE"),
            Map.entry("db.pg.url", "ARCHAEO_PG_URL"),
            Map.entry("db.pg.user", "ARCHAEO_PG_USER"),
            Map.entry("db.pg.password", "ARCHAEO_PG_PASSWORD"),
            Map.entry("db.pg.pool.max", "ARCHAEO_PG_POOL_MAX"),
            Map.entry("db.pg.pool.min.idle", "ARCHAEO_PG_POOL_MIN_IDLE"),
            Map.entry("db.pg.connection.timeout.ms", "ARCHAEO_PG_CONNECTION_TIMEOUT_MS"),
            Map.entry("db.pg.validation.timeout.ms", "ARCHAEO_PG_VALIDATION_TIMEOUT_MS"),
            Map.entry("db.sqlite.file", "ARCHAEO_SQLITE_FILE"),
            Map.entry("db.sqlite.pool.max", "ARCHAEO_SQLITE_POOL_MAX"),
            Map.entry("db.sqlite.busy.timeout.ms", "ARCHAEO_SQLITE_BUSY_TIMEOUT_MS"),
            Map.entry("logging.dir", "ARCHAEO_LOGS_DIR")
    );

    private final Properties values;
    private final Path configFile;

    private final String appName;
    private final String appVersion;
    private final String locale;
    private final String theme;
    private final Path dataDir;
    private final Path loggingDir;
    private final boolean demoData;
    private final DbMode dbMode;
    private final Postgres postgres;
    private final Sqlite sqlite;

    private AppConfig(Properties values, Path configFile) {
        this.values = values;
        this.configFile = configFile;

        this.appName = text("app.name", "Археология Германии");
        this.appVersion = text("app.version", VERSION);
        this.locale = text("app.locale", "ru");
        this.theme = text("app.theme", "light");
        this.demoData = bool("app.demo.data", true);
        this.dbMode = DbMode.from(text("db.mode", "standalone"));
        this.dataDir = path("app.data.dir", Path.of(System.getProperty("user.home"), ".archaeo"));
        this.loggingDir = path("logging.dir", dataDir.resolve("logs"));

        this.sqlite = new Sqlite(
                path("db.sqlite.file", dataDir.resolve("archaeo.db")),
                positiveInt("db.sqlite.pool.max", 1),
                positiveInt("db.sqlite.busy.timeout.ms", 5_000)
        );

        this.postgres = new Postgres(
                text("db.pg.url", "jdbc:postgresql://localhost:5432/archaeo"),
                text("db.pg.user", "archaeo"),
                text("db.pg.password", ""),
                positiveInt("db.pg.pool.max", 10),
                nonNegativeInt("db.pg.pool.min.idle", 2),
                positiveInt("db.pg.connection.timeout.ms", 5_000),
                positiveInt("db.pg.validation.timeout.ms", 2_000)
        );

        validate();
    }

    public static AppConfig load() {
        return load(externalConfigPath(), System.getenv(), System.getProperties());
    }

    public static AppConfig load(Path externalConfig, Map<String, String> environment, Properties systemProperties) {
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(systemProperties, "systemProperties");

        Properties merged = new Properties();
        loadClasspathDefaults(merged);

        Path effectiveConfigFile = null;
        if (externalConfig != null && Files.isRegularFile(externalConfig)) {
            loadFile(merged, externalConfig);
            effectiveConfigFile = externalConfig.toAbsolutePath().normalize();
        }

        for (Map.Entry<String, String> entry : ENV_KEYS.entrySet()) {
            String systemValue = systemProperties.getProperty("archaeo." + entry.getKey());
            if (systemValue != null && !systemValue.isBlank()) {
                merged.setProperty(entry.getKey(), systemValue);
            }
            String envValue = environment.get(entry.getValue());
            if (envValue != null && !envValue.isBlank()) {
                merged.setProperty(entry.getKey(), envValue);
            }
        }

        expandAll(merged, environment, systemProperties);
        return new AppConfig(merged, effectiveConfigFile);
    }

    public static Path externalConfigPath() {
        String fromSystem = System.getProperty("archaeo.config");
        if (fromSystem != null && !fromSystem.isBlank()) {
            return Path.of(fromSystem);
        }
        String fromEnv = System.getenv("ARCHAEO_CONFIG");
        if (fromEnv != null && !fromEnv.isBlank()) {
            return Path.of(fromEnv);
        }
        return Path.of("config.properties");
    }

    private static void loadClasspathDefaults(Properties target) {
        try (InputStream in = AppConfig.class.getResourceAsStream(DEFAULT_RESOURCE)) {
            if (in == null) {
                throw new ConfigException("Не найден classpath-ресурс " + DEFAULT_RESOURCE);
            }
            target.load(new java.io.InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new ConfigException("Не удалось прочитать " + DEFAULT_RESOURCE, e);
        }
    }

    private static void loadFile(Properties target, Path file) {
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            target.load(reader);
        } catch (IOException e) {
            throw new ConfigException("Не удалось прочитать конфигурацию " + file, e);
        }
    }

    private static void expandAll(Properties properties, Map<String, String> environment, Properties systemProperties) {
        for (String key : properties.stringPropertyNames()) {
            properties.setProperty(key, expand(properties.getProperty(key), properties, environment, systemProperties, 0));
        }
    }

    private static String expand(String value, Properties properties, Map<String, String> environment,
                                 Properties systemProperties, int depth) {
        if (value == null || depth > MAX_EXPANSION_DEPTH) {
            return value;
        }
        Matcher matcher = PLACEHOLDER.matcher(value);
        StringBuilder result = new StringBuilder();
        boolean changed = false;
        while (matcher.find()) {
            String token = matcher.group(1);
            String replacement = properties.getProperty(token);
            if (replacement == null) {
                replacement = systemProperties.getProperty(token);
            }
            if (replacement == null) {
                replacement = environment.get(token);
            }
            if (replacement != null) {
                changed = true;
                matcher.appendReplacement(result, Matcher.quoteReplacement(replacement));
            } else {
                matcher.appendReplacement(result, Matcher.quoteReplacement(matcher.group()));
            }
        }
        matcher.appendTail(result);
        return changed ? expand(result.toString(), properties, environment, systemProperties, depth + 1) : result.toString();
    }

    private void validate() {
        if (appName.isBlank()) {
            throw new ConfigException("app.name не может быть пустым");
        }
        if (dbMode.usesPostgres()) {
            if (!postgres.url().startsWith("jdbc:postgresql:")) {
                throw new ConfigException("db.pg.url должен начинаться с jdbc:postgresql:");
            }
            if (postgres.user().isBlank()) {
                throw new ConfigException("db.pg.user не может быть пустым в режиме online");
            }
            if (postgres.poolMinIdle() > postgres.poolMax()) {
                throw new ConfigException("db.pg.pool.min.idle не может быть больше db.pg.pool.max");
            }
        }
        if (sqlite.poolMax() < 1) {
            throw new ConfigException("db.sqlite.pool.max должен быть не меньше 1");
        }
    }

    private String text(String key, String fallback) {
        String value = values.getProperty(key);
        if (value == null || value.isBlank()) {
            return fallback;
        }
        return value.trim();
    }

    private Path path(String key, Path fallback) {
        String raw = text(key, null);
        if (raw == null) {
            return fallback.toAbsolutePath().normalize();
        }
        if (raw.startsWith("~")) {
            raw = System.getProperty("user.home") + raw.substring(1);
        }
        return Path.of(raw).toAbsolutePath().normalize();
    }

    private int positiveInt(String key, int fallback) {
        int value = intValue(key, fallback);
        if (value < 1) {
            throw new ConfigException(key + " должен быть положительным, получено " + value);
        }
        return value;
    }

    private int nonNegativeInt(String key, int fallback) {
        int value = intValue(key, fallback);
        if (value < 0) {
            throw new ConfigException(key + " не может быть отрицательным, получено " + value);
        }
        return value;
    }

    private int intValue(String key, int fallback) {
        String raw = text(key, null);
        if (raw == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            throw new ConfigException("Ожидалось целое число в " + key + ", получено '" + raw + "'", e);
        }
    }

    private boolean bool(String key, boolean fallback) {
        String raw = text(key, null);
        if (raw == null) {
            return fallback;
        }
        return switch (raw.toLowerCase(Locale.ROOT)) {
            case "true", "1", "yes", "on", "да" -> true;
            case "false", "0", "no", "off", "нет" -> false;
            default -> throw new ConfigException("Ожидалось true/false в " + key + ", получено '" + raw + "'");
        };
    }

    public String appName() {
        return appName;
    }

    public String appVersion() {
        return appVersion;
    }

    public String locale() {
        return locale;
    }

    public String theme() {
        return theme;
    }

    public Path dataDir() {
        return dataDir;
    }

    public Path loggingDir() {
        return loggingDir;
    }

    public boolean demoData() {
        return demoData;
    }

    public DbMode dbMode() {
        return dbMode;
    }

    public Postgres postgres() {
        return postgres;
    }

    public Sqlite sqlite() {
        return sqlite;
    }

    public Path configFile() {
        return configFile;
    }

    /** Копия конфигурации с другим режимом БД (для переключателя на экране входа). */
    public AppConfig withDbMode(DbMode mode) {
        Properties copy = new Properties();
        copy.putAll(values);
        copy.setProperty("db.mode", mode.id());
        return new AppConfig(copy, configFile);
    }

    public String summary() {
        StringBuilder sb = new StringBuilder();
        sb.append("режим=").append(dbMode.id())
                .append(", SQLite=").append(sqlite.file());
        if (dbMode.usesPostgres()) {
            sb.append(", PostgreSQL=").append(postgres.url())
                    .append(" (user=").append(postgres.user()).append(')');
        }
        if (configFile != null) {
            sb.append(", config=").append(configFile);
        }
        return sb.toString();
    }

    @Override
    public String toString() {
        return "AppConfig{" + summary() + '}';
    }

    public record Postgres(
            String url,
            String user,
            String password,
            int poolMax,
            int poolMinIdle,
            int connectionTimeoutMs,
            int validationTimeoutMs
    ) {
        @Override
        public String toString() {
            return "Postgres{url='" + url + "', user='" + user + "', password=***, poolMax=" + poolMax + '}';
        }
    }

    public record Sqlite(Path file, int poolMax, int busyTimeoutMs) {
    }
}
