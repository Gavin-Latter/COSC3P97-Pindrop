package com.pindrop;

import android.annotation.SuppressLint;
import android.app.Application;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.SavedStateHandle;
import com.pindrop.data.GameMode;
import com.pindrop.data.GameSettings;
import com.pindrop.data.GeoMath;
import com.pindrop.data.GeoPoint;
import com.pindrop.data.PhotoRepository;
import com.pindrop.data.RoundResult;
import com.pindrop.data.StreetPhoto;
import com.pindrop.platform.LocationProvider;
import com.pindrop.platform.SettingsStore;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Java game controller. Network work runs off the UI thread; every state change is published on it. */
public final class GameViewModel extends AndroidViewModel {
    private final SavedStateHandle saved;
    private final SettingsStore store;
    private final PhotoRepository repository = new PhotoRepository();
    private final LocationProvider locationProvider;
    private final ExecutorService executor = Executors.newFixedThreadPool(2);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final MutableLiveData<GameState> state = new MutableLiveData<>();
    private GameState ui = new GameState();
    private Future<?> loading;
    private Future<StreetPhoto> prefetch;
    private long deadline;
    private int generation;

    /*
     * Polls every 200 ms against a monotonic elapsedRealtime deadline instead of counting
     * down 1000 ms ticks so the timer never drifts when the UI thread is busy.
     *
     * Connects to: remainingSeconds(), submit(), photoReady(), and cancelWork().
     */
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (ui.screen != Screen.PLAYING || !ui.photoReady || deadline == 0) return;
            int left = remainingSeconds();
            if (left != ui.secondsRemaining) {
                GameState next = copy();
                next.secondsRemaining = left;
                publish(next, false);
            }
            if (left <= 0) submit(true);
            else main.postDelayed(this, 200);
        }
    };

    /*
     * Loads persisted settings, best score, and Keystore token status, then restores any
     * in-progress session from SavedStateHandle. Trusts SettingsStore directly without any
     * BuildConfig debug override so debug builds behave identically to release.
     *
     * Connects to: SettingsStore, LocationProvider, token(), and restore().
     */
    public GameViewModel(Application application, SavedStateHandle savedStateHandle) {
        super(application);
        saved = savedStateHandle;
        store = new SettingsStore(application);
        locationProvider = new LocationProvider(application);
        ui.settings = store.loadSettings();
        ui.bestScore = store.getBestScore();
        ui.hasToken = !token().isEmpty();
        restore();
        state.setValue(new GameState(ui));
    }

    public GameState getUi() { return ui; }
    public LiveData<GameState> getState() { return state; }

    /*
     * Reads exclusively from Android Keystore via SettingsStore (Bring-Your-Own-Token flow).
     *
     * Connects to: SettingsStore.loadToken(), MainActivity.settingsScreen(), and
     * PhotoRepository.nextPhoto().
     */
    public String token() {
        return store.loadToken();
    }

    private GameState copy() { return new GameState(ui); }

    /*
     * Shared reset factory used by home(), start(), and restore() fallback so settings,
     * bestScore, and hasToken stay consistently populated on a fresh GameState.
     *
     * Connects to: home(), start(), restore(), and SettingsStore.
     */
    private GameState freshState(GameSettings settings) {
        GameState next = new GameState();
        next.settings = settings;
        next.bestScore = store.getBestScore();
        next.hasToken = !token().isEmpty();
        return next;
    }

    /*
     * Single exit point for all UI state changes; optionally snapshots the session into
     * SavedStateHandle (skipped on 200 ms timer ticks to avoid excessive Bundle writes).
     *
     * Connects to: persist() and MainActivity.render() (via LiveData observer).
     */
    private void publish(GameState next, boolean save) {
        ui = next;
        if (save) persist();
        state.setValue(next);
    }

    public void openSettings() {
        GameState next = copy();
        next.screen = Screen.SETTINGS;
        next.error = null;
        publish(next, true);
    }

    public void saveSettings(GameSettings settings, String token) {
        try {
            store.saveToken(token.trim());
            store.saveSettings(settings);
            GameState next = copy();
            next.settings = settings;
            next.hasToken = !token().isEmpty();
            next.screen = Screen.HOME;
            next.error = null;
            publish(next, true);
        } catch (Exception error) {
            GameState next = copy();
            next.error = message(error, "Couldn't save settings. Please try again.");
            publish(next, false);
        }
    }

    /*
     * Delegates to GameSettings.withMode() so switching to LOCAL automatically enforces
     * practice = false in one place.
     *
     * Connects to: GameSettings.withMode(), SettingsStore.saveSettings(), and
     * MainActivity.homeScreen().
     */
    public void setMode(GameMode mode) {
        GameSettings settings = ui.settings.withMode(mode);
        store.saveSettings(settings);
        GameState next = copy();
        next.settings = settings;
        publish(next, true);
    }

    /*
     * Bumps generation and cancels all in-flight GPS, timer, and network futures so
     * background callbacks from an abandoned game are ignored cleanly.
     *
     * Connects to: LocationProvider.cancel(), home(), start(), and onCleared().
     */
    private void cancelWork() {
        generation++;
        main.removeCallbacks(tick);
        locationProvider.cancel();
        if (loading != null) loading.cancel(true);
        if (prefetch != null) prefetch.cancel(true);
        loading = null;
        prefetch = null;
        deadline = 0;
    }

    public void home() {
        cancelWork();
        publish(freshState(ui.settings), true);
    }

    /*
     * Validates token/mode prerequisites before starting. In LOCAL mode, obtains a single
     * foreground GPS fix first; in WORLD mode, jumps straight to loading the first photo.
     *
     * Connects to: cancelWork(), freshState(), LocationProvider.currentLocation(),
     * loadNext(), and MainActivity.startGame().
     */
    public void start() {
        cancelWork();
        GameState next = freshState(ui.settings);
        next.secondsRemaining = next.settings.timeLimitSeconds;
        ui = next;
        if (!next.settings.practice && token().isEmpty()) {
            fail("Add a Mapillary client access token in Settings to play live, or choose Practice.");
            return;
        }
        if (next.settings.mode == GameMode.LOCAL) {
            if (next.settings.practice) {
                fail("Nearby mode uses live photos. Turn off Practice in Settings.");
                return;
            }
            next.screen = Screen.LOCATING;
            publish(next, true);
            final int request = generation;
            locationProvider.currentLocation(new LocationProvider.Callback() {
                @Override public void onSuccess(GeoPoint point) {
                    if (request != generation) return;
                    GameState located = copy();
                    located.localCenter = point;
                    publish(located, false);
                    loadNext();
                }
                @Override public void onError(String error) {
                    if (request == generation) fail(error);
                }
            });
        } else {
            loadNext();
        }
    }

    public void permissionDenied() {
        fail("Nearby mode needs location access. Allow it when starting a game, or choose Worldwide.");
    }

    public void retry() {
        if (ui.settings.mode == GameMode.LOCAL && ui.localCenter == null) start();
        else loadNext();
    }

    private void fail(String error) {
        GameState next = copy();
        next.screen = Screen.ERROR;
        next.error = error;
        publish(next, true);
    }

    private Set<String> excluded(boolean includeCurrent) {
        Set<String> ids = new HashSet<>();
        for (RoundResult result : ui.results) ids.add(result.photo.id);
        if (includeCurrent && ui.photo != null) ids.add(ui.photo.id);
        return ids;
    }

    /*
     * Reuses an already-prefetched StreetPhoto when available, otherwise queries
     * PhotoRepository on the worker pool. Guards UI updates with a request generation ID
     * so cancelled loads can never overwrite a newer screen.
     *
     * Connects to: PhotoRepository.nextPhoto(), prepareNext(), excluded(), and fail().
     */
    private void loadNext() {
        main.removeCallbacks(tick);
        deadline = 0;
        GameState next = copy();
        next.screen = Screen.LOADING;
        next.photo = null;
        next.guess = null;
        next.photoReady = false;
        next.imageError = null;
        next.error = null;
        next.mapOpen = false;
        next.secondsRemaining = next.settings.timeLimitSeconds;
        publish(next, true);
        final int request = ++generation;
        final Future<StreetPhoto> prepared = prefetch;
        prefetch = null;
        final GameSettings settings = ui.settings;
        final GeoPoint center = ui.localCenter;
        final Set<String> ids = excluded(false);
        final String accessToken = token();
        loading = executor.submit(() -> {
            try {
                StreetPhoto photo = null;
                if (prepared != null) {
                    try {
                        photo = prepared.get();
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        return;
                    } catch (Exception ignored) {
                        if (Thread.currentThread().isInterrupted()) return;
                    }
                }
                if (photo == null) photo = repository.nextPhoto(accessToken, settings, center, ids);
                final StreetPhoto loaded = photo;
                main.post(() -> {
                    if (request != generation) return;
                    GameState ready = copy();
                    ready.screen = Screen.PLAYING;
                    ready.photo = loaded;
                    publish(ready, true);
                    prepareNext();
                });
            } catch (Exception error) {
                if (!Thread.currentThread().isInterrupted()) {
                    main.post(() -> {
                        if (request == generation) {
                            fail(message(error, "Couldn't load a street photo. Check your connection and retry."));
                        }
                    });
                }
            }
        });
    }

    /*
     * Speculatively fetches the next round's metadata while the player is exploring the
     * current photo so transitioning to the next round feels instant.
     *
     * Connects to: PhotoRepository.nextPhoto(), loadNext(), and restore().
     */
    private void prepareNext() {
        if (ui.results.size() + 1 >= ui.settings.rounds) return;
        final GameSettings settings = ui.settings;
        final GeoPoint center = ui.localCenter;
        final Set<String> ids = excluded(true);
        final String accessToken = token();
        prefetch = executor.submit(() -> {
            try { return repository.nextPhoto(accessToken, settings, center, ids); }
            catch (Exception ignored) { return null; }
        });
    }

    /*
     * Starts the round countdown only after StreetPhotoView confirms pixels are on screen,
     * keeping timed rounds fair on slow connections.
     *
     * Connects to: StreetPhotoView.Listener.onReady(), MainActivity.playScreen(), and tick.
     */
    public void photoReady(String photoId) {
        if (ui.screen != Screen.PLAYING || ui.photoReady || ui.photo == null || !ui.photo.id.equals(photoId)) return;
        GameState next = copy();
        next.photoReady = true;
        next.imageError = null;
        if (ui.settings.timeLimitSeconds > 0 && deadline == 0) {
            deadline = SystemClock.elapsedRealtime() + next.secondsRemaining * 1000L;
        }
        publish(next, true);
        main.removeCallbacks(tick);
        if (ui.settings.timeLimitSeconds > 0) main.post(tick);
    }

    /*
     * Freezes the remaining seconds if the photo fails to render so the player isn't
     * penalized while retrying or switching to the flat fallback.
     *
     * Connects to: StreetPhotoView.Listener.onError() and MainActivity.playScreen().
     */
    public void photoError(String photoId, String error) {
        if (ui.screen != Screen.PLAYING || ui.photo == null || !ui.photo.id.equals(photoId)) return;
        main.removeCallbacks(tick);
        GameState next = copy();
        if (deadline > 0) next.secondsRemaining = remainingSeconds();
        deadline = 0;
        next.photoReady = false;
        next.imageError = error;
        next.mapOpen = false;
        publish(next, true);
    }

    private int remainingSeconds() {
        return (int) Math.ceil(Math.max(0, deadline - SystemClock.elapsedRealtime()) / 1000.0);
    }

    public void toggleMap() {
        if (ui.screen != Screen.PLAYING || !ui.photoReady) return;
        GameState next = copy();
        next.mapOpen = !next.mapOpen;
        publish(next, true);
    }

    public void guess(GeoPoint point) {
        if (ui.screen != Screen.PLAYING) return;
        if (deadline > 0 && SystemClock.elapsedRealtime() >= deadline) {
            submit(true);
            return;
        }
        GameState next = copy();
        next.guess = point;
        publish(next, true);
    }

    public void submit() { submit(false); }

    /*
     * Scores the round using GeoMath.distanceKm() and GeoMath.score(), appends an immutable
     * RoundResult, and transitions to Screen.RESULT. Allows null guesses only on timeout.
     *
     * Connects to: GeoMath.distanceKm(), GeoMath.score(), RoundResult, tick, and
     * MainActivity.playScreen().
     */
    public void submit(boolean timedOut) {
        if (ui.screen != Screen.PLAYING || ui.photo == null
                || (!timedOut && (!ui.photoReady || ui.guess == null))) return;
        boolean expired = timedOut || (deadline > 0 && SystemClock.elapsedRealtime() >= deadline);
        main.removeCallbacks(tick);
        deadline = 0;
        Double distance = ui.guess == null ? null : GeoMath.distanceKm(ui.guess, ui.photo.location);
        RoundResult result = new RoundResult(ui.photo, ui.guess, distance,
                distance == null ? 0 : GeoMath.score(distance, ui.settings.mode), expired);
        GameState next = copy();
        ArrayList<RoundResult> results = new ArrayList<>(ui.results);
        results.add(result);
        next.results = Collections.unmodifiableList(results);
        next.screen = Screen.RESULT;
        next.mapOpen = false;
        publish(next, true);
    }

    public void next() {
        if (ui.screen != Screen.RESULT) return;
        if (ui.results.size() >= ui.settings.rounds) {
            store.recordScore(ui.getTotalScore());
            GameState next = copy();
            next.screen = Screen.FINISHED;
            next.bestScore = store.getBestScore();
            publish(next, true);
        } else {
            loadNext();
        }
    }

    /*
     * Serializes the active session into SavedStateHandle so an in-progress game survives
     * Android background process death.
     *
     * Connects to: publish(), restore(), pointBundle(), and photoBundle().
     */
    private void persist() {
        Bundle bundle = new Bundle();
        bundle.putString("screen", ui.screen.name());
        bundle.putLong("deadline", deadline);
        bundle.putInt("rounds", ui.settings.rounds);
        bundle.putInt("time", ui.settings.timeLimitSeconds);
        bundle.putString("mode", ui.settings.mode.name());
        bundle.putBoolean("practice", ui.settings.practice);
        bundle.putBoolean("panorama", ui.settings.panorama);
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
        saved.set("session", bundle);
    }

    /*
     * Rehydrates the saved session on process recreation and resumes any interrupted
     * loading/prefetching. Falls back to freshState() if the Bundle is corrupt or outdated.
     *
     * Connects to: persist(), freshState(), retry(), prepareNext(), readPhoto(), and readPoint().
     */
    @SuppressWarnings("deprecation")
    private void restore() {
        Bundle bundle = saved.get("session");
        if (bundle == null) return;
        try {
            ui.screen = Screen.valueOf(bundle.getString("screen", "HOME"));
            deadline = bundle.getLong("deadline");
            ui.settings = new GameSettings(
                    bundle.getInt("rounds", 5),
                    bundle.getInt("time", 60),
                    GameMode.valueOf(bundle.getString("mode", "WORLD")),
                    bundle.getBoolean("panorama"),
                    bundle.getBoolean("practice", true));
            ui.photo = readPhoto(bundle.getBundle("photo"));
            ui.guess = readPoint(bundle.getBundle("guess"));
            ui.localCenter = readPoint(bundle.getBundle("center"));
            ui.mapOpen = bundle.getBoolean("map");
            ui.secondsRemaining = bundle.getInt("seconds", ui.settings.timeLimitSeconds);
            ui.error = bundle.getString("error");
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
            ui.results = Collections.unmodifiableList(results);
            if (ui.screen == Screen.LOADING || ui.screen == Screen.LOCATING) main.post(this::retry);
            else if (ui.screen == Screen.PLAYING) main.post(this::prepareNext);
        } catch (RuntimeException ignored) {
            ui = freshState(store.loadSettings());
            deadline = 0;
        }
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

    private static String message(Exception error, String fallback) {
        return error.getMessage() == null ? fallback : error.getMessage();
    }

    @SuppressLint("EmptySuperCall")
    @Override protected void onCleared() {
        cancelWork();
        executor.shutdownNow();
        super.onCleared();
    }
}