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
 * Wikidata: wbsearchentities, EntityData и SPARQL. URL и условия использования
 * зафиксированы в docs/API.md; запросы идут через общий HttpApiClient с
 * обязательным User-Agent и кешем.
 */
public final class WikidataClient {
    public static final String SOURCE = "wikidata";
    public static final String SEARCH_SOURCE = "wikidata_search";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String API = "https://www.wikidata.org/w/api.php";
    private static final String ENTITY = "https://www.wikidata.org/wiki/Special:EntityData/";
    private static final String SPARQL = "https://query.wikidata.org/sparql";
    private static final long TTL = 86_400;

    private final HttpApiClient http;

    public WikidataClient(HttpApiClient http) {
        this.http = http;
    }

    public List<ExternalEntity> search(String text, int limit) {
        String query = URLEncoder.encode(text == null ? "" : text, StandardCharsets.UTF_8);
        String url = API + "?action=wbsearchentities&format=json&language=de&uselang=de&limit="
                + Math.max(1, Math.min(limit, 20)) + "&search=" + query;
        HttpApiClient.ApiResponse response = http.get(SEARCH_SOURCE, "search:" + text + ":" + limit,
                url, TTL);
        try {
            JsonNode root = JSON.readTree(response.body());
            List<ExternalEntity> result = new ArrayList<>();
            for (JsonNode item : root.path("search")) {
                result.add(new ExternalEntity(item.path("id").asText(),
                        item.path("label").asText(item.path("id").asText()),
                        item.path("description").asText(""), null, null, null,
                        response.fromCache(), response.fetchedAt()));
            }
            return result;
        } catch (Exception e) {
            throw new HttpApiClient.ApiException("Некорректный ответ Wikidata", e);
        }
    }

    public ExternalEntity entity(String qid) {
        HttpApiClient.ApiResponse response = http.get(SOURCE, "entity:" + qid,
                ENTITY + qid + ".json", TTL);
        try {
            JsonNode root = JSON.readTree(response.body());
            JsonNode entity = root.path("entities").path(qid);
            String label = localLabel(entity.path("labels"));
            String description = localDescription(entity.path("descriptions"));
            JsonNode claims = entity.path("claims");
            Double lat = null;
            Double lon = null;
            JsonNode coord = claims.path("P625");
            if (coord.isArray() && !coord.isEmpty()) {
                JsonNode value = coord.get(0).path("mainsnak").path("datavalue").path("value");
                if (value.has("latitude")) {
                    lat = value.path("latitude").asDouble();
                    lon = value.path("longitude").asDouble();
                }
            }
            String image = null;
            JsonNode imageClaim = claims.path("P18");
            if (imageClaim.isArray() && !imageClaim.isEmpty()) {
                String filename = imageClaim.get(0).path("mainsnak").path("datavalue")
                        .path("value").asText(null);
                if (filename != null && !filename.isBlank()) {
                    image = "https://commons.wikimedia.org/wiki/Special:FilePath/"
                            + URLEncoder.encode(filename, StandardCharsets.UTF_8);
                }
            }
            return new ExternalEntity(qid, label, description, lat, lon, image,
                    response.fromCache(), response.fetchedAt());
        } catch (Exception e) {
            throw new HttpApiClient.ApiException("Не удалось разобрать карточку Wikidata " + qid, e);
        }
    }

    /** Объекты археологического наследия Германии с координатами. */
    public List<ExternalEntity> archaeologicalSites(int limit) {
        String query = """
                SELECT ?item ?itemLabel ?coord ?image WHERE {
                  ?item wdt:P31/wdt:P279* wd:Q839954 .
                  ?item wdt:P17 wd:Q183 .
                  ?item wdt:P625 ?coord .
                  OPTIONAL { ?item wdt:P18 ?image . }
                  SERVICE wikibase:label { bd:serviceParam wikibase:language "de,en". }
                } LIMIT %d
                """.formatted(Math.max(1, Math.min(limit, 500)));
        String url = SPARQL + "?format=json&query=" + URLEncoder.encode(query, StandardCharsets.UTF_8);
        HttpApiClient.ApiResponse response = http.get(SOURCE, "archaeological-sites:" + limit,
                URI.create(url), Map.of("Accept", "application/sparql-results+json"), TTL);
        try {
            JsonNode root = JSON.readTree(response.body());
            List<ExternalEntity> result = new ArrayList<>();
            for (JsonNode binding : root.path("results").path("bindings")) {
                String uri = binding.path("item").path("value").asText("");
                String qid = uri.contains("/") ? uri.substring(uri.lastIndexOf('/') + 1) : uri;
                String coord = binding.path("coord").path("value").asText("");
                Double lat = null;
                Double lon = null;
                if (coord.startsWith("Point(")) {
                    String[] parts = coord.substring(6, coord.length() - 1).split(" ");
                    if (parts.length == 2) {
                        lon = Double.parseDouble(parts[0]);
                        lat = Double.parseDouble(parts[1]);
                    }
                }
                String image = imageUrl(binding.path("image").path("value").asText(null));
                result.add(new ExternalEntity(qid, binding.path("itemLabel").path("value").asText(qid),
                        "Wikidata archaeological heritage", lat, lon, image,
                        response.fromCache(), response.fetchedAt()));
            }
            return result;
        } catch (Exception e) {
            throw new HttpApiClient.ApiException("Некорректный SPARQL-ответ Wikidata", e);
        }
    }

    /** Все археологические памятники Германии с необязательным текстовым фильтром. */
    public List<ExternalEntity> germanMonuments(String text, boolean withImage, int limit) {
        String filter = textFilter(text);
        String image = withImage
                ? "?item wdt:P18 ?image ."
                : "OPTIONAL { ?item wdt:P18 ?image . }";
        String query = """
                SELECT DISTINCT ?item ?itemLabel ?desc ?coord ?image WHERE {
                  ?item wdt:P31/wdt:P279* wd:Q839954 .
                  ?item wdt:P17 wd:Q183 .
                  OPTIONAL { ?item wdt:P625 ?coord . }
                  %s
                  OPTIONAL { ?item schema:description ?desc FILTER(lang(?desc) = "de") }
                  SERVICE wikibase:label { bd:serviceParam wikibase:language "de,en". }
                  %s
                } LIMIT %d
                """.formatted(image, filter, Math.max(1, Math.min(limit, 200)));
        return queryGermany(query, "monuments:" + text + ":" + withImage + ":" + limit);
    }

    /** Все археологические артефакты, связанные с Германией. */
    public List<ExternalEntity> germanArtifacts(String text, boolean withImage, int limit) {
        String filter = textFilter(text);
        String image = withImage
                ? "?item wdt:P18 ?image ."
                : "OPTIONAL { ?item wdt:P18 ?image . }";
        String query = """
                SELECT DISTINCT ?item ?itemLabel ?desc ?coord ?image WHERE {
                  ?item wdt:P31/wdt:P279* wd:Q220659 .
                  {
                    ?item wdt:P195 ?museum . ?museum wdt:P17 wd:Q183 .
                  }
                  UNION
                  {
                    ?item wdt:P189 ?place . ?place wdt:P17 wd:Q183 .
                  }
                  OPTIONAL { ?item wdt:P625 ?coord . }
                  %s
                  OPTIONAL { ?item schema:description ?desc FILTER(lang(?desc) = "de") }
                  SERVICE wikibase:label { bd:serviceParam wikibase:language "de,en". }
                  %s
                } LIMIT %d
                """.formatted(image, filter, Math.max(1, Math.min(limit, 200)));
        return queryGermany(query, "artifacts:" + text + ":" + withImage + ":" + limit);
    }

    private List<ExternalEntity> queryGermany(String query, String cacheKey) {
        String url = SPARQL + "?format=json&query=" + URLEncoder.encode(query, StandardCharsets.UTF_8);
        HttpApiClient.ApiResponse response = http.get(SOURCE, cacheKey,
                URI.create(url), Map.of("Accept", "application/sparql-results+json"), TTL);
        try {
            JsonNode root = JSON.readTree(response.body());
            List<ExternalEntity> result = new ArrayList<>();
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (JsonNode binding : root.path("results").path("bindings")) {
                String uri = binding.path("item").path("value").asText("");
                if (uri.isBlank()) {
                    continue;
                }
                String qid = uri.contains("/") ? uri.substring(uri.lastIndexOf('/') + 1) : uri;
                if (!seen.add(qid)) {
                    continue;
                }
                String coord = binding.path("coord").path("value").asText("");
                Double lat = null;
                Double lon = null;
                if (coord.startsWith("Point(")) {
                    String[] parts = coord.substring(6, coord.length() - 1).split(" ");
                    if (parts.length == 2) {
                        lon = Double.parseDouble(parts[0]);
                        lat = Double.parseDouble(parts[1]);
                    }
                }
                String image = imageUrl(binding.path("image").path("value").asText(null));
                result.add(new ExternalEntity(qid,
                        binding.path("itemLabel").path("value").asText(qid),
                        binding.path("desc").path("value").asText(""),
                        lat, lon, image, response.fromCache(), response.fetchedAt()));
            }
            return result;
        } catch (Exception e) {
            throw new HttpApiClient.ApiException("Некорректный SPARQL-ответ Wikidata", e);
        }
    }

    private static String imageUrl(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        if (value.startsWith("http://") || value.startsWith("https://")) {
            return value.replaceFirst("^http://", "https://");
        }
        return "https://commons.wikimedia.org/wiki/Special:FilePath/"
                + URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String textFilter(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String safe = text.trim()
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", " ")
                .replace("\r", " ");
        return "FILTER(CONTAINS(LCASE(?itemLabel), LCASE(\"" + safe + "\")))";
    }

    private static String localLabel(JsonNode labels) {
        if (labels.has("de")) {
            return labels.path("de").path("value").asText();
        }
        if (labels.has("en")) {
            return labels.path("en").path("value").asText();
        }
        return labels.isEmpty() ? "" : labels.elements().next().path("value").asText();
    }

    private static String localDescription(JsonNode descriptions) {
        if (descriptions.has("de")) {
            return descriptions.path("de").path("value").asText();
        }
        if (descriptions.has("en")) {
            return descriptions.path("en").path("value").asText();
        }
        return "";
    }

    public record ExternalEntity(String id, String label, String description, Double latitude,
                                 Double longitude, String imageUrl, boolean fromCache,
                                 java.time.Instant fetchedAt) {
    }
}
