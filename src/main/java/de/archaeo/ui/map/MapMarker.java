package de.archaeo.ui.map;

public record MapMarker(long id, String name, double lat, double lon, String type,
                        String epoch, String district) {
}
