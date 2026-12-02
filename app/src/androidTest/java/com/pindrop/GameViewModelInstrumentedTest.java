package com.pindrop;

import android.os.Bundle;
import android.os.Parcel;
import android.os.SystemClock;
import androidx.lifecycle.SavedStateHandle;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.pindrop.data.GameMode;
import com.pindrop.data.GameSettings;
import com.pindrop.data.RoundResult;
import com.pindrop.platform.SettingsStore;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Real Handler timers, saved-state Bundles, and bundled practice photos; no network required. */
@RunWith(AndroidJUnit4.class)
public class GameViewModelInstrumentedTest {
    private final List<GameViewModel> models = new ArrayList<>();
    private TestSupport.PreferenceSnapshot preferences;

    @Before public void preservePreferences() {
        preferences = new TestSupport.PreferenceSnapshot(TestSupport.app());
        new SettingsStore(TestSupport.app()).setBestScore(0);
    }
    @After public void stopGamesAndRestorePreferences() {
        try { TestSupport.main(() -> { for (GameViewModel model : models) model.home(); return null; }); }
        finally { if (preferences != null) preferences.close(); }
    }

    @Test public void exactGuessFinishesAndDuplicateSubmitCannotAppendResults() {
        GameViewModel model = newGame(1, 1, new SavedStateHandle());
        awaitScreen(model, Screen.PLAYING);
        TestSupport.main(() -> {
            model.photoReady(model.getUi().photo.id);
            model.guess(model.getUi().photo.location);
            model.submit(); model.submit();
            return null;
        });
        GameState result = TestSupport.main(model::getUi);
        assertEquals(Screen.RESULT, result.screen);
        assertEquals(1, result.results.size());
        assertEquals(5000, result.results.get(0).score);
        assertEquals(0.0, result.results.get(0).distanceKm, 0.000001);
        assertFalse(result.results.get(0).timedOut);
        TestSupport.main(() -> { model.next(); model.next(); return null; });
        GameState finished = TestSupport.main(model::getUi);
        assertEquals(Screen.FINISHED, finished.screen);
        assertEquals(5000, finished.getTotalScore());
        assertEquals(5000, finished.bestScore);
        assertEquals(5000, new SettingsStore(TestSupport.app()).getBestScore());
    }

    @Test public void timerWaitsForPhotoThenRecordsUnansweredTimeoutExactlyOnce() {
        GameViewModel model = newGame(1, 1, new SavedStateHandle());
        awaitScreen(model, Screen.PLAYING);
        SystemClock.sleep(1200);
        assertEquals(Screen.PLAYING, TestSupport.main(() -> model.getUi().screen));
        assertTrue(TestSupport.main(() -> model.getUi().results.isEmpty()));
        TestSupport.main(() -> { model.photoReady(model.getUi().photo.id); return null; });
        awaitScreen(model, Screen.RESULT);
        TestSupport.main(() -> { model.submit(); model.submit(true); return null; });
        RoundResult result = TestSupport.main(() -> model.getUi().results.get(0));
        assertTrue(result.timedOut);
        assertNull(result.guess);
        assertNull(result.distanceKm);
        assertEquals(0, result.score);
        assertEquals(1, (int) TestSupport.main(() -> model.getUi().results.size()));
        TestSupport.main(() -> { model.next(); return null; });
        assertEquals(Screen.FINISHED, TestSupport.main(() -> model.getUi().screen));
        assertEquals(0, (int) TestSupport.main(() -> model.getUi().getTotalScore()));
    }

    @Test public void resultSurvivesParcelableSavedStateAndNextPhotoIsDifferent() {
        SavedStateHandle handle = new SavedStateHandle();
        GameViewModel original = newGame(3, 0, handle);
        awaitScreen(original, Screen.PLAYING);
        TestSupport.main(() -> {
            original.photoReady(original.getUi().photo.id);
            original.guess(original.getUi().photo.location);
            original.submit();
            return null;
        });
        GameState previous = TestSupport.main(original::getUi);
        Bundle persisted = TestSupport.main(() -> parcelRoundTrip(handle.get("session")));
        TestSupport.main(() -> { original.home(); return null; });
        GameViewModel restored = TestSupport.main(() -> {
            GameViewModel model = new GameViewModel(TestSupport.app(), new SavedStateHandle(Collections.singletonMap("session", persisted)));
            models.add(model);
            return model;
        });
        GameState state = TestSupport.main(restored::getUi);
        assertEquals(Screen.RESULT, state.screen);
        assertEquals(previous.settings.rounds, state.settings.rounds);
        assertEquals(previous.settings.timeLimitSeconds, state.settings.timeLimitSeconds);
        assertEquals(previous.settings.mode, state.settings.mode);
        assertEquals(previous.photo.id, state.photo.id);
        assertEquals(previous.guess.latitude, state.guess.latitude, 0.000001);
        assertEquals(previous.guess.longitude, state.guess.longitude, 0.000001);
        assertEquals(1, state.results.size());
        assertEquals(previous.results.get(0).score, state.results.get(0).score);
        assertEquals(previous.results.get(0).photo.id, state.results.get(0).photo.id);
        assertEquals(5000, state.getTotalScore());
        TestSupport.main(() -> { restored.submit(); restored.next(); return null; });
        awaitScreen(restored, Screen.PLAYING);
        assertEquals(2, (int) TestSupport.main(() -> restored.getUi().getRoundNumber()));
        assertNotEquals(previous.photo.id, TestSupport.main(() -> restored.getUi().photo.id));
        assertEquals(1, (int) TestSupport.main(() -> restored.getUi().results.size()));
    }

    private GameViewModel newGame(int rounds, int seconds, SavedStateHandle handle) {
        return TestSupport.main(() -> {
            GameViewModel model = new GameViewModel(TestSupport.app(), handle);
            models.add(model);
            model.saveSettings(new GameSettings(rounds, seconds, GameMode.WORLD, false, true), "");
            model.start();
            return model;
        });
    }
    private static void awaitScreen(GameViewModel model, Screen expected) {
        TestSupport.await(() -> TestSupport.main(() -> {
            GameState state = model.getUi();
            if (state.screen == Screen.ERROR) throw new AssertionError("Game entered ERROR: " + state.error);
            return state.screen == expected;
        }), 5000, "Timed out waiting for " + expected);
    }
    private static Bundle parcelRoundTrip(Bundle bundle) {
        assertNotNull("Expected persisted session", bundle);
        Parcel parcel = Parcel.obtain();
        try {
            parcel.writeBundle(bundle); parcel.setDataPosition(0);
            return parcel.readBundle(GameViewModel.class.getClassLoader());
        } finally { parcel.recycle(); }
    }
}
