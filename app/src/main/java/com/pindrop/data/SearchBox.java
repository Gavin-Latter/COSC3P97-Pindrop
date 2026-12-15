package com.pindrop.data;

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

    public String queryValue() {
        return west + "," + south + "," + east + "," + north;
    }
}
