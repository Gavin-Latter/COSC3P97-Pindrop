package com.pindrop;

import static com.pindrop.ui.Ui.*;

import android.content.Context;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.pindrop.data.GameMode;
import com.pindrop.data.GeoPoint;
import com.pindrop.ui.components.GuessMap;
import com.pindrop.ui.components.StreetPhotoView;
import java.util.Locale;

/** Owns the active round screen, retaining StreetPhotoView and GuessMap across timer ticks. */
final class PlayScreen {
    interface Callbacks {
        void onExit();
        void onPhotoReady(String photoId);
        void onPhotoError(String photoId, String error);
        void onGuess(GeoPoint point);
        void onToggleMap();
        void onSubmit();
    }

    private final Context context;
    private final FrameLayout root;
    private final Callbacks callbacks;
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
    private boolean resumed;

    PlayScreen(Context context, FrameLayout root, Callbacks callbacks) {
        this.context = context;
        this.root = root;
        this.callbacks = callbacks;
    }

    void restoreCamera(Bundle state) {
        restoredMapCamera = state;
    }

    Bundle saveCamera() {
        return mapView == null ? null : mapView.saveCameraState();
    }

    void onResume() {
        resumed = true;
        if (photoView != null) photoView.onResume();
        if (mapView != null) mapView.onResume();
    }

    void onPause() {
        resumed = false;
        if (photoView != null) photoView.onPause();
        if (mapView != null) mapView.onPause();
    }

    /*
     * Releases OpenGL and osmdroid resources when leaving PLAYING so background threads and
     * tile caches detach cleanly.
     *
     * Connects to: StreetPhotoView.release(), GuessMap.release(), and MainActivity.releaseViews().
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
     * toggling between photo and map is instant and preserves the map's camera and pin state.
     *
     * Connects to: StreetPhotoView, GuessMap, PlayScreen.update(), MainActivity.render(),
     * and PlayScreen.Callbacks.
     */
    void show(GameState state) {
        LinearLayout page = column(context);
        root.addView(page, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout header = row(context);
        header.setPadding(dp(context, 12), dp(context, 6), dp(context, 12), dp(context, 6));
        header.addView(link(context, "Exit", callbacks::onExit));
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
     * Connects to: MainActivity.render(), PlayScreen.show(), and GuessMap.setGuess().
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