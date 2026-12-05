package de.archaeo.ui.map;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MapProjectionTest {
    @Test
    void roundTripKeepsCoordinates() {
        MapViewport viewport = new MapViewport();
        double[][] points = {{47.3, 6.1}, {51.1, 10.3}, {55.0, 15.0}};
        for (double[] point : points) {
            double[] screen = viewport.toScreen(point[0], point[1], 900, 600);
            double[] back = viewport.toGeo(screen[0], screen[1], 900, 600);
            assertThat(back[0]).isCloseTo(point[0], org.assertj.core.data.Offset.offset(1e-9));
            assertThat(back[1]).isCloseTo(point[1], org.assertj.core.data.Offset.offset(1e-9));
        }
    }

    @Test
    void zoomAroundCursorKeepsGeoPointUnderCursor() {
        MapViewport viewport = new MapViewport();
        double[] before = viewport.toGeo(300, 200, 900, 600);
        viewport.zoomAt(4, 300, 200, 900, 600);
        double[] after = viewport.toGeo(300, 200, 900, 600);
        assertThat(after[0]).isCloseTo(before[0], org.assertj.core.data.Offset.offset(1e-7));
        assertThat(after[1]).isCloseTo(before[1], org.assertj.core.data.Offset.offset(1e-7));
    }

    @Test
    void panIsClampedToGermany() {
        MapViewport viewport = new MapViewport();
        viewport.pan(100000, 100000, 900, 600);
        assertThat(viewport.centerLat()).isBetween(MapProjection.MIN_LAT, MapProjection.MAX_LAT);
        assertThat(viewport.centerLon()).isBetween(MapProjection.MIN_LON, MapProjection.MAX_LON);
    }

    @Test
    void germanyBoundsAndScale() {
        assertThat(MapProjection.insideGermany(52.5, 13.4)).isTrue();
        assertThat(MapProjection.insideGermany(40, 13.4)).isFalse();
        assertThat(MapProjection.lon(MapProjection.x(13.0))).isCloseTo(13.0,
                org.assertj.core.data.Offset.offset(1e-9));
    }
}
