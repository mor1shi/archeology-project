package de.archaeo.ui.map;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Кластеризация маркеров по экранной сетке 48×48. */
public final class MarkerClusterer {
    public static final double CELL = 48;

    private MarkerClusterer() {
    }

    public static List<Cluster> cluster(List<MapMarker> markers, MapViewport viewport,
                                        double width, double height) {
        Map<String, List<MapMarker>> cells = new LinkedHashMap<>();
        Map<String, double[]> sums = new LinkedHashMap<>();
        for (MapMarker marker : markers) {
            double[] screen = viewport.toScreen(marker.lat(), marker.lon(), width, height);
            if (screen[0] < -64 || screen[1] < -64 || screen[0] > width + 64 || screen[1] > height + 64) {
                continue;
            }
            String key = ((int) Math.floor(screen[0] / CELL)) + ":" + ((int) Math.floor(screen[1] / CELL));
            cells.computeIfAbsent(key, ignored -> new ArrayList<>()).add(marker);
            double[] sum = sums.computeIfAbsent(key, ignored -> new double[2]);
            sum[0] += screen[0];
            sum[1] += screen[1];
        }
        List<Cluster> result = new ArrayList<>();
        for (Map.Entry<String, List<MapMarker>> entry : cells.entrySet()) {
            double[] sum = sums.get(entry.getKey());
            List<MapMarker> list = entry.getValue();
            result.add(new Cluster(list, sum[0] / list.size(), sum[1] / list.size()));
        }
        return result;
    }

    public record Cluster(List<MapMarker> markers, double x, double y) {
        public int size() {
            return markers.size();
        }

        public boolean hit(double px, double py) {
            double radius = size() == 1 ? 10 : 16;
            return Math.hypot(px - x, py - y) <= radius;
        }
    }
}
