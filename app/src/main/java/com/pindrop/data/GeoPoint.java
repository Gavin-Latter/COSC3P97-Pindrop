package com.pindrop.data;

/** Immutable WGS84 coordinate. Longitude is always in [-180, 180]. */
public final class GeoPoint {
    public final double latitude;
    public final double longitude;

    /*
     * Uses Double.isFinite() (Java 11) instead of separate isNaN/isInfinite checks to keep
     * validation concise, and includes the bad value in the exception for easier debugging.
     * Normalizes -0.0 to 0.0 so equator/prime-meridian coordinates don't fail Double.compare()
     * in equals().
     *
     * Connects to: LocationProvider.succeed(), GeoMath.destination(), PracticeDeck.photo(),
     * PhotoRepository.parsePhoto(), GuessMap (tap & pinCenter), and GameViewModel.readPoint().
     */
    public GeoPoint(double latitude, double longitude) {
        if (!Double.isFinite(latitude) || latitude < -90.0 || latitude > 90.0) {
            throw new IllegalArgumentException("Invalid latitude: " + latitude);
        }
        if (!Double.isFinite(longitude) || longitude < -180.0 || longitude > 180.0) {
            throw new IllegalArgumentException("Invalid longitude: " + longitude);
        }
        this.latitude = latitude == 0.0 ? 0.0 : latitude;
        this.longitude = longitude == 0.0 ? 0.0 : longitude;
    }

    /*
     * Extracted as a public static helper so coordinate range validation lives in one place
     * instead of being copy-pasted across packages.
     *
     * Connects to: LocationProvider.usable() (replaces its duplicate NaN/Infinite/range checks).
     */
    public static boolean isValid(double latitude, double longitude) {
        return Double.isFinite(latitude) && latitude >= -90.0 && latitude <= 90.0
                && Double.isFinite(longitude) && longitude >= -180.0 && longitude <= 180.0;
    }

    /*
     * Uses Double.compare() instead of '==' to stay consistent with Java's floating-point
     * equality contract (matching hashCode()).
     *
     * Connects to: GuessMap.setGuess() and GuessMap.setAnswer() via Objects.equals() once
     * GuessMap.same() is removed.
     */
    @Override public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof GeoPoint)) return false;
        GeoPoint point = (GeoPoint) other;
        return Double.compare(latitude, point.latitude) == 0
                && Double.compare(longitude, point.longitude) == 0;
    }

    /*
     * Uses Double.hashCode() instead of manual doubleToLongBits() bit-shifting for readability
     * while avoiding the autoboxing overhead of Objects.hash().
     *
     * Connects to: GeoPoint.equals() (required by Java's equals/hashCode contract).
     */
    @Override public int hashCode() {
        return 31 * Double.hashCode(latitude) + Double.hashCode(longitude);
    }

    @Override public String toString() {
        return "GeoPoint(" + latitude + ", " + longitude + ")";
    }
}