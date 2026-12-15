package com.pindrop.data;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class GeoMathTest {
    @Test public void identicalPointsHaveZeroDistanceAndFullScore() {
        GeoPoint point = new GeoPoint(43.1594, -79.2469);
        assertEquals(0.0, GeoMath.distanceKm(point, point), 0.000001);
        assertEquals(5000, GeoMath.score(0.0, GameMode.WORLD));
        assertEquals(5000, GeoMath.score(0.025, GameMode.LOCAL));
    }

    @Test public void londonToNewYorkMatchesKnownGreatCircleDistance() {
        GeoPoint london = new GeoPoint(51.5074, -0.1278);
        GeoPoint newYork = new GeoPoint(40.7128, -74.0060);
        assertEquals(5570.23, GeoMath.distanceKm(london, newYork), 1.0);
        assertEquals(GeoMath.distanceKm(london, newYork), GeoMath.distanceKm(newYork, london), 0.000001);
    }

    @Test public void dateLineUsesTheShortRoute() {
        assertEquals(22.239, GeoMath.distanceKm(new GeoPoint(0.0, 179.9), new GeoPoint(0.0, -179.9)), 0.001);
    }

    @Test public void antipodalAndPolarPointsStayFinite() {
        assertEquals(Math.PI * GeoMath.EARTH_RADIUS_KM,
                GeoMath.distanceKm(new GeoPoint(0.0, 0.0), new GeoPoint(0.0, 180.0)), 0.0001);
        assertTrue(GeoMath.distanceKm(new GeoPoint(90.0, -180.0), new GeoPoint(90.0, 180.0)) < 0.000001);
    }

    @Test public void scoringDecreasesAndLocalScaleIsTighter() {
        double[] distances = { 0.0, 0.025, 0.1, 1.0, 10.0, 100.0, 1000.0, 20000.0 };
        for (GameMode mode : GameMode.values()) {
            int previous = GeoMath.MAX_SCORE;
            for (double distance : distances) {
                int score = GeoMath.score(distance, mode);
                assertTrue(score >= 0 && score <= 5000);
                assertTrue(previous >= score);
                previous = score;
            }
        }
        assertTrue(GeoMath.score(10.0, GameMode.LOCAL) < GeoMath.score(10.0, GameMode.WORLD));
        assertEquals(0, GeoMath.score(20000.0, GameMode.LOCAL));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsInvalidCoordinates() { new GeoPoint(Double.NaN, 0.0); }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsOutOfRangeLongitude() { new GeoPoint(0.0, 181.0); }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsInvalidScoreDistance() { GeoMath.score(-1.0, GameMode.WORLD); }

    @Test public void localDestinationsStayAtRequestedDistanceAcrossDateLineAndPoles() {
        List<GeoPoint> origins = Arrays.asList(new GeoPoint(0.0, 179.99),
                new GeoPoint(89.99, -179.99), new GeoPoint(-89.99, 10.0));
        double[] bearings = { 0.0, 45.0, 180.0, 270.0 };
        for (GeoPoint origin : origins) {
            for (double bearing : bearings) {
                GeoPoint destination = GeoMath.destination(origin, 49.0, bearing);
                assertEquals(49.0, GeoMath.distanceKm(origin, destination), 0.00001);
            }
        }
    }

    @Test public void searchBoxesSplitAtDateLineAndRespectApiSizeLimit() {
        List<GeoPoint> centers = Arrays.asList(new GeoPoint(0.0, 179.99),
                new GeoPoint(0.0, -179.99), new GeoPoint(90.0, 180.0), new GeoPoint(45.0, 0.0));
        for (GeoPoint center : centers) {
            List<SearchBox> boxes = GeoMath.searchBoxes(center);
            assertTrue(!boxes.isEmpty());
            for (SearchBox box : boxes) {
                assertTrue(box.west >= -180 && box.east <= 180 && box.west < box.east);
                assertTrue(box.south >= -90 && box.north <= 90 && box.south < box.north);
                assertTrue((box.east - box.west) * (box.north - box.south) < 0.01);
            }
        }
        assertEquals(2, GeoMath.searchBoxes(new GeoPoint(0.0, 179.99)).size());
    }
}
