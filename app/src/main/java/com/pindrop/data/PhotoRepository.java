package com.pindrop.data;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.Set;

/** Blocking repository: invoke on a worker executor, never on the Android main thread. */
public final class PhotoRepository {
    private static final long SEARCH_BUDGET_NANOS = 45_000_000_000L;
    private static final int MAX_RESPONSE_CHARACTERS = 1_500_000;
    private static final double MIN_QUAL_SCORE = 0.6; //mapillary offers a quality score for each photo
    private static final int MIN_FLAT_WIDTH = 1600;
    private static final int MIN_PANORAMA_WIDTH = 4000;
    private static final double MAX_AGE = 8; //maximum age of photos in years
    private static final long MAX_AGE_MILLISECONDS = (long) (MAX_AGE * 365 * 24 * 60 * 60 * 1000);//converted to milliseconds
    private static final List<GeoPoint> WORLD_REGIONS = Collections.unmodifiableList(Arrays.asList(
            new GeoPoint(52.372, 4.893), new GeoPoint(48.858, 2.347), new GeoPoint(51.507, -0.128),
            new GeoPoint(40.714, -74.006), new GeoPoint(37.788, -122.409), new GeoPoint(43.653, -79.383),
            new GeoPoint(35.660, 139.701), new GeoPoint(37.566, 126.978), new GeoPoint(25.033, 121.565),
            new GeoPoint(-33.868, 151.209), new GeoPoint(-37.814, 144.963), new GeoPoint(-36.848, 174.763),
            new GeoPoint(-33.920, 18.424), new GeoPoint(-23.550, -46.633), new GeoPoint(-34.604, -58.382),
            new GeoPoint(19.433, -99.133), new GeoPoint(38.722, -9.139), new GeoPoint(41.389, 2.170),
            new GeoPoint(59.329, 18.069), new GeoPoint(52.520, 13.405), new GeoPoint(60.170, 24.938),
            new GeoPoint(1.290, 103.852), new GeoPoint(13.756, 100.501), new GeoPoint(50.075, 14.438)
    ));
    private final Random random;

    public PhotoRepository() { this(new Random()); }

    public PhotoRepository(Random random) {
        this.random = Objects.requireNonNull(random, "random");
    }

    public StreetPhoto nextPhoto(String token, GameSettings settings, GeoPoint localCenter,
                                 Set<String> excludedIds) throws PhotoLoadException {
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(excludedIds, "excludedIds");
        checkInterrupted();
        if (settings.practice) {
            if (settings.mode == GameMode.LOCAL) {
                throw new PhotoLoadException("Local mode needs live Mapillary photos. Choose World practice, or add a token in Settings and turn practice off.");
            }
            if (settings.panorama) {
                throw new PhotoLoadException("The practice deck contains flat photos. Turn panoramas off, or use live Mapillary photos.");
            }
            List<StreetPhoto> remaining = new ArrayList<>();
            for (StreetPhoto photo : PracticeDeck.photos) {
                if (!excludedIds.contains(photo.id)) remaining.add(photo);
            }
            // UI limits practice games to five rounds. A later caller can deliberately cycle the deck.
            List<StreetPhoto> deck = remaining.isEmpty() ? PracticeDeck.photos : remaining;
            return deck.get(random.nextInt(deck.size()));
        }
        String cleanToken = token == null ? "" : token.trim();
        if (cleanToken.isEmpty()) {
            throw new PhotoLoadException("Add your Mapillary client access token in Settings, or turn on practice mode.");
        }
        if (cleanToken.indexOf('\r') >= 0 || cleanToken.indexOf('\n') >= 0) {
            throw new PhotoLoadException("The Mapillary token contains a line break. Paste the client access token again in Settings.");
        }
        if (settings.mode == GameMode.LOCAL && localCenter == null) {
            throw new PhotoLoadException("Local mode needs your location. Allow location access and try again.");
        }

        List<GeoPoint> centers = searchCenters(settings.mode, localCenter);
        PhotoLoadException lastFailure = null;
        long deadline = System.nanoTime() + SEARCH_BUDGET_NANOS;
        for (GeoPoint center : centers) {
            checkInterrupted();
            if (System.nanoTime() >= deadline) break;
            for (SearchBox box : GeoMath.searchBoxes(center)) {
                checkInterrupted();
                if (System.nanoTime() >= deadline) break;
                List<StreetPhoto> photos;
                try {
                    photos = query(cleanToken, box, settings.panorama, deadline);
                } catch (ApiFailure failure) {
                    checkInterrupted();
                    // Auth and request-limit failures need action, not repeated region requests.
                    if (failure.stopRetries) throw new PhotoLoadException(failure.getMessage());
                    lastFailure = new PhotoLoadException(failure.getMessage());
                    continue;
                } catch (SocketTimeoutException timeout) {
                    checkInterrupted();
                    lastFailure = new PhotoLoadException("Mapillary took too long to respond. Check your connection and retry.");
                    continue;
                } catch (IOException failure) {
                    checkInterrupted();
                    // Transport messages can contain request details; never show them to players.
                    lastFailure = new PhotoLoadException("Could not reach Mapillary. Check your internet connection and retry.");
                    continue;
                } catch (Exception failure) {
                    checkInterrupted();
                    lastFailure = new PhotoLoadException("Mapillary returned an unreadable response. Try again shortly.");
                    continue;
                }
                checkInterrupted();
                List<StreetPhoto> eligible = new ArrayList<>();
                for (StreetPhoto photo : photos) {
                    if (!excludedIds.contains(photo.id) && photo.isPanorama == settings.panorama
                            && (settings.mode != GameMode.LOCAL
                            || GeoMath.distanceKm(localCenter, photo.location) <= GeoMath.LOCAL_RADIUS_KM)) {
                        eligible.add(photo);
                    }
                }
                if (!eligible.isEmpty()) return eligible.get(random.nextInt(eligible.size()));
            }
        }
        checkInterrupted();
        if (lastFailure != null) throw lastFailure;
        String kind = settings.panorama ? "panoramas" : "street photos";
        if (settings.mode == GameMode.LOCAL) {
            throw new PhotoLoadException("No new " + kind + " were found in the sampled areas within 50 km. Retry for different areas, try flat photos, or choose World mode.");
        }
        throw new PhotoLoadException("No new " + kind + " were found in the sampled regions. Retry to search different regions.");
    }

    private List<GeoPoint> searchCenters(GameMode mode, GeoPoint localCenter) {
        List<GeoPoint> centers = new ArrayList<>();
        if (mode == GameMode.LOCAL) {
            centers.add(localCenter);
            for (int i = 0; i < 11; i++) {
                centers.add(GeoMath.destination(localCenter, Math.sqrt(random.nextDouble()) * 47.0,
                        random.nextDouble() * 360));
            }
        } else {
            List<GeoPoint> regions = new ArrayList<>(WORLD_REGIONS);
            Collections.shuffle(regions, random);
            for (int i = 0; i < 12; i++) {
                centers.add(GeoMath.destination(regions.get(i), random.nextDouble() * 1.5,
                        random.nextDouble() * 360));
            }
        }
        return centers;
    }

    private List<StreetPhoto> query(String token, SearchBox box, boolean panorama, long deadline) throws IOException {
        //mapillary returned fields---------------
        String fields = "id,computed_geometry,geometry,thumb_original_url,thumb_2048_url,thumb_1024_url,creator,camera_type,quality_score,captured_at,width";
        //------------------
        String query = "bbox=" + encode(box.queryValue()) + "&limit=50&fields=" + encode(fields)
                + "&is_pano=" + panorama;
        HttpURLConnection connection = (HttpURLConnection) new URL("https://graph.mapillary.com/images?" + query).openConnection();
        connection.setConnectTimeout(timeoutMillis(deadline, 8_000));
        connection.setReadTimeout(timeoutMillis(deadline, 10_000));
        connection.setInstanceFollowRedirects(false);
        connection.setRequestProperty("Authorization", "OAuth " + token);
        connection.setRequestProperty("Accept", "application/json");
        connection.setRequestProperty("User-Agent", "Pindrop/1.0 Android geography game");
        try {
            checkInterrupted();
            int status = connection.getResponseCode();
            InputStream stream = status >= 200 && status <= 299
                    ? connection.getInputStream() : connection.getErrorStream();
            String body = readBody(stream, connection, deadline);
            JSONObject json = null;
            try { json = new JSONObject(body); } catch (JSONException ignored) { }
            JSONObject error = json == null ? null : json.optJSONObject("error");
            int errorCode = error == null ? -1 : error.optInt("code", -1);
            if (status < 200 || status > 299 || (json != null && json.has("error"))) {
                if (status == 401 || status == 403 || errorCode == 102 || errorCode == 190) {
                    throw new ApiFailure("Mapillary rejected the token. Check the client access token in Settings.", true);
                }
                if (status == 429 || errorCode == 4 || errorCode == 17 || errorCode == 32 || errorCode == 613) {
                    throw new ApiFailure("Mapillary's request limit was reached. Wait a little before retrying.", true);
                }
                if (status >= 500 && status <= 599) {
                    throw new ApiFailure("Mapillary is temporarily unavailable. Try again shortly.", false);
                }
                throw new ApiFailure("Mapillary could not complete the image search (HTTP " + status
                        + "). Retry, or check your app access token.", true);
            }
            JSONArray data = json == null ? null : json.optJSONArray("data");
            if (data == null) throw new IOException("Missing image data");
            boolean hasImageUrl = false;
            List<StreetPhoto> photos = new ArrayList<>();
            for (int index = 0; index < data.length(); index++) {
                checkInterrupted();
                JSONObject item = data.optJSONObject(index);
                if (item == null) continue;
                if (imageUrl(item) != null) hasImageUrl = true;
                StreetPhoto photo = parsePhoto(item);
                if (photo != null) photos.add(photo);
            }
            if (data.length() > 0 && !hasImageUrl) {
                throw new ApiFailure("Mapillary returned locations without photo URLs. Check that your app token has imagery access, or use practice mode.", true);
            }
            return photos;
        } finally {
            connection.disconnect();
        }
    }

    private static String readBody(InputStream stream, HttpURLConnection connection, long deadline)
            throws IOException {
        if (stream == null) return "";
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            StringBuilder content = new StringBuilder();
            char[] chunk = new char[4096];
            while (content.length() <= MAX_RESPONSE_CHARACTERS) {
                checkInterrupted();
                connection.setReadTimeout(timeoutMillis(deadline, 10_000));
                int count = reader.read(chunk);
                if (count < 0) break;
                content.append(chunk, 0, count);
            }
            if (content.length() > MAX_RESPONSE_CHARACTERS) throw new IOException("Response too large");
            return content.toString();
        }
    }

    private static StreetPhoto parsePhoto(JSONObject json) {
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
        boolean panorama = "spherical".equals(json.optString("camera_type")) || json.optBoolean("is_pano", false);
        //check for quality
        if (!meetsQuality(json, panorama)){
            return null;
        }
        // A 360° view spreads the image over the whole sphere, so 2048 px looks blurry. Use the
        // original (usually 5760 px); PhotoBitmapLoader scales it down to what the GPU can hold.
        String imageUrl = panorama ? originalOrThumbUrl(json) : imageUrl(json);
        if (imageUrl == null) return null;
        JSONObject contributor = json.optJSONObject("creator");
        String creator = contributor == null ? "" : contributor.optString("username", "").trim();
        if (creator.isEmpty()) return null; // Do not serve an image without contributor attribution.
        return new StreetPhoto(id, location, imageUrl, creator,
                "https://www.mapillary.com/app/?pKey=" + id + "&focus=photo", "Street view",
                panorama, false, "CC BY-SA 4.0", "https://creativecommons.org/licenses/by-sa/4.0/",
                "Mapillary imagery. Displayed with zoom and crop.");
    }

    /**
     * checks that a flat or panorama meets quality standards. If the field isn't returned, the defualt
     * is 0
     */
    private static boolean meetsQuality(JSONObject json, boolean panorama){
        double quality = json.optDouble("quality_score", 1.0);
        //low qual---
        if (quality < MIN_QUAL_SCORE) {
            return false;
        }
        int width = json.optInt("width", 0);
        //small--
        int minWidth = panorama ? MIN_PANORAMA_WIDTH : MIN_FLAT_WIDTH;
        if (width > 0 && width < minWidth) {
            return false;
        }

        long capturedAt = json.optLong("captured_at", 0);
        //old--
        if (capturedAt > 0 && System.currentTimeMillis() - capturedAt > MAX_AGE_MILLISECONDS){
            return false;
        }
        //good
        return true;

    }

    private static String imageUrl(JSONObject json) {
        String large = json.optString("thumb_2048_url", "");
        if (large.startsWith("https://")) return large;
        String small = json.optString("thumb_1024_url", "");
        return small.startsWith("https://") ? small : null;
    }

    private static String originalOrThumbUrl(JSONObject json) {
        String original = json.optString("thumb_original_url", "");
        return original.startsWith("https://") ? original : imageUrl(json);
    }

    private static int timeoutMillis(long deadline, int maximum) throws SocketTimeoutException {
        long remainingMillis = (deadline - System.nanoTime()) / 1_000_000L;
        if (remainingMillis <= 0) throw new SocketTimeoutException("Search deadline reached");
        return (int) Math.max(1, Math.min(maximum, remainingMillis));
    }

    private static void checkInterrupted() throws PhotoLoadException {
        if (Thread.currentThread().isInterrupted()) throw new PhotoLoadException("Photo search was cancelled.");
    }

    private static String encode(String value) throws IOException {
        return URLEncoder.encode(value, "UTF-8");
    }

    private static final class ApiFailure extends IOException {
        final boolean stopRetries;
        ApiFailure(String message, boolean stopRetries) {
            super(message);
            this.stopRetries = stopRetries;
        }
    }
}
