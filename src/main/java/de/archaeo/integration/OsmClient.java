package de.archaeo.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * OpenStreetMap: Nominatim для поиска и Overpass для археологических
 * объектов. Nominatim используется не чаще одного запроса в секунду, с
 * обязательным User-Agent (см. HttpApiClient) и атрибуцией в UI.
 */
public final class OsmClient {
    public static final String NOMINATIM = "nominatim";
    public static final String OVERPASS = "osm_overpass";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final long TTL = 86_400;

    private final HttpApiClient http;

    public OsmClient(HttpApiClient http) {
        this.http = http;
    }

    public List<ExternalSite> search(String text, int limit) {
        String query = URLEncoder.encode(text == null ? "" : text, StandardCharsets.UTF_8);
        String url = "https://nominatim.openstreetmap.org/search?format=jsonv2&limit="
                + Math.max(1, Math.min(limit, 10)) + "&q=" + query + "&email=admin%40example.org";
        HttpApiClient.ApiResponse response = http.get(NOMINATIM, "search:" + text, url, TTL);
        try {
            JsonNode root = JSON.readTree(response.body());
            List<ExternalSite> result = new ArrayList<>();
            for (JsonNode item : root) {
                result.add(new ExternalSite("nominatim:" + item.path("osm_type").asText()
                        + item.path("osm_id").asText(), item.path("display_name").asText(),
                        item.path("lat").asDouble(), item.path("lon").asDouble(),
                        item.path("type").asText(""), response.fromCache(), response.fetchedAt()));
            }
            return result;
        } catch (Exception e) {
            throw new HttpApiClient.ApiException("Некорректный ответ Nominatim", e);
        }
    }

    public List<ExternalSite> archaeologicalSites(double south, double west, double north, double east,
                                                  int limit) {
        String query = """
                [out:json][timeout:45];
                (
                  nwr["historic"="archaeological_site"](%s,%s,%s,%s);
                  nwr["historic"="castle_mound"](%s,%s,%s,%s);
                  nwr["archaeological_site"](%s,%s,%s,%s);
                );
                out center tags %d;
                """.formatted(south, west, north, east, south, west, north, east,
                south, west, north, east, Math.max(1, Math.min(limit, 1000)));
        String url = "https://overpass-api.de/api/interpreter?data="
                + URLEncoder.encode(query, StandardCharsets.UTF_8);
        HttpApiClient.ApiResponse response = http.get(OVERPASS,
                "sites:" + south + ":" + west + ":" + north + ":" + east + ":" + limit,
                URI.create(url), Map.of("Accept", "application/json"), TTL);
        try {
            JsonNode root = JSON.readTree(response.body());
            List<ExternalSite> result = new ArrayList<>();
            for (JsonNode element : root.path("elements")) {
                double lat = element.has("lat") ? element.path("lat").asDouble()
                        : element.path("center").path("lat").asDouble();
                double lon = element.has("lon") ? element.path("lon").asDouble()
                        : element.path("center").path("lon").asDouble();
                String name = element.path("tags").path("name").asText(
                        element.path("tags").path("historic").asText("OSM object"));
                result.add(new ExternalSite("osm:" + element.path("type").asText()
                        + element.path("id").asText(), name, lat, lon,
                        element.path("tags").path("historic").asText("archaeological_site"),
                        response.fromCache(), response.fetchedAt()));
            }
            return result;
        } catch (Exception e) {
            throw new HttpApiClient.ApiException("Некорректный ответ Overpass", e);
        }
    }

    public record ExternalSite(String id, String displayName, Double latitude, Double longitude,
                               String type, boolean fromCache, java.time.Instant fetchedAt) {
    }
}
