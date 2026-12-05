package de.archaeo.service;

import de.archaeo.db.DatabaseKind;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Настройки в app_setting.
 *
 * <p>Чтение идёт из кеша, запись — в одном фоновом потоке, чтобы UI никогда
 * не обращался к БД напрямую. {@link #flush()} дожидается записи при выходе.</p>
 */
public final class SettingsService implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(SettingsService.class);

    private final DataSource dataSource;
    private final DatabaseKind kind;
    private final Map<String, String> cache = new ConcurrentHashMap<>();
    private final ExecutorService writer = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "archaeo-settings-writer");
        thread.setDaemon(true);
        return thread;
    });
    private volatile boolean closed;

    public SettingsService(DataSource dataSource, DatabaseKind kind) {
        this.dataSource = dataSource;
        this.kind = kind;
        load();
    }

    private void load() {
        String sql = "SELECT key, value FROM app_setting";
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(sql)) {
            while (rs.next()) {
                String key = rs.getString(1);
                String value = rs.getString(2);
                if (key != null && value != null) {
                    cache.put(key, value);
                }
            }
        } catch (Exception e) {
            log.warn("Не удалось прочитать app_setting: {}", e.getMessage());
        }
    }

    public String get(String key, String fallback) {
        String value = cache.get(key);
        return value == null || value.isBlank() ? fallback : value;
    }

    public boolean getBoolean(String key, boolean fallback) {
        String value = cache.get(key);
        if (value == null || value.isBlank()) {
            return fallback;
        }
        return switch (value.toLowerCase()) {
            case "true", "1", "yes", "on" -> true;
            case "false", "0", "no", "off" -> false;
            default -> fallback;
        };
    }

    public int getInt(String key, int fallback) {
        String value = cache.get(key);
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public double getDouble(String key, double fallback) {
        String value = cache.get(key);
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            return Double.parseDouble(value.replace(',', '.'));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public void set(String key, String value) {
        if (closed) {
            return;
        }
        String next = value == null ? "" : value;
        String previous = cache.put(key, next);
        if (next.equals(previous)) {
            return;
        }
        writer.submit(() -> persist(key, next));
    }

    public void setBoolean(String key, boolean value) {
        set(key, Boolean.toString(value));
    }

    public Map<String, String> snapshot() {
        return Map.copyOf(cache);
    }

    private void persist(String key, String value) {
        String sql = kind == DatabaseKind.POSTGRES
                ? "INSERT INTO app_setting (key, value, updated_at) VALUES (?, ?, CURRENT_TIMESTAMP) "
                + "ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value, updated_at = EXCLUDED.updated_at"
                : "INSERT INTO app_setting (key, value, updated_at) VALUES (?, ?, "
                + "strftime('%Y-%m-%dT%H:%M:%fZ', 'now')) "
                + "ON CONFLICT (key) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, key);
            statement.setString(2, value);
            statement.executeUpdate();
        } catch (Exception e) {
            log.warn("Не удалось сохранить настройку {}: {}", key, e.getMessage());
        }
    }

    public void flush() {
        try {
            writer.submit(() -> {
            }).get(5, TimeUnit.SECONDS);
        } catch (Exception e) {
            log.warn("Не удалось дождаться записи настроек: {}", e.getMessage());
        }
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        flush();
        writer.shutdown();
        try {
            writer.awaitTermination(2, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
