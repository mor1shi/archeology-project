package de.archaeo.service;

import de.archaeo.db.DatabaseKind;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

/**
 * Дисковый кеш ответов внешних API.
 *
 * <p>Просроченная запись не удаляется: при недоступном источнике UI получает
 * её со статусом stale и показывает дату получения — это важнее, чем пустой
 * экран.</p>
 */
public final class ApiCacheService {
    private final DataSource dataSource;
    private final DatabaseKind kind;

    public ApiCacheService(DataSource dataSource, DatabaseKind kind) {
        this.dataSource = dataSource;
        this.kind = kind;
    }

    public CacheLookup lookup(String source, String key) {
        String sql = "SELECT payload, status, http_status, fetched_at, expires_at, ttl_seconds, etag, error_text "
                + "FROM api_cache WHERE source = ? AND cache_key = ?";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, source);
            statement.setString(2, key);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                Instant fetchedAt = instant(rs.getObject(4));
                Instant expiresAt = instant(rs.getObject(5));
                boolean expired = expiresAt == null || expiresAt.isBefore(Instant.now());
                return new CacheLookup(rs.getString(1), expired ? "stale" : rs.getString(2),
                        rs.getInt(3), fetchedAt, expiresAt, rs.getInt(6), rs.getString(7),
                        rs.getString(8), expired);
            }
        } catch (SQLException e) {
            return null;
        }
    }

    public void put(String source, String key, String payload, int httpStatus, long ttlSeconds,
                    String etag) {
        Instant now = Instant.now();
        Instant expires = now.plusSeconds(Math.max(1, ttlSeconds));
        String sql = "INSERT INTO api_cache (source, cache_key, payload, status, http_status, fetched_at, "
                + "ttl_seconds, expires_at, etag, error_text) VALUES (?, ?, ?, 'fresh', ?, ?, ?, ?, ?, NULL) "
                + "ON CONFLICT (source, cache_key) DO UPDATE SET payload = excluded.payload, "
                + "status = 'fresh', http_status = excluded.http_status, fetched_at = excluded.fetched_at, "
                + "ttl_seconds = excluded.ttl_seconds, expires_at = excluded.expires_at, "
                + "etag = excluded.etag, error_text = NULL";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, source);
            statement.setString(2, key);
            statement.setString(3, payload);
            statement.setInt(4, httpStatus);
            bindInstant(statement, 5, now);
            statement.setLong(6, Math.max(1, ttlSeconds));
            bindInstant(statement, 7, expires);
            statement.setString(8, etag);
            statement.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось записать кеш API", e);
        }
    }

    public void markError(String source, String key, int httpStatus, String error) {
        String sql = "INSERT INTO api_cache (source, cache_key, payload, status, http_status, fetched_at, "
                + "ttl_seconds, expires_at, error_text) VALUES (?, ?, '{}', 'error', ?, ?, 60, ?, ?) "
                + "ON CONFLICT (source, cache_key) DO UPDATE SET status = 'error', "
                + "http_status = excluded.http_status, error_text = excluded.error_text, fetched_at = excluded.fetched_at";
        Instant now = Instant.now();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, source);
            statement.setString(2, key);
            statement.setInt(3, httpStatus);
            bindInstant(statement, 4, now);
            bindInstant(statement, 5, now.plusSeconds(60));
            statement.setString(6, error);
            statement.executeUpdate();
        } catch (SQLException ignored) {
            // Кеш ошибки не должен ломать основной сценарий.
        }
    }

    private void markStale(String source, String key) {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE api_cache SET status = 'stale' WHERE source = ? AND cache_key = ? AND status = 'fresh'")) {
            statement.setString(1, source);
            statement.setString(2, key);
            statement.executeUpdate();
        } catch (SQLException ignored) {
            // Не критично.
        }
    }

    public int invalidate(String source, String key) {
        String sql = source == null && key == null ? "DELETE FROM api_cache"
                : source != null && key != null ? "DELETE FROM api_cache WHERE source = ? AND cache_key = ?"
                : source != null ? "DELETE FROM api_cache WHERE source = ?"
                : "DELETE FROM api_cache WHERE cache_key = ?";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            if (source != null && key != null) {
                statement.setString(1, source);
                statement.setString(2, key);
            } else if (source != null) {
                statement.setString(1, source);
            } else if (key != null) {
                statement.setString(1, key);
            }
            return statement.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось очистить кеш", e);
        }
    }

    public CacheStats stats() {
        String sql = "SELECT source, COUNT(*), SUM(CASE WHEN status = 'fresh' THEN 1 ELSE 0 END), "
                + "SUM(CASE WHEN status = 'stale' THEN 1 ELSE 0 END), "
                + "SUM(CASE WHEN status = 'error' THEN 1 ELSE 0 END) FROM api_cache GROUP BY source";
        List<SourceStats> bySource = new ArrayList<>();
        long total = 0;
        long fresh = 0;
        long stale = 0;
        long errors = 0;
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet rs = statement.executeQuery()) {
            while (rs.next()) {
                long count = rs.getLong(2);
                long freshCount = rs.getLong(3);
                long staleCount = rs.getLong(4);
                long errorCount = rs.getLong(5);
                total += count;
                fresh += freshCount;
                stale += staleCount;
                errors += errorCount;
                bySource.add(new SourceStats(rs.getString(1), count, freshCount, staleCount, errorCount));
            }
        } catch (SQLException ignored) {
            // Пустая статистика лучше падения экрана.
        }
        return new CacheStats(total, fresh, stale, errors, bySource);
    }

    public void logRequest(String source, String method, String url, Integer status, long durationMs,
                           boolean cacheHit, String error) {
        String sql = "INSERT INTO api_request_log (source, method, url, status_code, duration_ms, "
                + "cache_hit, error_text, requested_at) VALUES (?, ?, ?, ?, ?, ?, ?, "
                + (kind == DatabaseKind.POSTGRES ? "CURRENT_TIMESTAMP" : "strftime('%Y-%m-%dT%H:%M:%fZ', 'now')")
                + ")";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, source);
            statement.setString(2, method);
            statement.setString(3, url);
            if (status == null) {
                statement.setNull(4, Types.INTEGER);
            } else {
                statement.setInt(4, status);
            }
            statement.setLong(5, durationMs);
            statement.setBoolean(6, cacheHit);
            statement.setString(7, error);
            statement.executeUpdate();
        } catch (SQLException ignored) {
            // Журнал запросов не должен ломать запрос.
        }
    }

    public List<RequestLogEntry> recentRequests(int limit) {
        String sql = "SELECT source, method, url, status_code, duration_ms, cache_hit, error_text, requested_at "
                + "FROM api_request_log ORDER BY requested_at DESC LIMIT ?";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, Math.max(1, Math.min(limit, 1000)));
            try (ResultSet rs = statement.executeQuery()) {
                List<RequestLogEntry> result = new ArrayList<>();
                while (rs.next()) {
                    result.add(new RequestLogEntry(rs.getString(1), rs.getString(2), rs.getString(3),
                            rs.getObject(4) == null ? null : rs.getInt(4), rs.getLong(5),
                            rs.getInt(6) == 1, rs.getString(7), instant(rs.getObject(8))));
                }
                return result;
            }
        } catch (SQLException e) {
            return List.of();
        }
    }

    public int cleanupExpired() {
        String sql = "DELETE FROM api_cache WHERE expires_at < ?";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            bindInstant(statement, 1, Instant.now().minusSeconds(86_400));
            return statement.executeUpdate();
        } catch (SQLException e) {
            return 0;
        }
    }

    private void bindInstant(PreparedStatement statement, int index, Instant instant) throws SQLException {
        if (kind == DatabaseKind.POSTGRES) {
            statement.setObject(index, OffsetDateTime.ofInstant(instant, ZoneOffset.UTC));
        } else {
            statement.setString(index, instant.toString());
        }
    }

    private static Instant instant(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Timestamp timestamp) {
            return timestamp.toInstant();
        }
        if (value instanceof OffsetDateTime dateTime) {
            return dateTime.toInstant();
        }
        try {
            return Instant.parse(value.toString());
        } catch (RuntimeException e) {
            return null;
        }
    }

    public record CacheLookup(String payload, String status, Integer httpStatus, Instant fetchedAt,
                              Instant expiresAt, int ttlSeconds, String etag, String errorText,
                              boolean expired) {
    }

    public record CacheStats(long total, long fresh, long stale, long errors, List<SourceStats> bySource) {
    }

    public record SourceStats(String source, long total, long fresh, long stale, long errors) {
    }

    public record RequestLogEntry(String source, String method, String url, Integer status,
                                  long durationMs, boolean cacheHit, String error, Instant requestedAt) {
    }
}
