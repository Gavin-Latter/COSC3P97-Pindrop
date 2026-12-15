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
import java.util.List;

/** Blocking HTTP client for Mapillary Graph API image searches and error mapping. */
final class MapillaryClient {
    private static final int MAX_RESPONSE_CHARACTERS = 1_500_000;
    private static final String IMAGE_FIELDS =
            "id,computed_geometry,geometry,thumb_original_url,thumb_2048_url,thumb_1024_url,creator,camera_type,is_pano,"
                    + "computed_rotation,quality_score,captured_at,width";

    /*
     * Executes a single bounded bbox query against Mapillary's Graph API with redirects
     * disabled (so the OAuth header is never forwarded to another host) and maps HTTP/API
     * error codes into player-safe ApiFailure signals.
     *
     * Connects to: PhotoRepository.nextPhoto(), PhotoRepository.checkInterrupted(),
     * MapillaryPhotoParser.imageUrl(), MapillaryPhotoParser.parsePhoto(), readBody(),
     * and timeoutMillis().
     */
    List<StreetPhoto> query(String token, SearchBox box, boolean panorama,
                            long deadline) throws IOException {
        String query = "bbox=" + encode(box.queryValue()) + "&limit=50&fields=" + encode(IMAGE_FIELDS)
                + "&is_pano=" + panorama;
        HttpURLConnection connection = (HttpURLConnection) new URL("https://graph.mapillary.com/images?" + query).openConnection();
        connection.setConnectTimeout(timeoutMillis(deadline, 8_000));
        connection.setReadTimeout(timeoutMillis(deadline, 10_000));
        connection.setInstanceFollowRedirects(false);
        connection.setRequestProperty("Authorization", "OAuth " + token);
        connection.setRequestProperty("Accept", "application/json");
        connection.setRequestProperty("User-Agent", "Pindrop/1.0 Android geography game");
        try {
            PhotoRepository.checkInterrupted();
            int status = connection.getResponseCode();
            InputStream stream = status >= 200 && status <= 299
                    ? connection.getInputStream() : connection.getErrorStream();

            String body = readBody(stream, deadline);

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
                PhotoRepository.checkInterrupted();
                JSONObject item = data.optJSONObject(index);
                if (item == null) continue;
                if (MapillaryPhotoParser.imageUrl(item) != null) hasImageUrl = true;
                StreetPhoto photo = MapillaryPhotoParser.parsePhoto(item);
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

    /*
     * Reads UTF-8 response chunks while enforcing both the global search deadline (via
     * timeoutMillis() between chunks instead of a no-op setReadTimeout() on an already-open
     * socket) and a 1.5M-character cap so a stalled or oversized response cannot OOM or hang.
     *
     * Connects to: query(), refreshImageUrl(), PhotoRepository.checkInterrupted(), and
     * timeoutMillis().
     */
    private static String readBody(InputStream stream, long deadline) throws IOException {
        if (stream == null) return "";
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            StringBuilder content = new StringBuilder();
            char[] chunk = new char[4096];
            while (content.length() <= MAX_RESPONSE_CHARACTERS) {
                PhotoRepository.checkInterrupted();
                timeoutMillis(deadline, 10_000);
                int count = reader.read(chunk);
                if (count < 0) break;
                content.append(chunk, 0, count);
            }
            if (content.length() > MAX_RESPONSE_CHARACTERS) throw new IOException("Response too large");
            return content.toString();
        }
    }

    /*
     * Clamps each socket timeout to the remaining monotonic search budget so multiple
     * region retries never exceed PhotoRepository's 45-second ceiling.
     *
     * Connects to: query() and readBody().
     */
    private static int timeoutMillis(long deadline, int maximum) throws SocketTimeoutException {
        long remainingMillis = (deadline - System.nanoTime()) / 1_000_000L;
        if (remainingMillis <= 0) throw new SocketTimeoutException("Search deadline reached");
        return (int) Math.max(1, Math.min(maximum, remainingMillis));
    }

    private static String encode(String value) throws IOException {
        return URLEncoder.encode(value, "UTF-8");
    }

    /** Internal API failure carrying whether PhotoRepository should abort remaining regions. */
    static final class ApiFailure extends IOException {
        final boolean stopRetries;

        ApiFailure(String message, boolean stopRetries) {
            super(message);
            this.stopRetries = stopRetries;
        }
    }

    /*
     * Fetches a fresh signed thumb_2048_url / thumb_1024_url for an already-selected numeric
     * Mapillary image ID when the original CDN URL expires after backgrounding. Keeps
     * redirects disabled so the OAuth header is never forwarded off graph.mapillary.com.
     *
     * Connects to: PhotoRepository.refreshImageUrl(), PhotoRepository.checkInterrupted(),
     * MapillaryPhotoParser.imageUrl(), readBody(), and timeoutMillis().
     */
    String refreshImageUrl(String token, String imageId, long deadline) throws IOException {
        if (imageId == null || !imageId.matches("[0-9]+")) {
            throw new IOException("Invalid image ID");
        }
        String query = "fields=" + encode("thumb_2048_url,thumb_1024_url");
        HttpURLConnection connection = (HttpURLConnection) new URL(
                "https://graph.mapillary.com/" + imageId + "?" + query).openConnection();
        connection.setConnectTimeout(timeoutMillis(deadline, 8_000));
        connection.setReadTimeout(timeoutMillis(deadline, 10_000));
        connection.setInstanceFollowRedirects(false);
        connection.setRequestProperty("Authorization", "OAuth " + token);
        connection.setRequestProperty("Accept", "application/json");
        connection.setRequestProperty("User-Agent", "Pindrop/1.0 Android geography game");
        try {
            PhotoRepository.checkInterrupted();
            int status = connection.getResponseCode();
            InputStream stream = status >= 200 && status <= 299
                    ? connection.getInputStream() : connection.getErrorStream();
            String body = readBody(stream, deadline);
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
                throw new ApiFailure("Could not refresh the expired street photo link. Check your connection and retry.", false);
            }
            String refreshed = json == null ? null : MapillaryPhotoParser.imageUrl(json);
            if (refreshed == null) throw new IOException("Missing refreshed photo URL");
            return refreshed;
        } finally {
            connection.disconnect();
        }
    }
}