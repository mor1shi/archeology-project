package de.archaeo.service;

import de.archaeo.AppContext;
import de.archaeo.config.AppConfig;
import de.archaeo.db.DataSourceFactory;
import de.archaeo.db.DatabaseKind;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Резервные копии SQLite/PostgreSQL, проверка восстановления и ротация. */
public final class BackupService {
    private final AppConfig config;
    private final DataSourceFactory dataSources;
    private final DatabaseKind activeKind;
    private final Path directory;

    public BackupService(AppConfig config, DataSourceFactory dataSources, DatabaseKind activeKind) {
        this.config = config;
        this.dataSources = dataSources;
        this.activeKind = activeKind;
        this.directory = config.dataDir().resolve("backups");
        try {
            Files.createDirectories(directory);
        } catch (IOException e) {
            throw new IllegalStateException("Не удалось создать каталог резервных копий", e);
        }
    }

    public Path create() {
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        if (activeKind == DatabaseKind.POSTGRES && dataSources.postgresAvailable()) {
            return dumpPostgres("archaeo-" + stamp + ".dump");
        }
        return vacuumSqlite("archaeo-" + stamp + ".db");
    }

    private Path vacuumSqlite(String fileName) {
        Path target = directory.resolve(fileName).toAbsolutePath();
        try (Connection connection = dataSources.sqliteDataSource().getConnection()) {
            try (PreparedStatement statement = connection.prepareStatement("VACUUM INTO ?")) {
                statement.setString(1, target.toString());
                statement.execute();
            }
            rotate();
            return target;
        } catch (SQLException e) {
            throw new IllegalStateException("Не удалось создать backup SQLite: " + e.getMessage(), e);
        }
    }

    private Path dumpPostgres(String fileName) {
        Path target = directory.resolve(fileName).toAbsolutePath();
        try {
            String host = "localhost";
            int port = 5432;
            String url = config.postgres().url();
            String withoutPrefix = url.substring("jdbc:postgresql://".length());
            if (withoutPrefix.contains("/")) {
                String hostPart = withoutPrefix.substring(0, withoutPrefix.indexOf('/'));
                String db = withoutPrefix.substring(withoutPrefix.indexOf('/') + 1);
                if (hostPart.contains(":")) {
                    host = hostPart.substring(0, hostPart.indexOf(':'));
                    port = Integer.parseInt(hostPart.substring(hostPart.indexOf(':') + 1));
                } else {
                    host = hostPart;
                }
                List<String> command = new ArrayList<>(List.of("pg_dump",
                        "-h", host, "-p", String.valueOf(port),
                        "-U", config.postgres().user(), "-d", db.split("\\?")[0],
                        "-Fc", "-f", target.toString()));
                ProcessBuilder builder = new ProcessBuilder(command);
                builder.redirectErrorStream(true);
                builder.environment().put("PGPASSWORD", config.postgres().password());
                Process process = builder.start();
                String output = new String(process.getInputStream().readAllBytes(),
                        java.nio.charset.StandardCharsets.UTF_8);
                int exit = process.waitFor();
                if (exit != 0) {
                    throw new IllegalStateException("pg_dump завершился с кодом " + exit + ": " + output);
                }
                rotate();
                return target;
            }
            throw new IllegalStateException("Некорректный URL PostgreSQL");
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new IllegalStateException("Не удалось выполнить pg_dump: " + e.getMessage(), e);
        }
    }

    public Verification verify(Path backup) {
        if (backup.toString().endsWith(".db")) {
            try (Connection connection = java.sql.DriverManager.getConnection("jdbc:sqlite:" + backup);
                 PreparedStatement statement = connection.prepareStatement(
                         "SELECT (SELECT COUNT(*) FROM monument), (SELECT COUNT(*) FROM artifact)");
                 ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return new Verification(false, "Пустая база");
                }
                return new Verification(true, "monument=" + rs.getLong(1)
                        + ", artifact=" + rs.getLong(2));
            } catch (SQLException e) {
                return new Verification(false, e.getMessage());
            }
        }
        boolean size = false;
        try {
            size = Files.size(backup) > 1024;
        } catch (IOException ignored) {
        }
        return new Verification(size, size ? "Дамп создан" : "Дамп слишком мал");
    }

    public List<BackupFile> list() {
        try (var stream = Files.list(directory)) {
            return stream.filter(Files::isRegularFile)
                    .map(path -> new BackupFile(path, size(path), modified(path)))
                    .sorted(Comparator.comparing(BackupFile::modified).reversed())
                    .toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    public void rotate() {
        int retention = 8;
        List<BackupFile> files = list();
        for (int i = retention; i < files.size(); i++) {
            try {
                Files.deleteIfExists(files.get(i).path());
            } catch (IOException ignored) {
            }
        }
    }

    public void delete(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            throw new IllegalStateException("Не удалось удалить backup", e);
        }
    }

    public Path directory() {
        return directory;
    }

    private static long size(Path path) {
        try {
            return Files.size(path);
        } catch (IOException e) {
            return 0;
        }
    }

    private static Instant modified(Path path) {
        try {
            return Files.getLastModifiedTime(path).toInstant();
        } catch (IOException e) {
            return Instant.EPOCH;
        }
    }

    public record Verification(boolean valid, String details) {
    }

    public record BackupFile(Path path, long bytes, Instant modified) {
    }
}
