package de.archaeo.db;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.archaeo.config.AppConfig;
import de.archaeo.security.SecretVault;
import de.archaeo.service.SettingsService;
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
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;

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
    private volatile AuthSession session;
    private final SettingsService settings;
    private final SecretVault vault;
    private final ReadOnlyObjectWrapper<SyncStatus> status =
            new ReadOnlyObjectWrapper<>(SyncStatus.DISABLED);
    private volatile Instant lastCheck;
    private volatile Instant lastSuccess;
    private volatile Instant nextCheck;
    private volatile String lastError;
    private volatile boolean serverSchemaReady;

    public SyncService(AppConfig config, DataSourceFactory dataSources, DatabaseKind activeKind,
                       AuthSession session) {
        this(config, dataSources, activeKind, session, null, null);
    }

    public SyncService(AppConfig config, DataSourceFactory dataSources, DatabaseKind activeKind,
                       AuthSession session, SettingsService settings, SecretVault vault) {
        this.config = config;
        this.dataSources = dataSources;
        this.activeKind = activeKind;
        this.session = session;
        this.settings = settings;
        this.vault = vault;
    }

    private java.sql.Connection openPostgres() throws SQLException {
        return openPostgres(true);
    }

    private java.sql.Connection openPostgres(boolean includeSchema) throws SQLException {
        if (settings == null) {
            if (!dataSources.postgresConfigured()) {
                throw new SQLException("PostgreSQL не настроен");
            }
            return dataSources.postgresDataSource().getConnection();
        }
        java.util.Properties props = new java.util.Properties();
        props.setProperty("user", setting("sync.pg.user", "archaeo"));
        props.setProperty("password", serverPassword());
        return java.sql.DriverManager.getConnection(serverUrl(includeSchema), props);
    }

    private String serverUrl(boolean includeSchema) {
        return serverUrl(includeSchema, setting("sync.pg.database", "archaeo"));
    }

    private String serverUrl(boolean includeSchema, String database) {
        String host = setting("sync.pg.host", "localhost");
        String port = setting("sync.pg.port", "5432");
        String ssl = setting("sync.pg.sslmode", "disable");
        StringBuilder url = new StringBuilder("jdbc:postgresql://")
                .append(host).append(':').append(port).append('/').append(database)
                .append("?sslmode=").append(ssl)
                .append("&connectTimeout=3&socketTimeout=10&loginTimeout=3");
        String schema = setting("sync.pg.schema", "").trim();
        if (includeSchema && !schema.isBlank()) {
            url.append("&currentSchema=")
                    .append(java.net.URLEncoder.encode(schema, java.nio.charset.StandardCharsets.UTF_8));
        }
        return url.toString();
    }

    private String serverPassword() throws SQLException {
        String encoded = setting("sync.pg.password_enc", "");
        if (vault != null && encoded != null && !encoded.isBlank()) {
            try {
                String password = vault.decrypt(encoded);
                if (password != null && !password.isBlank()) {
                    return password;
                }
            } catch (RuntimeException e) {
                throw new SQLException("Не удалось расшифровать пароль PostgreSQL", e);
            }
        }
        if (config.postgres() != null && config.postgres().password() != null) {
            return config.postgres().password();
        }
        return "";
    }

    private String setting(String key, String fallback) {
        return settings == null ? fallback : settings.get(key, fallback);
    }

    private void createDatabaseIfMissing() throws SQLException {
        String database = setting("sync.pg.database", "archaeo").trim();
        if (database.isBlank()) {
            throw new SQLException("Не задано имя базы PostgreSQL");
        }
        String escaped = database.replace("\"", "\"\"");
        java.util.Properties props = new java.util.Properties();
        props.setProperty("user", setting("sync.pg.user", "archaeo"));
        props.setProperty("password", serverPassword());
        try (Connection connection = java.sql.DriverManager.getConnection(
                serverUrl(false, "postgres"), props);
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE \"" + escaped + "\"");
        } catch (SQLException e) {
            if (!"42P04".equals(e.getSQLState())) {
                throw e;
            }
        }
    }

    /**
     * Создаёт схему и применяет миграции PostgreSQL по текущим sync-настройкам.
     * Выполняется один раз за процесс; при смене сервера приложение просит
     * перезапуск, чтобы не мигрировать чужую БД случайно.
     */
    public synchronized void ensureServerSchema() {
        if (serverSchemaReady) {
            return;
        }
        String schema = setting("sync.pg.schema", "").trim();
        try {
            try (Connection ignored = openPostgres(false)) {
                // База существует.
            } catch (SQLException e) {
                if ("3D000".equals(e.getSQLState())) {
                    createDatabaseIfMissing();
                } else {
                    throw e;
                }
            }
            if (!schema.isBlank()) {
                try (Connection connection = openPostgres(false);
                     Statement statement = connection.createStatement()) {
                    statement.execute("CREATE SCHEMA IF NOT EXISTS \""
                            + schema.replace("\"", "\"\"") + "\"");
                }
            }
            org.postgresql.ds.PGSimpleDataSource dataSource = new org.postgresql.ds.PGSimpleDataSource();
            dataSource.setUrl(serverUrl(true));
            if (settings == null) {
                if (!dataSources.postgresConfigured()) {
                    throw new SQLException("PostgreSQL не настроен");
                }
                dataSource.setUser(config.postgres().user());
                dataSource.setPassword(config.postgres().password());
            } else {
                dataSource.setUser(setting("sync.pg.user", "archaeo"));
                dataSource.setPassword(serverPassword());
            }
            new MigrationService(dataSource, DatabaseKind.POSTGRES).migrate();
            serverSchemaReady = true;
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось подготовить PostgreSQL: " + e.getMessage(), e);
        }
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
                + "base_version, base_row_version, device_id, user_id, created_at, status, attempts) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)";
        try (Connection connection = dataSources.sqliteDataSource().getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, UUID.randomUUID().toString());
            statement.setString(2, entity);
            statement.setString(3, id);
            statement.setString(4, syncUuid);
            statement.setString(5, op);
            statement.setString(6, json);
            statement.setInt(7, baseVersion);
            statement.setInt(8, baseVersion);
            statement.setString(9, "desktop");
            if (session == null) {
                statement.setNull(10, java.sql.Types.INTEGER);
            } else {
                statement.setInt(10, session.userId());
            }
            statement.setString(11, Instant.now().toString());
            statement.setString(12, status);
            statement.executeUpdate();
        } catch (SQLException e) {
            log.warn("Не удалось записать событие синхронизации: {}", e.getMessage());
        }
    }

    public List<QueueItem> queue(String status, int limit) {
        String sql = "SELECT queue_id, event_id, entity, entity_id, entity_uuid, op, payload, "
                + "COALESCE(base_row_version, base_version, 0), created_at, status, attempts, last_error FROM sync_queue "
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

    public long failedCount() {
        try (Connection connection = dataSources.sqliteDataSource().getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT COUNT(*) FROM sync_queue WHERE status = 'failed'");
             ResultSet rs = statement.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (SQLException e) {
            return 0;
        }
    }

    public long conflictCount() {
        try (Connection connection = dataSources.sqliteDataSource().getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT COUNT(*) FROM sync_conflict WHERE resolved_at IS NULL");
             ResultSet rs = statement.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (SQLException e) {
            return 0;
        }
    }

    /** После смены сервера в настройках схему нужно проверить заново. */
    public synchronized void resetServerSchema() {
        serverSchemaReady = false;
        status.set(SyncStatus.DISABLED);
    }

    /** Текущий пользователь нужен только для deleted_by в очереди. */
    public void setSession(AuthSession session) {
        this.session = session;
    }

    public ReadOnlyObjectProperty<SyncStatus> statusProperty() {
        return status.getReadOnlyProperty();
    }

    public SyncStatus status() {
        return status.get();
    }

    public Instant lastCheck() {
        return lastCheck;
    }

    public Instant lastSuccess() {
        return lastSuccess;
    }

    public Instant nextCheck() {
        return nextCheck;
    }

    public String lastError() {
        return lastError;
    }

    public boolean dataSourceAvailable() {
        try (Connection connection = openPostgres()) {
            return connection.isValid(3);
        } catch (SQLException e) {
            return false;
        }
    }

    public void markDisabled() {
        status.set(SyncStatus.DISABLED);
    }

    public ConnectionCheck checkConnection() {
        lastCheck = Instant.now();
        try {
            ensureServerSchema();
            if (!dataSourceAvailable()) {
                status.set(SyncStatus.OFFLINE);
                lastError = "PostgreSQL недоступен";
                return new ConnectionCheck(false, null, lastError);
            }
            status.set(pendingCount() > 0 ? SyncStatus.PENDING : SyncStatus.ONLINE_IDLE);
            lastError = null;
            return new ConnectionCheck(true, null, null);
        } catch (RuntimeException e) {
            lastError = e.getMessage();
            status.set(SyncStatus.ERROR);
            return new ConnectionCheck(false, null, lastError);
        }
    }

    /** Полный цикл: проверка связи и отправка очереди. */
    public synchronized PushReport runCycle(String trigger) {
        if (status.get() == SyncStatus.SYNCING) {
            return new PushReport(0, 0, 0, "Синхронизация уже выполняется");
        }
        status.set(SyncStatus.SYNCING);
        Instant started = Instant.now();
        int pushed = 0;
        int pulled = 0;
        int conflicts = 0;
        int failed = 0;
        String error = null;
        try {
            ConnectionCheck check = checkConnection();
            if (!check.online()) {
                status.set(SyncStatus.OFFLINE);
                return new PushReport(0, 0, 0, check.error());
            }
            PushReport report = push();
            pushed = report.applied();
            conflicts = report.conflicts();
            failed = report.failed();
            error = report.error();
            if (settings == null || settings.getBoolean("sync.pull.enabled", true)) {
                for (EntityType type : EntityType.crudEntities()) {
                    try {
                        pulled += pullNewRows(type);
                    } catch (RuntimeException e) {
                        log.warn("Не удалось получить новые строки {}: {}", type.table(), e.getMessage());
                    }
                }
            }
            lastSuccess = Instant.now();
            status.set(conflicts > 0 ? SyncStatus.CONFLICT
                    : failed > 0 ? SyncStatus.ERROR
                    : pendingCount() > 0 ? SyncStatus.PENDING : SyncStatus.ONLINE_IDLE);
        } catch (RuntimeException e) {
            error = e.getMessage();
            lastError = error;
            status.set(SyncStatus.ERROR);
        }
        recordRun(started, trigger, pushed, pulled, conflicts, failed, error);
        return new PushReport(pushed, conflicts, failed, error);
    }

    private void recordRun(Instant started, String trigger, int pushed, int pulled,
                           int conflicts, int failed, String error) {
        String sql = "INSERT INTO sync_run (started_at, finished_at, trigger, result, pushed, "
                + "pulled, conflicts, failed, error) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (Connection connection = dataSources.sqliteDataSource().getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, started.toString());
            statement.setString(2, Instant.now().toString());
            statement.setString(3, trigger);
            statement.setString(4, error == null ? "success" : "error");
            statement.setInt(5, pushed);
            statement.setInt(6, pulled);
            statement.setInt(7, conflicts);
            statement.setInt(8, failed);
            statement.setString(9, error);
            statement.executeUpdate();
        } catch (SQLException e) {
            log.debug("Не удалось записать sync_run: {}", e.getMessage());
        }
        try (Connection connection = dataSources.sqliteDataSource().getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE sync_state SET status = ?, last_check_at = ?, last_success_at = ?, "
                             + "last_error = ?, pending_count = ?, updated_at = ? WHERE id = 1")) {
            statement.setString(1, status.get().name());
            statement.setString(2, lastCheck == null ? null : lastCheck.toString());
            statement.setString(3, lastSuccess == null ? null : lastSuccess.toString());
            statement.setString(4, error);
            statement.setInt(5, (int) pendingCount());
            statement.setString(6, Instant.now().toString());
            statement.executeUpdate();
        } catch (SQLException e) {
            log.debug("Не удалось записать sync_state: {}", e.getMessage());
        }
    }

    /** Пробует отправить pending-события в PostgreSQL; возвращает число применённых. */
    public synchronized PushReport push() {
        if (settings != null && !settings.getBoolean("sync.enabled", false)) {
            return new PushReport(0, 0, 0, "PostgreSQL недоступен");
        }
        try {
            ensureServerSchema();
        } catch (RuntimeException e) {
            return new PushReport(0, 0, 0, e.getMessage());
        }
        if (!dataSourceAvailable()) {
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
                    recordConflict(item);
                    mark(item.queueId(), "conflict", "Версия на сервере новее");
                    conflicts++;
                    continue;
                }
                apply(item, type);
                mark(item.queueId(), "synced", null);
                applied++;
            } catch (SQLException e) {
                if ("23505".equals(e.getSQLState()) && "create".equals(item.op())) {
                    // Событие уже было применено ранее (например, после сетевого
                    // таймаута). Повторный insert не должен навсегда оставлять
                    // запись в failed.
                    mark(item.queueId(), "synced", "Уже есть на сервере");
                    applied++;
                } else {
                    failed++;
                    mark(item.queueId(), "failed", e.getMessage());
                    log.warn("Не удалось синхронизировать {} #{}: {}", item.entity(),
                            item.entityId(), e.getMessage());
                }
            } catch (RuntimeException e) {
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

    /** UUID строк, которые уже есть в PostgreSQL (для бейджа хранения). */
    public java.util.Set<String> serverUuids(EntityType type, java.util.Collection<String> uuids) {
        if (uuids == null || uuids.isEmpty()
                || status() == SyncStatus.DISABLED || status() == SyncStatus.OFFLINE
                || status() == SyncStatus.ERROR
                || (settings != null && !settings.getBoolean("sync.enabled", false))) {
            return java.util.Set.of();
        }
        StringBuilder sql = new StringBuilder("SELECT sync_uuid FROM ")
                .append(type.table()).append(" WHERE sync_uuid IN (");
        for (int i = 0; i < uuids.size(); i++) {
            if (i > 0) {
                sql.append(',');
            }
            sql.append('?');
        }
        sql.append(')');
        try (Connection connection = openPostgres();
             PreparedStatement statement = connection.prepareStatement(sql.toString())) {
            int index = 1;
            for (String uuid : uuids) {
                statement.setString(index++, uuid);
            }
            java.util.Set<String> result = new java.util.HashSet<>();
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    result.add(rs.getString(1));
                }
            }
            return result;
        } catch (SQLException | RuntimeException e) {
            log.debug("Не удалось проверить наличие строк в PostgreSQL: {}", e.getMessage());
            return java.util.Set.of();
        }
    }

    /**
     * Добавляет в SQLite только те строки PostgreSQL, которых там ещё нет.
     * Существующие локальные строки не перезаписываются и не удаляются —
     * локальные изменения имеют приоритет до разрешения конфликта.
     */
    public int pullNewRows(EntityType type) {
        List<Map<String, Object>> rows = new ArrayList<>();
        try (Connection source = openPostgres();
             PreparedStatement statement = source.prepareStatement("SELECT * FROM " + type.table());
             ResultSet rs = statement.executeQuery()) {
            while (rs.next()) {
                rows.add(readRow(rs));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось прочитать PostgreSQL: " + e.getMessage(), e);
        }
        int inserted = 0;
        try (Connection target = dataSources.sqliteDataSource().getConnection()) {
            target.setAutoCommit(false);
            try {
                for (Map<String, Object> row : rows) {
                    String uuid = string(row.get("sync_uuid"));
                    if (uuid != null && exists(target, type, "sync_uuid", uuid)) {
                        continue;
                    }
                    Object id = row.get(type.primaryKey());
                    if (id != null && exists(target, type, type.primaryKey(), id)) {
                        continue;
                    }
                    upsertReplica(target, type, row);
                    inserted++;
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
        return inserted;
    }

    private static boolean exists(Connection connection, EntityType type, String column, Object value)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT 1 FROM " + type.table() + " WHERE " + column + " = ? LIMIT 1")) {
            statement.setObject(1, value);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next();
            }
        }
    }

    /** Копирует актуальные строки выбранной сущности из PostgreSQL в SQLite-реплику. */
    public int refreshReplica(EntityType type) {
        ensureServerSchema();
        List<Map<String, Object>> rows = new ArrayList<>();
        String select = "SELECT * FROM " + type.table();
        try (Connection source = openPostgres();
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

    private void applyUser(QueueItem item) throws SQLException {
        Map<String, Object> payload = item.payload();
        String sql = "INSERT INTO app_user (login, password_hash, email, full_name, role_id, "
                + "is_active, is_blocked, failed_attempts, must_change_password, sync_uuid, row_version, created_at) "
                + "VALUES (?, ?, ?, ?, (SELECT role_id FROM role WHERE code = ?), ?, ?, 0, 0, ?, 1, "
                + "CURRENT_TIMESTAMP) "
                + "ON CONFLICT (sync_uuid) DO UPDATE SET login = excluded.login, "
                + "password_hash = excluded.password_hash, email = excluded.email, "
                + "full_name = excluded.full_name, role_id = excluded.role_id, "
                + "is_active = excluded.is_active, is_blocked = excluded.is_blocked, "
                + "row_version = app_user.row_version + 1";
        try (Connection connection = openPostgres();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, String.valueOf(payload.get("login")));
            statement.setString(2, String.valueOf(payload.get("password_hash")));
            statement.setString(3, payload.get("email") == null ? null : String.valueOf(payload.get("email")));
            statement.setString(4, payload.get("full_name") == null ? null : String.valueOf(payload.get("full_name")));
            statement.setString(5, payload.get("role_code") == null ? "guest" : String.valueOf(payload.get("role_code")));
            statement.setBoolean(6, !Boolean.FALSE.equals(payload.get("is_active")));
            statement.setBoolean(7, Boolean.TRUE.equals(payload.get("is_blocked")));
            statement.setString(8, String.valueOf(payload.get("sync_uuid")));
            statement.executeUpdate();
        }
    }

    private void recordConflict(QueueItem item) {
        String sql = "INSERT INTO sync_conflict (queue_id, entity, entity_uuid, local_json, "
                + "server_json, detected_at) VALUES (?, ?, ?, ?, ?, ?)";
        try (Connection connection = dataSources.sqliteDataSource().getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, item.queueId());
            statement.setString(2, item.entity());
            statement.setString(3, item.entityUuid());
            statement.setString(4, JSON.writeValueAsString(item.payload()));
            statement.setString(5, "{}");
            statement.setString(6, Instant.now().toString());
            statement.executeUpdate();
        } catch (SQLException | com.fasterxml.jackson.core.JsonProcessingException e) {
            log.debug("Не удалось записать конфликт: {}", e.getMessage());
        }
    }

    private boolean hasConflict(QueueItem item, EntityType type) throws SQLException {
        if (item.entityUuid() == null) {
            return false;
        }
        String sql = "SELECT row_version FROM " + type.table() + " WHERE sync_uuid = ?";
        try (Connection connection = openPostgres();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, item.entityUuid());
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() && rs.getInt(1) > item.baseVersion();
            }
        }
    }

    private void apply(QueueItem item, EntityType type) throws SQLException {
        try (Connection connection = openPostgres()) {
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
        try (Connection connection = openPostgres()) {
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

    public record ConnectionCheck(boolean online, String schemaVersion, String error) {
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
