package com.pindrop;

import static com.pindrop.ui.Ui.*;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import com.pindrop.data.RoundResult;
import com.pindrop.data.StreetPhoto;
import com.pindrop.ui.components.GuessMap;
import java.util.Locale;

/** Owns the per-round result breakdown (with GuessMap + credits) and final summary screen. */
final class ResultScreen {
    interface Callbacks {
        void onExit();
        void onNextRound();
        void onPlayAgain();
        void onHome();
        void onOpenUrl(String url);
    }

    private final Context context;
    private final FrameLayout root;
    private final Callbacks callbacks;
    private GuessMap mapView;
    private boolean resumed;

    ResultScreen(Context context, FrameLayout root, Callbacks callbacks) {
        this.context = context;
        this.root = root;
        this.callbacks = callbacks;
    }

    void onResume() {
        resumed = true;
        if (mapView != null) mapView.onResume();
    }

    void onPause() {
        resumed = false;
        if (mapView != null) mapView.onPause();
    }

    void release() {
        if (mapView != null) { mapView.release(); mapView = null; }
    }

    /*
     * Displays the scored round on a non-interactive GuessMap (which renders the color-coded
     * Mint/Coral legend) along with CC BY-SA contributor attribution links.
     *
     * Connects to: GuessMap, Ui.scrollPage(), credits(), MainActivity.render(), and Callbacks.
     */
    void showRound(GameState state) {
        if (state.results.isEmpty()) { callbacks.onHome(); return; }
        RoundResult result = state.results.get(state.results.size() - 1);
        LinearLayout page = scrollPage(context, root, 20);

        LinearLayout top = row(context);
        top.addView(link(context, "Exit", callbacks::onExit));
        TextView caption = text(context, "ROUND " + state.results.size() + " OF " + state.settings.rounds, 11, MINT, true);
        caption.setGravity(Gravity.END);
        top.addView(caption, new LinearLayout.LayoutParams(0, -2, 1));
        add(page, top, 0);

        mapView = new GuessMap(context);
        mapView.setId(R.id.guess_map);
        mapView.setLocalCenter(state.localCenter);
        mapView.setGuess(result.guess);
        mapView.setAnswer(result.photo.location);
        mapView.setBackground(background(context, PANEL, 24));
        mapView.setClipToOutline(true);
        LinearLayout.LayoutParams mapParams = new LinearLayout.LayoutParams(-1, dp(context, 260));
        mapParams.topMargin = dp(context, 12);
        page.addView(mapView, mapParams);
        if (resumed) mapView.onResume();

        String headline = result.guess == null ? "The world got away this time."
                : result.score >= 4500 ? "Right on the doorstep."
                : result.score >= 2500 ? "You found your bearings."
                : "A little further afield.";
        add(page, centered(context, headline, 22, WHITE, true), 24);
        add(page, centered(context, formatNumber(result.score) + " / 5,000", 42, MINT, true), 14);
        add(page, centered(context, result.distanceKm == null
                ? "Time's up · no pin placed"
                : formatDistance(result.distanceKm) + " away" + (result.timedOut ? " · time's up" : ""), 14, MUTED, false), 10);

        credits(page, result.photo);
        add(page, button(context, state.results.size() == state.settings.rounds
                ? "See expedition results  →" : "Next street  →", true, R.id.next_round, callbacks::onNextRound), 24);
        add(page, centered(context, "EXPEDITION TOTAL  " + formatNumber(state.getTotalScore()), 11, MUTED, false), 18);
    }

    /*
     * Renders the final expedition score, personal best, and per-round score cards with
     * horizontal progress bars.
     *
     * Connects to: Ui.scrollPage(), MainActivity.render(), and ResultScreen.Callbacks.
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
        add(page, centered(context, "of " + formatNumber(state.settings.rounds * 5000) + " possible points", 14, MUTED, false), 8);
        add(page, centered(context, "PERSONAL BEST  " + formatNumber(state.bestScore), 12, MINT, true), 18);

        for (int index = 0; index < state.results.size(); index++) {
            RoundResult result = state.results.get(index);
            LinearLayout card = column(context);
            card.setPadding(dp(context, 16), dp(context, 16), dp(context, 16), dp(context, 16));
            card.setBackground(background(context, INK, 18));
            add(card, text(context, String.format(Locale.US, "%02d   %s", index + 1,
                    result.photo.isPractice ? result.photo.title : "Street " + (index + 1)), 14, WHITE, true), 0);
            add(card, text(context, (result.distanceKm == null ? "No guess" : formatDistance(result.distanceKm))
                    + "      " + formatNumber(result.score) + " pts", 13, MUTED, false), 10);
            ProgressBar bar = new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
            bar.setMax(5000);
            bar.setProgress(result.score);
            bar.setProgressTintList(ColorStateList.valueOf(MINT));
            add(card, bar, 12);
            add(page, card, 12);
        }

        add(page, button(context, "Another expedition  →", true, R.id.play_again, callbacks::onPlayAgain), 24);
        Button home = link(context, "Back to home", callbacks::onHome);
        home.setId(R.id.back_home);
        add(page, home, 8);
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