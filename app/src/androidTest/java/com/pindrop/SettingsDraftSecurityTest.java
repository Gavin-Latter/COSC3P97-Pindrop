package com.pindrop;

import android.os.Bundle;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.text.method.PasswordTransformationMethod;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.pindrop.data.GameSettings;
import com.pindrop.data.GameMode;
import com.pindrop.data.GeoPoint;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class SettingsDraftSecurityTest {

    @Test
    public void activityDraftDoesNotSerializeToken() {
        TestSupport.main(() -> {
            FrameLayout root = new FrameLayout(TestSupport.app());

            GameState state = new GameState();
            state.screen = Screen.SETTINGS;

            Screens.Callbacks callbacks = new Screens.Callbacks() {
                public void onOpenSettings() { }
                public void onSelectMode(GameMode mode) { }
                public void onStartGame() { }
                public void onBack() { }
                public void onSaveSettings(GameSettings settings, String token) { }
                public void onPhotoReady(String photoId) { }
                public void onPhotoError(String photoId, String error) { }
                public void onGuess(GeoPoint point) { }
                public void onToggleMap() { }
                public void onSubmit() { }
                public void onNextRound() { }
                public void onHome() { }
                public void onRetry() { }
                public void onOpenUrl(String url) { }
                public String currentToken() {
                    return "saved-fake-token";
                }
            };

            Screens screens = new Screens(TestSupport.app(), root, callbacks);
            screens.render(state);

            EditText input = root.findViewById(R.id.mapillary_token);
            assertNotNull(input);
            input.setText("unsaved-fake-token");

            Bundle saved = new Bundle();
            screens.saveInstanceState(saved, Screen.SETTINGS);

            Bundle draft = saved.getBundle("settings_draft");
            assertNotNull(draft);

            assertFalse(draft.containsKey("token"));
            assertFalse(draft.containsKey("show_token"));
            assertFalse(input.isSaveEnabled());

            assertEquals(state.settings.rounds, draft.getInt("rounds"));
            assertEquals(state.settings.timeLimitSeconds, draft.getInt("time"));
            assertEquals("unsaved-fake-token", input.getText().toString());

            // Simulate recreation with an older, insecure draft.
            draft.putString("token", "legacy-fake-token");
            draft.putBoolean("show_token", true);

            screens.release();
            root.removeAllViews();

            Screens restored = new Screens(TestSupport.app(), root, callbacks);
            restored.restoreInstanceState(saved);
            restored.render(state);

            EditText restoredInput = root.findViewById(R.id.mapillary_token);

            assertNotNull(restoredInput);
            assertEquals("saved-fake-token", restoredInput.getText().toString());

            assertTrue(restoredInput.getTransformationMethod()
                    instanceof PasswordTransformationMethod);

            assertEquals("legacy-fake-token", draft.getString("token"));
            assertTrue(draft.getBoolean("show_token"));

            restored.release();
            return null;
        });
    }
}
