package de.archaeo.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.archaeo.db.DatabaseKind;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Именованные фильтры пользователей (таблица saved_filter). */
public final class SavedFilterService {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final TypeReference<Map<String, String>> MAP = new TypeReference<>() {
    };

    private final DataSource dataSource;
    private final DatabaseKind kind;

    public SavedFilterService(DataSource dataSource, DatabaseKind kind) {
        this.dataSource = dataSource;
        this.kind = kind;
    }

    public List<SavedFilter> list(int userId, String entity) {
        String sql = "SELECT filter_id, name, filter_json, is_default, created_at FROM saved_filter "
                + "WHERE created_by = ? AND entity = ? ORDER BY name";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, userId);
            statement.setString(2, entity);
            try (ResultSet rs = statement.executeQuery()) {
                List<SavedFilter> result = new ArrayList<>();
                while (rs.next()) {
                    result.add(new SavedFilter(rs.getLong(1), rs.getString(2),
                            parse(rs.getString(3)), rs.getInt(4) == 1, instant(rs.getObject(5))));
                }
                return result;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось прочитать сохранённые фильтры", e);
        }
    }

    public long save(int userId, String entity, String name, Map<String, String> values,
                     boolean makeDefault) {
        String json;
        try {
            json = JSON.writeValueAsString(values == null ? Map.of() : values);
        } catch (Exception e) {
            throw new IllegalArgumentException("Не удалось сериализовать фильтр", e);
        }
        String merged = kind == DatabaseKind.POSTGRES
                ? "INSERT INTO saved_filter (name, entity, filter_json, is_default, created_by, created_at) "
                + "VALUES (?, ?, ?, ?, ?, CURRENT_TIMESTAMP) "
                + "ON CONFLICT (created_by, entity, name) DO UPDATE SET filter_json = EXCLUDED.filter_json, "
                + "is_default = EXCLUDED.is_default RETURNING filter_id"
                : "INSERT INTO saved_filter (name, entity, filter_json, is_default, created_by, created_at) "
                + "VALUES (?, ?, ?, ?, ?, strftime('%Y-%m-%dT%H:%M:%fZ', 'now')) "
                + "ON CONFLICT (created_by, entity, name) DO UPDATE SET filter_json = excluded.filter_json, "
                + "is_default = excluded.is_default";
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                if (makeDefault) {
                    try (PreparedStatement clear = connection.prepareStatement(
                            "UPDATE saved_filter SET is_default = 0 WHERE created_by = ? AND entity = ?")) {
                        clear.setInt(1, userId);
                        clear.setString(2, entity);
                        clear.executeUpdate();
                    }
                }
                long id;
                if (kind == DatabaseKind.POSTGRES) {
                    try (PreparedStatement statement = connection.prepareStatement(merged)) {
                        bind(statement, userId, entity, name, json, makeDefault);
                        try (ResultSet rs = statement.executeQuery()) {
                            id = rs.next() ? rs.getLong(1) : 0;
                        }
                    }
                } else {
                    try (PreparedStatement statement = connection.prepareStatement(merged,
                            java.sql.Statement.RETURN_GENERATED_KEYS)) {
                        bind(statement, userId, entity, name, json, makeDefault);
                        statement.executeUpdate();
                        try (ResultSet keys = statement.getGeneratedKeys()) {
                            id = keys.next() ? keys.getLong(1) : 0;
                        }
                    }
                }
                connection.commit();
                return id;
            } catch (SQLException e) {
                connection.rollback();
                throw e;
            } finally {
                connection.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось сохранить фильтр: " + e.getMessage(), e);
        }
    }

    public void delete(int userId, long filterId) {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "DELETE FROM saved_filter WHERE filter_id = ? AND created_by = ?")) {
            statement.setLong(1, filterId);
            statement.setInt(2, userId);
            statement.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось удалить фильтр", e);
        }
    }

    private static void bind(PreparedStatement statement, int userId, String entity, String name,
                             String json, boolean makeDefault) throws SQLException {
        statement.setString(1, name);
        statement.setString(2, entity);
        statement.setString(3, json);
        statement.setBoolean(4, makeDefault);
        statement.setInt(5, userId);
    }

    private static Map<String, String> parse(String json) {
        try {
            return JSON.readValue(json, MAP);
        } catch (Exception e) {
            return new LinkedHashMap<>();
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

    public record SavedFilter(long id, String name, Map<String, String> values,
                              boolean isDefault, Instant createdAt) {
    }
}
