package com.pindrop.ui.components;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.Gravity;
import android.view.TextureView;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import com.pindrop.data.StreetPhoto;
import com.pindrop.ui.Ui;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Flat and genuine spherical photos, including retry and a bounded renderer fallback. */
public final class StreetPhotoView extends FrameLayout {
    public interface Listener {
        void onReady(String photoId);
        void onError(String photoId, String message);
    }

    private static final ExecutorService IMAGES = Executors.newFixedThreadPool(2);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final FrameLayout content;
    private final TextView hint;
    private final LinearLayout loading;
    private final LinearLayout errorPanel;
    private final TextView errorText;
    private final Button flatFallbackButton;
    private final LinearLayout zoomControls;
    private Future<?> loadFuture;
    private StreetPhoto photo;
    private Bitmap loadedBitmap;
    private Listener listener;
    private PanoramaTextureView panorama;
    private ZoomablePhotoView flat;
    private boolean panoramaEnabled;
    private boolean flatFallback;
    private boolean ready;
    private boolean released;
    private boolean resumed = true;
    private long generation;
    private int watchdogActiveMs;

    private final Runnable watchdog = new Runnable() {
        @Override public void run() {
            if (released || ready || panorama == null) return;
            if (resumed && isShown()) watchdogActiveMs += 250;
            if (watchdogActiveMs >= 8000) {
                panorama.release();
                showError("360° rendering isn’t available on this device. You can view this photo flat.", true);
            } else main.postDelayed(this, 250);
        }
    };

    public StreetPhotoView(Context context) {
        super(context);
        setBackgroundColor(0xFF101E29);
        setClipChildren(true);
        content = new FrameLayout(context);
        addView(content, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        hint = Ui.label(context, "Drag to explore · pinch to zoom", 11, 0xFFFFFFFF);
        hint.setPadding(dp(12), dp(7), dp(12), dp(7));
        hint.setBackground(Ui.background(context, 0x99000000, 20));
        LayoutParams hintParams = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        hintParams.bottomMargin = dp(10);
        addView(hint, hintParams);
        hint.setVisibility(GONE);

        zoomControls = new LinearLayout(context);
        zoomControls.setOrientation(LinearLayout.HORIZONTAL);

        Button minus = Ui.compactButton(context, "−", "Zoom photo out");
        minus.setOnClickListener(v -> zoomBy(1 / 1.5f));
        zoomControls.addView(minus, new LinearLayout.LayoutParams(dp(48), dp(48)));

        Button plus = Ui.compactButton(context, "+", "Zoom photo in");
        plus.setOnClickListener(v -> zoomBy(1.5f));
        zoomControls.addView(plus, new LinearLayout.LayoutParams(dp(48), dp(48)));

        Button reset = Ui.compactButton(context, "Reset", "Reset photo zoom");
        reset.setOnClickListener(v -> resetZoom());
        zoomControls.addView(reset);

        LayoutParams zoomParams = new LayoutParams(LayoutParams.WRAP_CONTENT, dp(48), Gravity.TOP | Gravity.END);
        zoomParams.setMargins(dp(8), dp(8), dp(8), 0);
        addView(zoomControls, zoomParams);
        zoomControls.setVisibility(GONE);

        loading = new LinearLayout(context);
        loading.setOrientation(LinearLayout.VERTICAL);
        loading.setGravity(Gravity.CENTER);
        loading.addView(new ProgressBar(context), new LinearLayout.LayoutParams(dp(44), dp(44)));

        TextView loadingText = Ui.label(context, "Developing your next view…", 13, 0xFFFFFFFF);
        LinearLayout.LayoutParams loadingTextParams = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        loadingTextParams.topMargin = dp(14);
        loading.addView(loadingText, loadingTextParams);
        addView(loading, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        loading.setVisibility(GONE);

        errorPanel = new LinearLayout(context);
        errorPanel.setOrientation(LinearLayout.VERTICAL);
        errorPanel.setGravity(Gravity.CENTER);
        errorPanel.setPadding(dp(24), dp(24), dp(24), dp(24));
        errorPanel.setBackground(Ui.background(context, 0xF5101E29, 16));
        errorText = Ui.label(context, "", 14, 0xFFFFFFFF);
        errorPanel.addView(errorText);


        Button retry = Ui.compactButton(context, "Retry photo", "Retry photo");
        retry.setOnClickListener(v -> beginLoad());
        LinearLayout.LayoutParams retryParams = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(48));
        retryParams.topMargin = dp(14);

        errorPanel.addView(retry, retryParams);
        flatFallbackButton = Ui.compactButton(context, "View flat photo", "View flat photo instead of 360 degrees");
        flatFallbackButton.setOnClickListener(v -> { flatFallback = true; showFlat(generation); });


        LinearLayout.LayoutParams fallbackParams = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(48));
        fallbackParams.topMargin = dp(10);

        errorPanel.addView(flatFallbackButton, fallbackParams);

        LayoutParams errorParams = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        errorParams.setMargins(dp(20), 0, dp(20), 0);
        addView(errorPanel, errorParams);

        errorPanel.setVisibility(GONE);
    }

    public void setListener(Listener listener) { this.listener = listener; }

    /** A timer refresh can call this safely; the same photo never restarts its loader or camera. */
    public void setPhoto(StreetPhoto nextPhoto, boolean enablePanorama) {
        if (released || nextPhoto == null) return;
        if (photo != null && photo.id.equals(nextPhoto.id) && panoramaEnabled == enablePanorama) return;
        photo = nextPhoto;
        panoramaEnabled = enablePanorama;
        flatFallback = false;
        beginLoad();
    }

    public TextureView getPanoramaTextureView() { return panorama; }
    public void onResume() { resumed = true; if (panorama != null) panorama.onResume(); }
    public void onPause() { resumed = false; if (panorama != null) panorama.onPause(); }

    public void release() {
        if (released) return;
        released = true;
        generation++;

        if (loadFuture != null) loadFuture.cancel(true);
        main.removeCallbacks(watchdog);

        if (panorama != null) panorama.release();

        listener = null;
        loadedBitmap = null;
        content.removeAllViews();
    }

    private void beginLoad() {
        if (photo == null || released) return;
        if (loadFuture != null) loadFuture.cancel(true);
        final long request = ++generation;
        final String url = photo.imageUrl;


        ready = false;
        loadedBitmap = null;
        clearRenderer();
        hint.setVisibility(GONE);
        zoomControls.setVisibility(GONE);
        errorPanel.setVisibility(GONE);
        loading.setVisibility(VISIBLE);
        Context application = getContext().getApplicationContext();
        loadFuture = IMAGES.submit(() -> {
            try {
                Bitmap bitmap = PhotoBitmapLoader.load(application, url);
                main.post(() -> {
                    if (!isCurrent(request)) return;
                    loadedBitmap = bitmap;
                    loading.setVisibility(GONE);
                    if (panoramaEnabled && photo.isPanorama && !flatFallback) showPanorama(request);
                    else showFlat(request);
                });
            } catch (OutOfMemoryError ignored) {
                main.post(() -> {
                    if (isCurrent(request)) showError("This photo couldn’t fit in memory. Close other apps and retry the photo.", false);
                });
            } catch (Exception ignored) {
                if (!Thread.currentThread().isInterrupted()) main.post(() -> {
                    if (isCurrent(request)) showError("The street photo couldn’t load. Check your connection and try again.", false);
                });
            }
        });
    }

    /*
     * Starts the flat photo view at 0.01f alpha (nearly invisible, yet > 0f so Android still
     * executes onDraw() to fire firstDraw) before emitReady() fades it smoothly to 1f.
     *
     * Connects to: ZoomablePhotoView, emitReady(), clearRenderer(), and beginLoad().
     */
    private void showFlat(long request) {
        if (!isCurrent(request) || loadedBitmap == null) return;
        clearRenderer();
        errorPanel.setVisibility(GONE);
        loading.setVisibility(GONE);
        flat = new ZoomablePhotoView(getContext(), loadedBitmap, () -> emitReady(request));
        flat.setAlpha(0.01f);
        content.addView(flat, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        hint.setText("Drag to explore · pinch to zoom");
        hint.setVisibility(VISIBLE);
        zoomControls.setVisibility(VISIBLE);
    }

    /*
     * Starts the 360° TextureView at 0.01f alpha so the first OpenGL frame fades in smoothly
     * in emitReady(), while keeping the '+' / '−' / 'Reset' zoom controls visible.
     *
     * Connects to: PanoramaTextureView, emitReady(), showError(), and watchdog.
     */
    private void showPanorama(long request) {
        clearRenderer();

        panorama = new PanoramaTextureView(getContext(), loadedBitmap, photo.computedRotation,
                () -> emitReady(request),
                () -> { if (isCurrent(request)) showError("360° rendering isn’t available on this device. You can view this photo flat.", true); });

        panorama.setAlpha(0.01f);
        content.addView(panorama, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        if (resumed) panorama.onResume();
        hint.setText("360° · drag to look · pinch to zoom");
        hint.setVisibility(VISIBLE);
        zoomControls.setVisibility(VISIBLE);
        watchdogActiveMs = 0;
        main.postDelayed(watchdog, 250);
    }

    /*
     * Fades the active renderer from 0.01f to 1f over 180 ms once pixels are confirmed drawn,
     * stops the 360° watchdog, and notifies GameViewModel to start the round timer.
     *
     * Connects to: showFlat(), showPanorama(), and GameViewModel.photoReady().
     */
    private void emitReady(long request) {
        if (!isCurrent(request) || ready) return;
        ready = true;
        main.removeCallbacks(watchdog);
        errorPanel.setVisibility(GONE);
        View active = flat != null ? flat : panorama;
        if (active != null) active.animate().alpha(1f).setDuration(180).start();
        if (listener != null) listener.onReady(photo.id);
    }

    private void showError(String message, boolean canUseFlat) {
        if (released || photo == null) return;
        ready = false;
        main.removeCallbacks(watchdog);
        loading.setVisibility(GONE);
        hint.setVisibility(GONE);
        zoomControls.setVisibility(GONE);
        errorText.setText(message);
        flatFallbackButton.setVisibility(canUseFlat && loadedBitmap != null ? VISIBLE : GONE);
        errorPanel.setVisibility(VISIBLE);
        if (listener != null) listener.onError(photo.id, message);
    }

    /*
     * Routes button-driven zoom to whichever renderer is currently mounted instead of repeating
     * null checks in each button listener.
     *
     * Connects to: ZoomablePhotoView.zoomBy(), PanoramaTextureView.zoomBy(), and the
     * '+' / '−' buttons in StreetPhotoView's constructor.
     */
    private void zoomBy(float factor) {
        if (flat != null) flat.zoomBy(factor);
        else if (panorama != null) panorama.zoomBy(factor);
    }

    /*
     * Routes the Reset button to whichever renderer is active so both flat and 360° views
     * return to their default zoom/FOV.
     *
     * Connects to: ZoomablePhotoView.resetZoom(), PanoramaTextureView.resetZoom(), and the
     * 'Reset' button in StreetPhotoView's constructor.
     */
    private void resetZoom() {
        if (flat != null) flat.resetZoom();
        else if (panorama != null) panorama.resetZoom();
    }

    /*
     * Cancels any running fade-in animation and tears down the active renderer before
     * mounting a new photo or releasing the view.
     *
     * Connects to: PanoramaTextureView.release(), beginLoad(), showFlat(), showPanorama(),
     * and release().
     */
    private void clearRenderer() {
        main.removeCallbacks(watchdog);
        if (flat != null) { flat.animate().cancel(); flat = null; }
        if (panorama != null) { panorama.animate().cancel(); panorama.release(); panorama = null; }
        content.removeAllViews();
    }
    private boolean isCurrent(long request) { return !released && request == generation && photo != null; }
    private int dp(float value) { return Ui.dp(getContext(), value); }
}
