package com.pindrop.platform;

import android.content.Context;
import android.content.SharedPreferences;

import com.pindrop.data.GameMode;
import com.pindrop.data.GameSettings;

/** Plain device-local SharedPreferences for game settings and personal best score. */
public final class SettingsStore {
    private final SharedPreferences preferences;

    public SettingsStore(Context context) {
        preferences = context.getApplicationContext().getSharedPreferences("pindrop_settings", Context.MODE_PRIVATE);
    }

    /*
     * Clamps numeric preferences and falls back to GameMode.WORLD on unknown enum strings
     * so manually edited or older preference values cannot put the app in an invalid state.
     *
     * Connects to: GameSettings constructor, GameViewModel constructor, and
     * GameViewModel.restore().
     */
    public GameSettings loadSettings() {
        GameMode mode;
        try {
            mode = GameMode.valueOf(preferences.getString("mode", GameMode.WORLD.name()));
        } catch (IllegalArgumentException | NullPointerException ignored) {
            mode = GameMode.WORLD;
        }
        return new GameSettings(
                Math.max(1, Math.min(20, preferences.getInt("rounds", 5))),
                Math.max(0, Math.min(600, preferences.getInt("time_limit_seconds", 60))),
                mode,
                preferences.getBoolean("panorama", false),
                preferences.getBoolean("practice", true));
    }

    public void saveSettings(GameSettings settings) {
        preferences.edit()
                .putInt("rounds", settings.rounds)
                .putInt("time_limit_seconds", settings.timeLimitSeconds)
                .putString("mode", settings.mode.name())
                .putBoolean("panorama", settings.panorama)
                .putBoolean("practice", settings.practice)
                .apply();
    }

    public int getBestScore() { return preferences.getInt("best_score", 0); }
    public void setBestScore(int value) { preferences.edit().putInt("best_score", Math.max(0, value)).apply(); }
    public void recordScore(int score) { if (score > getBestScore()) setBestScore(score); }
}