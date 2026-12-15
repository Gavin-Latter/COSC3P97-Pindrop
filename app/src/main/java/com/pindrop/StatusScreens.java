package com.pindrop;

import static com.pindrop.ui.Ui.*;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;

/** Stateless builders for the loading/locating and error screens. */
final class StatusScreens {
    interface ErrorCallbacks {
        void onRetry();
        void onOpenSettings();
        void onHome();
    }

    private StatusScreens() { }

    /*
     * Displays a centered progress spinner for both GPS locating and street-photo fetching
     * with an escape hatch back to Home.
     *
     * Connects to: MainActivity.render() and GameViewModel.home().
     */
    static void showLoading(Context context, FrameLayout root, GameState state, Runnable onHome) {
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
        add(page, link(context, "Back to home", onHome), 24);
    }

    /*
     * Displays player-safe error copy with Retry, Open settings, and Back to home actions.
     *
     * Connects to: Ui.scrollPage(), MainActivity.render(), and StatusScreens.ErrorCallbacks.
     */
    static void showError(Context context, FrameLayout root, GameState state, ErrorCallbacks callbacks) {
        LinearLayout page = scrollPage(context, root, 28);
        add(page, text(context, "A SMALL DETOUR", 11, MINT, true), 90);
        add(page, text(context, "Let's find our way back.", 30, WHITE, true), 18);
        add(page, text(context, state.error == null
                ? "Something interrupted this expedition." : state.error, 15, MUTED, false), 22);
        add(page, button(context, "Try again", true, View.NO_ID, callbacks::onRetry), 30);
        add(page, button(context, "Open settings", false, R.id.open_settings, callbacks::onOpenSettings), 12);
        add(page, link(context, "Back to home", callbacks::onHome), 10);
    }
}