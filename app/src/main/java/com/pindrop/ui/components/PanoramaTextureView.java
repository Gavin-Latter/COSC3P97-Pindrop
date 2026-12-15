package com.pindrop.ui.components;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.MotionEvent;
import android.view.TextureView;
import android.view.View;

import com.pindrop.data.GeoMath;

import java.util.concurrent.atomic.AtomicBoolean;

/** A genuine equirectangular camera projected locally, compatible with clipped Android 6 views. */
final class PanoramaTextureView extends TextureView implements TextureView.SurfaceTextureListener, PhotoRenderer {
    private static final float MIN_FOV = 35f;
    private static final float MAX_FOV = 100f;
    private static final float MAX_PITCH = 85f;

    private final Runnable ready;
    private final Runnable failed;
    private final AtomicBoolean failedOnce = new AtomicBoolean(false);
    private final AtomicBoolean queued = new AtomicBoolean(false);
    private final HandlerThread renderThread = new HandlerThread("PindropPanorama");
    private final Handler worker;
    private final SphereRenderer renderer;
    private final PhotoGestureController gestures;
    private volatile boolean released;
    private volatile boolean resumed;
    private volatile SurfaceTexture currentTexture;
    private volatile int surfaceWidth = 1;
    private volatile int surfaceHeight = 1;

    // EGL state belongs only to the render thread.
    private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
    private EGLContext glContext = EGL14.EGL_NO_CONTEXT;
    private EGLSurface glSurface = EGL14.EGL_NO_SURFACE;
    private boolean firstFramePresented;

    /*
     * Uses a dedicated HandlerThread with TextureView (instead of GLSurfaceView) so the 360°
     * view respects rounded-corner outline clipping on older Android versions. Delegates
     * touch tracking to PhotoGestureController, scaling drag by current FOV and clamping
     * pitch to ±85° to avoid flipping at the zenith/nadir.
     *
     * Connects to: SphereRenderer, PhotoGestureController, GeoMath.clamp(), requestRender(),
     * and StreetPhotoView.showPanorama().
     */
    PanoramaTextureView(Context context, Bitmap bitmap, float[] computedRotation,
                        Runnable ready, Runnable failed) {
        super(context);
        this.ready = ready;
        this.failed = failed;
        renderer = new SphereRenderer(bitmap, computedRotation);

        renderThread.start();
        worker = new Handler(renderThread.getLooper());
        setSurfaceTextureListener(this);
        setOpaque(true);
        setClickable(true);
        setContentDescription("360-degree street photo. Drag in any direction to look around and pinch to zoom.");
        gestures = new PhotoGestureController(context, this, new PhotoGestureController.Listener() {
            @Override public void onDrag(float dx, float dy) {
                renderer.yaw -= dx * renderer.fov / Math.max(1, getWidth());
                renderer.pitch = GeoMath.clamp(
                        renderer.pitch + dy * renderer.fov / Math.max(1, getWidth()),
                        -MAX_PITCH, MAX_PITCH);
                requestRender();
            }

            @Override public void onScale(float scaleFactor, float focusX, float focusY) {
                renderer.fov = GeoMath.clamp(renderer.fov / scaleFactor, MIN_FOV, MAX_FOV);
                requestRender();
            }
        });
    }

    @Override public View asView() { return this; }

    /*
     * Mirrors ZoomablePhotoView.zoomBy() via PhotoRenderer so '+' / '−' buttons control 360°
     * camera zoom (dividing FOV because a smaller FOV zooms in).
     *
     * Connects to: PhotoRenderer, GeoMath.clamp(), requestRender(), and StreetPhotoView.
     */
    @Override public void zoomBy(float factor) {
        renderer.fov = GeoMath.clamp(renderer.fov / factor, MIN_FOV, MAX_FOV);
        requestRender();
    }

    @Override public void resetZoom() {
        renderer.fov = SphereRenderer.DEFAULT_FOV;
        requestRender();
    }

    /*
     * Initializes EGL14 and OpenGL ES 2.0 on the dedicated render thread once the SurfaceTexture
     * is ready. Fails immediately on software-rendered surfaces so StreetPhotoView can offer the
     * flat-photo fallback instead of hanging.
     *
     * Connects to: destroyEgl(), SphereRenderer.initialize(), drawFrame(), and reportFailure().
     */
    @Override public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) {
        currentTexture = surface;
        surfaceWidth = width;
        surfaceHeight = height;
        if (!isHardwareAccelerated()) { reportFailure(); return; }
        worker.post(() -> {
            if (released || currentTexture != surface) return;
            try {
                destroyEgl();
                display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
                require(display != EGL14.EGL_NO_DISPLAY);
                int[] version = new int[2];
                require(EGL14.eglInitialize(display, version, 0, version, 1));
                require(EGL14.eglBindAPI(EGL14.EGL_OPENGL_ES_API));
                int[] attributes = {
                        EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8,
                        EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                        EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                        EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT, EGL14.EGL_NONE
                };
                EGLConfig[] configs = new EGLConfig[1];
                int[] count = new int[1];
                require(EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0) && count[0] > 0);
                glContext = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
                        new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
                require(glContext != EGL14.EGL_NO_CONTEXT);
                glSurface = EGL14.eglCreateWindowSurface(display, configs[0], surface, new int[]{EGL14.EGL_NONE}, 0);
                require(glSurface != EGL14.EGL_NO_SURFACE);
                require(EGL14.eglMakeCurrent(display, glSurface, glSurface, glContext));
                renderer.initialize();
                firstFramePresented = false;
                drawFrame();
            } catch (Exception ignored) { reportFailure(); destroyEgl(); }
        });
    }

    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int width, int height) {
        surfaceWidth = width;
        surfaceHeight = height;
        requestRender();
    }

    @Override public void onSurfaceTextureUpdated(SurfaceTexture surface) { }

    /*
     * Returns false so Android does not destroy the SurfaceTexture while the render thread may
     * still be drawing to it; instead, the render thread tears down EGL first and releases the
     * surface safely afterward.
     *
     * Connects to: destroyEgl() and release().
     */
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
        if (currentTexture == surface) currentTexture = null;
        if (!worker.post(() -> {
            destroyEgl();
            surface.release();
            if (released) renderThread.quitSafely();
        })) surface.release();
        return false;
    }

    @Override public void onResume() { if (!released) { resumed = true; requestRender(); } }
    @Override public void onPause() { resumed = false; }

    /*
     * Tears down EGL on the render thread and quits the looper once no SurfaceTexture remains.
     *
     * Connects to: destroyEgl(), StreetPhotoView.clearRenderer(), StreetPhotoView.release(),
     * and StreetPhotoView's watchdog timeout.
     */
    @Override public void release() {
        if (released) return;
        released = true;
        resumed = false;
        worker.post(() -> { destroyEgl(); if (currentTexture == null) renderThread.quitSafely(); });
    }

    /*
     * Coalesces rapid touch-drag events using an AtomicBoolean flag so the render thread draws
     * on demand without piling up a backlog of stale frames.
     *
     * Connects to: drawFrame(), gestures, zoomBy(), resetZoom(), and onResume().
     */
    private void requestRender() {
        if (released || failedOnce.get() || !queued.compareAndSet(false, true)) return;
        if (!worker.post(() -> { queued.set(false); drawFrame(); })) queued.set(false);
    }

    /*
     * Renders one frame and notifies StreetPhotoView after the very first successful buffer swap
     * so the round timer starts only when the 360° view is actually visible.
     *
     * Connects to: SphereRenderer.draw(), reportFailure(), StreetPhotoView.emitReady(), and
     * GameViewModel.photoReady().
     */
    private void drawFrame() {
        if (released || !resumed || failedOnce.get() || currentTexture == null || glSurface == EGL14.EGL_NO_SURFACE) return;
        try {
            renderer.draw(surfaceWidth, surfaceHeight);
            require(GLES20.glGetError() == GLES20.GL_NO_ERROR);
            require(EGL14.eglSwapBuffers(display, glSurface));
            if (!firstFramePresented) {
                firstFramePresented = true;
                post(() -> { if (!released && !failedOnce.get()) ready.run(); });
            }
        } catch (Exception ignored) { reportFailure(); }
    }

    private void reportFailure() {
        if (failedOnce.compareAndSet(false, true)) post(() -> { if (!released) failed.run(); });
    }

    private void destroyEgl() {
        if (display == EGL14.EGL_NO_DISPLAY) return;
        if (glContext != EGL14.EGL_NO_CONTEXT) renderer.release();
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
        if (glSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, glSurface);
        if (glContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, glContext);
        EGL14.eglTerminate(display);
        glSurface = EGL14.EGL_NO_SURFACE;
        glContext = EGL14.EGL_NO_CONTEXT;
        display = EGL14.EGL_NO_DISPLAY;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        return gestures.onTouchEvent(event);
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }

    static void require(boolean condition) {
        if (!condition) throw new IllegalStateException("Panorama rendering unavailable");
    }
}