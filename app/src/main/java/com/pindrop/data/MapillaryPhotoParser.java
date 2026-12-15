package com.pindrop.data;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Pure JSON-to-StreetPhoto parser for Mapillary Graph API image records. */
public final class MapillaryPhotoParser {

    private static final double MIN_QUAL_SCORE = 0.6; // Mapillary offers a quality score for each photo
    private static final int MIN_FLAT_WIDTH = 1600;
    private static final int MIN_PANORAMA_WIDTH = 4000;
    private static final double MAX_AGE = 8; // maximum age of photos in years
    private static final long MAX_AGE_MILLISECONDS = (long) (MAX_AGE * 365 * 24 * 60 * 60 * 1000);

    private MapillaryPhotoParser() { }

    /*
     * Validates required Mapillary fields (numeric ID, coordinates, HTTPS image URL, and
     * CC BY-SA creator attribution) and rejects 360° panoramas that lack OpenSfM
     * computed_rotation data so every 360° round is guaranteed to be horizon-locked.
     * Kept pure and static so it can be unit-tested without network mocks.
     *
     * Connects to: MapillaryClient.query(), imageUrl(), parseRotation(), GeoPoint
     * constructor, and StreetPhoto constructor.
     */
    public static StreetPhoto parsePhoto(JSONObject json) {
        String id = json.optString("id", "");
        if (!id.matches("[0-9]+")) return null;
        JSONObject geometry = json.optJSONObject("computed_geometry");
        if (geometry == null) geometry = json.optJSONObject("geometry");
        JSONArray coordinates = geometry == null ? null : geometry.optJSONArray("coordinates");
        if (coordinates == null || coordinates.length() < 2) return null;
        GeoPoint location;
        try {
            location = new GeoPoint(coordinates.getDouble(1), coordinates.getDouble(0));
        } catch (JSONException | IllegalArgumentException invalidGeometry) {
            return null;
        }
        boolean panorama = "spherical".equals(json.optString("camera_type"))
                || "equirectangular".equals(json.optString("camera_type"))
                || json.optBoolean("is_pano", false);
        if (!meetsQuality(json, panorama)) return null;
        // A 360° view spreads the image over the whole sphere, so 2048 px looks blurry. Use the
        // original (usually 5760 px); PhotoBitmapLoader scales it down to what the GPU can hold.
        String imageUrl = panorama ? originalOrThumbUrl(json) : imageUrl(json);
        if (imageUrl == null) return null;
        JSONObject contributor = json.optJSONObject("creator");
        String creator = contributor == null ? "" : contributor.optString("username", "").trim();
        if (creator.isEmpty()) return null; // Do not serve an image without contributor attribution.
        float[] rotation = parseRotation(json);

        if (panorama && rotation == null) return null; // Skip 360° captures missing horizon-lock data.

        return new StreetPhoto(id, location, imageUrl, creator,
                "https://www.mapillary.com/app/?pKey=" + id + "&focus=photo", "Street view",
                panorama, false, "CC BY-SA 4.0", "https://creativecommons.org/licenses/by-sa/4.0/",
                "Mapillary imagery. Displayed with zoom and crop.", rotation);
    }

    /*
     * Extracts Mapillary's 3-float OpenSfM axis-angle vector so PanoramaTextureView can
     * horizon-level tilted 360° captures. Returns null if SfM data is missing or non-finite.
     *
     * Connects to: parsePhoto() and StreetPhoto.computedRotation.
     */
    public static float[] parseRotation(JSONObject json) {
        JSONArray array = json.optJSONArray("computed_rotation");
        if (array == null || array.length() != 3) return null;
        float[] rotation = new float[3];
        for (int i = 0; i < 3; i++) {
            double value = array.optDouble(i, Double.NaN);
            if (!Double.isFinite(value)) return null;
            rotation[i] = (float) value;
        }
        return rotation;
    }

    /*
     * Prefers the 2048 px thumbnail and falls back to 1024 px, enforcing HTTPS so insecure
     * or malformed URLs are rejected before reaching PhotoBitmapLoader.
     *
     * Connects to: parsePhoto() and MapillaryClient.query().
     */
    public static String imageUrl(JSONObject json) {
        String large = json.optString("thumb_2048_url", "");
        if (large.startsWith("https://")) return large;
        String small = json.optString("thumb_1024_url", "");
        return small.startsWith("https://") ? small : null;
    }

    /**
     * Checks that a flat or panorama meets quality standards. Missing fields are treated as
     * passing (quality defaults to 1.0, unknown width/date are not rejected).
     */
    static boolean meetsQuality(JSONObject json, boolean panorama) {
        double quality = json.optDouble("quality_score", 1.0);
        if (quality < MIN_QUAL_SCORE) return false;
        int width = json.optInt("width", 0);
        int minWidth = panorama ? MIN_PANORAMA_WIDTH : MIN_FLAT_WIDTH;
        if (width > 0 && width < minWidth) return false;
        long capturedAt = json.optLong("captured_at", 0);
        return capturedAt <= 0 || System.currentTimeMillis() - capturedAt <= MAX_AGE_MILLISECONDS;
    }

    /** Prefers the full-resolution original for panoramas, falling back to imageUrl(). */
    public static String originalOrThumbUrl(JSONObject json) {
        String original = json.optString("thumb_original_url", "");
        return original.startsWith("https://") ? original : imageUrl(json);
    }
}
