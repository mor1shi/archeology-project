package de.archaeo.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

/** Проверка version.json и загрузка обновления (без тихой установки). */
public final class UpdateService {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final SettingsService settings;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10)).build();

    public UpdateService(SettingsService settings) {
        this.settings = settings;
    }

    public UpdateInfo check(String currentVersion) {
        String url = settings.get("update.url", "");
        if (url.isBlank()) {
            return new UpdateInfo(false, currentVersion, "", "", "URL обновления не настроен");
        }
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(15))
                    .header("User-Agent", "ArchaeoDesktop/0.1")
                    .GET().build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                return new UpdateInfo(false, currentVersion, "", "",
                        "HTTP " + response.statusCode());
            }
            JsonNode json = JSON.readTree(response.body());
            String version = json.path("version").asText("");
            String download = json.path("url").asText(json.path("download_url").asText(""));
            String notes = json.path("notes").asText("");
            boolean newer = compare(version, currentVersion) > 0;
            return new UpdateInfo(newer, currentVersion, version, download, notes);
        } catch (Exception e) {
            return new UpdateInfo(false, currentVersion, "", "", e.getMessage());
        }
    }

    public Path download(String url, Path directory) throws Exception {
        Files.createDirectories(directory);
        String name = url.substring(url.lastIndexOf('/') + 1);
        if (name.isBlank()) {
            name = "archaeo-update.bin";
        }
        Path target = directory.resolve(name);
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofMinutes(5)).GET().build();
        HttpResponse<Path> response = http.send(request, HttpResponse.BodyHandlers.ofFile(target));
        if (response.statusCode() != 200) {
            throw new IllegalStateException("HTTP " + response.statusCode());
        }
        return target;
    }

    private static int compare(String left, String right) {
        String[] a = left.split("[.-]");
        String[] b = right.split("[.-]");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int x = i < a.length ? parseInt(a[i]) : 0;
            int y = i < b.length ? parseInt(b[i]) : 0;
            if (x != y) {
                return Integer.compare(x, y);
            }
        }
        return 0;
    }

    private static int parseInt(String value) {
        try {
            return Integer.parseInt(value.replaceAll("\\D", ""));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public record UpdateInfo(boolean available, String currentVersion, String latestVersion,
                             String url, String notes) {
    }
}
