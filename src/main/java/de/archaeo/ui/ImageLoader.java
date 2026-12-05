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
    private static final ExecutorService WORKERS = Executors.newFixedThreadPool(3, runnable -> {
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
        WORKERS.submit(() -> {
            try {
                HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                        .timeout(Duration.ofSeconds(15))
                        .header("User-Agent", "ArchaeoProject/1.3 (desktop catalogue)")
                        .GET().build();
                HttpResponse<byte[]> response = HTTP.send(request, HttpResponse.BodyHandlers.ofByteArray());
                if (response.statusCode() / 100 != 2) {
                    throw new IllegalStateException("HTTP " + response.statusCode());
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
