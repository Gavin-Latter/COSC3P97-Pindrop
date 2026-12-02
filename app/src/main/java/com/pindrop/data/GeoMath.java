package com.pindrop.data;

import java.util.ArrayList;
import java.util.List;

public final class GeoMath {
    public static final double EARTH_RADIUS_KM = 6371.0088;
    public static final double LOCAL_RADIUS_KM = 50.0;
    public static final int MAX_SCORE = 5000;

    private GeoMath() { }

    /** Great-circle distance, including guesses on opposite sides of the date line. */
    public static double distanceKm(GeoPoint a, GeoPoint b) {
        double lat1 = Math.toRadians(a.latitude);
        double lat2 = Math.toRadians(b.latitude);
        double dLat = lat2 - lat1;
        double dLon = Math.toRadians(b.longitude - a.longitude);
        double sinLat = Math.sin(dLat / 2);
        double sinLon = Math.sin(dLon / 2);
        double h = sinLat * sinLat + Math.cos(lat1) * Math.cos(lat2) * sinLon * sinLon;
        return EARTH_RADIUS_KM * 2 * Math.asin(Math.sqrt(clamp(h, 0, 1)));
    }

    /** Local games use a tighter scale; guesses within 25 m earn the full 5,000. */
    public static int score(double distanceKm, GameMode mode) {
        if (Double.isNaN(distanceKm) || Double.isInfinite(distanceKm) || distanceKm < 0) {
            throw new IllegalArgumentException("Invalid distance");
        }
        if (mode == null) throw new IllegalArgumentException("Missing game mode");
        if (distanceKm <= 0.025) return MAX_SCORE;
        double scale = mode == GameMode.LOCAL ? 15.0 : 2000.0;
        int score = (int) Math.round(MAX_SCORE * Math.exp(-distanceKm / scale));
        return Math.max(0, Math.min(MAX_SCORE, score));
    }

    /** Spherical destination used to sample the local disk across the date line and poles. */
    public static GeoPoint destination(GeoPoint origin, double distanceKm, double bearingDegrees) {
        double angle = distanceKm / EARTH_RADIUS_KM;
        double bearing = Math.toRadians(bearingDegrees);
        double lat = Math.toRadians(origin.latitude);
        double lon = Math.toRadians(origin.longitude);
        double targetLat = Math.asin(clamp(Math.sin(lat) * Math.cos(angle)
                + Math.cos(lat) * Math.sin(angle) * Math.cos(bearing), -1, 1));
        double targetLon = lon + Math.atan2(Math.sin(bearing) * Math.sin(angle) * Math.cos(lat),
                Math.cos(angle) - Math.sin(lat) * Math.sin(targetLat));
        return new GeoPoint(Math.toDegrees(targetLat), normalizeLongitude(Math.toDegrees(targetLon)));
    }

    public static double normalizeLongitude(double value) {
        return ((value + 180) % 360 + 360) % 360 - 180;
    }

    /** Each window remains below Mapillary's 0.01 square-degree limit. */
    public static List<SearchBox> searchBoxes(GeoPoint center) {
        double halfSide = 0.025;
        double south = Math.max(-90.0, center.latitude - halfSide);
        double north = Math.min(90.0, center.latitude + halfSide);
        double west = center.longitude - halfSide;
        double east = center.longitude + halfSide;
        List<SearchBox> boxes = new ArrayList<>();
        if (west < -180) {
            addBox(boxes, west + 360, south, 180.0, north);
            addBox(boxes, -180.0, south, east, north);
        } else if (east > 180) {
            addBox(boxes, west, south, 180.0, north);
            addBox(boxes, -180.0, south, east - 360, north);
        } else {
            addBox(boxes, west, south, east, north);
        }
        return boxes;
    }

    private static void addBox(List<SearchBox> boxes, double west, double south, double east, double north) {
        if (east > west && north > south) boxes.add(new SearchBox(west, south, east, north));
    }

    private static double clamp(double value, double low, double high) {
        return Math.max(low, Math.min(high, value));
    }
}
