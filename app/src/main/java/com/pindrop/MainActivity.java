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

/** Thin Android shell: owns lifecycle, permissions, back handling, and delegates UI to Screens. */
public final class MainActivity extends ComponentActivity {
    private GameViewModel model;
    private Screens screens;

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
     * Configures edge-to-edge dark system bars and IME insets, wires a single Screens
     * coordinator to GameViewModel, restores transient UI state, and observes LiveData.
     *
     * Connects to: Screens, GameViewModel, startGame(), openSettingsScreen(), leave(),
     * and openUrl().
     */
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Ui.DEEP);
        WindowInsetsControllerCompat controller = new WindowInsetsControllerCompat(getWindow(), getWindow().getDecorView());
        controller.setAppearanceLightStatusBars(false);
        controller.setAppearanceLightNavigationBars(false);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Ui.DEEP);
        setContentView(root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets keyboard = insets.getInsets(WindowInsetsCompat.Type.ime());
            view.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, keyboard.bottom));
            return insets;
        });

        model = new ViewModelProvider(this).get(GameViewModel.class);

        screens = new Screens(this, root, new Screens.Callbacks() {
            @Override public void onOpenSettings() { openSettingsScreen(); }
            @Override public void onSelectMode(GameMode mode) { model.setMode(mode); }
            @Override public void onStartGame() {
                if (!model.getUi().settings.practice && !model.getUi().hasToken) openSettingsScreen();
                else startGame();
            }
            @Override public void onBack() { leave(); }
            @Override public void onSaveSettings(GameSettings settings, String token) {
                model.saveSettings(settings, token);
                if (model.getUi().screen == Screen.HOME) screens.resetSettingsDraft();
            }
            @Override public void onPhotoReady(String photoId) { model.photoReady(photoId); }
            @Override public void onPhotoError(String photoId, String error) { model.photoError(photoId, error); }
            @Override public void onGuess(GeoPoint point) { model.guess(point); }
            @Override public void onToggleMap() { model.toggleMap(); }
            @Override public void onSubmit() { model.submit(); }
            @Override public void onNextRound() { model.next(); }
            @Override public void onHome() { model.home(); }
            @Override public void onRetry() {
                if (model.getUi().needsLocationForRetry()) startGame();
                else model.retry();
            }
            @Override public void onOpenUrl(String url) { Ui.openUrl(MainActivity.this, url); }
            @Override public String currentToken() { return model.token(); }
        });

        screens.restoreInstanceState(saved);

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (model.getUi().screen == Screen.HOME) finish();
                else if (model.getUi().screen == Screen.PLAYING && model.getUi().mapOpen) model.toggleMap();
                else leave();
            }
        });

        model.getState().observe(this, screens::render);
    }

    private void openSettingsScreen() {
        screens.resetSettingsDraft();
        model.openSettings();
    }

    /*
     * Checks foreground location permission only when starting a LOCAL game so Worldwide
     * and Practice players are never prompted for GPS access.
     *
     * Connects to: locationPermission, GameViewModel.start(), and Screens.Callbacks.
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

    /*
     * Prompts for confirmation before abandoning an active round, result, or load screen,
     * while returning directly from Settings after discarding any unsaved draft.
     *
     * Connects to: Screens.resetSettingsDraft(), GameViewModel.home(), and back handling.
     */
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
            screens.resetSettingsDraft();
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
        screens.onResume();
    }

    @Override protected void onPause() {
        screens.onPause();
        super.onPause();
    }

    @Override protected void onSaveInstanceState(@NonNull Bundle out) {
        screens.saveInstanceState(out, model.getUi().screen);
        super.onSaveInstanceState(out);
    }

    @Override protected void onDestroy() {
        screens.release();
        super.onDestroy();
    }
}