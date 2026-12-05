package de.archaeo.service;

import de.archaeo.db.DatabaseKind;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Журнал уведомлений и счётчик непрочитанных. */
public final class NotificationService {
    private final DataSource dataSource;
    private final DatabaseKind kind;

    public NotificationService(DataSource dataSource, DatabaseKind kind) {
        this.dataSource = dataSource;
        this.kind = kind;
    }

    public long create(Integer userId, String type, String title, String message,
                       String entity, String entityId) {
        String sql = "INSERT INTO notification (user_id, type, title, message, entity, entity_id, is_read, created_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, 0, "
                + (kind == DatabaseKind.POSTGRES ? "CURRENT_TIMESTAMP" : "strftime('%Y-%m-%dT%H:%M:%fZ', 'now')")
                + ")";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql,
                     java.sql.Statement.RETURN_GENERATED_KEYS)) {
            if (userId == null) {
                statement.setNull(1, java.sql.Types.INTEGER);
            } else {
                statement.setInt(1, userId);
            }
            statement.setString(2, type == null ? "info" : type);
            statement.setString(3, title);
            statement.setString(4, message);
            statement.setString(5, entity);
            statement.setString(6, entityId);
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                return keys.next() ? keys.getLong(1) : 0;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось создать уведомление", e);
        }
    }

    public List<Notification> list(Integer userId, boolean onlyUnread, int limit) {
        String sql = "SELECT notification_id, type, title, message, entity, entity_id, is_read, created_at "
                + "FROM notification WHERE (user_id = ? OR user_id IS NULL) "
                + (onlyUnread ? "AND is_read = 0 " : "")
                + "ORDER BY created_at DESC LIMIT ?";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            if (userId == null) {
                statement.setNull(1, java.sql.Types.INTEGER);
            } else {
                statement.setInt(1, userId);
            }
            statement.setInt(2, Math.max(1, Math.min(limit, 1000)));
            try (ResultSet rs = statement.executeQuery()) {
                List<Notification> result = new ArrayList<>();
                while (rs.next()) {
                    result.add(new Notification(rs.getLong(1), rs.getString(2), rs.getString(3),
                            rs.getString(4), rs.getString(5), rs.getString(6),
                            rs.getInt(7) == 1, instant(rs.getObject(8))));
                }
                return result;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось прочитать уведомления", e);
        }
    }

    public long unreadCount(Integer userId) {
        String sql = "SELECT COUNT(*) FROM notification WHERE (user_id = ? OR user_id IS NULL) AND is_read = 0";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            if (userId == null) {
                statement.setNull(1, java.sql.Types.INTEGER);
            } else {
                statement.setInt(1, userId);
            }
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        } catch (SQLException e) {
            return 0;
        }
    }

    public void markRead(long notificationId) {
        String sql = "UPDATE notification SET is_read = 1, read_at = "
                + (kind == DatabaseKind.POSTGRES ? "CURRENT_TIMESTAMP" : "strftime('%Y-%m-%dT%H:%M:%fZ', 'now')")
                + " WHERE notification_id = ?";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, notificationId);
            statement.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось отметить уведомление", e);
        }
    }

    public void markAllRead(Integer userId) {
        String sql = "UPDATE notification SET is_read = 1 WHERE (user_id = ? OR user_id IS NULL) AND is_read = 0";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            if (userId == null) {
                statement.setNull(1, java.sql.Types.INTEGER);
            } else {
                statement.setInt(1, userId);
            }
            statement.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось отметить уведомления", e);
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

    public record Notification(long id, String type, String title, String message, String entity,
                               String entityId, boolean read, Instant createdAt) {
    }
}
