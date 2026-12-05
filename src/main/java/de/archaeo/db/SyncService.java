package de.archaeo.db;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.archaeo.config.AppConfig;
import de.archaeo.domain.meta.EntityType;
import de.archaeo.domain.meta.FieldDef;
import de.archaeo.security.AuthSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Очередь изменений SQLite и отправка в PostgreSQL.
 *
 * <p>В онлайн-режиме рабочая запись идёт в PostgreSQL, а локальная очередь
 * хранит событие для реплики. Если PostgreSQL был недоступен, приложение
 * работало на SQLite и события остаются pending до успешного push. Конфликт
 * обнаруживается по row_version и UUID; пользователь выбирает локальную или
 * серверную версию (merge применяет непустые локальные поля).</p>
 */
public final class SyncService {
    private static final Logger log = LoggerFactory.getLogger(SyncService.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {
    };

    private final AppConfig config;
    private final DataSourceFactory dataSources;
    private final DatabaseKind activeKind;
    private final AuthSession session;

    public SyncService(AppConfig config, DataSourceFactory dataSources, DatabaseKind activeKind,
                       AuthSession session) {
        this.config = config;
        this.dataSources = dataSources;
        this.activeKind = activeKind;
        this.session = session;
    }

    public void record(String entity, Object entityId, String op, Map<String, Object> payload,
                       int baseVersion) {
        String id = String.valueOf(entityId);
        String json;
        try {
            json = JSON.writeValueAsString(payload == null ? Map.of() : payload);
        } catch (Exception e) {
            log.warn("Не удалось сериализовать событие синхронизации: {}", e.getMessage());
            return;
        }
        String syncUuid = payload == null ? null : string(payload.get("sync_uuid"));
        String status = activeKind == DatabaseKind.POSTGRES ? "synced" : "pending";
        String sql = "INSERT INTO sync_queue (event_id, entity, entity_id, entity_uuid, op, payload, "
                + "base_version, device_id, user_id, created_at, status, attempts) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)";
        try (Connection connection = dataSources.sqliteDataSource().getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, UUID.randomUUID().toString());
            statement.setString(2, entity);
            statement.setString(3, id);
            statement.setString(4, syncUuid);
            statement.setString(5, op);
            statement.setString(6, json);
            statement.setInt(7, baseVersion);
            statement.setString(8, "desktop");
            if (session == null) {
                statement.setNull(9, java.sql.Types.INTEGER);
            } else {
                statement.setInt(9, session.userId());
            }
            statement.setString(10, Instant.now().toString());
            statement.setString(11, status);
            statement.executeUpdate();
        } catch (SQLException e) {
            log.warn("Не удалось записать событие синхронизации: {}", e.getMessage());
        }
    }

    public List<QueueItem> queue(String status, int limit) {
        String sql = "SELECT queue_id, event_id, entity, entity_id, entity_uuid, op, payload, "
                + "base_version, created_at, status, attempts, last_error FROM sync_queue "
                + (status == null || status.isBlank() ? "" : "WHERE status = ? ")
                + "ORDER BY created_at LIMIT ?";
        try (Connection connection = dataSources.sqliteDataSource().getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            int index = 1;
            if (status != null && !status.isBlank()) {
                statement.setString(index++, status);
            }
            statement.setInt(index, Math.max(1, Math.min(limit, 5000)));
            try (ResultSet rs = statement.executeQuery()) {
                List<QueueItem> result = new ArrayList<>();
                while (rs.next()) {
                    result.add(new QueueItem(rs.getLong(1), rs.getString(2), rs.getString(3),
                            rs.getString(4), rs.getString(5), rs.getString(6),
                            parse(rs.getString(7)), rs.getInt(8), instant(rs.getObject(9)),
                            rs.getString(10), rs.getInt(11), rs.getString(12)));
                }
                return result;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось прочитать очередь синхронизации", e);
        }
    }

    public long pendingCount() {
        try (Connection connection = dataSources.sqliteDataSource().getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT COUNT(*) FROM sync_queue WHERE status IN ('pending', 'failed')");
             ResultSet rs = statement.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (SQLException e) {
            return 0;
        }
    }

    public long conflictCount() {
        try (Connection connection = dataSources.sqliteDataSource().getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT COUNT(*) FROM sync_queue WHERE status = 'conflict'");
             ResultSet rs = statement.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (SQLException e) {
            return 0;
        }
    }

    /** Пробует отправить pending-события в PostgreSQL; возвращает число применённых. */
    public PushReport push() {
        if (!dataSources.postgresAvailable()) {
            return new PushReport(0, 0, 0, "PostgreSQL недоступен");
        }
        List<QueueItem> pending = queue("pending", 1000);
        int applied = 0;
        int conflicts = 0;
        int failed = 0;
        for (QueueItem item : pending) {
            try {
                EntityType type = entityType(item.entity());
                if (type == null) {
                    mark(item.queueId(), "failed", "Неизвестная сущность " + item.entity());
                    failed++;
                    continue;
                }
                if (hasConflict(item, type)) {
                    mark(item.queueId(), "conflict", "Версия на сервере новее");
                    conflicts++;
                    continue;
                }
                apply(item, type);
                mark(item.queueId(), "synced", null);
                applied++;
            } catch (RuntimeException | SQLException e) {
                failed++;
                mark(item.queueId(), "failed", e.getMessage());
                log.warn("Не удалось синхронизировать {} #{}: {}", item.entity(),
                        item.entityId(), e.getMessage());
            }
        }
        return new PushReport(applied, conflicts, failed, null);
    }

    public void resolve(long queueId, Resolution resolution) {
        QueueItem item = queue("conflict", 5000).stream()
                .filter(candidate -> candidate.queueId() == queueId).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Конфликт не найден"));
        EntityType type = entityType(item.entity());
        if (type == null) {
            throw new IllegalArgumentException("Неизвестная сущность");
        }
        switch (resolution) {
            case LOCAL -> {
                try {
                    apply(item, type);
                    mark(queueId, "synced", null);
                } catch (SQLException e) {
                    throw new IllegalStateException("Не удалось применить локальную версию", e);
                }
            }
            case SERVER -> mark(queueId, "synced", "Принята серверная версия");
            case MERGE -> {
                try {
                    merge(item, type);
                    mark(queueId, "synced", "Выполнено слияние");
                } catch (SQLException e) {
                    throw new IllegalStateException("Не удалось выполнить слияние", e);
                }
            }
        }
    }

    public void retryFailed() {
        try (Connection connection = dataSources.sqliteDataSource().getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE sync_queue SET status = 'pending', last_error = NULL WHERE status = 'failed'")) {
            statement.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось вернуть ошибки в очередь", e);
        }
    }

    /** Копирует актуальные строки выбранной сущности из PostgreSQL в SQLite-реплику. */
    public int refreshReplica(EntityType type) {
        if (!dataSources.postgresAvailable()) {
            throw new IllegalStateException("PostgreSQL недоступен");
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        String select = "SELECT * FROM " + type.table();
        try (Connection source = dataSources.postgresDataSource().getConnection();
             PreparedStatement statement = source.prepareStatement(select);
             ResultSet rs = statement.executeQuery()) {
            while (rs.next()) {
                rows.add(readRow(rs));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось прочитать PostgreSQL: " + e.getMessage(), e);
        }
        int copied = 0;
        try (Connection target = dataSources.sqliteDataSource().getConnection()) {
            target.setAutoCommit(false);
            try {
                for (Map<String, Object> row : rows) {
                    upsertReplica(target, type, row);
                    copied++;
                }
                target.commit();
            } catch (SQLException e) {
                target.rollback();
                throw e;
            } finally {
                target.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось обновить SQLite-реплику: " + e.getMessage(), e);
        }
        return copied;
    }

    private boolean hasConflict(QueueItem item, EntityType type) throws SQLException {
        if (item.entityUuid() == null) {
            return false;
        }
        String sql = "SELECT row_version FROM " + type.table() + " WHERE sync_uuid = ?";
        try (Connection connection = dataSources.postgresDataSource().getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, item.entityUuid());
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() && rs.getInt(1) > item.baseVersion();
            }
        }
    }

    private void apply(QueueItem item, EntityType type) throws SQLException {
        try (Connection connection = dataSources.postgresDataSource().getConnection()) {
            connection.setAutoCommit(false);
            try {
                Map<String, Object> payload = item.payload();
                if ("delete".equals(item.op())) {
                    updateDeleted(connection, type, payload, true);
                } else if ("restore".equals(item.op())) {
                    updateDeleted(connection, type, payload, false);
                } else if ("create".equals(item.op())) {
                    insert(connection, type, payload);
                } else {
                    update(connection, type, payload);
                }
                connection.commit();
            } catch (SQLException e) {
                connection.rollback();
                throw e;
            } finally {
                connection.setAutoCommit(true);
            }
        }
    }

    private void merge(QueueItem item, EntityType type) throws SQLException {
        try (Connection connection = dataSources.postgresDataSource().getConnection()) {
            connection.setAutoCommit(false);
            try {
                String select = "SELECT * FROM " + type.table() + " WHERE sync_uuid = ?";
                Map<String, Object> server = new LinkedHashMap<>();
                try (PreparedStatement statement = connection.prepareStatement(select)) {
                    statement.setString(1, item.entityUuid());
                    try (ResultSet rs = statement.executeQuery()) {
                        if (rs.next()) {
                            server.putAll(readRow(rs));
                        }
                    }
                }
                Map<String, Object> merged = new LinkedHashMap<>(server);
                item.payload().forEach((key, value) -> {
                    if (value != null && !String.valueOf(value).isBlank()) {
                        merged.put(key, value);
                    }
                });
                update(connection, type, merged);
                connection.commit();
            } catch (SQLException e) {
                connection.rollback();
                throw e;
            } finally {
                connection.setAutoCommit(true);
            }
        }
    }

    private void insert(Connection connection, EntityType type, Map<String, Object> payload)
            throws SQLException {
        List<FieldDef> fields = type.formFields().stream().filter(field -> !field.readOnly()).toList();
        StringBuilder names = new StringBuilder();
        StringBuilder marks = new StringBuilder();
        for (FieldDef field : fields) {
            if (!names.isEmpty()) {
                names.append(", ");
                marks.append(", ");
            }
            names.append(field.column());
            marks.append('?');
        }
        names.append(", sync_uuid, row_version");
        marks.append(", ?, 1");
        String sql = "INSERT INTO " + type.table() + " (" + names + ") VALUES (" + marks + ")";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            int index = 1;
            for (FieldDef field : fields) {
                bind(connection, statement, index++, field, payload.get(field.column()));
            }
            statement.setString(index, itemUuid(payload));
            statement.executeUpdate();
        }
    }

    private void update(Connection connection, EntityType type, Map<String, Object> payload)
            throws SQLException {
        List<FieldDef> fields = type.formFields().stream().filter(field -> !field.readOnly()).toList();
        StringBuilder set = new StringBuilder();
        for (FieldDef field : fields) {
            if (!set.isEmpty()) {
                set.append(", ");
            }
            set.append(field.column()).append(" = ?");
        }
        set.append(", row_version = COALESCE(row_version, 1) + 1");
        String sql = "UPDATE " + type.table() + " SET " + set + " WHERE sync_uuid = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            int index = 1;
            for (FieldDef field : fields) {
                bind(connection, statement, index++, field, payload.get(field.column()));
            }
            statement.setString(index, itemUuid(payload));
            statement.executeUpdate();
        }
    }

    private void updateDeleted(Connection connection, EntityType type, Map<String, Object> payload,
                               boolean deleted) throws SQLException {
        String sql = "UPDATE " + type.table() + " SET deleted_at = ?, deleted_by = ?, "
                + "row_version = COALESCE(row_version, 1) + 1 WHERE sync_uuid = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            if (deleted) {
                statement.setObject(1, OffsetDateTime.now(ZoneOffset.UTC));
                statement.setInt(2, session == null ? 0 : session.userId());
            } else {
                statement.setNull(1, java.sql.Types.TIMESTAMP_WITH_TIMEZONE);
                statement.setNull(2, java.sql.Types.INTEGER);
            }
            statement.setString(3, itemUuid(payload));
            statement.executeUpdate();
        }
    }

    private void upsertReplica(Connection target, EntityType type, Map<String, Object> row)
            throws SQLException {
        List<FieldDef> fields = new ArrayList<>(type.fields());
        StringBuilder names = new StringBuilder();
        StringBuilder marks = new StringBuilder();
        for (FieldDef field : fields) {
            if (!names.isEmpty()) {
                names.append(", ");
                marks.append(", ");
            }
            names.append(field.column());
            marks.append('?');
        }
        for (String extra : List.of("sync_uuid", "row_version", "deleted_at", "deleted_by",
                "created_at", "updated_at", "status", "published", "image_url")) {
            if (row.containsKey(extra) && fields.stream().noneMatch(f -> f.column().equals(extra))) {
                names.append(", ").append(extra);
                marks.append(", ?");
            }
        }
        String sql = "INSERT INTO " + type.table() + " (" + names + ") VALUES (" + marks + ") "
                + "ON CONFLICT (" + type.primaryKey() + ") DO UPDATE SET "
                + fields.stream().map(field -> field.column() + " = excluded." + field.column())
                .reduce((a, b) -> a + ", " + b).orElse("")
                + ", sync_uuid = excluded.sync_uuid, row_version = excluded.row_version, "
                + "deleted_at = excluded.deleted_at, deleted_by = excluded.deleted_by";
        try (PreparedStatement statement = target.prepareStatement(sql)) {
            int index = 1;
            for (FieldDef field : fields) {
                statement.setObject(index++, row.get(field.column()));
            }
            for (String extra : List.of("sync_uuid", "row_version", "deleted_at", "deleted_by",
                    "created_at", "updated_at", "status", "published", "image_url")) {
                if (row.containsKey(extra) && fields.stream().noneMatch(f -> f.column().equals(extra))) {
                    statement.setObject(index++, row.get(extra));
                }
            }
            statement.executeUpdate();
        }
    }

    private void mark(long queueId, String status, String error) {
        String sql = "UPDATE sync_queue SET status = ?, attempts = attempts + 1, last_error = ? WHERE queue_id = ?";
        try (Connection connection = dataSources.sqliteDataSource().getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, status);
            statement.setString(2, error);
            statement.setLong(3, queueId);
            statement.executeUpdate();
        } catch (SQLException e) {
            log.warn("Не удалось обновить событие синхронизации {}", queueId);
        }
    }

    private static void bind(Connection connection, PreparedStatement statement, int index,
                             FieldDef field, Object value) throws SQLException {
        if (value == null) {
            statement.setObject(index, null);
        } else if (field.kind() == de.archaeo.domain.meta.FieldKind.INTEGER
                || field.kind() == de.archaeo.domain.meta.FieldKind.FK) {
            statement.setInt(index, ((Number) value).intValue());
        } else if (field.kind() == de.archaeo.domain.meta.FieldKind.DECIMAL) {
            statement.setBigDecimal(index, new java.math.BigDecimal(String.valueOf(value)));
        } else if (field.kind() == de.archaeo.domain.meta.FieldKind.DATE) {
            statement.setDate(index, java.sql.Date.valueOf(String.valueOf(value)));
        } else if (field.kind() == de.archaeo.domain.meta.FieldKind.BOOLEAN) {
            statement.setBoolean(index, Boolean.parseBoolean(String.valueOf(value)));
        } else {
            statement.setString(index, String.valueOf(value));
        }
    }

    private static String itemUuid(Map<String, Object> payload) {
        String uuid = string(payload.get("sync_uuid"));
        if (uuid == null) {
            uuid = UUID.randomUUID().toString();
            payload.put("sync_uuid", uuid);
        }
        return uuid;
    }

    private static EntityType entityType(String table) {
        return EntityType.crudEntities().stream()
                .filter(type -> type.table().equals(table)).findFirst().orElse(null);
    }

    private static Map<String, Object> readRow(ResultSet rs) throws SQLException {
        java.sql.ResultSetMetaData meta = rs.getMetaData();
        Map<String, Object> row = new LinkedHashMap<>();
        for (int i = 1; i <= meta.getColumnCount(); i++) {
            Object value = rs.getObject(i);
            if (value instanceof Timestamp timestamp) {
                value = timestamp.toInstant().toString();
            } else if (value instanceof OffsetDateTime dateTime) {
                value = dateTime.toInstant().toString();
            } else if (value instanceof java.sql.Date date) {
                value = date.toLocalDate().toString();
            }
            row.put(meta.getColumnLabel(i).toLowerCase(), value);
        }
        return row;
    }

    private static Map<String, Object> parse(String json) {
        try {
            return JSON.readValue(json, MAP);
        } catch (Exception e) {
            return Map.of();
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

    private static String string(Object value) {
        return value == null || String.valueOf(value).isBlank() ? null : String.valueOf(value);
    }

    public enum Resolution {
        LOCAL, SERVER, MERGE
    }

    public record QueueItem(long queueId, String eventId, String entity, String entityId,
                            String entityUuid, String op, Map<String, Object> payload,
                            int baseVersion, Instant createdAt, String status, int attempts,
                            String lastError) {
    }

    public record PushReport(int applied, int conflicts, int failed, String error) {
    }
}
