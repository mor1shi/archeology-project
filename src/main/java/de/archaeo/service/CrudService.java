package de.archaeo.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import de.archaeo.db.DatabaseKind;
import de.archaeo.db.SyncService;
import de.archaeo.domain.dto.CrudQuery;
import de.archaeo.domain.dto.CrudRow;
import de.archaeo.domain.dto.Option;
import de.archaeo.domain.dto.PageResult;
import de.archaeo.domain.meta.EntityType;
import de.archaeo.domain.meta.FieldDef;
import de.archaeo.domain.meta.FieldKind;
import de.archaeo.security.AccessDeniedException;
import de.archaeo.security.AuthSession;
import de.archaeo.security.PermissionGuard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Универсальный слой CRUD над обеими СУБД.
 *
 * <p>Все имена таблиц и колонок приходят только из {@link EntityType};
 * значения передаются исключительно через параметры. Запись аудита
 * выполняется после успешной фиксации транзакции, поэтому неудачная
 * операция не оставляет ложного следа.</p>
 */
public final class CrudService {
    private static final Logger log = LoggerFactory.getLogger(CrudService.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    private final DataSource dataSource;
    private final DatabaseKind kind;
    private final AuditService audit;
    private final PermissionGuard guard;
    private final AuthSession session;
    private final SyncService sync;

    public CrudService(DataSource dataSource, DatabaseKind kind, AuditService audit, AuthSession session) {
        this(dataSource, kind, audit, session, null);
    }

    public CrudService(DataSource dataSource, DatabaseKind kind, AuditService audit, AuthSession session,
                       SyncService sync) {
        this.dataSource = dataSource;
        this.kind = kind;
        this.audit = audit;
        this.session = session;
        this.sync = sync;
        this.guard = new PermissionGuard(session);
    }

    public DatabaseKind kind() {
        return kind;
    }

    public PageResult<CrudRow> list(EntityType type, CrudQuery query) {
        require(type, "read");
        SqlQuery sql = buildSelect(type, query, true);
        String countSql = "SELECT COUNT(*) FROM " + type.table() + sql.where();
        List<Object> params = sql.params();
        Map<EntityType, Map<String, String>> lookupCache = preloadLabels(type);
        try (Connection connection = dataSource.getConnection()) {
            long total;
            try (PreparedStatement statement = connection.prepareStatement(countSql)) {
                bind(statement, params, 1);
                try (ResultSet rs = statement.executeQuery()) {
                    total = rs.next() ? rs.getLong(1) : 0;
                }
            }
            String selectSql = "SELECT * FROM " + type.table() + sql.where() + sql.orderBy()
                    + " LIMIT ? OFFSET ?";
            List<CrudRow> rows = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement(selectSql)) {
                int index = bind(statement, params, 1);
                statement.setInt(index++, query.pageSize());
                statement.setLong(index, (long) query.page() * query.pageSize());
                try (ResultSet rs = statement.executeQuery()) {
                    while (rs.next()) {
                        rows.add(toRow(type, rs, lookupCache));
                    }
                }
            }
            return new PageResult<>(rows, total, query.page(), query.pageSize());
        } catch (SQLException e) {
            throw new CrudException("Не удалось прочитать " + type.title(true) + ": " + e.getMessage(), e);
        }
    }

    public CrudRow get(EntityType type, Object id) {
        require(type, "read");
        if (type.compositeKey()) {
            throw new CrudException("Для составного ключа используйте getMember()");
        }
        String sql = "SELECT * FROM " + type.table() + " WHERE " + type.primaryKey() + " = ?";
        Map<EntityType, Map<String, String>> lookupCache = preloadLabels(type);
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, id);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                return toRow(type, rs, lookupCache);
            }
        } catch (SQLException e) {
            throw new CrudException("Не удалось прочитать запись: " + e.getMessage(), e);
        }
    }

    public Object create(EntityType type, Map<String, Object> input) {
        require(type, "create");
        if (type.compositeKey()) {
            throw new CrudException("Состав раскопа изменяется через карточку раскопа");
        }
        Map<String, Object> values = normalize(type, input);
        if (type == EntityType.EXCAVATION) {
            Object requestedStatus = values.get("status");
            if (requestedStatus == null) {
                values.put("status", "new");
            } else if (!"new".equals(requestedStatus)) {
                throw new CrudException("Новый раскоп создаётся в статусе new");
            }
        }
        if (type == EntityType.MONUMENT && values.get("published") == null) {
            values.put("published", true);
        }
        validateRequired(type, values);
        List<FieldDef> columns = writableFields(type);
        StringBuilder names = new StringBuilder();
        StringBuilder marks = new StringBuilder();
        for (FieldDef field : columns) {
            if (!names.isEmpty()) {
                names.append(", ");
                marks.append(", ");
            }
            names.append(field.column());
            marks.append('?');
        }
        if (hasColumn(type, "sync_uuid")) {
            names.append(", sync_uuid");
            marks.append(", ?");
        }
        if (hasColumn(type, "row_version")) {
            names.append(", row_version");
            marks.append(", ?");
        }
        String sql = "INSERT INTO " + type.table() + " (" + names + ") VALUES (" + marks + ")";
        Object id;
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            connection.setAutoCommit(false);
            try {
                int index = 1;
                for (FieldDef field : columns) {
                    bindValue(statement, index++, field, values.get(field.column()));
                }
                if (hasColumn(type, "sync_uuid")) {
                    statement.setString(index++, UUID.randomUUID().toString());
                }
                if (hasColumn(type, "row_version")) {
                    statement.setInt(index, 1);
                }
                statement.executeUpdate();
                try (ResultSet keys = statement.getGeneratedKeys()) {
                    id = keys.next() ? keys.getObject(1) : values.get(type.primaryKey());
                }
                connection.commit();
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            } finally {
                connection.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new CrudException(friendly(type, e), e);
        }
        CrudRow row = get(type, id);
        audit(type, "create", id, null, toJson(row));
        sync(type, id, "create", row, 0);
        return id;
    }

    public void update(EntityType type, Object id, Map<String, Object> input) {
        require(type, "update");
        if (type.compositeKey()) {
            throw new CrudException("Состав раскопа изменяется через карточку раскопа");
        }
        CrudRow before = get(type, id);
        if (before == null) {
            throw new CrudException("Запись не найдена");
        }
        Map<String, Object> values = normalize(type, input);
        if (type == EntityType.MONUMENT && values.get("published") == null) {
            Object previous = before.get("published");
            values.put("published", previous == null ? true : previous);
        }
        validateRequired(type, values);
        List<FieldDef> columns = writableFields(type);
        StringBuilder set = new StringBuilder();
        for (FieldDef field : columns) {
            if (!set.isEmpty()) {
                set.append(", ");
            }
            set.append(field.column()).append(" = ?");
        }
        if (hasColumn(type, "row_version")) {
            if (!set.isEmpty()) {
                set.append(", ");
            }
            set.append("row_version = COALESCE(row_version, 1) + 1");
        }
        String sql = "UPDATE " + type.table() + " SET " + set + " WHERE " + type.primaryKey() + " = ?";
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                int index = 1;
                for (FieldDef field : columns) {
                    bindValue(statement, index++, field, values.get(field.column()));
                }
                statement.setObject(index, id);
                int changed = statement.executeUpdate();
                if (changed == 0) {
                    throw new CrudException("Запись не найдена или удалена");
                }
                connection.commit();
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            } finally {
                connection.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new CrudException(friendly(type, e), e);
        }
        CrudRow after = get(type, id);
        audit(type, "update", id, toJson(before), toJson(after));
        sync(type, id, "update", after, before.rowVersion());
    }

    public void softDelete(EntityType type, Object id) {
        require(type, "delete");
        if (!type.softDelete()) {
            throw new CrudException("Для этой сущности корзина не поддерживается");
        }
        CrudRow before = get(type, id);
        if (before == null) {
            throw new CrudException("Запись не найдена");
        }
        String sql = "UPDATE " + type.table() + " SET deleted_at = ?, deleted_by = ?"
                + (hasColumn(type, "row_version") ? ", row_version = COALESCE(row_version, 1) + 1" : "")
                + " WHERE " + type.primaryKey() + " = ? AND deleted_at IS NULL";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            bindTimestamp(statement, 1, Instant.now());
            statement.setInt(2, session.userId());
            statement.setObject(3, id);
            int changed = statement.executeUpdate();
            if (changed == 0) {
                throw new CrudException("Запись уже удалена");
            }
        } catch (SQLException e) {
            throw new CrudException(friendly(type, e), e);
        }
        audit(type, "delete", id, toJson(before), "{\"deleted\":true}");
        sync(type, id, "delete", before, before.rowVersion());
    }

    public void restore(EntityType type, Object id) {
        require(type, "restore");
        CrudRow before = get(type, id);
        if (before == null) {
            throw new CrudException("Запись не найдена");
        }
        String sql = "UPDATE " + type.table() + " SET deleted_at = NULL, deleted_by = NULL"
                + (hasColumn(type, "row_version") ? ", row_version = COALESCE(row_version, 1) + 1" : "")
                + " WHERE " + type.primaryKey() + " = ? AND deleted_at IS NOT NULL";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, id);
            int changed = statement.executeUpdate();
            if (changed == 0) {
                throw new CrudException("Запись не находится в корзине");
            }
        } catch (SQLException e) {
            throw new CrudException(friendly(type, e), e);
        }
        audit(type, "restore", id, toJson(before), "{\"deleted\":false}");
        sync(type, id, "restore", before, before.rowVersion());
    }

    public List<Option> options(EntityType type) {
        require(type, "read");
        String label = type.optionLabelSql();
        String sql = "SELECT " + type.primaryKey() + " AS id_value, " + label + " AS label_value FROM "
                + type.table() + (type.softDelete() ? " WHERE deleted_at IS NULL" : "")
                + " ORDER BY label_value";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet rs = statement.executeQuery()) {
            List<Option> result = new ArrayList<>();
            while (rs.next()) {
                result.add(new Option(rs.getObject(1), rs.getString(2)));
            }
            return result;
        } catch (SQLException e) {
            throw new CrudException("Не удалось загрузить список " + type.title(true), e);
        }
    }

    public List<String> distinct(EntityType type, String column, int limit) {
        if (!type.hasColumn(column)) {
            throw new IllegalArgumentException("Неизвестная колонка " + column);
        }
        String sql = "SELECT DISTINCT " + column + " FROM " + type.table()
                + " WHERE " + (type.softDelete() ? "deleted_at IS NULL AND " : "")
                + column + " IS NOT NULL AND TRIM(CAST(" + column + " AS TEXT)) <> ''"
                + " ORDER BY " + column + " LIMIT ?";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, Math.max(1, limit));
            try (ResultSet rs = statement.executeQuery()) {
                List<String> result = new ArrayList<>();
                while (rs.next()) {
                    result.add(rs.getString(1));
                }
                return result;
            }
        } catch (SQLException e) {
            throw new CrudException("Не удалось получить значения фильтра", e);
        }
    }

    /** Все строки для экспорта, без UI-пагинации. */
    public List<CrudRow> exportRows(EntityType type, CrudQuery query, int maxRows) {
        CrudQuery large = new CrudQuery(query.search(), query.filters(), query.deleted(),
                0, Math.max(1, Math.min(maxRows, 100_000)), query.sortColumn(), query.ascending());
        SqlQuery sql = buildSelect(type, large, false);
        String select = "SELECT * FROM " + type.table() + sql.where() + sql.orderBy() + " LIMIT ?";
        Map<EntityType, Map<String, String>> cache = preloadLabels(type);
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(select)) {
            int index = bind(statement, sql.params(), 1);
            statement.setInt(index, large.pageSize());
            try (ResultSet rs = statement.executeQuery()) {
                List<CrudRow> result = new ArrayList<>();
                while (rs.next()) {
                    result.add(toRow(type, rs, cache));
                }
                return result;
            }
        } catch (SQLException e) {
            throw new CrudException("Не удалось подготовить данные экспорта", e);
        }
    }

    public long count(EntityType type, boolean deleted) {
        String sql = "SELECT COUNT(*) FROM " + type.table()
                + (type.softDelete() ? " WHERE " + (deleted ? "deleted_at IS NOT NULL" : "deleted_at IS NULL") : "");
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet rs = statement.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        } catch (SQLException e) {
            return 0;
        }
    }

    public List<CrudRow> members(int excavationId) {
        require(EntityType.EXCAVATION_MEMBER, "read");
        String sql = "SELECT em.*, r.full_name AS researcher_name, e.register_no AS excavation_name "
                + "FROM excavation_member em "
                + "JOIN researcher r ON r.researcher_id = em.researcher_id "
                + "JOIN excavation e ON e.excavation_id = em.excavation_id "
                + "WHERE em.excavation_id = ? ORDER BY r.full_name";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, excavationId);
            try (ResultSet rs = statement.executeQuery()) {
                List<CrudRow> result = new ArrayList<>();
                while (rs.next()) {
                    Map<String, Object> values = readColumns(rs);
                    Map<String, String> labels = new LinkedHashMap<>();
                    labels.put("researcher_id", rs.getString("researcher_name"));
                    labels.put("excavation_id", rs.getString("excavation_name"));
                    result.add(new CrudRow(values, labels));
                }
                return result;
            }
        } catch (SQLException e) {
            throw new CrudException("Не удалось прочитать состав раскопа", e);
        }
    }

    public void addMember(int excavationId, int researcherId, String role) {
        require(EntityType.EXCAVATION_MEMBER, "create");
        String sql = "INSERT INTO excavation_member (excavation_id, researcher_id, role) VALUES (?, ?, ?)";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, excavationId);
            statement.setInt(2, researcherId);
            statement.setString(3, role == null || role.isBlank() ? "участник" : role.trim());
            statement.executeUpdate();
            audit(EntityType.EXCAVATION_MEMBER, "create", excavationId + ":" + researcherId, null,
                    "{\"excavation_id\":" + excavationId + ",\"researcher_id\":" + researcherId + "}");
        } catch (SQLException e) {
            throw new CrudException("Не удалось добавить участника: " + e.getMessage(), e);
        }
    }

    public void removeMember(int excavationId, int researcherId) {
        require(EntityType.EXCAVATION_MEMBER, "delete");
        String sql = "DELETE FROM excavation_member WHERE excavation_id = ? AND researcher_id = ?";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, excavationId);
            statement.setInt(2, researcherId);
            if (statement.executeUpdate() == 0) {
                throw new CrudException("Участник не найден");
            }
            audit(EntityType.EXCAVATION_MEMBER, "delete", excavationId + ":" + researcherId,
                    "{\"excavation_id\":" + excavationId + ",\"researcher_id\":" + researcherId + "}", null);
        } catch (SQLException e) {
            throw new CrudException("Не удалось удалить участника", e);
        }
    }

    private SqlQuery buildSelect(EntityType type, CrudQuery query, boolean usePagination) {
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> params = new ArrayList<>();
        if (type.softDelete()) {
            where.append(query.deleted() ? " AND deleted_at IS NOT NULL" : " AND deleted_at IS NULL");
        }
        String search = query.search() == null ? "" : query.search().trim();
        if (!search.isEmpty() && !type.searchColumns().isEmpty()) {
            boolean fts = kind == DatabaseKind.SQLITE
                    && (type == EntityType.MONUMENT || type == EntityType.ARTIFACT);
            if (fts) {
                String ftsTable = type == EntityType.MONUMENT ? "monument_fts" : "artifact_fts";
                where.append(" AND ").append(type.table()).append(".rowid IN (SELECT rowid FROM ")
                        .append(ftsTable).append(" WHERE ").append(ftsTable).append(" MATCH ?)");
                String ftsQuery = search.replaceAll("[^\\p{L}\\p{N}_ ]", " ").trim();
                params.add((ftsQuery.isBlank() ? search : ftsQuery) + "*");
            } else {
                where.append(" AND (");
                boolean first = true;
                for (String column : type.searchColumns()) {
                    if (!type.hasColumn(column)) {
                        continue;
                    }
                    if (!first) {
                        where.append(" OR ");
                    }
                    where.append("(LOWER(CAST(").append(column).append(" AS TEXT)) LIKE ?")
                            .append(" OR CAST(").append(column).append(" AS TEXT) LIKE ?)");
                    params.add("%" + search.toLowerCase(Locale.ROOT) + "%");
                    params.add("%" + search + "%");
                    first = false;
                }
                where.append(")");
            }
        }
        for (Map.Entry<String, String> filter : query.filters().entrySet()) {
            String column = filter.getKey();
            String value = filter.getValue();
            if (!type.hasColumn(column) || value == null || value.isBlank()) {
                continue;
            }
            FieldDef field = type.field(column);
            if (field.kind() == FieldKind.INTEGER || field.kind() == FieldKind.FK) {
                where.append(" AND ").append(column).append(" = ?");
                params.add(Integer.parseInt(value.trim()));
            } else if (field.kind() == FieldKind.DECIMAL) {
                where.append(" AND ").append(column).append(" = ?");
                params.add(new BigDecimal(value.trim()));
            } else {
                // Значения фильтров приходят из DISTINCT этого же столбца,
                // поэтому сравниваем точно: SQLite LOWER() не работает с кириллицей.
                where.append(" AND CAST(").append(column).append(" AS TEXT) = ?");
                params.add(value.trim());
            }
        }
        String sort = query.sortColumn();
        if (sort == null || !type.hasColumn(sort)) {
            sort = type.defaultSort();
        }
        return new SqlQuery(where.toString(), params,
                " ORDER BY " + sort + (query.ascending() ? " ASC" : " DESC"));
    }

    private Map<EntityType, Map<String, String>> preloadLabels(EntityType type) {
        Map<EntityType, Map<String, String>> cache = new HashMap<>();
        type.fields().stream()
                .filter(field -> field.kind() == FieldKind.FK && field.relation() != null)
                .map(FieldDef::relation).distinct()
                .forEach(relation -> {
                    Map<String, String> labels = new HashMap<>();
                    try {
                        for (Option option : options(relation)) {
                            labels.put(String.valueOf(option.id()), option.label());
                        }
                    } catch (RuntimeException e) {
                        log.debug("Не удалось загрузить подписи {}: {}", relation, e.getMessage());
                    }
                    cache.put(relation, labels);
                });
        return cache;
    }

    private CrudRow toRow(EntityType type, ResultSet rs,
                          Map<EntityType, Map<String, String>> lookupCache) throws SQLException {
        Map<String, Object> values = readColumns(rs);
        Map<String, String> labels = new LinkedHashMap<>();
        for (FieldDef field : type.fields()) {
            if (field.kind() == FieldKind.FK && field.relation() != null) {
                Object id = values.get(field.column());
                if (id == null) {
                    continue;
                }
                Map<String, String> lookup = lookupCache.computeIfAbsent(field.relation(), relation -> {
                    Map<String, String> map = new HashMap<>();
                    try {
                        options(relation).forEach(option -> map.put(String.valueOf(option.id()), option.label()));
                    } catch (RuntimeException e) {
                        log.debug("Не удалось загрузить подписи {}: {}", relation, e.getMessage());
                    }
                    return map;
                });
                String label = lookup.get(String.valueOf(id));
                if (label != null) {
                    labels.put(field.column(), label);
                }
            }
        }
        return new CrudRow(values, labels);
    }

    private static Map<String, Object> readColumns(ResultSet rs) throws SQLException {
        ResultSetMetaData meta = rs.getMetaData();
        Map<String, Object> values = new LinkedHashMap<>();
        for (int i = 1; i <= meta.getColumnCount(); i++) {
            String column = meta.getColumnLabel(i).toLowerCase(Locale.ROOT);
            Object value = rs.getObject(i);
            if (value instanceof java.sql.Timestamp timestamp) {
                value = timestamp.toInstant().toString();
            } else if (value instanceof OffsetDateTime dateTime) {
                value = dateTime.toInstant().toString();
            } else if (value instanceof Date date) {
                value = date.toLocalDate().toString();
            } else if (value instanceof byte[] bytes) {
                value = new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
            }
            values.put(column, value);
        }
        return values;
    }

    private static List<FieldDef> writableFields(EntityType type) {
        return type.formFields().stream()
                .filter(field -> !field.readOnly())
                .filter(field -> field.kind() != FieldKind.TIMESTAMP)
                .toList();
    }

    private Map<String, Object> normalize(EntityType type, Map<String, Object> input) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (FieldDef field : writableFields(type)) {
            Object value = input.get(field.column());
            if (value instanceof String text) {
                String trimmed = text.trim();
                value = trimmed.isEmpty() ? null : trimmed;
            }
            if (value == null) {
                result.put(field.column(), null);
                continue;
            }
            try {
                result.put(field.column(), switch (field.kind()) {
                    case INTEGER, FK -> value instanceof Number number ? number.intValue()
                            : Integer.valueOf(String.valueOf(value).trim());
                    case DECIMAL -> value instanceof Number number
                            ? new BigDecimal(number.toString()) : new BigDecimal(String.valueOf(value).trim());
                    case DATE -> value instanceof LocalDate localDate ? localDate.toString()
                            : LocalDate.parse(String.valueOf(value).trim()).toString();
                    case BOOLEAN -> value instanceof Boolean bool ? bool
                            : Boolean.parseBoolean(String.valueOf(value));
                    default -> String.valueOf(value);
                });
            } catch (RuntimeException e) {
                throw new CrudException("Поле «" + field.label(true) + "» заполнено неверно: "
                        + value, e);
            }
        }
        return result;
    }

    private void validateRequired(EntityType type, Map<String, Object> values) {
        for (FieldDef field : writableFields(type)) {
            if (field.required() && values.get(field.column()) == null) {
                throw new CrudException("Заполните обязательное поле «" + field.label(true) + "»");
            }
        }
        if (type == EntityType.MONUMENT) {
            checkCoordinate(values.get("latitude"), -90, 90, "Широта");
            checkCoordinate(values.get("longitude"), -180, 180, "Долгота");
        }
        if (type == EntityType.EXCAVATION) {
            Object start = values.get("year_start");
            Object end = values.get("year_end");
            if (start != null && end != null && ((Number) end).intValue() < ((Number) start).intValue()) {
                throw new CrudException("Год окончания не может быть раньше года начала");
            }
        }
    }

    private static void checkCoordinate(Object value, int min, int max, String label) {
        if (value instanceof BigDecimal decimal) {
            if (decimal.compareTo(BigDecimal.valueOf(min)) < 0 || decimal.compareTo(BigDecimal.valueOf(max)) > 0) {
                throw new CrudException(label + " вне допустимого диапазона");
            }
        }
    }

    private void bindValue(PreparedStatement statement, int index, FieldDef field, Object value)
            throws SQLException {
        if (value == null) {
            statement.setNull(index, sqlType(field));
            return;
        }
        switch (field.kind()) {
            case INTEGER, FK -> statement.setInt(index, ((Number) value).intValue());
            case DECIMAL -> statement.setBigDecimal(index, new BigDecimal(value.toString()));
            case DATE -> statement.setDate(index, Date.valueOf(value.toString()));
            case BOOLEAN -> statement.setBoolean(index, Boolean.parseBoolean(value.toString()));
            default -> statement.setString(index, value.toString());
        }
    }

    private static int sqlType(FieldDef field) {
        return switch (field.kind()) {
            case INTEGER, FK -> Types.INTEGER;
            case DECIMAL -> Types.NUMERIC;
            case DATE -> Types.DATE;
            case BOOLEAN -> Types.BOOLEAN;
            default -> Types.VARCHAR;
        };
    }

    private int bind(PreparedStatement statement, List<Object> params, int start) throws SQLException {
        int index = start;
        for (Object value : params) {
            if (value == null) {
                statement.setObject(index++, null);
            } else if (value instanceof Integer integer) {
                statement.setInt(index++, integer);
            } else if (value instanceof Long lng) {
                statement.setLong(index++, lng);
            } else if (value instanceof BigDecimal decimal) {
                statement.setBigDecimal(index++, decimal);
            } else {
                statement.setString(index++, String.valueOf(value));
            }
        }
        return index;
    }

    private void bindTimestamp(PreparedStatement statement, int index, Instant instant) throws SQLException {
        if (kind == DatabaseKind.POSTGRES) {
            statement.setObject(index, OffsetDateTime.ofInstant(instant, ZoneOffset.UTC));
        } else {
            statement.setString(index, instant.toString());
        }
    }

    private void require(EntityType type, String action) {
        try {
            guard.require("entity." + type.permissionCode() + "." + action);
        } catch (AccessDeniedException e) {
            throw new CrudException("Недостаточно прав: " + e.getMessage(), e);
        }
    }

    private void audit(EntityType type, String action, Object id, String oldData, String newData) {
        try {
            audit.record(session.userId(), action, type.table(), String.valueOf(id), oldData, newData);
        } catch (RuntimeException e) {
            log.warn("Не удалось записать аудит {} {}: {}", type.table(), id, e.getMessage());
        }
    }

    private void sync(EntityType type, Object id, String op, CrudRow row, int baseVersion) {
        if (sync == null || row == null) {
            return;
        }
        try {
            sync.record(type.table(), id, op, row.values(), baseVersion);
        } catch (RuntimeException e) {
            log.warn("Не удалось поставить изменение в очередь: {}", e.getMessage());
        }
    }

    private static boolean hasColumn(EntityType type, String column) {
        return switch (column) {
            case "sync_uuid", "row_version", "deleted_at", "deleted_by" -> true;
            default -> type.hasColumn(column);
        };
    }

    private static String toJson(Object value) {
        try {
            return value == null ? null : JSON.writeValueAsString(value);
        } catch (Exception e) {
            return null;
        }
    }

    private static String friendly(EntityType type, SQLException e) {
        String message = e.getMessage() == null ? "" : e.getMessage();
        String lower = message.toLowerCase(Locale.ROOT);
        if (lower.contains("unique") || lower.contains("duplicate")) {
            return "Такая запись уже существует (нарушено уникальное ограничение).";
        }
        if (lower.contains("foreign key")) {
            return "На запись ссылаются другие данные или выбрано несуществующее значение.";
        }
        if (lower.contains("check")) {
            return "Данные не прошли проверку ограничений: " + message;
        }
        return "Не удалось сохранить " + type.title(true) + ": " + message;
    }

    private record SqlQuery(String where, List<Object> params, String orderBy) {
    }

    public static final class CrudException extends RuntimeException {
        public CrudException(String message) {
            super(message);
        }

        public CrudException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
