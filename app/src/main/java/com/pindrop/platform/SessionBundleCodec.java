package com.pindrop.platform;

import android.os.Bundle;

import com.pindrop.GameState;
import com.pindrop.Screen;
import com.pindrop.data.GameMode;
import com.pindrop.data.GameSettings;
import com.pindrop.data.GeoPoint;
import com.pindrop.data.RoundResult;
import com.pindrop.data.StreetPhoto;

import java.util.ArrayList;
import java.util.Collections;

/** Central Bundle serialization for GameSettings drafts and full GameState sessions. */
public final class SessionBundleCodec {

    private SessionBundleCodec() { }

    /*
     * Single source of truth for GameSettings Bundle keys so GameViewModel session
     * persistence and Screens.Settings draft saving can never drift out of sync.
     *
     * Connects to: writeSession(), readSettings(), and Screens.Settings.rememberDraft().
     */
    public static void writeSettings(Bundle out, GameSettings settings) {
        out.putInt("rounds", settings.rounds);
        out.putInt("time", settings.timeLimitSeconds);
        out.putString("mode", settings.mode.name());
        out.putBoolean("practice", settings.practice);
        out.putBoolean("panorama", settings.panorama);
    }

    /*
     * Symmetric reader for writeSettings(); uses safe defaults when keys are absent.
     *
     * Connects to: writeSettings(), readSession(), and Screens.Settings.show().
     */
    public static GameSettings readSettings(Bundle in) {
        return new GameSettings(
                in.getInt("rounds", 5),
                in.getInt("time", 60),
                GameMode.valueOf(in.getString("mode", GameMode.WORLD.name())),
                in.getBoolean("panorama"),
                in.getBoolean("practice", true));
    }

    /*
     * Captures the active session and monotonic round deadline into a Bundle so an
     * in-progress game survives Android background process death.
     *
     * Connects to: writeSettings(), photoBundle(), pointBundle(), and GameViewModel.persist().
     */
    public static Bundle writeSession(GameState ui, long deadline) {
        Bundle bundle = new Bundle();
        bundle.putString("screen", ui.screen.name());
        bundle.putLong("deadline", deadline);
        writeSettings(bundle, ui.settings);
        bundle.putBundle("photo", photoBundle(ui.photo));
        bundle.putBundle("guess", pointBundle(ui.guess));
        bundle.putBundle("center", pointBundle(ui.localCenter));
        bundle.putBoolean("map", ui.mapOpen);
        bundle.putInt("seconds", ui.secondsRemaining);
        bundle.putString("error", ui.error);
        ArrayList<Bundle> results = new ArrayList<>();
        for (RoundResult result : ui.results) {
            Bundle entry = new Bundle();
            entry.putBundle("photo", photoBundle(result.photo));
            entry.putBundle("guess", pointBundle(result.guess));
            if (result.distanceKm != null) entry.putDouble("distance", result.distanceKm);
            entry.putInt("score", result.score);
            entry.putBoolean("timeout", result.timedOut);
            results.add(entry);
        }
        bundle.putParcelableArrayList("results", results);
        return bundle;
    }

    /*
     * Populates a GameState snapshot from a saved session Bundle and returns the saved
     * round deadline so GameViewModel stays free of Bundle boilerplate.
     *
     * Connects to: readSettings(), readPhoto(), readPoint(), and GameViewModel.restore().
     */
    @SuppressWarnings("deprecation")
    public static long readSession(Bundle bundle, GameState target) {
        target.screen = Screen.valueOf(bundle.getString("screen", "HOME"));
        long deadline = bundle.getLong("deadline");
        target.settings = readSettings(bundle);
        target.photo = readPhoto(bundle.getBundle("photo"));
        target.guess = readPoint(bundle.getBundle("guess"));
        target.localCenter = readPoint(bundle.getBundle("center"));
        target.mapOpen = bundle.getBoolean("map");
        target.secondsRemaining = bundle.getInt("seconds", target.settings.timeLimitSeconds);
        target.error = bundle.getString("error");
        ArrayList<RoundResult> results = new ArrayList<>();
        ArrayList<Bundle> entries = bundle.getParcelableArrayList("results");
        if (entries != null) {
            for (Bundle entry : entries) {
                results.add(new RoundResult(
                        readPhoto(entry.getBundle("photo")),
                        readPoint(entry.getBundle("guess")),
                        entry.containsKey("distance") ? entry.getDouble("distance") : null,
                        entry.getInt("score"),
                        entry.getBoolean("timeout")));
            }
        }
        target.results = Collections.unmodifiableList(results);
        return deadline;
    }

    private static Bundle pointBundle(GeoPoint point) {
        if (point == null) return null;
        Bundle out = new Bundle();
        out.putDouble("lat", point.latitude);
        out.putDouble("lon", point.longitude);
        return out;
    }

    private static GeoPoint readPoint(Bundle bundle) {
        return bundle == null ? null : new GeoPoint(bundle.getDouble("lat"), bundle.getDouble("lon"));
    }

    private static Bundle photoBundle(StreetPhoto photo) {
        if (photo == null) return null;
        Bundle out = new Bundle();
        out.putString("id", photo.id);
        out.putBundle("point", pointBundle(photo.location));
        out.putString("url", photo.imageUrl);
        out.putString("creator", photo.creator);
        out.putString("source", photo.sourceUrl);
        out.putString("title", photo.title);
        out.putBoolean("pano", photo.isPanorama);
        out.putBoolean("practice", photo.isPractice);
        out.putString("license", photo.licenseName);
        out.putString("licenseUrl", photo.licenseUrl);
        out.putString("note", photo.attributionNote);
        if (photo.computedRotation != null) out.putFloatArray("rotation", photo.computedRotation);
        return out;
    }

    private static StreetPhoto readPhoto(Bundle b) {
        return b == null ? null : new StreetPhoto(
                b.getString("id", ""), readPoint(b.getBundle("point")), b.getString("url", ""),
                b.getString("creator", ""), b.getString("source", ""), b.getString("title", ""),
                b.getBoolean("pano"), b.getBoolean("practice"), b.getString("license", ""),
                b.getString("licenseUrl", ""), b.getString("note", ""), b.getFloatArray("rotation"));
    }
}