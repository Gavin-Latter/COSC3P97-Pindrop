package com.pindrop.data;

import java.util.Objects;

public final class RoundResult {
    public final StreetPhoto photo;
    /** Null when the player ran out of time without placing a pin. */
    public final GeoPoint guess;
    /** Null when there was no guess. */
    public final Double distanceKm;
    public final int score;
    public final boolean timedOut;

    public RoundResult(StreetPhoto photo, GeoPoint guess, Double distanceKm, int score, boolean timedOut) {
        this.photo = Objects.requireNonNull(photo, "photo");
        this.guess = guess;
        this.distanceKm = distanceKm;
        this.score = score;
        this.timedOut = timedOut;
    }
}
