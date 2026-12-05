package de.archaeo.ui.map;

/** Масштаб, центр и преобразование координат Canvas. */
public final class MapViewport {
    private static final double MIN_SCALE = 1;
    private static final double MAX_SCALE = 16;

    private double centerLat = 51.1;
    private double centerLon = 10.3;
    private double scale = 1;

    public double centerLat() {
        return centerLat;
    }

    public double centerLon() {
        return centerLon;
    }

    public double scale() {
        return scale;
    }

    public void setCenter(double lat, double lon) {
        centerLat = clamp(lat, MapProjection.MIN_LAT, MapProjection.MAX_LAT);
        centerLon = clamp(lon, MapProjection.MIN_LON, MapProjection.MAX_LON);
    }

    public void setScale(double value) {
        scale = clamp(value, MIN_SCALE, MAX_SCALE);
    }

    public double[] toScreen(double lat, double lon, double width, double height) {
        double pxDeg = basePixelsPerDegree(width, height);
        double x = width / 2 + (MapProjection.x(lon) - MapProjection.x(centerLon)) * pxDeg;
        double y = height / 2 + (MapProjection.y(lat) - MapProjection.y(centerLat)) * pxDeg;
        return new double[]{x, y};
    }

    public double[] toGeo(double x, double y, double width, double height) {
        double pxDeg = basePixelsPerDegree(width, height);
        double lon = MapProjection.lon(MapProjection.x(centerLon) + (x - width / 2) / pxDeg);
        double lat = MapProjection.lat(MapProjection.y(centerLat) + (y - height / 2) / pxDeg);
        return new double[]{lat, lon};
    }

    public void zoomAt(double factor, double screenX, double screenY, double width, double height) {
        double[] before = toGeo(screenX, screenY, width, height);
        setScale(scale * factor);
        double[] after = toScreen(before[0], before[1], width, height);
        // Сдвигаем центр так, чтобы географическая точка осталась под курсором.
        double pxDeg = basePixelsPerDegree(width, height);
        double dx = (screenX - after[0]) / pxDeg;
        double dy = (screenY - after[1]) / pxDeg;
        double newX = MapProjection.x(centerLon) - dx;
        double newY = MapProjection.y(centerLat) - dy;
        setCenter(MapProjection.lat(newY), MapProjection.lon(newX));
    }

    public void pan(double dx, double dy, double width, double height) {
        double pxDeg = basePixelsPerDegree(width, height);
        double newX = MapProjection.x(centerLon) - dx / pxDeg;
        double newY = MapProjection.y(centerLat) - dy / pxDeg;
        setCenter(MapProjection.lat(newY), MapProjection.lon(newX));
    }

    public void reset() {
        centerLat = 51.1;
        centerLon = 10.3;
        scale = 1;
    }

    private double basePixelsPerDegree(double width, double height) {
        double lonSpan = (MapProjection.MAX_LON - MapProjection.MIN_LON) * MapProjection.COS_PHI0;
        double latSpan = MapProjection.MAX_LAT - MapProjection.MIN_LAT;
        double base = Math.min(width / lonSpan, height / latSpan);
        return base * scale;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
