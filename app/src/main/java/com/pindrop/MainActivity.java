package com.pindrop;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.widget.FrameLayout;
import android.widget.Toast;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.lifecycle.ViewModelProvider;
import com.pindrop.data.GameMode;
import com.pindrop.data.GameSettings;
import com.pindrop.data.GeoPoint;
import com.pindrop.ui.Ui;
import java.util.Objects;

/** Thin Android shell: owns lifecycle, permissions, back handling, and screen routing. */
public final class MainActivity extends ComponentActivity {
    private GameViewModel model;
    private FrameLayout root;
    private HomeScreen homeScreen;
    private SettingsScreen settingsScreen;
    private PlayScreen playScreen;
    private ResultScreen resultScreen;
    private Screen renderedScreen;
    private String renderedPhotoId;

    private final ActivityResultLauncher<String[]> locationPermission = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(), grants -> {
                if (Boolean.TRUE.equals(grants.get(Manifest.permission.ACCESS_COARSE_LOCATION))
                        || Boolean.TRUE.equals(grants.get(Manifest.permission.ACCESS_FINE_LOCATION))) {
                    model.start();
                } else {
                    model.permissionDenied();
                }
            });

    /*
     * Configures edge-to-edge dark system bars and IME insets, wires all screen delegates to
     * GameViewModel, restores transient UI bundles (map camera and unsaved settings draft),
     * and observes GameViewModel's LiveData stream.
     *
     * Connects to: HomeScreen, SettingsScreen, PlayScreen, ResultScreen, GameViewModel,
     * render(), and leave().
     */
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Ui.DEEP);
        WindowInsetsControllerCompat controller = new WindowInsetsControllerCompat(getWindow(), getWindow().getDecorView());
        controller.setAppearanceLightStatusBars(false);
        controller.setAppearanceLightNavigationBars(false);
        root = new FrameLayout(this);
        root.setBackgroundColor(Ui.DEEP);
        setContentView(root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets keyboard = insets.getInsets(WindowInsetsCompat.Type.ime());
            view.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, keyboard.bottom));
            return insets;
        });

        model = new ViewModelProvider(this).get(GameViewModel.class);

        homeScreen = new HomeScreen(this, root, new HomeScreen.Callbacks() {
            @Override public void onOpenSettings() { openSettingsScreen(); }
            @Override public void onSelectMode(GameMode mode) { model.setMode(mode); }
            @Override public void onStartGame() {
                if (!model.getUi().settings.practice && !model.getUi().hasToken) openSettingsScreen();
                else startGame();
            }
        });

        settingsScreen = new SettingsScreen(this, root, new SettingsScreen.Callbacks() {
            @Override public void onBack() { leave(); }
            @Override public void onSave(GameSettings settings, String token) {
                model.saveSettings(settings, token);
                if (model.getUi().screen == Screen.HOME) settingsScreen.resetDraft();
            }
            @Override public void onOpenUrl(String url) { openUrl(url); }
            @Override public String currentToken() { return model.token(); }
            @Override public GameState currentState() { return model.getUi(); }
        });

        playScreen = new PlayScreen(this, root, new PlayScreen.Callbacks() {
            @Override public void onExit() { leave(); }
            @Override public void onPhotoReady(String photoId) { model.photoReady(photoId); }
            @Override public void onPhotoError(String photoId, String error) { model.photoError(photoId, error); }
            @Override public void onGuess(GeoPoint point) { model.guess(point); }
            @Override public void onToggleMap() { model.toggleMap(); }
            @Override public void onSubmit() { model.submit(); }
        });

        resultScreen = new ResultScreen(this, root, new ResultScreen.Callbacks() {
            @Override public void onExit() { leave(); }
            @Override public void onNextRound() { model.next(); }
            @Override public void onPlayAgain() { startGame(); }
            @Override public void onHome() { model.home(); }
            @Override public void onOpenUrl(String url) { openUrl(url); }
        });

        if (saved != null) {
            playScreen.restoreCamera(saved.getBundle("map_camera"));
            settingsScreen.restoreDraft(saved.getBundle("settings_draft"));
        }

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (model.getUi().screen == Screen.HOME) finish();
                else if (model.getUi().screen == Screen.PLAYING && model.getUi().mapOpen) model.toggleMap();
                else leave();
            }
        });
        model.getState().observe(this, this::render);
    }

    /*
     * Fast-paths in-place updates for PLAYING and HOME so active views and scroll position stay
     * intact without flashing, and routes full screen transitions to each screen delegate.
     *
     * Connects to: HomeScreen, SettingsScreen, PlayScreen, ResultScreen, StatusScreens,
     * releaseViews(), and GameViewModel.publish().
     */
    private void render(GameState state) {
        String photoId = state.photo == null ? null : state.photo.id;
        if (state.screen == Screen.PLAYING && renderedScreen == Screen.PLAYING && Objects.equals(renderedPhotoId, photoId)) {
            playScreen.update(state);
            return;
        }
        if (state.screen == Screen.HOME && renderedScreen == Screen.HOME && homeScreen.isMounted()) {
            homeScreen.update(state);
            return;
        }
        if (state.screen == Screen.SETTINGS && renderedScreen == Screen.SETTINGS) {
            if (state.error != null) Toast.makeText(this, state.error, Toast.LENGTH_LONG).show();
            return;
        }
        releaseViews();
        root.removeAllViews();
        renderedScreen = state.screen;
        renderedPhotoId = photoId;
        switch (state.screen) {
            case HOME: homeScreen.show(state); break;
            case SETTINGS: settingsScreen.show(state); break;
            case LOCATING:
            case LOADING: StatusScreens.showLoading(this, root, state, model::home); break;
            case PLAYING: playScreen.show(state); break;
            case RESULT: resultScreen.showRound(state); break;
            case FINISHED: resultScreen.showFinal(state); break;
            case ERROR: StatusScreens.showError(this, root, state, new StatusScreens.ErrorCallbacks() {
                @Override public void onRetry() {
                    if (model.getUi().settings.mode == GameMode.LOCAL && model.getUi().localCenter == null) startGame();
                    else model.retry();
                }
                @Override public void onOpenSettings() { openSettingsScreen(); }
                @Override public void onHome() { model.home(); }
            }); break;
        }
    }

    private void releaseViews() {
        playScreen.release();
        resultScreen.release();
        homeScreen.clear();
        settingsScreen.clear();
    }

    private void openSettingsScreen() {
        settingsScreen.resetDraft();
        model.openSettings();
    }

    /*
     * Checks foreground location permission only when starting a LOCAL game so Worldwide and
     * Practice players are never prompted for GPS access.
     *
     * Connects to: locationPermission, GameViewModel.start(), HomeScreen, ResultScreen,
     * and StatusScreens.
     */
    private void startGame() {
        if (model.getUi().settings.mode == GameMode.LOCAL
                && ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            locationPermission.launch(new String[]{
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.ACCESS_FINE_LOCATION
            });
        } else {
            model.start();
        }
    }

    private void leave() {
        Screen screen = model.getUi().screen;
        if (screen == Screen.PLAYING || screen == Screen.RESULT || screen == Screen.LOADING || screen == Screen.LOCATING) {
            new AlertDialog.Builder(this)
                    .setTitle("Leave this expedition?")
                    .setMessage("Your current game will end. Your saved personal best will stay.")
                    .setPositiveButton("Leave game", (dialog, which) -> model.home())
                    .setNegativeButton("Keep exploring", null)
                    .show();
        } else {
            settingsScreen.resetDraft();
            model.home();
        }
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (RuntimeException error) {
            Toast.makeText(this, "No browser is available to open this link.", Toast.LENGTH_SHORT).show();
        }
    }

    @Override protected void onResume() {
        super.onResume();
        playScreen.onResume();
        resultScreen.onResume();
    }

    @Override protected void onPause() {
        playScreen.onPause();
        resultScreen.onPause();
        super.onPause();
    }

    @Override protected void onSaveInstanceState(@NonNull Bundle out) {
        if (model.getUi().screen == Screen.PLAYING) {
            Bundle camera = playScreen.saveCamera();
            if (camera != null) out.putBundle("map_camera", camera);
        }
        if (model.getUi().screen == Screen.SETTINGS) {
            out.putBundle("settings_draft", settingsScreen.saveDraft());
        }
        super.onSaveInstanceState(out);
    }

    @Override protected void onDestroy() {
        releaseViews();
        super.onDestroy();
    }
}