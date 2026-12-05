package de.archaeo.ui;

import javafx.application.Platform;
import javafx.scene.image.Image;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Загрузка внешних изображений с User-Agent и явной обработкой ошибок. */
public final class ImageLoader {
    private static final ExecutorService WORKERS = Executors.newFixedThreadPool(2, runnable -> {
        Thread thread = new Thread(runnable, "archaeo-image");
        thread.setDaemon(true);
        return thread;
    });
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private static final Map<String, Image> CACHE = new ConcurrentHashMap<>();

    private ImageLoader() {
    }

    public static void load(String url, Consumer<Image> onLoaded, Consumer<Throwable> onError) {
        Image cached = CACHE.get(url);
        if (cached != null) {
            onLoaded.accept(cached);
            return;
        }
        if (url == null || url.isBlank()) {
            onError.accept(new IllegalArgumentException("Пустой путь к изображению"));
            return;
        }
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            try {
                Image image = new Image(url, false);
                if (image.isError()) {
                    throw image.getException() == null
                            ? new IllegalStateException("Некорректное изображение")
                            : image.getException();
                }
                CACHE.put(url, image);
                onLoaded.accept(image);
            } catch (Throwable e) {
                onError.accept(e);
            }
            return;
        }
        WORKERS.submit(() -> {
            try {
                HttpResponse<byte[]> response = null;
                for (int attempt = 0; attempt < 3; attempt++) {
                    HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                            .timeout(Duration.ofSeconds(20))
                            .header("User-Agent", "ArchaeoProject/1.3 (offline desktop catalogue)")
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
                Image image = new Image(new ByteArrayInputStream(response.body()));
                if (image.isError()) {
                    throw image.getException() == null
                            ? new IllegalStateException("Некорректное изображение")
                            : image.getException();
                }
                CACHE.put(url, image);
                Platform.runLater(() -> onLoaded.accept(image));
            } catch (Throwable e) {
                Platform.runLater(() -> onError.accept(e));
            }
        });
    }
}
