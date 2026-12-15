package com.pindrop.data;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Pure JSON-to-StreetPhoto parser for Mapillary Graph API image records. */
public final class MapillaryPhotoParser {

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
        String imageUrl = imageUrl(json);
        if (imageUrl == null) return null;
        JSONObject contributor = json.optJSONObject("creator");
        String creator = contributor == null ? "" : contributor.optString("username", "").trim();
        if (creator.isEmpty()) return null; // Do not serve an image without contributor attribution.
        boolean panorama = "spherical".equals(json.optString("camera_type"))
                || "equirectangular".equals(json.optString("camera_type"))
                || json.optBoolean("is_pano", false);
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
}