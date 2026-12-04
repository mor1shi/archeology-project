package de.archaeo.db;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Локальный PostgreSQL для интеграционных тестов без Docker.
 *
 * <p>Если в системе есть initdb/pg_ctl (например, пакет postgresql),
 * тест поднимает временный кластер на свободном порту. При отсутствии
 * бинарников тесты пропускаются. В CI с Docker можно заменить этот класс
 * на Testcontainers, не меняя сами тесты.</p>
 */
final class LocalPostgres implements AutoCloseable {
    private static final AtomicInteger DB_COUNTER = new AtomicInteger();

    private final Path dataDir;
    private final Path logFile;
    private final int port;
    private final String initdb;
    private final String pgCtl;
    private final String superUser = "postgres";

    private LocalPostgres(Path dataDir, Path logFile, int port, String initdb, String pgCtl) {
        this.dataDir = dataDir;
        this.logFile = logFile;
        this.port = port;
        this.initdb = initdb;
        this.pgCtl = pgCtl;
    }

    static boolean available() {
        return findBinary("initdb") != null && findBinary("pg_ctl") != null;
    }

    static LocalPostgres start(Path baseDir) throws IOException, InterruptedException {
        String initdb = findBinary("initdb");
        String pgCtl = findBinary("pg_ctl");
        if (initdb == null || pgCtl == null) {
            throw new IllegalStateException("initdb/pg_ctl не найдены");
        }
        Path root = baseDir.resolve("pg-" + Instant.now().toEpochMilli());
        Files.createDirectories(root);
        Path data = root.resolve("data");
        Path log = root.resolve("postgres.log");
        int port = freePort();

        run(List.of(initdb, "-D", data.toString(), "-U", "postgres", "-A", "trust",
                "--no-locale", "-E", "UTF8", "--no-sync"));
        run(List.of(pgCtl, "-D", data.toString(), "-l", log.toString(),
                "-o", "-p " + port + " -c listen_addresses=127.0.0.1"
                        + " -c fsync=off -c full_page_writes=off",
                "-w", "start"));

        LocalPostgres server = new LocalPostgres(data, log, port, initdb, pgCtl);
        server.awaitReady();
        return server;
    }

    private void awaitReady() throws InterruptedException {
        String url = "jdbc:postgresql://127.0.0.1:" + port + "/postgres";
        Instant deadline = Instant.now().plus(Duration.ofSeconds(30));
        SQLException last = null;
        while (Instant.now().isBefore(deadline)) {
            try (Connection ignored = DriverManager.getConnection(url, superUser, "")) {
                return;
            } catch (SQLException e) {
                last = e;
                Thread.sleep(200);
            }
        }
        throw new IllegalStateException("PostgreSQL не запустился, см. " + logFile, last);
    }

    String createDatabase(String suffix) throws SQLException {
        String name = "archaeo_" + suffix.toLowerCase().replaceAll("[^a-z0-9_]", "_")
                + "_" + DB_COUNTER.incrementAndGet();
        String adminUrl = "jdbc:postgresql://127.0.0.1:" + port + "/postgres";
        try (Connection connection = DriverManager.getConnection(adminUrl, superUser, "");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE " + name);
        }
        return "jdbc:postgresql://127.0.0.1:" + port + "/" + name;
    }

    String user() {
        return superUser;
    }

    @Override
    public void close() {
        try {
            run(List.of(pgCtl, "-D", dataDir.toString(), "-m", "immediate", "-w", "stop"));
        } catch (Exception e) {
            // Временный кластер всё равно будет удалён.
        }
        try {
            if (Files.exists(dataDir.getParent())) {
                try (var paths = Files.walk(dataDir.getParent())) {
                    paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                        try {
                            Files.deleteIfExists(path);
                        } catch (IOException ignored) {
                            // Не мешаем завершению тестов.
                        }
                    });
                }
            }
        } catch (IOException ignored) {
            // Временная директория очищается ОС.
        }
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private static void run(List<String> command) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        String output;
        try (InputStream in = process.getInputStream()) {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            in.transferTo(buffer);
            output = buffer.toString(StandardCharsets.UTF_8);
        }
        boolean finished = process.waitFor(90, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("Команда не завершилась: " + String.join(" ", command));
        }
        if (process.exitValue() != 0) {
            throw new IllegalStateException("Команда " + String.join(" ", command)
                    + " завершилась с кодом " + process.exitValue() + ":\n" + output);
        }
    }

    private static String findBinary(String name) {
        String explicit = System.getenv("PG_BIN");
        if (explicit != null && !explicit.isBlank()) {
            Path candidate = Path.of(explicit, name);
            if (Files.isExecutable(candidate)) {
                return candidate.toString();
            }
        }
        List<Path> candidates = new ArrayList<>();
        candidates.add(Path.of("/usr/bin", name));
        candidates.add(Path.of("/usr/local/bin", name));
        candidates.add(Path.of("/usr/lib/postgresql/18/bin", name));
        candidates.add(Path.of("/usr/lib/postgresql/17/bin", name));
        candidates.add(Path.of("/usr/lib/postgresql/16/bin", name));
        candidates.add(Path.of("/usr/lib/postgresql/15/bin", name));
        for (Path candidate : candidates) {
            if (Files.isExecutable(candidate)) {
                return candidate.toString();
            }
        }
        String path = System.getenv("PATH");
        if (path != null) {
            for (String directory : path.split(java.io.File.pathSeparator)) {
                Path candidate = Path.of(directory, name);
                if (Files.isExecutable(candidate)) {
                    return candidate.toString();
                }
            }
        }
        return null;
    }
}
