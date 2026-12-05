package de.archaeo.db;

import de.archaeo.config.AppConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SqliteMigrationTest {
    @TempDir
    Path tempDir;

    private AppConfig config(String databaseName) {
        Path file = tempDir.resolve(databaseName);
        return AppConfig.load(
                tempDir.resolve("missing.properties"),
                Map.of(
                        "ARCHAEO_DB_MODE", "standalone",
                        "ARCHAEO_SQLITE_FILE", file.toString(),
                        "ARCHAEO_SQLITE_POOL_MAX", "4",
                        "ARCHAEO_DATA_DIR", tempDir.toString(),
                        "ARCHAEO_LOGS_DIR", tempDir.resolve("logs").toString()
                ),
                System.getProperties()
        );
    }

    @Test
    void migratesSchemaAndSeedData() throws Exception {
        try (DataSourceFactory dataSources = new DataSourceFactory(config("schema.db"))) {
            MigrationService migrations = new MigrationService(
                    dataSources.sqliteMigrationDataSource(), DatabaseKind.SQLITE);
            assertThat(migrations.migrate()).isEqualTo(17);
            migrations.validate();

            try (Connection connection = dataSources.sqliteDataSource().getConnection()) {
                SchemaTestSupport.assertBaseline(connection, DatabaseKind.SQLITE);
                assertThat(pragma(connection, "journal_mode")).isEqualTo("wal");
                assertThat(pragma(connection, "foreign_keys")).isEqualTo("1");
            }
            assertThat(migrations.appliedVersions())
                    .containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12", "13", "14", "15", "16", "17");
        }
    }

    @Test
    void enforcesConstraintsAndStateMachine() throws Exception {
        try (DataSourceFactory dataSources = new DataSourceFactory(config("constraints.db"))) {
            MigrationService migrations = new MigrationService(
                    dataSources.sqliteMigrationDataSource(), DatabaseKind.SQLITE);
            migrations.migrate();
            try (Connection connection = dataSources.sqliteDataSource().getConnection()) {
                SchemaTestSupport.assertConstraints(connection, DatabaseKind.SQLITE);
                SchemaTestSupport.assertUpdatedAtTrigger(connection);
            }
        }
    }

    @Test
    void rollsBackAllVersionsAndReapplies() throws Exception {
        try (DataSourceFactory dataSources = new DataSourceFactory(config("rollback.db"))) {
            MigrationService migrations = new MigrationService(
                    dataSources.sqliteMigrationDataSource(), DatabaseKind.SQLITE);
            migrations.migrate();
            try (Connection connection = dataSources.sqliteDataSource().getConnection()) {
                SchemaTestSupport.assertRollbackAndReapply(migrations, connection, DatabaseKind.SQLITE);
            }
        }
    }

    private static String pragma(Connection connection, String name) throws Exception {
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("PRAGMA " + name)) {
            rs.next();
            return rs.getString(1);
        }
    }
}
