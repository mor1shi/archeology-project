package de.archaeo.service;

import de.archaeo.config.AppConfig;
import de.archaeo.db.DataSourceFactory;
import de.archaeo.db.DatabaseKind;
import de.archaeo.db.MigrationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SettingsServiceTest {
    @TempDir
    Path tempDir;

    @Test
    void cachesReadsAndPersistsAsynchronously() throws Exception {
        AppConfig config = AppConfig.load(
                tempDir.resolve("missing.properties"),
                Map.of(
                        "ARCHAEO_DB_MODE", "standalone",
                        "ARCHAEO_SQLITE_FILE", tempDir.resolve("settings.db").toString(),
                        "ARCHAEO_SQLITE_POOL_MAX", "2",
                        "ARCHAEO_DATA_DIR", tempDir.toString()
                ),
                System.getProperties()
        );
        try (DataSourceFactory dataSources = new DataSourceFactory(config)) {
            new MigrationService(dataSources.sqliteMigrationDataSource(), DatabaseKind.SQLITE).migrate();
            try (SettingsService settings = new SettingsService(
                    dataSources.sqliteDataSource(), DatabaseKind.SQLITE)) {
                assertThat(settings.get("app.language", "fallback")).isEqualTo("ru");
                assertThat(settings.getBoolean("app.first_run", false)).isTrue();
                settings.set("app.theme", "dark");
                assertThat(settings.get("app.theme", "light")).isEqualTo("dark");
                settings.flush();
                try (Connection connection = dataSources.sqliteDataSource().getConnection();
                     Statement statement = connection.createStatement();
                     ResultSet rs = statement.executeQuery(
                             "SELECT value FROM app_setting WHERE key = 'app.theme'")) {
                    assertThat(rs.next()).isTrue();
                    assertThat(rs.getString(1)).isEqualTo("dark");
                }
            }
        }
    }
}
