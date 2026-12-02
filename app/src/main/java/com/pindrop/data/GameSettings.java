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

    public GameSettings withMode(GameMode mode) {
        return new GameSettings(rounds, timeLimitSeconds, mode, panorama,
                mode == GameMode.LOCAL ? false : practice);
    }

    @Override public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof GameSettings)) return false;
        GameSettings settings = (GameSettings) other;
        return rounds == settings.rounds && timeLimitSeconds == settings.timeLimitSeconds
                && mode == settings.mode && panorama == settings.panorama && practice == settings.practice;
    }

    @Override public int hashCode() {
        return Objects.hash(rounds, timeLimitSeconds, mode, panorama, practice);
    }
}
