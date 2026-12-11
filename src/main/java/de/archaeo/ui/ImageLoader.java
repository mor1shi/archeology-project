package de.archaeo.ui;

import javafx.application.Platform;
import javafx.scene.image.Image;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Загрузка внешних и локальных изображений: ограниченный memory-cache,
 * disk-cache, User-Agent, повторы и callback только в FX-потоке.
 */
public final class ImageLoader {
    private static final int MAX_MEMORY_ENTRIES = 256;
    private static final ExecutorService WORKERS = Executors.newFixedThreadPool(3, runnable -> {
        Thread thread = new Thread(runnable, "archaeo-image");
        thread.setDaemon(true);
        return thread;
    });
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private static final Map<String, Image> CACHE = Collections.synchronizedMap(
            new LinkedHashMap<>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Image> eldest) {
                    return size() > MAX_MEMORY_ENTRIES;
                }
            });

    private ImageLoader() {
    }

    public static void load(String url, Consumer<Image> onLoaded, Consumer<Throwable> onError) {
        if (url == null || url.isBlank()) {
            onError.accept(new IllegalArgumentException("Пустой путь к изображению"));
            return;
        }
        Image cached = CACHE.get(url);
        if (cached != null) {
            onLoaded.accept(cached);
            return;
        }
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            WORKERS.submit(() -> {
                try {
                    Path local = url.startsWith("file:") ? Path.of(URI.create(url)) : Path.of(url);
                    Image image = decode(Files.readAllBytes(local));
                    CACHE.put(url, image);
                    Platform.runLater(() -> onLoaded.accept(image));
                } catch (Throwable e) {
                    Platform.runLater(() -> onError.accept(e));
                }
            });
            return;
        }
        WORKERS.submit(() -> {
            try {
                byte[] bytes = diskCache(url);
                if (bytes == null) {
                    HttpResponse<byte[]> response = null;
                    for (int attempt = 0; attempt < 3; attempt++) {
                        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                                .timeout(Duration.ofSeconds(20))
                                .header("User-Agent", "ArchaeoProject/1.4 (offline desktop catalogue)")
                                .header("Accept", "image/*")
                                .GET().build();
                        response = HTTP.send(request, HttpResponse.BodyHandlers.ofByteArray());
                        if (response.statusCode() / 100 == 2) {
                            break;
                        }
                        if (response.statusCode() != 429 && response.statusCode() < 500) {
                            break;
                        }
                        Thread.sleep(600L * (attempt + 1));
                    }
                    if (response == null || response.statusCode() / 100 != 2) {
                        throw new IllegalStateException("HTTP "
                                + (response == null ? "?" : response.statusCode()));
                    }
                    bytes = response.body();
                    writeDiskCache(url, bytes);
                }
                Image image = decode(bytes);
                CACHE.put(url, image);
                Platform.runLater(() -> onLoaded.accept(image));
            } catch (Throwable e) {
                Platform.runLater(() -> onError.accept(e));
            }
        });
    }

    /** Асинхронно читает локальный файл без URL-кеша JavaFX. */
    public static void loadFile(Path path, Consumer<Image> onLoaded, Consumer<Throwable> onError) {
        if (path == null || !Files.isRegularFile(path)) {
            onError.accept(new IllegalArgumentException("Файл изображения не найден"));
            return;
        }
        String key;
        try {
            key = path.toAbsolutePath() + ":" + Files.getLastModifiedTime(path).toMillis()
                    + ":" + Files.size(path);
        } catch (IOException e) {
            onError.accept(e);
            return;
        }
        Image cached = CACHE.get(key);
        if (cached != null) {
            onLoaded.accept(cached);
            return;
        }
        WORKERS.submit(() -> {
            try {
                Image image = decode(Files.readAllBytes(path));
                CACHE.put(key, image);
                Platform.runLater(() -> onLoaded.accept(image));
            } catch (Throwable e) {
                Platform.runLater(() -> onError.accept(e));
            }
        });
    }

    private static Image decode(byte[] bytes) {
        Image image = new Image(new ByteArrayInputStream(bytes));
        if (image.isError()) {
            throw image.getException() == null
                    ? new IllegalStateException("Некорректное изображение")
                    : new IllegalStateException("Некорректное изображение", image.getException());
        }
        return image;
    }

    private static Path cacheDir() {
        String data = System.getProperty("archaeo.data.dir");
        Path base = data == null || data.isBlank()
                ? Path.of(System.getProperty("user.home"), ".archaeo")
                : Path.of(data);
        return base.resolve("cache").resolve("images");
    }

    private static byte[] diskCache(String url) {
        try {
            Path file = cacheDir().resolve(hash(url) + ".img");
            return Files.isRegularFile(file) ? Files.readAllBytes(file) : null;
        } catch (IOException e) {
            return null;
        }
    }

    private static void writeDiskCache(String url, byte[] bytes) {
        try {
            Path dir = cacheDir();
            Files.createDirectories(dir);
            Files.write(dir.resolve(hash(url) + ".img"), bytes);
        } catch (IOException ignored) {
            // Кеш не критичен: изображение уже загружено.
        }
    }

    private static String hash(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            return Integer.toHexString(value.hashCode());
        }
    }
}
