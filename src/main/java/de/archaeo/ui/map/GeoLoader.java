package de.archaeo.ui.map;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** Загрузка локальной векторной подложки Natural Earth и городов. */
public final class GeoLoader {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static volatile List<StateShape> states;
    private static volatile List<City> cities;

    private GeoLoader() {
    }

    public static List<StateShape> states() {
        List<StateShape> result = states;
        if (result != null) {
            return result;
        }
        synchronized (GeoLoader.class) {
            if (states == null) {
                states = loadStates();
            }
            return states;
        }
    }

    public static List<City> cities() {
        List<City> result = cities;
        if (result != null) {
            return result;
        }
        synchronized (GeoLoader.class) {
            if (cities == null) {
                cities = loadCities();
            }
            return cities;
        }
    }

    private static List<StateShape> loadStates() {
        try (InputStream in = GeoLoader.class.getResourceAsStream("/geo/germany_states.geojson")) {
            if (in == null) {
                return List.of();
            }
            JsonNode root = JSON.readTree(in);
            List<StateShape> result = new ArrayList<>();
            for (JsonNode feature : root.path("features")) {
                JsonNode geometry = feature.path("geometry");
                List<List<GeoPoint>> polygons = new ArrayList<>();
                if ("Polygon".equals(geometry.path("type").asText())) {
                    polygons.add(readRing(geometry.path("coordinates").path(0)));
                } else if ("MultiPolygon".equals(geometry.path("type").asText())) {
                    for (JsonNode polygon : geometry.path("coordinates")) {
                        if (!polygon.isEmpty()) {
                            polygons.add(readRing(polygon.path(0)));
                        }
                    }
                }
                result.add(new StateShape(feature.path("properties").path("name").asText(""),
                        feature.path("properties").path("name_ru").asText(""), polygons));
            }
            return List.copyOf(result);
        } catch (IOException | RuntimeException e) {
            return List.of();
        }
    }

    private static List<GeoPoint> readRing(JsonNode ring) {
        List<GeoPoint> result = new ArrayList<>();
        for (JsonNode point : ring) {
            if (point.size() >= 2) {
                result.add(new GeoPoint(point.get(1).asDouble(), point.get(0).asDouble()));
            }
        }
        return List.copyOf(result);
    }

    private static List<City> loadCities() {
        try (InputStream in = GeoLoader.class.getResourceAsStream("/geo/cities.json")) {
            if (in == null) {
                return List.of();
            }
            JsonNode root = JSON.readTree(in);
            List<City> result = new ArrayList<>();
            for (JsonNode city : root) {
                result.add(new City(city.path("name").asText(), city.path("lat").asDouble(),
                        city.path("lon").asDouble()));
            }
            return List.copyOf(result);
        } catch (IOException | RuntimeException e) {
            return List.of();
        }
    }

    public record GeoPoint(double lat, double lon) {
    }

    public record StateShape(String name, String nameRu, List<List<GeoPoint>> polygons) {
    }

    public record City(String name, double lat, double lon) {
    }
}
