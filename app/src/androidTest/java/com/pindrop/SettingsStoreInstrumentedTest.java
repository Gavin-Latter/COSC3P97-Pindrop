package com.pindrop;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.pindrop.data.GameMode;
import com.pindrop.data.GameSettings;
import com.pindrop.platform.SettingsStore;
import com.pindrop.platform.TokenStore;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Exercises real Android Keystore encryption and store recreation in isolated preferences. */
@RunWith(AndroidJUnit4.class)
public class SettingsStoreInstrumentedTest {
    private SharedPreferences preferences;
    private Context context;
    @Before public void isolatePreferences() {
        preferences = TestSupport.app().getSharedPreferences("pindrop_instrumentation_preferences", Context.MODE_PRIVATE);
        preferences.edit().clear().commit();
        context = new ContextWrapper(TestSupport.app()) {
            @Override public Context getApplicationContext() { return this; }
            @Override public SharedPreferences getSharedPreferences(String name, int mode) { return preferences; }
        };
    }
    @After public void cleanup() { preferences.edit().clear().commit(); }

    @Test public void settingsAndBestScoreSurviveStoreRecreation() {
        SettingsStore first = new SettingsStore(context);
        first.saveSettings(new GameSettings(7, 90, GameMode.LOCAL, true, false));
        first.recordScore(12_345);
        first.recordScore(500);
        SettingsStore restored = new SettingsStore(context);
        GameSettings settings = restored.loadSettings();
        assertEquals(7, settings.rounds);
        assertEquals(90, settings.timeLimitSeconds);
        assertEquals(GameMode.LOCAL, settings.mode);
        assertTrue(settings.panorama);
        assertFalse(settings.practice);
        assertEquals(12_345, restored.getBestScore());
    }
    /*
     * Uses TokenStore instead of SettingsStore after the Batch 2 split, verifying round-trip
     * Keystore encryption, non-plaintext SharedPreferences storage, and clean token removal.
     *
     * Connects to: TokenStore.saveToken() and TokenStore.loadToken().
     */
    @Test public void tokenSurvivesRecreationWithoutPlaintextStorage() {
        String fake = "MLY|instrumentation-test-client-token";
        new TokenStore(context).saveToken(fake);
        assertEquals(fake, new TokenStore(context).loadToken());
        for (Object value : preferences.getAll().values()) assertFalse(String.valueOf(value).contains(fake));
        new TokenStore(context).saveToken("");
        assertEquals("", new TokenStore(context).loadToken());
    }

    /*
     * Corrupts the stored ciphertext directly in SharedPreferences to verify TokenStore
     * recovers safely to an empty string instead of throwing on app startup.
     *
     * Connects to: TokenStore.saveToken() and TokenStore.loadToken().
     */
    @Test public void inaccessibleTokenReturnsToSetupInsteadOfCrashing() {
        new TokenStore(context).saveToken("fake-client-token");
        preferences.edit().putString("token_ciphertext", "broken-encrypted-data").commit();
        assertEquals("", new TokenStore(context).loadToken());
    }
}
