package de.archaeo.db;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;
import org.postgresql.ds.PGSimpleDataSource;

import java.nio.file.Path;
import java.sql.Connection;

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
        assertThat(migrations.migrate()).isEqualTo(8);
        migrations.validate();

        try (Connection connection = dataSource.getConnection()) {
            SchemaTestSupport.assertBaseline(connection, DatabaseKind.POSTGRES);
        }
        assertThat(migrations.appliedVersions())
                .containsExactly("1", "2", "3", "4", "5", "6", "7", "8");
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
}
