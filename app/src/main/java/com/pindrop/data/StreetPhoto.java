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
    /** OpenSfM axis-angle rotation [rx, ry, rz] for horizon leveling, or null if unavailable. */
    public final float[] computedRotation;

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
                "CC BY-SA 4.0", "https://creativecommons.org/licenses/by-sa/4.0/", "", null);
    }

    public StreetPhoto(String id, GeoPoint location, String imageUrl, String creator,
                       String sourceUrl, String title, boolean isPanorama, boolean isPractice,
                       String licenseName, String licenseUrl, String attributionNote) {
        this(id, location, imageUrl, creator, sourceUrl, title, isPanorama, isPractice,
                licenseName, licenseUrl, attributionNote, null);
    }

    /*
     * Defensively clones computedRotation (and rejects arrays that aren't length 3) so
     * StreetPhoto remains immutable and PanoramaTextureView can safely read it on the GL thread.
     *
     * Connects to: PhotoRepository.parsePhoto(), GameViewModel.readPhoto(), and
     * StreetPhotoView.showPanorama().
     */
    public StreetPhoto(String id, GeoPoint location, String imageUrl, String creator,
                       String sourceUrl, String title, boolean isPanorama, boolean isPractice,
                       String licenseName, String licenseUrl, String attributionNote,
                       float[] computedRotation) {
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
        this.computedRotation = computedRotation != null && computedRotation.length == 3
                ? computedRotation.clone() : null;
    }

    /*
     * Returns a copy with an updated signed thumbnail URL while preserving coordinates,
     * attribution, and rotation so expired Mapillary CDN links can be refreshed in place.
     *
     * Connects to: GameViewModel.refreshPhotoUrl() and StreetPhotoView.setPhoto().
     */
    public StreetPhoto withImageUrl(String nextImageUrl) {
        return new StreetPhoto(id, location, nextImageUrl, creator, sourceUrl, title,
                isPanorama, isPractice, licenseName, licenseUrl, attributionNote, computedRotation);
    }
}