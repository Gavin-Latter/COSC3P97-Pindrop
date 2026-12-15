package com.pindrop;

import static com.pindrop.ui.Ui.*;

import android.content.Context;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.pindrop.data.GameMode;
import com.pindrop.ui.GlobeView;

/** Builds and updates the Home screen in place so mode toggles never flash or reset scroll. */
final class HomeScreen {
    interface Callbacks {
        void onOpenSettings();
        void onSelectMode(GameMode mode);
        void onStartGame();
    }

    private final Context context;
    private final FrameLayout root;
    private final Callbacks callbacks;
    private Button worldButton;
    private Button localButton;
    private Button playButton;
    private TextView descriptionText;

    HomeScreen(Context context, FrameLayout root, Callbacks callbacks) {
        this.context = context;
        this.root = root;
        this.callbacks = callbacks;
    }

    boolean isMounted() {
        return worldButton != null;
    }

    void clear() {
        worldButton = null;
        localButton = null;
        playButton = null;
        descriptionText = null;
    }

    /*
     * Builds the Home layout with a clickable summary stats card (opening Settings) and a
     * shared stickyFooter() CTA bar, then delegates mode-dependent styling to update().
     *
     * Connects to: GlobeView, Ui.scrollPage(), Ui.stickyFooter(), HomeScreen.update(),
     * MainActivity.render(), and HomeScreen.Callbacks.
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
        Button settings = link(context, "Settings", callbacks::onOpenSettings);
        settings.setId(R.id.open_settings);
        header.addView(settings);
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

        LinearLayout footer = column(context);
        footer.setPadding(dp(context, 24), dp(context, 12), dp(context, 24), dp(context, 12));
        playButton = button(context, "", true, R.id.start_game, callbacks::onStartGame);
        add(footer, playButton, 0);
        add(footer, centered(context, state.bestScore > 0
                ? "PERSONAL BEST  " + formatNumber(state.bestScore) + " pts"
                : "No passport needed. Just a little curiosity.", 11, MUTED, false), 12);
        stickyFooter(context, root, page, 24, footer);

        update(state);
    }

    /*
     * Updates the mode buttons, description, and CTA text in place instead of rebuilding the
     * ScrollView, eliminating the 1-frame scroll-to-top flash when toggling Worldwide/Nearby.
     *
     * Connects to: MainActivity.render(), HomeScreen.show(), and GameViewModel.setMode().
     */
    void update(GameState state) {
        if (worldButton == null) return;
        styleButton(worldButton, state.settings.mode == GameMode.WORLD);
        styleButton(localButton, state.settings.mode == GameMode.LOCAL);
        descriptionText.setText(state.settings.mode == GameMode.LOCAL
                ? "Find new corners of your neighborhood. Uses your location and live Mapillary photos."
                : state.settings.practice
                ? "PRACTICE · 5 bundled street photos. No token needed; map tiles use the internet."
                : "LIVE EXPLORATION · Fresh street photos from around the world, powered by Mapillary.");
        playButton.setText(!state.settings.practice && !state.hasToken
                ? "Set up live play  →" : "Let’s explore  →");
    }

    private void styleButton(Button view, boolean primary) {
        view.setTextColor(primary ? DEEP : WHITE);
        view.setBackground(ripple(primary ? background(context, MINT, 20) : border(context, PANEL, MUTED)));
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