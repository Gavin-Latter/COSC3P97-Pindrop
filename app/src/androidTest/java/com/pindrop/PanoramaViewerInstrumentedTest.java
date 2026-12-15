package com.pindrop;

import android.graphics.Bitmap;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.TextureView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.pindrop.data.GeoPoint;
import com.pindrop.data.StreetPhoto;
import com.pindrop.ui.components.StreetPhotoView;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Regression for the API 23 panorama first-frame freeze, using a local viewer-only texture. */
@RunWith(AndroidJUnit4.class)
public class PanoramaViewerInstrumentedTest {
    @Test public void resumedPanoramaPresentsTextureAndRespondsToDrag() {
        AtomicBoolean ready = new AtomicBoolean(false);
        AtomicReference<String> error = new AtomicReference<>();
        AtomicReference<StreetPhotoView> viewer = new AtomicReference<>();
        StreetPhoto fixture = new StreetPhoto("panorama-viewer-fixture", new GeoPoint(0, 0),
                "file:///android_asset/practice/tokyo.jpg", "Benh LIEU SONG",
                "https://commons.wikimedia.org/wiki/File:Tokyo_Shibuya_Scramble_Crossing_2018-10-09.jpg",
                "Panorama viewer test fixture", true, true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                StreetPhotoView view = new StreetPhotoView(activity);
                viewer.set(view);
                view.setListener(new StreetPhotoView.Listener() {
                    @Override public void onReady(String photoId) { ready.set(true); }
                    @Override public void onError(String photoId, String message) { error.set(message); }
                });
                activity.setContentView(view);
                view.setPhoto(fixture, true);
                view.onResume();
            });
            try {
                TestSupport.await(() -> ready.get() || error.get() != null, 12_000, "First panorama frame never reached the screen");
                assertNull("Panorama renderer reported an error", error.get());
                assertTrue(ready.get());
                int[] before = pixels(scenario, viewer.get());
                assertTrue("Panorama is blank", distinct(before) > 16);
                long downTime = SystemClock.uptimeMillis();
                for (int step = 0; step <= 12; step++) {
                    final int current = step;
                    scenario.onActivity(activity -> {
                        TextureView texture = viewer.get().getPanoramaTextureView();
                        assertNotNull(texture);
                        int action = current == 0 ? MotionEvent.ACTION_DOWN : current == 12 ? MotionEvent.ACTION_UP : MotionEvent.ACTION_MOVE;
                        MotionEvent event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action,
                                texture.getWidth() * (0.8f - 0.6f * current / 12), texture.getHeight() * 0.5f, 0);
                        texture.dispatchTouchEvent(event); event.recycle();
                    });
                    SystemClock.sleep(16);
                }
                TestSupport.await(() -> !Arrays.equals(before, pixels(scenario, viewer.get())), 5000, "Dragging did not change the panorama");
                assertTrue("Dragged panorama became blank", distinct(pixels(scenario, viewer.get())) > 16);
            } finally { scenario.onActivity(activity -> viewer.get().release()); }
        }
    }
    private static int[] pixels(ActivityScenario<MainActivity> scenario, StreetPhotoView viewer) {
        AtomicReference<Bitmap> bitmap = new AtomicReference<>();
        scenario.onActivity(activity -> {
            TextureView texture = viewer.getPanoramaTextureView();
            if (texture != null) bitmap.set(texture.getBitmap(64, 64));
        });
        assertNotNull("Expected a rendered TextureView", bitmap.get());
        int[] output = new int[64 * 64];
        bitmap.get().getPixels(output, 0, 64, 0, 0, 64, 64);
        bitmap.get().recycle();
        return output;
    }
    private static int distinct(int[] pixels) {
        Set<Integer> values = new HashSet<>();
        for (int pixel : pixels) values.add(pixel);
        return values.size();
    }
}
