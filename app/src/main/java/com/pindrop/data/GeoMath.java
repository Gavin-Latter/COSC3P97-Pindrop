package com.pindrop.data;

import java.util.ArrayList;
import java.util.List;

public final class GeoMath {
    public static final double EARTH_RADIUS_KM = 6371.0088;
    public static final double LOCAL_RADIUS_KM = 50.0;
    public static final int MAX_SCORE = 5000;

    private GeoMath() { }

    /*
     * Uses the Haversine formula instead of the simpler spherical law of cosines because
     * Haversine stays numerically accurate for very short distances (like 25 m guesses).
     * Clamps 'h' to [0, 1] to prevent Math.asin(NaN) from floating-point rounding on
     * antipodal points.
     *
     * Connects to: GeoMath.clamp(), GameViewModel.submit(), and PhotoRepository.nextPhoto()
     * (verifies local-mode photos are within LOCAL_RADIUS_KM).
     */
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

    /*
     * Uses an exponential decay curve so close guesses are rewarded steeply while far guesses
     * taper smoothly toward 0. Local mode uses a much tighter scale (15 km vs 2000 km) because
     * the play area is only a 50 km radius. Uses Double.isFinite() (Java 11) for concise
     * validation and grants a full 5,000 points within 25 m to forgive minor GPS/pin jitter.
     *
     * Connects to: GameViewModel.submit().
     */
    public static int score(double distanceKm, GameMode mode) {
        if (!Double.isFinite(distanceKm) || distanceKm < 0) {
            throw new IllegalArgumentException("Invalid distance: " + distanceKm);
        }
        if (mode == null) throw new IllegalArgumentException("Missing game mode");
        if (distanceKm <= 0.025) return MAX_SCORE;
        double scale = mode == GameMode.LOCAL ? 15.0 : 2000.0;
        int score = (int) Math.round(MAX_SCORE * Math.exp(-distanceKm / scale));
        return Math.max(0, Math.min(MAX_SCORE, score));
    }

    /*
     * Uses spherical forward-projection instead of flat degree offsets so random sampling
     * stays circular near the poles and wraps cleanly across the ±180° date line.
     *
     * Connects to: GeoMath.clamp(), GeoMath.normalizeLongitude(), GeoPoint constructor,
     * and PhotoRepository.searchCenters().
     */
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

    /*
     * Uses double-modulo arithmetic (((value + 180) % 360 + 360) % 360 - 180) so negative
     * longitudes wrap into [-180, 180] without needing a loop.
     *
     * Connects to: GeoMath.destination() and GuessMap (tap/pinCenter handlers,
     * saveCameraState(), restoreCameraState(), and fitResults()).
     */
    public static double normalizeLongitude(double value) {
        return ((value + 180) % 360 + 360) % 360 - 180;
    }

    /*
     * Builds a 0.05° × 0.05° window (0.0025 sq deg) to stay safely under Mapillary's 0.01
     * square-degree bbox limit, and splits it into two boxes whenever it crosses the ±180°
     * antimeridian so Mapillary never receives an inverted west > east query.
     *
     * Connects to: SearchBox constructor and PhotoRepository.nextPhoto().
     */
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

    /*
     * Changed from private to public so latitude, zoom, and math-domain clamping
     * live in one shared utility instead of being duplicated in UI components.
     *
     * Connects to: GeoMath.distanceKm(), GeoMath.destination(), and GuessMap
     * (tap/pinCenter handlers, restoreCameraState(), and fitResults()).
     */
    public static double clamp(double value, double low, double high) {
        return Math.max(low, Math.min(high, value));
    }

    /*
     * Float overload added alongside the double version to avoid repetitive (float)
     * casts in gesture and rendering code.
     *
     * Connects to: ZoomablePhotoView (onScale(), zoomBy(), constrain()) and
     * PanoramaTextureView (onScale(), onTouchEvent()).
     */
    public static float clamp(float value, float low, float high) {
        return Math.max(low, Math.min(high, value));
    }
}