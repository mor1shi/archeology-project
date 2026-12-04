package de.archaeo.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AppConfigTest {
    @TempDir
    Path tempDir;

    @Test
    void loadsStandaloneDefaults() {
        AppConfig config = AppConfig.load(tempDir.resolve("missing.properties"), Map.of(), System.getProperties());

        assertThat(config.dbMode()).isEqualTo(DbMode.STANDALONE);
        assertThat(config.sqlite().file().getFileName().toString()).isEqualTo("archaeo.db");
        assertThat(config.sqlite().poolMax()).isEqualTo(1);
        assertThat(config.postgres().password()).isEmpty();
        assertThat(config.summary()).doesNotContain("password");
    }

    @Test
    void appliesEnvironmentOverridesAndHidesPassword() {
        Map<String, String> env = Map.of(
                "ARCHAEO_DB_MODE", "online",
                "ARCHAEO_PG_URL", "jdbc:postgresql://db.example:5432/archaeo",
                "ARCHAEO_PG_USER", "archaeo",
                "ARCHAEO_PG_PASSWORD", "s3cret-value",
                "ARCHAEO_SQLITE_FILE", tempDir.resolve("local.db").toString()
        );

        AppConfig config = AppConfig.load(tempDir.resolve("missing.properties"), env, System.getProperties());

        assertThat(config.dbMode()).isEqualTo(DbMode.ONLINE);
        assertThat(config.postgres().url()).isEqualTo("jdbc:postgresql://db.example:5432/archaeo");
        assertThat(config.postgres().password()).isEqualTo("s3cret-value");
        assertThat(config.summary()).doesNotContain("s3cret-value");
        assertThat(config.postgres().toString()).doesNotContain("s3cret-value");
        assertThat(config.toString()).doesNotContain("s3cret-value");
    }

    @Test
    void readsExternalFileAndExpandsHome() throws Exception {
        Path file = tempDir.resolve("config.properties");
        Files.writeString(file, """
                db.mode=online
                db.pg.url=jdbc:postgresql://localhost:5432/archaeo
                db.pg.user=archaeo
                db.sqlite.file=~/custom/archaeo.db
                """);

        AppConfig config = AppConfig.load(file, Map.of(), System.getProperties());

        assertThat(config.dbMode()).isEqualTo(DbMode.ONLINE);
        assertThat(config.configFile()).isEqualTo(file.toAbsolutePath().normalize());
        assertThat(config.sqlite().file().toString())
                .startsWith(System.getProperty("user.home"))
                .endsWith("custom/archaeo.db");
    }

    @Test
    void rejectsUnknownMode() {
        assertThatThrownBy(() -> AppConfig.load(
                tempDir.resolve("missing.properties"),
                Map.of("ARCHAEO_DB_MODE", "sometimes"),
                new Properties()))
                .isInstanceOf(ConfigException.class)
                .hasMessageContaining("режим БД");
    }

    @Test
    void parsesModeAliases() {
        assertThat(DbMode.from("PostgreSQL")).isEqualTo(DbMode.ONLINE);
        assertThat(DbMode.from("sqlite")).isEqualTo(DbMode.STANDALONE);
        assertThat(DbMode.from("")).isEqualTo(DbMode.STANDALONE);
    }
}
