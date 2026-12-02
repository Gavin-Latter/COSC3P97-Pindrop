package com.pindrop;

import com.pindrop.data.GameSettings;
import com.pindrop.data.GeoPoint;
import com.pindrop.data.RoundResult;
import com.pindrop.data.StreetPhoto;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** A published snapshot. Only the ViewModel changes game state, on the main thread. */
public final class GameState {
    public Screen screen = Screen.HOME;
    public GameSettings settings = new GameSettings();
    public StreetPhoto photo;
    public GeoPoint guess;
    public List<RoundResult> results = Collections.emptyList();
    public GeoPoint localCenter;
    public boolean mapOpen;
    public int secondsRemaining = 60;
    public boolean photoReady;
    public String imageError;
    public String error;
    public int bestScore;
    public boolean hasToken;

    public GameState() { }

    public GameState(GameState previous) {
        screen = previous.screen;
        settings = previous.settings;
        photo = previous.photo;
        guess = previous.guess;
        results = Collections.unmodifiableList(new ArrayList<>(previous.results));
        localCenter = previous.localCenter;
        mapOpen = previous.mapOpen;
        secondsRemaining = previous.secondsRemaining;
        photoReady = previous.photoReady;
        imageError = previous.imageError;
        error = previous.error;
        bestScore = previous.bestScore;
        hasToken = previous.hasToken;
    }

    public int getTotalScore() {
        int total = 0;
        for (RoundResult result : results) total += result.score;
        return total;
    }

    public int getRoundNumber() { return Math.min(results.size() + 1, settings.rounds); }
}
