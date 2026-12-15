package com.pindrop.data;

import java.util.Objects;

/** Immutable settings snapshot captured at the start of a game. Zero seconds is untimed. */
public final class GameSettings {
    public final int rounds;
    public final int timeLimitSeconds;
    public final GameMode mode;
    public final boolean panorama;
    public final boolean practice;

    public GameSettings() {
        this(5, 60, GameMode.WORLD, false, true);
    }

    public GameSettings(int rounds, int timeLimitSeconds, GameMode mode,
                        boolean panorama, boolean practice) {
        this.rounds = rounds;
        this.timeLimitSeconds = timeLimitSeconds;
        this.mode = Objects.requireNonNull(mode, "mode");
        this.panorama = panorama;
        this.practice = practice;
    }

    /*
     * Returns a modified copy instead of mutating fields so live games always hold a frozen
     * settings snapshot. Automatically turns off practice when switching to LOCAL because
     * Nearby mode requires live Mapillary imagery.
     *
     * Connects to: GameViewModel.setMode() and MainActivity.settingsScreen() (Horizon pills).
     */
    public GameSettings withMode(GameMode mode) {
        return new GameSettings(rounds, timeLimitSeconds, mode, panorama,
                mode != GameMode.LOCAL && practice);
    }

    /*
     * Fluent copy helper so callers changing round count don't have to repeat all five
     * constructor arguments.
     *
     * Connects to: MainActivity.settingsScreen() (Game Length pills).
     */
    public GameSettings withRounds(int rounds) {
        return new GameSettings(rounds, timeLimitSeconds, mode, panorama, practice);
    }

    /*
     * Fluent copy helper for changing the per-round timer without repeating all fields.
     *
     * Connects to: MainActivity.settingsScreen() (Time Per Round pills).
     */
    public GameSettings withTimeLimit(int seconds) {
        return new GameSettings(rounds, seconds, mode, panorama, practice);
    }

    /*
     * Fluent copy helper for toggling 360° panorama mode without repeating all fields.
     *
     * Connects to: MainActivity.settingsScreen() (Street View pills).
     */
    public GameSettings withPanorama(boolean panorama) {
        return new GameSettings(rounds, timeLimitSeconds, mode, panorama, practice);
    }

    /*
     * Enforces all Practice-mode invariants in one place: caps rounds at 5 (the size of
     * PracticeDeck), forces WORLD mode, and disables 360° panoramas since bundled photos
     * are flat.
     *
     * Connects to: MainActivity.settingsScreen() (Photo Source pills) and PracticeDeck.
     */
    public GameSettings withPractice(boolean practice) {
        return new GameSettings(
                practice ? Math.min(rounds, 5) : rounds,
                timeLimitSeconds,
                practice ? GameMode.WORLD : mode,
                !practice && panorama,
                practice
        );
    }

    @Override public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof GameSettings)) return false;
        GameSettings settings = (GameSettings) other;
        return rounds == settings.rounds
                && timeLimitSeconds == settings.timeLimitSeconds
                && mode == settings.mode
                && panorama == settings.panorama
                && practice == settings.practice;
    }

    @Override public int hashCode() {
        return Objects.hash(rounds, timeLimitSeconds, mode, panorama, practice);
    }
}