package com.pindrop.data;

import java.util.Locale;

/** An individual Mapillary search window, never crossing the date line. */
public final class SearchBox {
    public final double west;
    public final double south;
    public final double east;
    public final double north;

    public SearchBox(double west, double south, double east, double north) {
        this.west = west;
        this.south = south;
        this.east = east;
        this.north = north;
    }

    /*
     * Formats coordinates with fixed-point Locale.US decimals (6 decimal places, ~11 cm
     * precision) instead of raw double concatenation so values near 0° lat/lon never format
     * in scientific notation (e.g. 5.0E-4) or with locale-specific decimal commas.
     *
     * Connects to: GeoMath.searchBoxes() and MapillaryClient.query().
     */
    public String queryValue() {
        return String.format(Locale.US, "%.6f,%.6f,%.6f,%.6f", west, south, east, north);
    }
}
