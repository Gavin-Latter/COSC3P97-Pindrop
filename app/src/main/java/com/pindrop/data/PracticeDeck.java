package com.pindrop.data;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Small, explicitly labeled deck. Coordinates are the Wikimedia camera locations. */
public final class PracticeDeck {
    public static final List<StreetPhoto> photos = Collections.unmodifiableList(Arrays.asList(
            photo("tokyo", 35.659344, 139.700680, "Benh LIEU SONG",
                    "Tokyo Shibuya Scramble Crossing 2018-10-09.jpg", "Shibuya, Tokyo, Japan",
                    "CC BY-SA 2.0", "https://creativecommons.org/licenses/by-sa/2.0/"),
            photo("san_francisco", 37.802188, -122.417883, "Supercarwaar",
                    "Lombard Street, San Francisco.jpg", "Lombard Street, San Francisco, USA"),
            photo("amsterdam", 52.360497, 4.888050, "Scorpio835",
                    "Canal of Amsterdam.jpg", "Amsterdam, Netherlands"),
            photo("paris", 48.858563, 2.355326, "Florian Pépellin",
                    "Rue des Archives direction Rue Rambuteau à Paris (juillet 2025).JPG", "Rue des Archives, Paris, France"),
            photo("cape_town", -33.919665, 18.413600, "Moheen Reeyad",
                    "65 Chiappini Street, Cape Town (01).jpg", "Bo-Kaap, Cape Town, South Africa")
    ));

    private PracticeDeck() { }

    private static StreetPhoto photo(String id, double latitude, double longitude, String creator,
                                     String commonsFile, String title) {
        return photo(id, latitude, longitude, creator, commonsFile, title,
                "CC BY-SA 4.0", "https://creativecommons.org/licenses/by-sa/4.0/");
    }

    private static StreetPhoto photo(String id, double latitude, double longitude, String creator,
                                     String commonsFile, String title, String licenseName, String licenseUrl) {
        String encodedFile;
        try {
            encodedFile = URLEncoder.encode(commonsFile.replace(' ', '_'), "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException impossible) {
            throw new AssertionError("UTF-8 is required by the Java platform", impossible);
        }
        return new StreetPhoto("practice-" + id, new GeoPoint(latitude, longitude),
                "file:///android_asset/practice/" + id + ".jpg", creator,
                "https://commons.wikimedia.org/wiki/File:" + encodedFile, title, false, true,
                licenseName, licenseUrl,
                "Photo via Wikimedia Commons. Resized to 1,280 px; displayed with zoom and crop.");
    }
}
