package de.archaeo.db;

import org.assertj.core.api.Assertions;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** Общие проверки схемы для SQLite и PostgreSQL. */
public final class SchemaTestSupport {
    public static final Set<String> EXPECTED_TABLES = Set.of(
            "epoch", "researcher", "collection", "monument", "excavation",
            "excavation_member", "artifact",
            "role", "permission", "app_user", "role_permission", "user_session",
            "audit_log",
            "api_cache", "api_request_log", "api_config",
            "import_job", "import_template", "export_schedule",
            "sync_queue", "app_setting", "saved_filter", "notification", "artifact_movement",
            "entity_photo", "sync_state", "sync_run", "sync_conflict", "sync_pull_state"
    );

    private static final AtomicInteger SAVEPOINT_COUNTER = new AtomicInteger();

    private SchemaTestSupport() {
    }

    public static Set<String> tables(Connection connection, DatabaseKind kind) throws SQLException {
        Set<String> result = new LinkedHashSet<>();
        String sql = kind == DatabaseKind.SQLITE
                ? "SELECT name FROM sqlite_master WHERE type = 'table'"
                : "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public' AND table_type = 'BASE TABLE'";
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(sql)) {
            while (rs.next()) {
                String name = rs.getString(1);
                if (kind == DatabaseKind.SQLITE
                        && (name.startsWith("sqlite_") || name.contains("_fts")
                        || name.equals("flyway_schema_history"))) {
                    continue;
                }
                if (kind == DatabaseKind.POSTGRES && name.equals("flyway_schema_history")) {
                    continue;
                }
                result.add(name);
            }
        }
        return result;
    }

    public static long count(Connection connection, String table) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT count(*) FROM " + table)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    public static boolean columnExists(Connection connection, DatabaseKind kind, String table, String column)
            throws SQLException {
        if (kind == DatabaseKind.SQLITE) {
            try (Statement statement = connection.createStatement();
                 ResultSet rs = statement.executeQuery("PRAGMA table_info(" + table + ")")) {
                while (rs.next()) {
                    if (column.equalsIgnoreCase(rs.getString("name"))) {
                        return true;
                    }
                }
            }
            return false;
        }
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT 1 FROM information_schema.columns "
                        + "WHERE table_schema = 'public' AND table_name = ? AND column_name = ?")) {
            statement.setString(1, table);
            statement.setString(2, column);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next();
            }
        }
    }

    public static boolean indexExists(Connection connection, DatabaseKind kind, String index) throws SQLException {
        String sql = kind == DatabaseKind.SQLITE
                ? "SELECT 1 FROM sqlite_master WHERE type = 'index' AND name = ?"
                : "SELECT 1 FROM pg_indexes WHERE schemaname = 'public' AND indexname = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, index);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next();
            }
        }
    }

    public static boolean triggerExists(Connection connection, DatabaseKind kind, String trigger) throws SQLException {
        String sql = kind == DatabaseKind.SQLITE
                ? "SELECT 1 FROM sqlite_master WHERE type = 'trigger' AND name = ?"
                : "SELECT 1 FROM pg_trigger WHERE tgname = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, trigger);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next();
            }
        }
    }

    public static boolean virtualTableExists(Connection connection, String name) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?")) {
            statement.setString(1, name);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next();
            }
        }
    }

    public static void assertBaseline(Connection connection, DatabaseKind kind) throws SQLException {
        Set<String> tables = tables(connection, kind);
        assertThat(tables).containsAll(EXPECTED_TABLES);

        for (String table : List.of("epoch", "researcher", "collection", "monument", "excavation", "artifact")) {
            assertThat(count(connection, table)).as("строк в " + table).isEqualTo(5);
        }
        assertThat(count(connection, "excavation_member")).isEqualTo(5);
        assertThat(count(connection, "role")).isEqualTo(4);
        assertThat(count(connection, "permission")).isEqualTo(42);
        assertThat(count(connection, "role_permission")).isEqualTo(109);
        assertThat(count(connection, "api_config")).isEqualTo(6);
        assertThat(count(connection, "app_setting")).isEqualTo(27);

        assertThat(rolePermissionCount(connection, "guest")).isEqualTo(7);
        assertThat(rolePermissionCount(connection, "operator")).isEqualTo(22);
        assertThat(rolePermissionCount(connection, "manager")).isEqualTo(38);
        assertThat(rolePermissionCount(connection, "admin")).isEqualTo(42);

        assertThat(columnExists(connection, kind, "monument", "deleted_at")).isTrue();
        assertThat(columnExists(connection, kind, "monument", "sync_uuid")).isTrue();
        assertThat(columnExists(connection, kind, "monument", "row_version")).isTrue();
        assertThat(columnExists(connection, kind, "excavation", "status")).isTrue();
        assertThat(columnExists(connection, kind, "app_user", "password_hash")).isTrue();
        assertThat(columnExists(connection, kind, "app_user", "totp_secret_enc")).isTrue();
        assertThat(columnExists(connection, kind, "app_user", "sync_uuid")).isTrue();
        assertThat(columnExists(connection, kind, "sync_queue", "base_row_version")).isTrue();

        assertThat(indexExists(connection, kind, "ux_monument_sync_uuid")).isTrue();
        assertThat(indexExists(connection, kind, "idx_monument_epoch_id")).isTrue();
        assertThat(indexExists(connection, kind, "idx_monument_deleted_at")).isTrue();

        assertThat(triggerExists(connection, kind, "trg_monument_updated_at")).isTrue();
        if (kind == DatabaseKind.SQLITE) {
            assertThat(triggerExists(connection, kind, "trg_audit_log_no_update")).isTrue();
            assertThat(triggerExists(connection, kind, "trg_excavation_status_update")).isTrue();
            assertThat(virtualTableExists(connection, "monument_fts")).isTrue();
            assertThat(virtualTableExists(connection, "artifact_fts")).isTrue();
            assertThat(ftsCount(connection, "monument_fts", "Учебное")).isGreaterThan(0);
            assertThat(ftsCount(connection, "artifact_fts", "фрагмент")).isGreaterThan(0);
        } else {
            assertThat(triggerExists(connection, kind, "trg_audit_log_immutable")).isTrue();
            assertThat(triggerExists(connection, kind, "trg_excavation_status_update")).isTrue();
            assertThat(indexExists(connection, kind, "ix_monument_name_trgm")
                    || indexExists(connection, kind, "ix_monument_name_lower")).isTrue();
        }
    }

    private static long rolePermissionCount(Connection connection, String role) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT count(*) FROM role_permission rp "
                        + "JOIN role r ON r.role_id = rp.role_id WHERE r.code = ?")) {
            statement.setString(1, role);
            try (ResultSet rs = statement.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private static long ftsCount(Connection connection, String table, String query) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT count(*) FROM " + table + " WHERE " + table + " MATCH ?")) {
            statement.setString(1, query);
            try (ResultSet rs = statement.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    public static void assertUpdatedAtTrigger(Connection connection) throws SQLException {
        String before;
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT updated_at FROM monument WHERE monument_id = 1")) {
            rs.next();
            before = rs.getString(1);
        }
        try {
            Thread.sleep(25);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("UPDATE monument SET name = name || ' (обновлено)' WHERE monument_id = 1");
        }
        String after;
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT updated_at FROM monument WHERE monument_id = 1")) {
            rs.next();
            after = rs.getString(1);
        }
        Assertions.assertThat(after).as("updated_at должен измениться").isNotEqualTo(before);
    }

    public static void assertConstraints(Connection connection, DatabaseKind kind) throws SQLException {
        connection.setAutoCommit(false);
        try {
            expectFailure(connection,
                    "INSERT INTO monument (name, site_type, epoch_id) VALUES ('fk', 'x', 999)");
            expectFailure(connection,
                    "INSERT INTO monument (name, site_type, epoch_id, latitude) VALUES ('geo', 'x', 1, 100)");
            expectFailure(connection,
                    "INSERT INTO artifact (inventory_no, name, excavation_id) "
                            + "VALUES ('DEMO-ART-001', 'dup', 1)");
            expectFailure(connection,
                    "UPDATE excavation SET year_end = 2020 WHERE excavation_id = 1");

            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate("UPDATE excavation SET status = 'completed', "
                        + "year_end = 2026, area_m2 = 70 WHERE excavation_id = 4");
            }
            expectFailure(connection,
                    "UPDATE excavation SET status = 'new' WHERE excavation_id = 4");

            expectFailure(connection,
                    "INSERT INTO excavation (monument_id, supervisor_id, year_start, status) "
                            + "VALUES (1, 1, 2026, 'completed')");

            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate("INSERT INTO excavation (excavation_id, monument_id, supervisor_id, year_start) "
                        + "VALUES (99, 1, 1, 2026)");
            }
            expectFailure(connection,
                    "UPDATE excavation SET status = 'completed', year_end = 2026, area_m2 = 10 "
                            + "WHERE excavation_id = 99");

            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate("INSERT INTO audit_log (action) VALUES ('test')");
            }
            expectFailure(connection, "UPDATE audit_log SET action = 'changed'");
            expectFailure(connection, "DELETE FROM audit_log");
        } finally {
            connection.rollback();
            connection.setAutoCommit(true);
        }
    }

    private static void expectFailure(Connection connection, String sql) throws SQLException {
        String savepoint = "sp_" + SAVEPOINT_COUNTER.incrementAndGet();
        try (Statement statement = connection.createStatement()) {
            statement.execute("SAVEPOINT " + savepoint);
        }
        try {
            try (Statement statement = connection.createStatement()) {
                statement.execute(sql);
            }
            Assertions.fail("Ожидалась ошибка SQL для: " + sql);
        } catch (SQLException expected) {
            // ожидаемо
        } finally {
            try (Statement statement = connection.createStatement()) {
                statement.execute("ROLLBACK TO SAVEPOINT " + savepoint);
            }
        }
    }

    public static void assertRollbackAndReapply(MigrationService migrations, Connection connection,
                                                DatabaseKind kind) throws SQLException {
        assertThat(migrations.appliedVersions()).containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12");

        List<String> newest = migrations.rollbackTo("9");
        assertThat(newest).containsExactly("12", "11", "10");
        assertThat(migrations.appliedVersions()).containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9");
        assertThat(SchemaTestSupport.count(connection, "monument")).isEqualTo(5);
        assertThat(columnExists(connection, kind, "app_user", "sync_uuid")).isFalse();
        assertThat(columnExists(connection, kind, "sync_queue", "base_row_version")).isFalse();

        List<String> indexes = migrations.rollbackTo("7");
        assertThat(indexes).containsExactly("9", "8");
        assertThat(migrations.appliedVersions()).containsExactly("1", "2", "3", "4", "5", "6", "7");
        if (kind == DatabaseKind.SQLITE) {
            assertThat(virtualTableExists(connection, "monument_fts")).isFalse();
            try (Statement statement = connection.createStatement();
                 ResultSet rs = statement.executeQuery("PRAGMA foreign_key_check")) {
                assertThat(rs.next()).as("нарушения FK после отката").isFalse();
            }
        } else {
            assertThat(triggerExists(connection, kind, "trg_monument_updated_at")).isFalse();
        }

        List<String> all = migrations.rollbackTo("0");
        assertThat(all).containsExactly("7", "6", "5", "4", "3", "2", "1");
        assertThat(migrations.appliedVersions()).isEmpty();
        assertThat(tables(connection, kind)).isEmpty();

        assertThat(migrations.migrate()).isEqualTo(12);
        assertThat(migrations.appliedVersions()).containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12");
        assertThat(count(connection, "monument")).isEqualTo(5);
    }

}
