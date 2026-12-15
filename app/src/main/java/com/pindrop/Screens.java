package com.pindrop;

import static com.pindrop.ui.Ui.*;

import android.content.Context;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.text.InputType;
import android.text.method.PasswordTransformationMethod;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import android.os.Build;

import com.pindrop.data.GameMode;
import com.pindrop.data.GameSettings;
import com.pindrop.data.GeoMath;
import com.pindrop.data.GeoPoint;
import com.pindrop.data.PracticeDeck;
import com.pindrop.data.RoundResult;
import com.pindrop.data.StreetPhoto;
import com.pindrop.ui.GlobeView;
import com.pindrop.ui.components.GuessMap;
import com.pindrop.ui.components.StreetPhotoView;
import com.pindrop.platform.SessionBundleCodec;

import java.util.Locale;
import java.util.Objects;

/**
 * Owns all five UI screens, screen routing, in-place updates, and shared view helpers so
 * MainActivity stays a thin Android lifecycle shell.
 */
final class Screens {

    interface Callbacks {
        void onOpenSettings();
        void onSelectMode(GameMode mode);
        void onStartGame();
        void onBack();
        void onSaveSettings(GameSettings settings, String token);
        void onPhotoReady(String photoId);
        void onPhotoError(String photoId, String error);
        void onGuess(GeoPoint point);
        void onToggleMap();
        void onSubmit();
        void onNextRound();
        void onHome();
        void onRetry();
        void onOpenUrl(String url);

        void onPhotoExpired(String photoId);
        String currentToken();
    }

    private final Context context;
    private final FrameLayout root;
    private final Callbacks callbacks;
    private final Home home = new Home();
    private final Settings settings = new Settings();
    private final Play play = new Play();
    private final Result result = new Result();

    private Screen renderedScreen;
    private String renderedPhotoId;
    private boolean resumed;

    Screens(Context context, FrameLayout root, Callbacks callbacks) {
        this.context = context;
        this.root = root;
        this.callbacks = callbacks;
    }

    /*
     * Fast-paths in-place updates for PLAYING, HOME, and SETTINGS so active views, scroll
     * positions, and animations stay intact without flashing, and routes full screen
     * transitions to the matching inner screen builder.
     *
     * Connects to: MainActivity.onCreate() (LiveData observer), Home.update(), Play.update(),
     * release(), and all five screen builders.
     */
    void render(GameState state) {
        String photoId = state.photo == null ? null : state.photo.id;
        if (state.screen == Screen.PLAYING && renderedScreen == Screen.PLAYING && Objects.equals(renderedPhotoId, photoId)) {
            play.update(state);
            return;
        }
        if (state.screen == Screen.HOME && renderedScreen == Screen.HOME && home.isMounted()) {
            home.update(state);
            return;
        }
        if (state.screen == Screen.SETTINGS && renderedScreen == Screen.SETTINGS) {
            if (state.error != null) Toast.makeText(context, state.error, Toast.LENGTH_LONG).show();
            return;
        }
        release();
        root.removeAllViews();
        renderedScreen = state.screen;
        renderedPhotoId = photoId;
        switch (state.screen) {
            case HOME: home.show(state); break;
            case SETTINGS: settings.show(state); break;
            case LOCATING:
            case LOADING: showLoading(state); break;
            case PLAYING: play.show(state); break;
            case RESULT: result.showRound(state); break;
            case FINISHED: result.showFinal(state); break;
            case ERROR: showError(state); break;
        }
    }

    void onResume() {
        resumed = true;
        play.onResume();
        result.onResume();
    }

    void onPause() {
        resumed = false;
        play.onPause();
        result.onPause();
    }

    /*
     * Tears down OpenGL, osmdroid, and retained view references across every screen in one
     * place so screen switches and Activity destruction never leak views or tile caches.
     *
     * Connects to: Play.release(), Result.release(), Home.clear(), Settings.clear(),
     * Screens.render(), and MainActivity.onDestroy().
     */
    void release() {
        play.release();
        result.release();
        home.clear();
        settings.clear();
    }

    void resetSettingsDraft() {
        settings.resetDraft();
    }

    /*
     * Restores transient UI state (map camera and unsaved Settings edits) from the Activity
     * instance-state Bundle so configuration changes keep the user's place.
     *
     * Connects to: Play.restoreCamera(), Settings.restoreDraft(), and MainActivity.onCreate().
     */
    void restoreInstanceState(Bundle saved) {
        if (saved == null) return;
        play.restoreCamera(saved.getBundle("map_camera"));
        settings.restoreDraft(saved.getBundle("settings_draft"));
    }

    /*
     * Captures transient UI state for whichever screen is active into the Activity's
     * saved-instance Bundle.
     *
     * Connects to: Play.saveCamera(), Settings.saveDraft(), and MainActivity.onSaveInstanceState().
     */
    void saveInstanceState(Bundle out, Screen currentScreen) {
        if (currentScreen == Screen.PLAYING) {
            Bundle camera = play.saveCamera();
            if (camera != null) out.putBundle("map_camera", camera);
        } else if (currentScreen == Screen.SETTINGS) {
            Bundle draft = settings.saveDraft();
            if (draft != null) out.putBundle("settings_draft", draft);
        }
    }

    /*
     * Centralizes primary/secondary button styling so Home mode buttons and Settings pill
     * rows share one styling path instead of duplicating ripple/border setup.
     *
     * Connects to: Ui.background(), Ui.border(), Ui.ripple(), Home.update(), and
     * Settings.updatePills().
     */
    /*private void styleButton(Button view, boolean primary) {
        view.setTextColor(primary ? DEEP : WHITE);
        view.setBackground(ripple(primary ? background(context, MINT, 20) : border(context, PANEL, MUTED)));
    }*/

    /*
     * Wraps the standard 24x12 dp padded footer container around Ui.stickyFooter() so Home
     * and Settings stop duplicating the footer LinearLayout boilerplate.
     *
     * Connects to: Ui.column(), Ui.add(), Ui.stickyFooter(), Home.show(), and Settings.show().
     */
    private void addStickyFooter(LinearLayout page, int pagePadding, View... children) {
        LinearLayout footer = column(context);
        footer.setPadding(dp(context, 24), dp(context, 12), dp(context, 24), dp(context, 12));
        for (int i = 0; i < children.length; i++) {
            add(footer, children[i], i == 0 ? 0 : 12);
        }
        stickyFooter(context, root, page, pagePadding, footer);
    }

    /*
     * Displays a centered progress spinner for both GPS locating and street-photo fetching
     * with an escape hatch back to Home.
     *
     * Connects to: Screens.render() and Callbacks.onHome().
     */
    private void showLoading(GameState state) {
        LinearLayout page = column(context);
        page.setGravity(Gravity.CENTER);
        page.setPadding(dp(context, 28), 0, dp(context, 28), 0);
        root.addView(page, new FrameLayout.LayoutParams(-1, -1));
        ProgressBar progress = new ProgressBar(context);
        progress.setIndeterminateTintList(ColorStateList.valueOf(MINT));
        page.addView(progress, new LinearLayout.LayoutParams(dp(context, 48), dp(context, 48)));
        add(page, centered(context, state.screen == Screen.LOCATING
                ? "Finding your starting point" : "Somewhere new awaits", 23, WHITE, true), 28);
        add(page, centered(context, state.screen == Screen.LOCATING
                ? "Looking for a fresh location fix."
                : "Finding a street for round " + state.getRoundNumber() + " of " + state.settings.rounds + ".", 14, MUTED, false), 14);
        add(page, link(context, "Back to home", callbacks::onHome), 24);
    }

    /*
     * Displays player-safe error copy with Retry, Open settings, and Back to home actions.
     *
     * Connects to: Ui.scrollPage(), Screens.render(), and Callbacks (onRetry, onOpenSettings, onHome).
     */
    private void showError(GameState state) {
        LinearLayout page = scrollPage(context, root, 28);
        add(page, text(context, "A SMALL DETOUR", 11, MINT, true), 90);
        add(page, text(context, "Let's find our way back.", 30, WHITE, true), 18);
        add(page, text(context, state.error == null
                ? "Something interrupted this expedition." : state.error, 15, MUTED, false), 22);
        add(page, button(context, "Try again", true, View.NO_ID, callbacks::onRetry), 30);
        add(page, button(context, "Open settings", false, R.id.open_settings, callbacks::onOpenSettings), 12);
        add(page, link(context, "Back to home", callbacks::onHome), 10);
    }

    /** Builds and updates the Home screen in place so mode toggles never flash or reset scroll. */
    private final class Home {
        private Button worldButton;
        private Button localButton;
        private Button playButton;
        private TextView descriptionText;

        boolean isMounted() { return worldButton != null; }

        void clear() {
            worldButton = null;
            localButton = null;
            playButton = null;
            descriptionText = null;
        }

        /*
         * Builds the Home layout with a clickable summary stats card (opening Settings) and
         * a shared sticky footer CTA bar, then delegates mode-dependent styling to update().
         *
         * Connects to: GlobeView, Ui.scrollPage(), Screens.addStickyFooter(), Home.update(),
         * and Screens.render().
         */
        void show(GameState state) {
            LinearLayout page = scrollPage(context, root, 24);

            LinearLayout header = row(context);
            ImageView icon = new ImageView(context);
            icon.setImageResource(R.drawable.ic_pindrop);
            header.addView(icon, new LinearLayout.LayoutParams(dp(context, 34), dp(context, 34)));
            TextView brand = text(context, "  PINDROP", 25, WHITE, true);
            brand.setLetterSpacing(.13f);
            header.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
            Button settingsBtn = link(context, "Settings", callbacks::onOpenSettings);
            settingsBtn.setId(R.id.open_settings);
            header.addView(settingsBtn);
            add(page, header, 0);

            TextView pill = text(context, "THE WORLD IS YOUR PLAYGROUND", 10, MINT, true);
            pill.setLetterSpacing(.13f);
            pill.setPadding(dp(context, 14), dp(context, 11), dp(context, 14), dp(context, 11));
            pill.setBackground(background(context, 0xFF26392E, 30));
            add(page, pill, 28);

            add(page, text(context, "A street.\nA thousand clues.", 34, WHITE, true), 22);
            add(page, text(context, "Look around. Follow your curiosity.\nDrop a pin and find out how close you are.", 14, MUTED, false), 16);

            GlobeView globe = new GlobeView(context);
            page.addView(globe, new LinearLayout.LayoutParams(-1, dp(context, 210)));

            TextView title = text(context, "CHOOSE YOUR HORIZON", 11, MUTED, true);
            title.setLetterSpacing(.15f);
            add(page, title, 12);

            LinearLayout modes = row(context);
            worldButton = button(context, "Worldwide\nEverywhere awaits", state.settings.mode == GameMode.WORLD,
                    R.id.world_mode, () -> callbacks.onSelectMode(GameMode.WORLD));
            localButton = button(context, "Nearby\nWithin 50 km", state.settings.mode == GameMode.LOCAL,
                    R.id.local_mode, () -> callbacks.onSelectMode(GameMode.LOCAL));
            LinearLayout.LayoutParams left = new LinearLayout.LayoutParams(0, dp(context, 106), 1);
            left.rightMargin = dp(context, 8);
            modes.addView(worldButton, left);
            LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(0, dp(context, 106), 1);
            right.leftMargin = dp(context, 8);
            modes.addView(localButton, right);
            add(page, modes, 16);

            descriptionText = text(context, "", 12, MUTED, false);
            add(page, descriptionText, 16);

            LinearLayout stats = row(context);
            stats.setBackground(ripple(background(context, INK, 20)));
            stats.setPadding(0, dp(context, 18), 0, dp(context, 18));
            stats.setClickable(true);
            stats.setFocusable(true);
            stats.setContentDescription("Current game settings: " + state.settings.rounds + " rounds, "
                    + (state.settings.timeLimitSeconds == 0 ? "no timer" : state.settings.timeLimitSeconds + " seconds per round")
                    + ", " + (state.settings.panorama ? "360-degree view" : "flat photo view") + ". Tap to open Settings.");
            stats.setOnClickListener(v -> callbacks.onOpenSettings());
            stat(stats, String.valueOf(state.settings.rounds), "ROUNDS");
            stat(stats, state.settings.timeLimitSeconds == 0 ? "∞" : state.settings.timeLimitSeconds + "s", "PER ROUND");
            stat(stats, state.settings.panorama ? "360°" : "Photo", "VIEW");
            add(page, stats, 20);

            playButton = button(context, "", true, R.id.start_game, callbacks::onStartGame);
            TextView caption = centered(context, state.bestScore > 0
                    ? "PERSONAL BEST  " + formatNumber(state.bestScore) + " pts"
                    : "No passport needed. Just a little curiosity.", 11, MUTED, false);
            addStickyFooter(page, 24, playButton, caption);

            update(state);
        }

        /*
         * Updates the mode buttons, description, and CTA text in place instead of rebuilding
         * the ScrollView, eliminating the 1-frame flash when toggling Worldwide/Nearby.
         *
         * Connects to: Screens.styleButton(), Screens.render(), Home.show(), and
         * PracticeDeck.photos.
         */
        void update(GameState state) {
            if (worldButton == null) return;

            styleButton(context, worldButton, state.settings.mode == GameMode.WORLD);
            styleButton(context, localButton, state.settings.mode == GameMode.LOCAL);

            descriptionText.setText(state.settings.mode == GameMode.LOCAL
                    ? "Find new corners of your neighborhood. Uses your location and live Mapillary photos."
                    : state.settings.practice
                    ? "PRACTICE · " + PracticeDeck.photos.size() + " bundled street photos. No token needed; map tiles use the internet."
                    : "LIVE EXPLORATION · Fresh street photos from around the world, powered by Mapillary.");
            playButton.setText(!state.settings.practice && !state.hasToken
                    ? "Set up live play  →" : "Let’s explore  →");
        }

        private void stat(LinearLayout parent, String value, String caption) {
            LinearLayout col = column(context);
            add(col, centered(context, value, 23, WHITE, true), 0);
            TextView label = centered(context, caption, 9, MUTED, false);
            label.setLetterSpacing(.12f);
            add(col, label, 10);
            parent.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        }
    }

    /** Owns the Settings UI, full-width pill rows, in-place updates, and unsaved draft state. */
    private final class Settings {
        private final int[] ROUND_OPTIONS = {1, 3, 5, 10, 20};
        private final int[] TIME_OPTIONS = {30, 60, 90, 120, 180};

        private Bundle settingsDraft;
        private GameSettings draftSettings;
        private Button[] sourcePills;
        private Button[] roundPills;
        private Button[] timePills;
        private Button[] modePills;
        private Button[] viewPills;
        private TextView lengthSubtitle;
        private TextView horizonSubtitle;
        private EditText tokenInput;
        private Switch showTokenSwitch;

        void restoreDraft(Bundle savedDraft) {
            settingsDraft = savedDraft == null ? null : new Bundle(savedDraft);
            if (settingsDraft != null) {
                settingsDraft.remove("token");
                settingsDraft.remove("show_token");
            }
        }

        Bundle saveDraft() {
            rememberDraft();
            if (settingsDraft == null) return null;
            Bundle safeDraft = new Bundle(settingsDraft);
            safeDraft.remove("token");
            safeDraft.remove("show_token");
            return safeDraft;
        }

        void resetDraft() {
            settingsDraft = null;
            draftSettings = null;
        }

        void clear() {
            sourcePills = null;
            roundPills = null;
            timePills = null;
            modePills = null;
            viewPills = null;
            lengthSubtitle = null;
            horizonSubtitle = null;
            tokenInput = null;
            showTokenSwitch = null;
        }

        /*
         * Builds all Settings rows once with full-width weighted pills and delegates every
         * subsequent tap to update() instead of tearing down root, eliminating the click flash.
         *
         * Connects to: GameSettings.with*(), Ui.scrollPage(), Screens.addStickyFooter(),
         * choiceRow(), update(), and Screens.render().
         */
        void show(GameState state) {
            if (draftSettings == null) draftSettings = state.settings;
            if (settingsDraft != null) draftSettings = SessionBundleCodec.readSettings(settingsDraft);


            LinearLayout page = scrollPage(context, root, 24);
            add(page, link(context, "←  Back", callbacks::onBack), 0);
            add(page, text(context, "Make it your journey.", 29, WHITE, true), 18);
            add(page, text(context, "A quick escape or a proper expedition.", 14, MUTED, false), 8);

            section(page, "PHOTO SOURCE", "Practice includes five bundled flat photos. Live uses Mapillary.");
            sourcePills = choiceRow(page, new String[]{"Practice", "Live Mapillary"}, index -> {
                draftSettings = draftSettings.withPractice(index == 0);
                update();
            });

            lengthSubtitle = section(page, "GAME LENGTH", "");
            roundPills = choiceRow(page, intLabels(ROUND_OPTIONS, ""), index -> {
                draftSettings = draftSettings.withRounds(ROUND_OPTIONS[index]);
                update();
            });

            section(page, "TIME PER ROUND", "The clock starts when the street photo is visible.");
            timePills = choiceRow(page, intLabels(TIME_OPTIONS, "s"), index -> {
                draftSettings = draftSettings.withTimeLimit(TIME_OPTIONS[index]);
                update();
            });

            horizonSubtitle = section(page, "HORIZON", "");
            modePills = choiceRow(page, new String[]{"Worldwide", "Nearby · 50 km"}, index -> {
                if (index == 1 && draftSettings.practice) {
                    Toast.makeText(context, "Nearby needs Live Mapillary photos.", Toast.LENGTH_SHORT).show();
                    return;
                }
                draftSettings = draftSettings.withMode(index == 0 ? GameMode.WORLD : GameMode.LOCAL);
                update();
            });

            section(page, "STREET VIEW", "Drag to look around and pinch to zoom.");
            viewPills = choiceRow(page, new String[]{"Flat photos", "360° panoramas"}, index -> {
                if (index == 1 && draftSettings.practice) {
                    Toast.makeText(context, "360° views need live photos.", Toast.LENGTH_SHORT).show();
                    return;
                }
                draftSettings = draftSettings.withPanorama(index == 1);
                update();
            });

            /*
             * Configures the token field so Android never persists its text in view-hierarchy saved
             * state (setSaveEnabled(false)) or keyboard/autofill caches, and always starts masked
             * with the Keystore-backed token instead of reading from settingsDraft.
             *
             * Connects to: TokenStore.loadToken() (via callbacks.currentToken()), rememberDraft(),
             * and MainActivity.onSaveInstanceState().
             */
            tokenInput = new EditText(context);
            tokenInput.setId(R.id.mapillary_token);
            tokenInput.setSaveEnabled(false);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                tokenInput.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
            }
            tokenInput.setTextColor(WHITE);
            tokenInput.setHintTextColor(MUTED);
            tokenInput.setBackground(border(context, INK, MUTED));
            tokenInput.setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12));
            tokenInput.setSingleLine(true);
            tokenInput.setInputType(InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_VARIATION_PASSWORD
                    | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            tokenInput.setTransformationMethod(PasswordTransformationMethod.getInstance());
            tokenInput.setHint("Mapillary client access token");
            tokenInput.setText(callbacks.currentToken());
            add(page, tokenInput, 12);

            showTokenSwitch = new Switch(context);
            showTokenSwitch.setText("Show token");
            showTokenSwitch.setTextColor(MUTED);
            showTokenSwitch.setChecked(false);
            showTokenSwitch.setOnCheckedChangeListener((v, checked) ->
                    tokenInput.setTransformationMethod(checked ? null : PasswordTransformationMethod.getInstance()));
            add(page, showTokenSwitch, 10);

            add(page, link(context, "Get a token from Mapillary ↗",
                    () -> callbacks.onOpenUrl("https://www.mapillary.com/dashboard/developers")), 8);

            Button save = button(context, "Save settings", true, R.id.save_settings, () -> {
                String token = tokenInput.getText().toString().trim();
                if (!draftSettings.practice && token.isEmpty()) {
                    tokenInput.setError("Add a client token or choose Practice.");
                    tokenInput.requestFocus();
                    return;
                }
                callbacks.onSaveSettings(draftSettings, token);
            });
            addStickyFooter(page, 24, save);

            update();
        }

        /*
         * Mutates pill colors, alpha, subtitles, and Practice-mode round visibility in place
         * so tapping any Settings option responds immediately with zero ScrollView rebuild.
         * Also clears rightMargin on the last visible round pill so the row stays flush with
         * the right page margin whether 3 or 5 pills are shown.
         *
         * Connects to: Settings.show(), updatePills(), PracticeDeck.photos, and
         * Screens.styleButton().
         */
        private void update() {
            if (sourcePills == null || draftSettings == null) return;
            int practiceLimit = PracticeDeck.photos.size();

            updatePills(sourcePills, draftSettings.practice ? 0 : 1, -1);

            lengthSubtitle.setText(draftSettings.practice
                    ? "Choose 1, 3 or " + practiceLimit + " practice rounds."
                    : "Choose up to 20 live rounds.");
            int lastVisibleRound = 0;
            for (int i = 0; i < ROUND_OPTIONS.length; i++) {
                boolean visible = !draftSettings.practice || ROUND_OPTIONS[i] <= practiceLimit;
                roundPills[i].setVisibility(visible ? View.VISIBLE : View.GONE);
                if (visible) lastVisibleRound = i;
            }
            for (int i = 0; i < roundPills.length; i++) {
                LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) roundPills[i].getLayoutParams();
                int margin = i < lastVisibleRound ? dp(context, 8) : 0;
                if (params.rightMargin != margin) {
                    params.rightMargin = margin;
                    roundPills[i].setLayoutParams(params);
                }
            }
            updatePills(roundPills, indexOf(ROUND_OPTIONS, draftSettings.rounds), -1);

            updatePills(timePills, indexOf(TIME_OPTIONS, draftSettings.timeLimitSeconds), -1);

            horizonSubtitle.setText(draftSettings.practice
                    ? "Practice explores worldwide locations."
                    : "Nearby asks for location access only when you play.");
            updatePills(modePills, draftSettings.mode == GameMode.WORLD ? 0 : 1,
                    draftSettings.practice ? 1 : -1);

            updatePills(viewPills, draftSettings.panorama ? 1 : 0,
                    draftSettings.practice ? 1 : -1);
        }

        /*
         * Uses a MATCH_PARENT weighted LinearLayout (instead of HorizontalScrollView with
         * WRAP_CONTENT) so every pill row stretches evenly across the full page margin width.
         *
         * Connects to: Settings.show(), Settings.updatePills(), and Ui.button().
         */
        private Button[] choiceRow(LinearLayout page, String[] labels, IndexListener onSelect) {
            LinearLayout options = row(context);
            Button[] buttons = new Button[labels.length];
            for (int index = 0; index < labels.length; index++) {
                final int choice = index;
                Button view = button(context, labels[index], false, View.NO_ID, () -> onSelect.onSelect(choice));
                view.setTextSize(13);
                view.setSingleLine(true);
                view.setGravity(Gravity.CENTER);
                view.setMinWidth(0);
                view.setMinimumWidth(0);
                view.setMinHeight(dp(context, 46));
                view.setMinimumHeight(dp(context, 46));
                view.setPadding(dp(context, 6), dp(context, 8), dp(context, 6), dp(context, 8));
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(context, 46), 1f);
                if (index < labels.length - 1) params.rightMargin = dp(context, 8);
                options.addView(view, params);
                buttons[index] = view;
            }
            add(page, options, 10);
            return buttons;
        }

        private void updatePills(Button[] pills, int selected, int disabledIndex) {
            for (int i = 0; i < pills.length; i++) {
                boolean isSelected = i == selected;

                styleButton(context, pills[i], isSelected);

                pills[i].setSelected(isSelected);
                pills[i].setAlpha(i == disabledIndex ? 0.4f : 1f);
            }
        }

        private TextView section(LinearLayout page, String title, String description) {
            TextView heading = text(context, title, 11, MINT, true);
            heading.setLetterSpacing(.12f);
            add(page, heading, 26);
            TextView subtitle = text(context, description, 12, MUTED, false);
            add(page, subtitle, 8);
            return subtitle;
        }

        /*
         * Saves only non-sensitive GameSettings pill selections into the Activity draft Bundle.
         * Deliberately excludes the Mapillary token and Show-token state so plaintext credentials
         * are never written to Android's unencrypted saved-instance-state Bundle.
         *
         * Connects to: SessionBundleCodec.writeSettings(), saveDraft(), and
         * MainActivity.onSaveInstanceState().
         */
        private void rememberDraft() {
            if (draftSettings == null) return;
            Bundle draft = new Bundle();
            SessionBundleCodec.writeSettings(draft, draftSettings);
            settingsDraft = draft;
        }

        private String[] intLabels(int[] values, String suffix) {
            String[] labels = new String[values.length];
            for (int i = 0; i < values.length; i++) labels[i] = values[i] + suffix;
            return labels;
        }

        private int indexOf(int[] values, int target) {
            for (int i = 0; i < values.length; i++) {
                if (values[i] == target) return i;
            }
            return -1;
        }
    }

    private interface IndexListener {
        void onSelect(int index);
    }

    /** Owns the active round screen, retaining StreetPhotoView and GuessMap across timer ticks. */
    private final class Play {
        private StreetPhotoView photoView;
        private GuessMap mapView;
        private TextView timerText;
        private TextView totalText;
        private TextView roundText;
        private TextView hintText;
        private TextView modeBadge;
        private Button openMapButton;
        private Button submitButton;
        private LinearLayout guessActions;
        private Bundle restoredMapCamera;

        void restoreCamera(Bundle state) { restoredMapCamera = state; }
        Bundle saveCamera() { return mapView == null ? null : mapView.saveCameraState(); }

        void onResume() {
            if (photoView != null) photoView.onResume();
            if (mapView != null) mapView.onResume();
        }

        void onPause() {
            if (photoView != null) photoView.onPause();
            if (mapView != null) mapView.onPause();
        }

        /*
         * Releases OpenGL and osmdroid resources when leaving PLAYING so background threads
         * and tile caches detach cleanly.
         *
         * Connects to: StreetPhotoView.release(), GuessMap.release(), and Screens.release().
         */
        void release() {
            if (photoView != null) { photoView.release(); photoView = null; }
            if (mapView != null) { mapView.release(); mapView = null; }
            timerText = null;
            totalText = null;
            roundText = null;
            hintText = null;
            modeBadge = null;
            openMapButton = null;
            submitButton = null;
            guessActions = null;
        }

        /*
         * Mounts both StreetPhotoView and GuessMap inside one clipped rounded FrameLayout so
         * toggling between photo and map is instant and preserves the map's camera and pin.
         *
         * Connects to: StreetPhotoView, GuessMap, Play.update(), and Screens.render().
         */
        void show(GameState state) {
            LinearLayout page = column(context);
            root.addView(page, new FrameLayout.LayoutParams(-1, -1));

            LinearLayout header = row(context);
            header.setPadding(dp(context, 12), dp(context, 6), dp(context, 12), dp(context, 6));
            header.addView(link(context, "Exit", callbacks::onBack));
            LinearLayout info = column(context);
            roundText = text(context, "", 11, MINT, true);
            roundText.setId(R.id.round_label);
            roundText.setLetterSpacing(.12f);
            totalText = text(context, "", 16, WHITE, true);
            add(info, roundText, 0);
            add(info, totalText, 6);
            header.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
            timerText = centered(context, "", 20, WHITE, true);
            timerText.setId(R.id.round_timer);
            timerText.setPadding(dp(context, 18), dp(context, 12), dp(context, 18), dp(context, 12));
            timerText.setBackground(background(context, PANEL, 24));
            header.addView(timerText);
            add(page, header, 0);

            FrameLayout viewPanel = new FrameLayout(context);
            viewPanel.setBackground(background(context, INK, 24));
            viewPanel.setClipToOutline(true);
            LinearLayout.LayoutParams panelParams = new LinearLayout.LayoutParams(-1, 0, 1);
            panelParams.setMargins(dp(context, 12), dp(context, 8), dp(context, 12), 0);
            page.addView(viewPanel, panelParams);

            photoView = new StreetPhotoView(context);
            photoView.setId(R.id.photo_view);
            viewPanel.addView(photoView, new FrameLayout.LayoutParams(-1, -1));
            photoView.setListener(new StreetPhotoView.Listener() {
                @Override public void onReady(String photoId) { callbacks.onPhotoReady(photoId); }
                @Override public void onError(String photoId, String error) { callbacks.onPhotoError(photoId, error); }
                @Override public void onExpired(String photoId) { callbacks.onPhotoExpired(photoId); }
            });

            mapView = new GuessMap(context);
            mapView.setId(R.id.guess_map);
            mapView.setLocalCenter(state.localCenter);
            mapView.setOnGuessListener(callbacks::onGuess);
            viewPanel.addView(mapView, new FrameLayout.LayoutParams(-1, -1));

            modeBadge = text(context, state.settings.practice
                    ? "PRACTICE · STREET PHOTO"
                    : "LIVE · " + (state.settings.mode == GameMode.LOCAL ? "NEARBY" : "WORLD"), 10, WHITE, true);
            modeBadge.setPadding(dp(context, 12), dp(context, 9), dp(context, 12), dp(context, 9));
            modeBadge.setBackground(background(context, 0xDF172A34, 20));
            FrameLayout.LayoutParams badgeParams = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
            badgeParams.setMargins(dp(context, 14), dp(context, 14), dp(context, 14), 0);
            viewPanel.addView(modeBadge, badgeParams);

            if (restoredMapCamera != null) {
                mapView.restoreCameraState(restoredMapCamera);
                restoredMapCamera = null;
            }

            LinearLayout footer = column(context);
            footer.setPadding(dp(context, 20), dp(context, 14), dp(context, 20), dp(context, 14));
            hintText = centered(context, "", 12, MUTED, false);
            add(footer, hintText, 0);
            openMapButton = button(context, "Open map  →", true, R.id.open_map, callbacks::onToggleMap);
            add(footer, openMapButton, 12);
            guessActions = row(context);
            Button backToPhotoButton = button(context, "Photo", false, View.NO_ID, callbacks::onToggleMap);
            guessActions.addView(backToPhotoButton, new LinearLayout.LayoutParams(dp(context, 84), dp(context, 54)));
            submitButton = button(context, "Lock in guess  →", true, R.id.submit_guess, callbacks::onSubmit);
            LinearLayout.LayoutParams guessParams = new LinearLayout.LayoutParams(0, dp(context, 54), 1);
            guessParams.leftMargin = dp(context, 10);
            guessActions.addView(submitButton, guessParams);
            add(footer, guessActions, 12);
            add(page, footer, 0);

            update(state);
            if (resumed) { photoView.onResume(); mapView.onResume(); }
            photoView.setPhoto(state.photo, state.settings.panorama);
        }

        /*
         * Updates timer text, button enablement, and photo/map visibility in place on every
         * LiveData tick without rebuilding StreetPhotoView or GuessMap.
         *
         * Connects to: Screens.render(), Play.show(), and GuessMap.setGuess().
         */
        void update(GameState state) {
            if (photoView == null || mapView == null) return;
            roundText.setText(String.format(Locale.US, "ROUND %02d / %02d", state.getRoundNumber(), state.settings.rounds));
            totalText.setText(formatNumber(state.getTotalScore()) + " points");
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
    }

    /** Owns the per-round result breakdown (with GuessMap + credits) and final summary screen. */
    private final class Result {
        private GuessMap mapView;

        void onResume() { if (mapView != null) mapView.onResume(); }
        void onPause() { if (mapView != null) mapView.onPause(); }
        void release() { if (mapView != null) { mapView.release(); mapView = null; } }

        /*
         * Displays the scored round on a non-interactive GuessMap along with CC BY-SA
         * contributor attribution links, referencing GeoMath.MAX_SCORE instead of a literal.
         *
         * Connects to: GuessMap, GeoMath.MAX_SCORE, Ui.scrollPage(), credits(), and Screens.render().
         */
        void showRound(GameState state) {
            if (state.results.isEmpty()) { callbacks.onHome(); return; }
            RoundResult round = state.results.get(state.results.size() - 1);
            LinearLayout page = scrollPage(context, root, 20);

            LinearLayout top = row(context);
            top.addView(link(context, "Exit", callbacks::onBack));
            TextView caption = text(context, "ROUND " + state.results.size() + " OF " + state.settings.rounds, 11, MINT, true);
            caption.setGravity(Gravity.END);
            top.addView(caption, new LinearLayout.LayoutParams(0, -2, 1));
            add(page, top, 0);

            mapView = new GuessMap(context);
            mapView.setId(R.id.guess_map);
            mapView.setLocalCenter(state.localCenter);
            mapView.setGuess(round.guess);
            mapView.setAnswer(round.photo.location);
            mapView.setBackground(background(context, PANEL, 24));
            mapView.setClipToOutline(true);
            LinearLayout.LayoutParams mapParams = new LinearLayout.LayoutParams(-1, dp(context, 260));
            mapParams.topMargin = dp(context, 12);
            page.addView(mapView, mapParams);
            if (resumed) mapView.onResume();

            String headline = round.guess == null ? "The world got away this time."
                    : round.score >= 4500 ? "Right on the doorstep."
                    : round.score >= 2500 ? "You found your bearings."
                    : "A little further afield.";
            add(page, centered(context, headline, 22, WHITE, true), 24);
            add(page, centered(context, formatNumber(round.score) + " / " + formatNumber(GeoMath.MAX_SCORE), 42, MINT, true), 14);
            add(page, centered(context, round.distanceKm == null
                    ? "Time's up · no pin placed"
                    : formatDistance(round.distanceKm) + " away" + (round.timedOut ? " · time's up" : ""), 14, MUTED, false), 10);

            credits(page, round.photo);
            add(page, button(context, state.results.size() == state.settings.rounds
                    ? "See expedition results  →" : "Next street  →", true, R.id.next_round, callbacks::onNextRound), 24);
            add(page, centered(context, "EXPEDITION TOTAL  " + formatNumber(state.getTotalScore()), 11, MUTED, false), 18);
        }

        /*
         * Renders the final expedition score, personal best, and per-round scorecards with
         * progress bars scaled to GeoMath.MAX_SCORE.
         *
         * Connects to: GeoMath.MAX_SCORE, Ui.scrollPage(), Screens.render(), and Callbacks.
         */
        void showFinal(GameState state) {
            LinearLayout page = scrollPage(context, root, 24);
            add(page, centered(context, "✦", 62, MINT, false), 20);
            TextView label = centered(context, "EXPEDITION COMPLETE", 11, MINT, true);
            label.setLetterSpacing(.16f);
            add(page, label, 22);
            add(page, centered(context, "A world well explored.", 27, WHITE, true), 14);
            TextView score = centered(context, formatNumber(state.getTotalScore()), 54, WHITE, true);
            score.setId(R.id.final_score);
            add(page, score, 16);
            add(page, centered(context, "of " + formatNumber(state.settings.rounds * GeoMath.MAX_SCORE) + " possible points", 14, MUTED, false), 8);
            add(page, centered(context, "PERSONAL BEST  " + formatNumber(state.bestScore), 12, MINT, true), 18);

            for (int index = 0; index < state.results.size(); index++) {
                RoundResult round = state.results.get(index);
                LinearLayout card = column(context);
                card.setPadding(dp(context, 16), dp(context, 16), dp(context, 16), dp(context, 16));
                card.setBackground(background(context, INK, 18));
                add(card, text(context, String.format(Locale.US, "%02d   %s", index + 1,
                        round.photo.isPractice ? round.photo.title : "Street " + (index + 1)), 14, WHITE, true), 0);
                add(card, text(context, (round.distanceKm == null ? "No guess" : formatDistance(round.distanceKm))
                        + "      " + formatNumber(round.score) + " pts", 13, MUTED, false), 10);
                ProgressBar bar = new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
                bar.setMax(GeoMath.MAX_SCORE);
                bar.setProgress(round.score);
                bar.setProgressTintList(ColorStateList.valueOf(MINT));
                add(card, bar, 12);
                add(page, card, 12);
            }

            add(page, button(context, "Another expedition  →", true, R.id.play_again, callbacks::onStartGame), 24);
            Button homeBtn = link(context, "Back to home", callbacks::onHome);
            homeBtn.setId(R.id.back_home);
            add(page, homeBtn, 8);
        }

        private void credits(LinearLayout page, StreetPhoto photo) {
            add(page, centered(context, photo.isPractice
                            ? photo.title
                            : String.format(Locale.US, "%.4f°, %.4f° · Mapillary", photo.location.latitude, photo.location.longitude),
                    13, WHITE, false), 22);
            add(page, centered(context, "Photo by " + photo.creator, 12, MUTED, false), 8);
            LinearLayout links = row(context);
            links.setGravity(Gravity.CENTER);
            links.addView(link(context, "Original photo ↗", () -> callbacks.onOpenUrl(photo.sourceUrl)));
            links.addView(link(context, photo.licenseName, () -> callbacks.onOpenUrl(photo.licenseUrl)));
            add(page, links, 4);
            if (!photo.attributionNote.isEmpty()) add(page, centered(context, photo.attributionNote, 10, MUTED, false), 6);
        }
    }
}