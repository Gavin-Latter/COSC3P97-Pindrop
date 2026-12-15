package com.pindrop;

import static com.pindrop.ui.Ui.*;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.text.method.PasswordTransformationMethod;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.lifecycle.ViewModelProvider;
import com.pindrop.data.GameMode;
import com.pindrop.data.GameSettings;
import com.pindrop.data.RoundResult;
import com.pindrop.data.StreetPhoto;
import com.pindrop.ui.GlobeView;
import com.pindrop.ui.components.GuessMap;
import com.pindrop.ui.components.StreetPhotoView;
import java.util.Locale;
import java.util.Objects;

import androidx.annotation.NonNull;

/** Pindrop's native Android interface. All application logic and views are written in Java. */
public final class MainActivity extends ComponentActivity {
    private GameViewModel model;
    private FrameLayout root;
    private Screen renderedScreen;
    private String renderedPhotoId;
    private StreetPhotoView photoView;
    private GuessMap mapView;
    private TextView timerText, totalText, roundText, hintText, modeBadge;
    private Button openMapButton, submitButton;
    private LinearLayout guessActions;
    private ScrollView pageScroll;
    private Bundle restoredMapCamera;
    private Bundle settingsDraft;
    private GameSettings draftSettings;
    private EditText tokenInput;
    private Switch showTokenSwitch;
    private boolean resumed;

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
     * Configures edge-to-edge dark system bars, applies system-bar and keyboard (IME) insets
     * to the root container, hooks up back navigation (closing the map overlay before asking to
     * leave), and observes GameViewModel's LiveData stream.
     *
     * Connects to: GameViewModel.getState(), render(), and leave().
     */
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(DEEP);
        WindowInsetsControllerCompat controller = new WindowInsetsControllerCompat(getWindow(), getWindow().getDecorView());
        controller.setAppearanceLightStatusBars(false);
        controller.setAppearanceLightNavigationBars(false);
        root = new FrameLayout(this);
        root.setBackgroundColor(DEEP);
        setContentView(root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets keyboard = insets.getInsets(WindowInsetsCompat.Type.ime());
            view.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, keyboard.bottom));
            return insets;
        });
        if (saved != null) {
            restoredMapCamera = saved.getBundle("map_camera");
            settingsDraft = saved.getBundle("settings_draft");
        }
        model = new ViewModelProvider(this).get(GameViewModel.class);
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
     * Fast-paths in-place updates during PLAYING (timer ticks, pin drops, map toggles) so the
     * active StreetPhotoView and GuessMap are never torn down mid-round. Preserves scroll
     * position when toggling modes on HOME.
     *
     * Connects to: GameViewModel.publish(), updatePlay(), releaseViews(), and all screen builders.
     */
    private void render(GameState state) {
        String photoId = state.photo == null ? null : state.photo.id;
        if (state.screen == Screen.PLAYING && renderedScreen == Screen.PLAYING && Objects.equals(renderedPhotoId, photoId)) {
            updatePlay(state);
            return;
        }
        if (state.screen == Screen.SETTINGS && renderedScreen == Screen.SETTINGS) {
            if (state.error != null) Toast.makeText(this, state.error, Toast.LENGTH_LONG).show();
            return;
        }
        int scrollPosition = state.screen == Screen.HOME && renderedScreen == Screen.HOME && pageScroll != null
                ? pageScroll.getScrollY() : 0;
        releaseViews();
        root.removeAllViews();
        pageScroll = null;
        renderedScreen = state.screen;
        renderedPhotoId = photoId;
        switch (state.screen) {
            case HOME:
                homeScreen(state);
                if (scrollPosition > 0) pageScroll.post(() -> pageScroll.scrollTo(0, scrollPosition));
                break;
            case SETTINGS: settingsScreen(state); break;
            case LOCATING:
            case LOADING: loadingScreen(state); break;
            case PLAYING: playScreen(state); break;
            case RESULT: resultScreen(state); break;
            case FINISHED: finalScreen(state); break;
            case ERROR: errorScreen(state); break;
        }
    }

    private void releaseViews() {
        if (photoView != null) { photoView.release(); photoView = null; }
        if (mapView != null) { mapView.release(); mapView = null; }
    }

    private LinearLayout scrollPage(int padding) {
        pageScroll = new ScrollView(this);
        pageScroll.setFillViewport(true);
        pageScroll.setClipToPadding(false);
        root.addView(pageScroll, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout content = column(this);
        content.setPadding(dp(this, padding), dp(this, 18), dp(this, padding), dp(this, 24));
        pageScroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        return content;
    }

    private Button action(String label, boolean primary, int id, Runnable listener) {
        Button button = button(this, label, primary, listener);
        if (id != View.NO_ID) button.setId(id);
        return button;
    }

    private Button link(String label, Runnable listener) {
        Button view = action(label, false, View.NO_ID, listener);
        view.setBackgroundColor(Color.TRANSPARENT);
        view.setTextColor(MINT);
        view.setTextSize(13);
        return view;
    }

    private TextView centered(String value, int size, int color, boolean bold) {
        TextView text = text(this, value, size, color, bold);
        text.setGravity(Gravity.CENTER);
        return text;
    }

    /*
     * Checks foreground location permission only when starting a LOCAL game so Worldwide and
     * Practice players are never prompted for GPS access.
     *
     * Connects to: locationPermission, GameViewModel.start(), homeScreen(), finalScreen(),
     * and errorScreen().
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
            settingsDraft = null;
            draftSettings = null;
            model.home();
        }
    }

    /*
     * Pins the primary CTA in a sticky bottom footer with a 1 dp top divider so it stays
     * reachable on small screens, and dynamically pads the ScrollView bottom to match the
     * footer's measured height so no content is hidden behind it.
     *
     * Connects to: GlobeView, GameViewModel.setMode(), GameViewModel.openSettings(), and startGame().
     */
    private void homeScreen(GameState state) {
        LinearLayout page = scrollPage(24);
        LinearLayout header = row(this);
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_pindrop);
        header.addView(icon, new LinearLayout.LayoutParams(dp(this, 34), dp(this, 34)));
        TextView brand = text(this, "  PINDROP", 25, WHITE, true);
        brand.setLetterSpacing(.13f);
        header.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        Button settings = link("Settings", () -> {
            settingsDraft = null;
            draftSettings = null;
            model.openSettings();
        });
        settings.setId(R.id.open_settings);
        header.addView(settings);
        add(page, header, 0);

        TextView pill = text(this, "THE WORLD IS YOUR PLAYGROUND", 10, MINT, true);
        pill.setLetterSpacing(.13f);
        pill.setPadding(dp(this, 14), dp(this, 11), dp(this, 14), dp(this, 11));
        pill.setBackground(background(this, 0xFF26392E, 30));
        add(page, pill, 28);

        add(page, text(this, "A street.\nA thousand clues.", 34, WHITE, true), 22);
        add(page, text(this, "Look around. Follow your curiosity.\nDrop a pin and find out how close you are.", 14, MUTED, false), 16);

        GlobeView globe = new GlobeView(this);
        page.addView(globe, new LinearLayout.LayoutParams(-1, dp(this, 210)));

        TextView title = text(this, "CHOOSE YOUR HORIZON", 11, MUTED, true);
        title.setLetterSpacing(.15f);
        add(page, title, 12);

        LinearLayout modes = row(this);
        Button world = action("Worldwide\nEverywhere awaits", state.settings.mode == GameMode.WORLD,
                R.id.world_mode, () -> model.setMode(GameMode.WORLD));
        Button local = action("Nearby\nWithin 50 km", state.settings.mode == GameMode.LOCAL,
                R.id.local_mode, () -> model.setMode(GameMode.LOCAL));
        LinearLayout.LayoutParams left = new LinearLayout.LayoutParams(0, dp(this, 106), 1);
        left.rightMargin = dp(this, 8);
        modes.addView(world, left);
        LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(0, dp(this, 106), 1);
        right.leftMargin = dp(this, 8);
        modes.addView(local, right);
        add(page, modes, 16);

        String description = state.settings.mode == GameMode.LOCAL
                ? "Find new corners of your neighborhood. Uses your location and live Mapillary photos."
                : state.settings.practice
                ? "PRACTICE · 5 bundled street photos. No token needed; map tiles use the internet."
                : "LIVE EXPLORATION · Fresh street photos from around the world, powered by Mapillary.";
        add(page, text(this, description, 12, MUTED, false), 16);

        LinearLayout stats = row(this);
        stats.setBackground(background(this, INK, 20));
        stats.setPadding(0, dp(this, 18), 0, dp(this, 18));
        stat(stats, String.valueOf(state.settings.rounds), "ROUNDS");
        stat(stats, state.settings.timeLimitSeconds == 0 ? "∞" : state.settings.timeLimitSeconds + "s", "PER ROUND");
        stat(stats, state.settings.panorama ? "360°" : "Photo", "VIEW");
        add(page, stats, 20);

        LinearLayout footerWrap = column(this);
        footerWrap.setBackgroundColor(DEEP);
        View divider = new View(this);
        divider.setBackgroundColor(PANEL);
        footerWrap.addView(divider, new LinearLayout.LayoutParams(-1, dp(this, 1)));

        LinearLayout footer = column(this);
        footer.setPadding(dp(this, 24), dp(this, 12), dp(this, 24), dp(this, 12));
        Button play = action(!state.settings.practice && !state.hasToken ? "Set up live play  →" : "Let’s explore  →",
                true, R.id.start_game, () -> {
                    if (!model.getUi().settings.practice && !model.getUi().hasToken) model.openSettings();
                    else startGame();
                });
        add(footer, play, 0);
        add(footer, centered(state.bestScore > 0
                ? "PERSONAL BEST  " + number(state.bestScore) + " pts"
                : "No passport needed. Just a little curiosity.", 11, MUTED, false), 12);
        footerWrap.addView(footer, new LinearLayout.LayoutParams(-1, -2));

        root.addView(footerWrap, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        footerWrap.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) ->
                page.setPadding(dp(this, 24), dp(this, 18), dp(this, 24), b - t + dp(this, 20)));
    }

    private void stat(LinearLayout parent, String value, String caption) {
        LinearLayout column = column(this);
        add(column, centered(value, 23, WHITE, true), 0);
        TextView label = centered(caption, 9, MUTED, false);
        label.setLetterSpacing(.12f);
        add(column, label, 10);
        parent.addView(column, new LinearLayout.LayoutParams(0, -2, 1));
    }

    /*
     * Uses GameSettings.with* fluent helpers for each option row, dims Live-only pills when
     * Practice mode is active, and preserves both the token text and Show-token switch state
     * across refreshes and rotations via settingsDraft.
     *
     * Connects to: GameSettings.with*(), choices(), intChoices(), rememberDraft(),
     * refreshSettings(), and GameViewModel.saveSettings().
     */
    private void settingsScreen(GameState state) {
        if (draftSettings == null) draftSettings = state.settings;
        if (settingsDraft != null) {
            draftSettings = new GameSettings(
                    settingsDraft.getInt("rounds", 5),
                    settingsDraft.getInt("time", 60),
                    GameMode.valueOf(settingsDraft.getString("mode", "WORLD")),
                    settingsDraft.getBoolean("panorama"),
                    settingsDraft.getBoolean("practice", true));
        }
        boolean showToken = settingsDraft != null && settingsDraft.getBoolean("show_token", false);

        LinearLayout page = scrollPage(24);
        add(page, link("←  Back", this::leave), 0);
        add(page, text(this, "Make it your journey.", 29, WHITE, true), 18);
        add(page, text(this, "A quick escape or a proper expedition.", 14, MUTED, false), 8);

        section(page, "PHOTO SOURCE", "Practice includes five bundled flat photos. Live uses Mapillary.");
        add(page, choices(new String[]{"Practice", "Live Mapillary"}, draftSettings.practice ? 0 : 1, -1, index -> {
            draftSettings = draftSettings.withPractice(index == 0);
            refreshSettings();
        }), 10);

        section(page, "GAME LENGTH", draftSettings.practice ? "Choose 1, 3 or 5 practice rounds." : "Choose up to 20 live rounds.");
        int[] rounds = draftSettings.practice ? new int[]{1, 3, 5} : new int[]{1, 3, 5, 10, 20};
        add(page, intChoices(rounds, draftSettings.rounds, "", value -> {
            draftSettings = draftSettings.withRounds(value);
            refreshSettings();
        }), 10);

        section(page, "TIME PER ROUND", "The clock starts when the street photo is visible.");
        add(page, intChoices(new int[]{30, 60, 90, 120, 180}, draftSettings.timeLimitSeconds, "s", value -> {
            draftSettings = draftSettings.withTimeLimit(value);
            refreshSettings();
        }), 10);

        section(page, "HORIZON", draftSettings.practice
                ? "Practice explores worldwide locations."
                : "Nearby asks for location access only when you play.");
        add(page, choices(new String[]{"Worldwide", "Nearby · 50 km"}, draftSettings.mode == GameMode.WORLD ? 0 : 1,
                draftSettings.practice ? 1 : -1, index -> {
                    if (index == 1 && draftSettings.practice) {
                        Toast.makeText(this, "Nearby needs Live Mapillary photos.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    draftSettings = draftSettings.withMode(index == 0 ? GameMode.WORLD : GameMode.LOCAL);
                    refreshSettings();
                }), 10);

        section(page, "STREET VIEW", "Drag to look around and pinch to zoom.");
        add(page, choices(new String[]{"Flat photos", "360° panoramas"}, draftSettings.panorama ? 1 : 0,
                draftSettings.practice ? 1 : -1, index -> {
                    if (index == 1 && draftSettings.practice) {
                        Toast.makeText(this, "360° views need live photos.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    draftSettings = draftSettings.withPanorama(index == 1);
                    refreshSettings();
                }), 10);

        section(page, "MAPILLARY CLIENT TOKEN", "Stored on this device with Android Keystore encryption.");
        tokenInput = new EditText(this);
        tokenInput.setId(R.id.mapillary_token);
        tokenInput.setTextColor(WHITE);
        tokenInput.setHintTextColor(MUTED);
        tokenInput.setBackground(border(this, INK, MUTED));
        tokenInput.setPadding(dp(this, 14), dp(this, 12), dp(this, 14), dp(this, 12));
        tokenInput.setSingleLine(true);
        tokenInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        tokenInput.setTransformationMethod(showToken ? null : PasswordTransformationMethod.getInstance());
        tokenInput.setHint("Mapillary client access token");
        tokenInput.setText(settingsDraft == null ? model.token() : settingsDraft.getString("token", model.token()));
        add(page, tokenInput, 12);

        showTokenSwitch = new Switch(this);
        showTokenSwitch.setText("Show token");
        showTokenSwitch.setTextColor(MUTED);
        showTokenSwitch.setChecked(showToken);
        showTokenSwitch.setOnCheckedChangeListener((v, checked) ->
                tokenInput.setTransformationMethod(checked ? null : PasswordTransformationMethod.getInstance()));
        add(page, showTokenSwitch, 10);

        add(page, link("Get a token from Mapillary ↗", () -> openUrl("https://www.mapillary.com/dashboard/developers")), 8);

        Button save = action("Save settings", true, R.id.save_settings, () -> {
            String token = tokenInput.getText().toString().trim();
            if (!draftSettings.practice && token.isEmpty()) {
                tokenInput.setError("Add a client token or choose Practice.");
                return;
            }
            GameSettings selected = draftSettings;
            model.saveSettings(selected, token);
            if (model.getUi().screen == Screen.HOME) {
                settingsDraft = null;
                draftSettings = null;
            }
        });
        add(page, save, 24);
    }

    private void rememberDraft() {
        if (draftSettings == null) return;
        Bundle draft = new Bundle();
        draft.putInt("rounds", draftSettings.rounds);
        draft.putInt("time", draftSettings.timeLimitSeconds);
        draft.putString("mode", draftSettings.mode.name());
        draft.putBoolean("practice", draftSettings.practice);
        draft.putBoolean("panorama", draftSettings.panorama);
        draft.putString("token", tokenInput == null ? model.token() : tokenInput.getText().toString());
        draft.putBoolean("show_token", showTokenSwitch != null && showTokenSwitch.isChecked());
        settingsDraft = draft;
    }

    private void refreshSettings() {
        int position = pageScroll.getScrollY();
        rememberDraft();
        root.removeAllViews();
        settingsScreen(model.getUi());
        pageScroll.post(() -> pageScroll.scrollTo(0, position));
    }

    private interface Selection { void choose(int index); }

    /*
     * Renders a horizontally scrollable row of pill buttons. Accepts a disabledIndex (-1 if none)
     * to visually dim options unavailable in Practice mode while still letting taps trigger an
     * explanatory Toast.
     *
     * Connects to: settingsScreen() and intChoices().
     */
    private View choices(String[] labels, int selected, int disabledIndex, Selection selection) {
        HorizontalScrollView scroller = new HorizontalScrollView(this);
        scroller.setHorizontalScrollBarEnabled(false);
        LinearLayout options = row(this);
        scroller.addView(options, new HorizontalScrollView.LayoutParams(-2, -2));
        for (int index = 0; index < labels.length; index++) {
            final int choice = index;
            Button button = action(labels[index], index == selected, View.NO_ID, () -> selection.choose(choice));
            button.setTextSize(13);
            button.setSelected(index == selected);
            if (index == disabledIndex) button.setAlpha(0.4f);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, dp(this, 48));
            params.rightMargin = dp(this, 8);
            options.addView(button, params);
        }
        return scroller;
    }

    private View intChoices(int[] values, int current, String suffix, Selection selection) {
        String[] labels = new String[values.length];
        int selected = -1;
        for (int index = 0; index < values.length; index++) {
            labels[index] = values[index] + suffix;
            if (values[index] == current) selected = index;
        }
        return choices(labels, selected, -1, index -> selection.choose(values[index]));
    }

    private void section(LinearLayout page, String title, String description) {
        TextView heading = text(this, title, 11, MINT, true);
        heading.setLetterSpacing(.12f);
        add(page, heading, 26);
        add(page, text(this, description, 12, MUTED, false), 8);
    }

    private void loadingScreen(GameState state) {
        LinearLayout page = column(this);
        page.setGravity(Gravity.CENTER);
        page.setPadding(dp(this, 28), 0, dp(this, 28), 0);
        root.addView(page, new FrameLayout.LayoutParams(-1, -1));
        ProgressBar progress = new ProgressBar(this);
        progress.setIndeterminateTintList(ColorStateList.valueOf(MINT));
        page.addView(progress, new LinearLayout.LayoutParams(dp(this, 48), dp(this, 48)));
        add(page, centered(state.screen == Screen.LOCATING ? "Finding your starting point" : "Somewhere new awaits", 23, WHITE, true), 28);
        add(page, centered(state.screen == Screen.LOCATING
                ? "Looking for a fresh location fix."
                : "Finding a street for round " + state.getRoundNumber() + " of " + state.settings.rounds + ".", 14, MUTED, false), 14);
        add(page, link("Back to home", model::home), 24);
    }

    /*
     * Mounts both StreetPhotoView and GuessMap inside one clipped rounded FrameLayout so
     * toggling between photo and map is instant and preserves the map's camera and pin state.
     *
     * Connects to: StreetPhotoView, GuessMap, updatePlay(), GameViewModel.photoReady(),
     * GameViewModel.guess(), GameViewModel.toggleMap(), and GameViewModel.submit().
     */
    private void playScreen(GameState state) {
        LinearLayout page = column(this);
        root.addView(page, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout header = row(this);
        header.setPadding(dp(this, 12), dp(this, 6), dp(this, 12), dp(this, 6));
        header.addView(link("Exit", this::leave));
        LinearLayout info = column(this);

        roundText = text(this, "", 11, MINT, true);
        roundText.setId(R.id.round_label);
        roundText.setLetterSpacing(.12f);
        totalText = text(this, "", 16, WHITE, true);

        add(info, roundText, 0);
        add(info, totalText, 6);
        header.addView(info, new LinearLayout.LayoutParams(0, -2, 1));

        timerText = centered("", 20, WHITE, true);
        timerText.setId(R.id.round_timer);
        timerText.setPadding(dp(this, 18), dp(this, 12), dp(this, 18), dp(this, 12));
        timerText.setBackground(background(this, PANEL, 24));

        header.addView(timerText);
        add(page, header, 0);

        FrameLayout viewPanel = new FrameLayout(this);
        viewPanel.setBackground(background(this, INK, 24));
        viewPanel.setClipToOutline(true);
        LinearLayout.LayoutParams panelParams = new LinearLayout.LayoutParams(-1, 0, 1);
        panelParams.setMargins(dp(this, 12), dp(this, 8), dp(this, 12), 0);
        page.addView(viewPanel, panelParams);

        photoView = new StreetPhotoView(this);
        photoView.setId(R.id.photo_view);
        viewPanel.addView(photoView, new FrameLayout.LayoutParams(-1, -1));
        photoView.setListener(new StreetPhotoView.Listener() {
            @Override public void onReady(String photoId) { model.photoReady(photoId); }
            @Override public void onError(String photoId, String error) { model.photoError(photoId, error); }
        });

        mapView = new GuessMap(this);
        mapView.setId(R.id.guess_map);
        mapView.setLocalCenter(state.localCenter);
        mapView.setOnGuessListener(model::guess);
        viewPanel.addView(mapView, new FrameLayout.LayoutParams(-1, -1));

        modeBadge = text(this, state.settings.practice
                ? "PRACTICE · STREET PHOTO"
                : "LIVE · " + (state.settings.mode == GameMode.LOCAL ? "NEARBY" : "WORLD"), 10, WHITE, true);
        modeBadge.setPadding(dp(this, 12), dp(this, 9), dp(this, 12), dp(this, 9));
        modeBadge.setBackground(background(this, 0xDF172A34, 20));
        FrameLayout.LayoutParams badgeParams = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        badgeParams.setMargins(dp(this, 14), dp(this, 14), dp(this, 14), 0);
        viewPanel.addView(modeBadge, badgeParams);

        if (restoredMapCamera != null) {
            mapView.restoreCameraState(restoredMapCamera);
            restoredMapCamera = null;
        }

        LinearLayout footer = column(this);
        footer.setPadding(dp(this, 20), dp(this, 14), dp(this, 20), dp(this, 14));
        hintText = centered("", 12, MUTED, false);
        add(footer, hintText, 0);
        openMapButton = action("Open map  →", true, R.id.open_map, model::toggleMap);
        add(footer, openMapButton, 12);
        guessActions = row(this);

        Button backToPhotoButton = action("Photo", false, View.NO_ID, model::toggleMap);
        guessActions.addView(backToPhotoButton, new LinearLayout.LayoutParams(dp(this, 84), dp(this, 54)));
        submitButton = action("Lock in guess  →", true, R.id.submit_guess, model::submit);

        LinearLayout.LayoutParams guessParams = new LinearLayout.LayoutParams(0, dp(this, 54), 1);
        guessParams.leftMargin = dp(this, 10);
        guessActions.addView(submitButton, guessParams);
        add(footer, guessActions, 12);
        add(page, footer, 0);

        updatePlay(state);
        if (resumed) { photoView.onResume(); mapView.onResume(); }
        photoView.setPhoto(state.photo, state.settings.panorama);
    }

    private void updatePlay(GameState state) {
        if (photoView == null || mapView == null) return;
        roundText.setText(String.format(Locale.US, "ROUND %02d / %02d", state.getRoundNumber(), state.settings.rounds));
        totalText.setText(number(state.getTotalScore()) + " points");
        timerText.setText(state.settings.timeLimitSeconds == 0
                ? "No timer"
                : String.format(Locale.US, "%d:%02d", state.secondsRemaining / 60, state.secondsRemaining % 60));
        timerText.setTextColor(state.settings.timeLimitSeconds > 0 && state.secondsRemaining <= 10 ? CORAL : WHITE);
        mapView.setGuess(state.guess);
        mapView.setVisibility(state.mapOpen ? View.VISIBLE : View.GONE);
        photoView.setVisibility(state.mapOpen ? View.INVISIBLE : View.VISIBLE);
        modeBadge.setVisibility(state.mapOpen ? View.GONE : View.VISIBLE);
        openMapButton.setVisibility(state.mapOpen ? View.GONE : View.VISIBLE);
        openMapButton.setEnabled(state.photoReady);
        openMapButton.setAlpha(state.photoReady ? 1f : .45f);
        openMapButton.setText(state.guess == null ? "Open map  →" : "Return to your pin  →");
        guessActions.setVisibility(state.mapOpen ? View.VISIBLE : View.GONE);
        submitButton.setEnabled(state.guess != null && state.photoReady);
        submitButton.setAlpha(submitButton.isEnabled() ? 1f : .45f);
        hintText.setText(state.mapOpen
                ? (state.guess == null ? "Tap the map to drop your pin" : "Pin placed. Trust your instinct?")
                : "Look for clues. Where in the world are you?");
    }

    /*
     * Displays the scored round on a non-interactive GuessMap (which already renders the
     * color-coded Mint/Coral legend) along with CC BY-SA contributor credits.
     *
     * Connects to: GuessMap.setGuess(), GuessMap.setAnswer(), credits(), and GameViewModel.next().
     */
    private void resultScreen(GameState state) {
        if (state.results.isEmpty()) { model.home(); return; }
        RoundResult result = state.results.get(state.results.size() - 1);
        LinearLayout page = scrollPage(20);
        LinearLayout top = row(this);
        top.addView(link("Exit", this::leave));
        TextView caption = text(this, "ROUND " + state.results.size() + " OF " + state.settings.rounds, 11, MINT, true);
        caption.setGravity(Gravity.END);
        top.addView(caption, new LinearLayout.LayoutParams(0, -2, 1));
        add(page, top, 0);

        mapView = new GuessMap(this);
        mapView.setId(R.id.guess_map);
        mapView.setLocalCenter(state.localCenter);
        mapView.setGuess(result.guess);
        mapView.setAnswer(result.photo.location);
        mapView.setBackground(background(this, PANEL, 24));
        mapView.setClipToOutline(true);
        LinearLayout.LayoutParams mapParams = new LinearLayout.LayoutParams(-1, dp(this, 260));
        mapParams.topMargin = dp(this, 12);
        page.addView(mapView, mapParams);
        if (resumed) mapView.onResume();

        String headline = result.guess == null ? "The world got away this time."
                : result.score >= 4500 ? "Right on the doorstep."
                : result.score >= 2500 ? "You found your bearings."
                : "A little further afield.";
        add(page, centered(headline, 22, WHITE, true), 24);
        add(page, centered(number(result.score) + " / 5,000", 42, MINT, true), 14);
        add(page, centered(result.distanceKm == null
                ? "Time's up · no pin placed"
                : distance(result.distanceKm) + " away" + (result.timedOut ? " · time's up" : ""), 14, MUTED, false), 10);

        credits(page, result.photo);
        add(page, action(state.results.size() == state.settings.rounds ? "See expedition results  →" : "Next street  →",
                true, R.id.next_round, model::next), 24);
        add(page, centered("EXPEDITION TOTAL  " + number(state.getTotalScore()), 11, MUTED, false), 18);
    }

    private void credits(LinearLayout page, StreetPhoto photo) {
        add(page, centered(photo.isPractice
                        ? photo.title
                        : String.format(Locale.US, "%.4f°, %.4f° · Mapillary", photo.location.latitude, photo.location.longitude),
                13, WHITE, false), 22);
        add(page, centered("Photo by " + photo.creator, 12, MUTED, false), 8);
        LinearLayout links = row(this);
        links.setGravity(Gravity.CENTER);
        links.addView(link("Original photo ↗", () -> openUrl(photo.sourceUrl)));
        links.addView(link(photo.licenseName, () -> openUrl(photo.licenseUrl)));
        add(page, links, 4);
        if (!photo.attributionNote.isEmpty()) add(page, centered(photo.attributionNote, 10, MUTED, false), 6);
    }

    private void finalScreen(GameState state) {
        LinearLayout page = scrollPage(24);
        add(page, centered("✦", 62, MINT, false), 20);
        TextView label = centered("EXPEDITION COMPLETE", 11, MINT, true);
        label.setLetterSpacing(.16f);
        add(page, label, 22);
        add(page, centered("A world well explored.", 27, WHITE, true), 14);
        TextView score = centered(number(state.getTotalScore()), 54, WHITE, true);
        score.setId(R.id.final_score);
        add(page, score, 16);
        add(page, centered("of " + number(state.settings.rounds * 5000) + " possible points", 14, MUTED, false), 8);
        add(page, centered("PERSONAL BEST  " + number(state.bestScore), 12, MINT, true), 18);

        for (int index = 0; index < state.results.size(); index++) {
            RoundResult result = state.results.get(index);
            LinearLayout card = column(this);
            card.setPadding(dp(this, 16), dp(this, 16), dp(this, 16), dp(this, 16));
            card.setBackground(background(this, INK, 18));
            add(card, text(this, String.format(Locale.US, "%02d   %s", index + 1,
                    result.photo.isPractice ? result.photo.title : "Street " + (index + 1)), 14, WHITE, true), 0);
            add(card, text(this, (result.distanceKm == null ? "No guess" : distance(result.distanceKm))
                    + "      " + number(result.score) + " pts", 13, MUTED, false), 10);
            ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            bar.setMax(5000);
            bar.setProgress(result.score);
            bar.setProgressTintList(ColorStateList.valueOf(MINT));
            add(card, bar, 12);
            add(page, card, 12);
        }

        add(page, action("Another expedition  →", true, R.id.play_again, this::startGame), 24);
        Button home = link("Back to home", model::home);
        home.setId(R.id.back_home);
        add(page, home, 8);
    }

    private void errorScreen(GameState state) {
        LinearLayout page = scrollPage(28);
        add(page, text(this, "A SMALL DETOUR", 11, MINT, true), 90);
        add(page, text(this, "Let's find our way back.", 30, WHITE, true), 18);
        add(page, text(this, state.error == null ? "Something interrupted this expedition." : state.error, 15, MUTED, false), 22);
        add(page, action("Try again", true, View.NO_ID, () -> {
            if (model.getUi().settings.mode == GameMode.LOCAL && model.getUi().localCenter == null) startGame();
            else model.retry();
        }), 30);
        add(page, action("Open settings", false, R.id.open_settings, model::openSettings), 12);
        add(page, link("Back to home", model::home), 10);
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (RuntimeException error) {
            Toast.makeText(this, "No browser is available to open this link.", Toast.LENGTH_SHORT).show();
        }
    }

    private static String number(int value) {
        return String.format(Locale.getDefault(), "%,d", value);
    }

    private static String distance(double value) {
        return value < 1 ? (int) (value * 1000) + " m" : String.format(Locale.getDefault(), "%,.1f km", value);
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (photoView != null) photoView.onResume();
        if (mapView != null) mapView.onResume();
    }

    @Override protected void onPause() {
        resumed = false;
        if (photoView != null) photoView.onPause();
        if (mapView != null) mapView.onPause();
        super.onPause();
    }

    @Override protected void onSaveInstanceState(@NonNull Bundle out) {
        if (mapView != null && model.getUi().screen == Screen.PLAYING) {
            out.putBundle("map_camera", mapView.saveCameraState());
        }
        if (model.getUi().screen == Screen.SETTINGS) {
            rememberDraft();
            out.putBundle("settings_draft", settingsDraft);
        }
        super.onSaveInstanceState(out);
    }

    @Override protected void onDestroy() {
        releaseViews();
        super.onDestroy();
    }
}