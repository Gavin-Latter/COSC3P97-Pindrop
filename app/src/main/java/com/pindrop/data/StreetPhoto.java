package com.pindrop.data;

import java.util.Objects;

/** Round metadata. The location and credits are revealed only on the result screen. */
public final class StreetPhoto {
    public final String id;
    public final GeoPoint location;
    public final String imageUrl;
    public final String creator;
    public final String sourceUrl;
    public final String title;
    public final boolean isPanorama;
    public final boolean isPractice;
    public final String licenseName;
    public final String licenseUrl;
    public final String attributionNote;

    public StreetPhoto(String id, GeoPoint location, String imageUrl, String creator, String sourceUrl) {
        this(id, location, imageUrl, creator, sourceUrl, "Street view", false, false);
    }

    public StreetPhoto(String id, GeoPoint location, String imageUrl, String creator,
                       String sourceUrl, String title, boolean isPanorama) {
        this(id, location, imageUrl, creator, sourceUrl, title, isPanorama, false);
    }

    public StreetPhoto(String id, GeoPoint location, String imageUrl, String creator,
                       String sourceUrl, String title, boolean isPanorama, boolean isPractice) {
        this(id, location, imageUrl, creator, sourceUrl, title, isPanorama, isPractice,
                "CC BY-SA 4.0", "https://creativecommons.org/licenses/by-sa/4.0/", "");
    }

    public StreetPhoto(String id, GeoPoint location, String imageUrl, String creator,
                       String sourceUrl, String title, boolean isPanorama, boolean isPractice,
                       String licenseName, String licenseUrl, String attributionNote) {
        this.id = Objects.requireNonNull(id, "id");
        this.location = Objects.requireNonNull(location, "location");
        this.imageUrl = Objects.requireNonNull(imageUrl, "imageUrl");
        this.creator = Objects.requireNonNull(creator, "creator");
        this.sourceUrl = Objects.requireNonNull(sourceUrl, "sourceUrl");
        this.title = Objects.requireNonNull(title, "title");
        this.isPanorama = isPanorama;
        this.isPractice = isPractice;
        this.licenseName = Objects.requireNonNull(licenseName, "licenseName");
        this.licenseUrl = Objects.requireNonNull(licenseUrl, "licenseUrl");
        this.attributionNote = Objects.requireNonNull(attributionNote, "attributionNote");
    }
}
