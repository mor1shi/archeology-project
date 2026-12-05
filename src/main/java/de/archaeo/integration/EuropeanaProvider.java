package de.archaeo.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.archaeo.service.ApiConfigService;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Europeana Search API; требует ключ, в противном случае UI использует DemoMuseumProvider. */
public final class EuropeanaProvider implements MuseumProvider {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final HttpApiClient http;
    private final ApiConfigService configs;

    public EuropeanaProvider(HttpApiClient http, ApiConfigService configs) {
        this.http = http;
        this.configs = configs;
    }

    @Override
    public String source() {
        return "europeana";
    }

    @Override
    public List<MuseumItem> search(String query, int limit) {
        String key = configs.apiKey("europeana");
        if (key == null || key.isBlank()) {
            throw new HttpApiClient.ApiException("Для Europeana нужен API-ключ (админ-панель → API)",
                    null);
        }
        String url = "https://api.europeana.eu/record/v2/search.json?wskey="
                + URLEncoder.encode(key, StandardCharsets.UTF_8)
                + "&query=" + URLEncoder.encode(query == null ? "archaeology" : query,
                StandardCharsets.UTF_8)
                + "&rows=" + Math.max(1, Math.min(limit, 20)) + "&media=true";
        HttpApiClient.ApiResponse response = http.get(source(), "search:" + query,
                URI.create(url), java.util.Map.of(), 86_400);
        try {
            JsonNode root = JSON.readTree(response.body());
            List<MuseumItem> result = new ArrayList<>();
            for (JsonNode item : root.path("items")) {
                String title = item.path("title").isArray() && !item.path("title").isEmpty()
                        ? item.path("title").get(0).asText() : "Europeana object";
                result.add(new MuseumItem(item.path("id").asText(),
                        item.path("dataProvider").get(0).asText(item.path("dataProvider").asText(title)),
                        item.path("provider").get(0).asText("Europeana"),
                        item.path("guid").asText(""),
                        title,
                        item.path("id").asText(), title, false));
            }
            return result;
        } catch (Exception e) {
            throw new HttpApiClient.ApiException("Некорректный ответ Europeana", e);
        }
    }
}
