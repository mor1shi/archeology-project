package de.archaeo.ui.map;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MarkerClustererTest {
    private final MapViewport viewport = new MapViewport();

    @Test
    void mergesMarkersInSameCellAndCounts() {
        List<MapMarker> markers = List.of(
                new MapMarker(1, "A", 51.10, 10.30, "Городище", "", ""),
                new MapMarker(2, "B", 51.11, 10.31, "Поселение", "", ""),
                new MapMarker(3, "C", 48.10, 11.50, "Могильник", "", ""));
        List<MarkerClusterer.Cluster> clusters = MarkerClusterer.cluster(markers, viewport, 1000, 700);
        assertThat(clusters).hasSize(2);
        assertThat(clusters).extracting(MarkerClusterer.Cluster::size).containsExactlyInAnyOrder(2, 1);
    }

    @Test
    void emptyInputAndOutsideView() {
        assertThat(MarkerClusterer.cluster(List.of(), viewport, 800, 600)).isEmpty();
        List<MapMarker> outside = List.of(new MapMarker(1, "X", 10, 10, "", "", ""));
        assertThat(MarkerClusterer.cluster(outside, viewport, 800, 600)).isEmpty();
    }

    @Test
    void hitRadiusWorks() {
        List<MarkerClusterer.Cluster> clusters = MarkerClusterer.cluster(
                List.of(new MapMarker(1, "A", 51.1, 10.3, "", "", "")), viewport, 1000, 700);
        MarkerClusterer.Cluster cluster = clusters.get(0);
        assertThat(cluster.hit(cluster.x(), cluster.y())).isTrue();
        assertThat(cluster.hit(cluster.x() + 30, cluster.y() + 30)).isFalse();
    }
}
