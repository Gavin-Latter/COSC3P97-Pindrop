package com.pindrop.data;

import org.junit.Test;

import java.util.Collections;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class PhotoRepositoryTest {
    @Test public void practiceGameHasFiveDifferentAttributedBundledPhotos() throws PhotoLoadException {
        PhotoRepository repository = new PhotoRepository(new Random(17));
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 5; i++) {
            StreetPhoto photo = repository.nextPhoto("", new GameSettings(), null, seen);
            assertTrue(seen.add(photo.id));
            assertTrue(photo.isPractice);
            assertFalse(photo.isPanorama);
            assertTrue(photo.imageUrl.startsWith("file:///android_asset/practice/"));
            assertFalse(photo.creator.isEmpty());
            assertTrue(photo.sourceUrl.startsWith("https://commons.wikimedia.org/wiki/File:"));
            assertTrue(photo.licenseUrl.startsWith("https://creativecommons.org/"));
        }
        assertEquals(5, seen.size());
    }

    @Test public void practiceCannotPretendToProvideNearbyOrPanoramicImages() {
        PhotoRepository repository = new PhotoRepository();
        assertThrows(PhotoLoadException.class, () -> repository.nextPhoto("",
                new GameSettings(5, 60, GameMode.LOCAL, false, true), new GeoPoint(43.653, -79.383),
                Collections.emptySet()));
        assertThrows(PhotoLoadException.class, () -> repository.nextPhoto("",
                new GameSettings(5, 60, GameMode.WORLD, true, true), null, Collections.emptySet()));
    }

    @Test public void liveSearchValidatesCredentialsAndLocationBeforeNetworkAccess() {
        PhotoRepository repository = new PhotoRepository();
        GameSettings world = new GameSettings(5, 60, GameMode.WORLD, false, false);
        assertThrows(PhotoLoadException.class, () -> repository.nextPhoto("", world, null, Collections.emptySet()));
        PhotoLoadException malformed = assertThrows(PhotoLoadException.class,
                () -> repository.nextPhoto("private\ntoken", world, null, Collections.emptySet()));
        assertFalse(malformed.getMessage().contains("private"));
        assertThrows(PhotoLoadException.class, () -> repository.nextPhoto("placeholder",
                new GameSettings(5, 60, GameMode.LOCAL, false, false), null, Collections.emptySet()));
    }

    @Test public void cancelledWorkerStopsImmediatelyAndPreservesItsInterruptFlag() {
        Thread.currentThread().interrupt();
        try {
            assertThrows(PhotoLoadException.class, () -> new PhotoRepository().nextPhoto("",
                    new GameSettings(), null, Collections.emptySet()));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted(); // Do not carry this deliberate test cancellation into other tests.
        }
    }
}
