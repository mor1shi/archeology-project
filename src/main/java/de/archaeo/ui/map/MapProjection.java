package de.archaeo.ui.map;

/**
 * Равнопромежуточная проекция с поправкой cos(φ0).
 * Широта/долгота Германии: 47.2–55.1 / 5.8–15.1.
 */
public final class MapProjection {
    public static final double PHI0 = Math.toRadians(51.0);
    public static final double COS_PHI0 = Math.cos(PHI0);
    public static final double MIN_LAT = 47.2;
    public static final double MAX_LAT = 55.1;
    public static final double MIN_LON = 5.8;
    public static final double MAX_LON = 15.1;

    private MapProjection() {
    }

    public static double x(double lon) {
        return lon * COS_PHI0;
    }

    public static double y(double lat) {
        return -lat;
    }

    public static double lon(double x) {
        return x / COS_PHI0;
    }

    public static double lat(double y) {
        return -y;
    }

    public static boolean insideGermany(double lat, double lon) {
        return lat >= MIN_LAT && lat <= MAX_LAT && lon >= MIN_LON && lon <= MAX_LON;
    }
}
