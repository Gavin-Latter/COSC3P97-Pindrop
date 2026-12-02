package com.pindrop.data;

/** Immutable WGS84 coordinate. Longitude is always in [-180, 180]. */
public final class GeoPoint {
    public final double latitude;
    public final double longitude;

    public GeoPoint(double latitude, double longitude) {
        if (Double.isNaN(latitude) || Double.isInfinite(latitude)
                || latitude < -90.0 || latitude > 90.0) {
            throw new IllegalArgumentException("Invalid latitude");
        }
        if (Double.isNaN(longitude) || Double.isInfinite(longitude)
                || longitude < -180.0 || longitude > 180.0) {
            throw new IllegalArgumentException("Invalid longitude");
        }
        this.latitude = latitude;
        this.longitude = longitude;
    }

    @Override public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof GeoPoint)) return false;
        GeoPoint point = (GeoPoint) other;
        return Double.compare(latitude, point.latitude) == 0
                && Double.compare(longitude, point.longitude) == 0;
    }

    @Override public int hashCode() {
        long lat = Double.doubleToLongBits(latitude);
        long lon = Double.doubleToLongBits(longitude);
        return 31 * (int) (lat ^ (lat >>> 32)) + (int) (lon ^ (lon >>> 32));
    }

    @Override public String toString() {
        return "GeoPoint(" + latitude + ", " + longitude + ")";
    }
}
