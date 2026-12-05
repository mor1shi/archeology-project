package de.archaeo.ui.map;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class GeoLoaderTest {
    @Test
    void loadsSixteenClosedGermanStates() {
        assertThat(GeoLoader.states()).hasSize(16);
        assertThat(GeoLoader.states()).allSatisfy(state -> {
            assertThat(state.name()).isNotBlank();
            assertThat(state.polygons()).isNotEmpty();
            for (var polygon : state.polygons()) {
                assertThat(polygon).hasSizeGreaterThanOrEqualTo(3);
                assertThat(polygon.get(0)).isEqualTo(polygon.get(polygon.size() - 1));
            }
        });
    }

    @Test
    void loadsCitiesInsideGermany() {
        assertThat(GeoLoader.cities()).hasSizeGreaterThanOrEqualTo(15);
        assertThat(GeoLoader.cities()).allMatch(city -> MapProjection.insideGermany(city.lat(), city.lon()));
    }
}
