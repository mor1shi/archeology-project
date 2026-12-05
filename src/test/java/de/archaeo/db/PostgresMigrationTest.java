package de.archaeo.db;

import de.archaeo.AppContext;
import de.archaeo.config.AppConfig;
import de.archaeo.security.LoginOutcome;
import de.archaeo.security.AuthSession;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;
import org.postgresql.ds.PGSimpleDataSource;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostgresMigrationTest {
    @TempDir
    static Path tempDir;

    private LocalPostgres server;

    @BeforeAll
    void startPostgres() throws Exception {
        Assumptions.assumeTrue(LocalPostgres.available(),
                "initdb/pg_ctl не найдены — интеграционные тесты PostgreSQL пропущены");
        server = LocalPostgres.start(tempDir);
    }

    @AfterAll
    void stopPostgres() {
        if (server != null) {
            server.close();
        }
    }

    private PGSimpleDataSource dataSource(String suffix) throws Exception {
        PGSimpleDataSource dataSource = new PGSimpleDataSource();
        dataSource.setUrl(server.createDatabase(suffix));
        dataSource.setUser(server.user());
        dataSource.setPassword("");
        return dataSource;
    }

    @Test
    void migratesSchemaAndSeedData() throws Exception {
        PGSimpleDataSource dataSource = dataSource("schema");
        MigrationService migrations = new MigrationService(dataSource, DatabaseKind.POSTGRES);
        assertThat(migrations.migrate()).isEqualTo(17);
        migrations.validate();

        try (Connection connection = dataSource.getConnection()) {
            SchemaTestSupport.assertBaseline(connection, DatabaseKind.POSTGRES);
        }
        assertThat(migrations.appliedVersions())
                .containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12", "13", "14", "15", "16", "17");
    }

    @Test
    void enforcesConstraintsAndStateMachine() throws Exception {
        PGSimpleDataSource dataSource = dataSource("constraints");
        MigrationService migrations = new MigrationService(dataSource, DatabaseKind.POSTGRES);
        migrations.migrate();
        try (Connection connection = dataSource.getConnection()) {
            SchemaTestSupport.assertConstraints(connection, DatabaseKind.POSTGRES);
            SchemaTestSupport.assertUpdatedAtTrigger(connection);
        }
    }

    @Test
    void rollsBackAllVersionsAndReapplies() throws Exception {
        PGSimpleDataSource dataSource = dataSource("rollback");
        MigrationService migrations = new MigrationService(dataSource, DatabaseKind.POSTGRES);
        migrations.migrate();
        try (Connection connection = dataSource.getConnection()) {
            SchemaTestSupport.assertRollbackAndReapply(migrations, connection, DatabaseKind.POSTGRES);
        }
    }

    @Test
    void appContextAuthWorksOfflineFirstWithPostgresAvailable() throws Exception {
        String url = server.createDatabase("auth");
        AppConfig config = AppConfig.load(
                tempDir.resolve("missing.properties"),
                Map.of(
                        "ARCHAEO_DB_MODE", "online",
                        "ARCHAEO_PG_URL", url,
                        "ARCHAEO_PG_USER", "postgres",
                        "ARCHAEO_PG_PASSWORD", "",
                        "ARCHAEO_SQLITE_FILE", tempDir.resolve("pg-auth.db").toString(),
                        "ARCHAEO_SQLITE_POOL_MAX", "4",
                        "ARCHAEO_DATA_DIR", tempDir.resolve("pg-auth-data").toString(),
                        "ARCHAEO_LOGS_DIR", tempDir.resolve("pg-auth-logs").toString()
                ),
                System.getProperties()
        );
        try (AppContext context = AppContext.create(config)) {
            AppContext.StartupReport report = context.initializeDatabase();
            assertThat(report.activeDatabase()).isEqualTo(DatabaseKind.SQLITE);
            assertThat(report.postgresReady()).isTrue();
            LoginOutcome outcome = context.authService().login(
                    "admin", "admin".toCharArray(), false);
            assertThat(outcome).isInstanceOf(LoginOutcome.Success.class);
            AuthSession session = ((LoginOutcome.Success) outcome).session();
            assertThat(session.permissions()).hasSize(42);
            assertThat(session.can("users.manage")).isTrue();
            assertThat(context.authService().auditCount("login.success")).isEqualTo(1);

            context.settingsService().set("app.theme", "dark");
            context.settingsService().flush();
            try (Connection connection = context.activeDataSource().getConnection();
                 Statement statement = connection.createStatement();
                 ResultSet rs = statement.executeQuery(
                         "SELECT value FROM app_setting WHERE key = 'app.theme'")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString(1)).isEqualTo("dark");
            }
        }
    }
}
