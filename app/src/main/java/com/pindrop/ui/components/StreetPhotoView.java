package com.pindrop.ui.components;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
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

        default void onExpired(String photoId) { }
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
    private PhotoRenderer activeRenderer;
    private boolean panoramaEnabled;
    private boolean flatFallback;
    private boolean ready;
    private boolean released;
    private boolean resumed = true;
    private long generation;
    private int watchdogActiveMs;
    private String lastExpiredUrl;

    private final Runnable watchdog = new Runnable() {
        @Override public void run() {
            if (released || ready || !(activeRenderer instanceof PanoramaTextureView)) return;
            if (resumed && isShown()) watchdogActiveMs += 250;
            if (watchdogActiveMs >= 8000) {
                activeRenderer.release();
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
        hint.setPadding(Ui.dp(context, 12), Ui.dp(context, 7), Ui.dp(context, 12), Ui.dp(context, 7));
        hint.setBackground(Ui.background(context, 0x99000000, 20));
        LayoutParams hintParams = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        hintParams.bottomMargin = Ui.dp(context, 10);
        addView(hint, hintParams);
        hint.setVisibility(GONE);

        zoomControls = new LinearLayout(context);
        zoomControls.setOrientation(LinearLayout.HORIZONTAL);

        Button minus = Ui.compactButton(context, "−", "Zoom photo out");
        minus.setOnClickListener(v -> { if (activeRenderer != null) activeRenderer.zoomBy(1 / 1.5f); });
        zoomControls.addView(minus, new LinearLayout.LayoutParams(Ui.dp(context, 48), Ui.dp(context, 48)));

        Button plus = Ui.compactButton(context, "+", "Zoom photo in");
        plus.setOnClickListener(v -> { if (activeRenderer != null) activeRenderer.zoomBy(1.5f); });
        zoomControls.addView(plus, new LinearLayout.LayoutParams(Ui.dp(context, 48), Ui.dp(context, 48)));

        Button reset = Ui.compactButton(context, "Reset", "Reset photo zoom");
        reset.setOnClickListener(v -> { if (activeRenderer != null) activeRenderer.resetZoom(); });
        zoomControls.addView(reset);

        LayoutParams zoomParams = new LayoutParams(LayoutParams.WRAP_CONTENT, Ui.dp(context, 48), Gravity.TOP | Gravity.END);
        zoomParams.setMargins(Ui.dp(context, 8), Ui.dp(context, 8), Ui.dp(context, 8), 0);
        addView(zoomControls, zoomParams);
        zoomControls.setVisibility(GONE);

        loading = new LinearLayout(context);
        loading.setOrientation(LinearLayout.VERTICAL);
        loading.setGravity(Gravity.CENTER);
        loading.addView(new ProgressBar(context), new LinearLayout.LayoutParams(Ui.dp(context, 44), Ui.dp(context, 44)));

        TextView loadingText = Ui.label(context, "Developing your next view…", 13, 0xFFFFFFFF);
        LinearLayout.LayoutParams loadingTextParams = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        loadingTextParams.topMargin = Ui.dp(context, 14);
        loading.addView(loadingText, loadingTextParams);
        addView(loading, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        loading.setVisibility(GONE);

        errorPanel = new LinearLayout(context);
        errorPanel.setOrientation(LinearLayout.VERTICAL);
        errorPanel.setGravity(Gravity.CENTER);
        errorPanel.setPadding(Ui.dp(context, 24), Ui.dp(context, 24), Ui.dp(context, 24), Ui.dp(context, 24));
        errorPanel.setBackground(Ui.background(context, 0xF5101E29, 16));
        errorText = Ui.label(context, "", 14, 0xFFFFFFFF);
        errorPanel.addView(errorText);

        Button retry = Ui.compactButton(context, "Retry photo", "Retry photo");
        retry.setOnClickListener(v -> beginLoad());
        LinearLayout.LayoutParams retryParams = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, Ui.dp(context, 48));
        retryParams.topMargin = Ui.dp(context, 14);
        errorPanel.addView(retry, retryParams);

        flatFallbackButton = Ui.compactButton(context, "View flat photo", "View flat photo instead of 360 degrees");
        flatFallbackButton.setOnClickListener(v -> { flatFallback = true; showFlat(generation); });
        LinearLayout.LayoutParams fallbackParams = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, Ui.dp(context, 48));
        fallbackParams.topMargin = Ui.dp(context, 10);
        errorPanel.addView(flatFallbackButton, fallbackParams);

        LayoutParams errorParams = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        errorParams.setMargins(Ui.dp(context, 20), 0, Ui.dp(context, 20), 0);
        addView(errorPanel, errorParams);
        errorPanel.setVisibility(GONE);
    }

    public void setListener(Listener listener) { this.listener = listener; }

    /** A timer refresh can call this safely; the same photo never restarts its loader or camera. */
    /*
     * Ignores redundant timer-tick calls for the same photo and URL, while still reloading
     * when GameViewModel replaces an expired imageUrl for the same photo ID.
     *
     * Connects to: beginLoad(), Screens.Play, and GameViewModel.refreshPhotoUrl().
     */
    public void setPhoto(StreetPhoto nextPhoto, boolean enablePanorama) {
        if (released || nextPhoto == null) return;
        if (photo != null && photo.id.equals(nextPhoto.id)
                && photo.imageUrl.equals(nextPhoto.imageUrl)
                && panoramaEnabled == enablePanorama) return;
        photo = nextPhoto;
        panoramaEnabled = enablePanorama;
        flatFallback = false;
        beginLoad();
    }

    public TextureView getPanoramaTextureView() {
        return activeRenderer instanceof TextureView ? (TextureView) activeRenderer : null;
    }

    public void onResume() { resumed = true; if (activeRenderer != null) activeRenderer.onResume(); }
    public void onPause() { resumed = false; if (activeRenderer != null) activeRenderer.onPause(); }

    public void release() {
        if (released) return;
        released = true;
        generation++;
        if (loadFuture != null) loadFuture.cancel(true);
        clearRenderer();
        listener = null;
        loadedBitmap = null;
    }

    private void beginLoad() {
        if (photo == null || released) return;
        if (loadFuture != null) loadFuture.cancel(true);
        final long request = ++generation;
        final String url = photo.imageUrl;
        final int maxSide = photo.isPanorama ? PhotoBitmapLoader.PANORAMA_MAX_SIDE : PhotoBitmapLoader.FLAT_MAX_SIDE;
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
                Bitmap bitmap = PhotoBitmapLoader.load(application, url, maxSide);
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

            } catch (PhotoBitmapLoader.HttpStatusException http) {
                if (!Thread.currentThread().isInterrupted()) main.post(() -> {
                    if (!isCurrent(request)) return;
                    boolean expired = (http.statusCode == 403 || http.statusCode == 410)
                            && !photo.isPractice && listener != null && !url.equals(lastExpiredUrl);
                    if (expired) {
                        lastExpiredUrl = url;
                        listener.onExpired(photo.id);
                    } else {
                        showError("The street photo couldn’t load. Check your connection and try again.", false);
                    }
                });
            } catch (Exception ignored) {
                if (!Thread.currentThread().isInterrupted()) main.post(() -> {
                    if (isCurrent(request)) showError("The street photo couldn’t load. Check your connection and try again.", false);
                });
            }
        });
    }

    /*
     * Mounts either ZoomablePhotoView or PanoramaTextureView through the shared PhotoRenderer
     * contract at 0.01f alpha (nearly invisible, yet > 0f so Android still draws the first
     * frame) before emitReady() fades it smoothly to 1f.
     *
     * Connects to: PhotoRenderer, showFlat(), showPanorama(), and emitReady().
     */
    private void mountRenderer(PhotoRenderer renderer, String hintText) {
        clearRenderer();
        errorPanel.setVisibility(GONE);
        loading.setVisibility(GONE);
        activeRenderer = renderer;
        renderer.asView().setAlpha(0.01f);
        content.addView(renderer.asView(), new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        if (resumed) renderer.onResume();
        hint.setText(hintText);
        hint.setVisibility(VISIBLE);
        zoomControls.setVisibility(VISIBLE);
    }

    private void showFlat(long request) {
        if (!isCurrent(request) || loadedBitmap == null) return;
        mountRenderer(new ZoomablePhotoView(getContext(), loadedBitmap, () -> emitReady(request)),
                "Drag to explore · pinch to zoom");
    }

    private void showPanorama(long request) {
        mountRenderer(new PanoramaTextureView(getContext(), loadedBitmap, photo.computedRotation,
                        () -> emitReady(request),
                        () -> { if (isCurrent(request)) showError("360° rendering isn’t available on this device. You can view this photo flat.", true); }),
                "360° · drag to look · pinch to zoom");
        watchdogActiveMs = 0;
        main.postDelayed(watchdog, 250);
    }

    /*
     * Fades the active renderer from 0.01f to 1f over 180 ms once pixels are confirmed drawn,
     * stops the 360° watchdog, and notifies GameViewModel to start the round timer.
     *
     * Connects to: mountRenderer(), and GameViewModel.photoReady().
     */
    private void emitReady(long request) {
        if (!isCurrent(request) || ready) return;
        ready = true;
        main.removeCallbacks(watchdog);
        errorPanel.setVisibility(GONE);
        if (activeRenderer != null) activeRenderer.asView().animate().alpha(1f).setDuration(180).start();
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
     * Cancels any running fade-in animation and releases the active PhotoRenderer in one
     * place before mounting a new photo or releasing the view.
     *
     * Connects to: PhotoRenderer.release(), beginLoad(), mountRenderer(), and release().
     */
    private void clearRenderer() {
        main.removeCallbacks(watchdog);
        if (activeRenderer != null) {
            activeRenderer.asView().animate().cancel();
            activeRenderer.release();
            activeRenderer = null;
        }
        content.removeAllViews();
    }

    private boolean isCurrent(long request) { return !released && request == generation && photo != null; }
}