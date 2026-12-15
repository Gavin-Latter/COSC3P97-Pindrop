package com.pindrop.ui.components;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import com.pindrop.data.GeoMath;

/** A fitted bitmap with bounded drag and pinch gestures, without location-revealing metadata. */
final class ZoomablePhotoView extends View {
    private static final float MIN_ZOOM = 1f;
    private static final float MAX_ZOOM = 6f;

    private final Bitmap bitmap;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final ScaleGestureDetector scaleDetector;
    private float zoom = MIN_ZOOM;
    private float offsetX;
    private float offsetY;
    private float lastX;
    private float lastY;
    private Runnable firstDraw;

    /*
     * Adjusts offsetX/offsetY around the pinch focal point (instead of the view center) so the
     * spot between the player's fingers stays anchored while zooming.
     *
     * Connects to: GeoMath.clamp(), ZoomablePhotoView.constrain(), and StreetPhotoView.showFlat().
     */
    ZoomablePhotoView(Context context, Bitmap bitmap, Runnable firstDraw) {
        super(context);
        this.bitmap = bitmap;
        this.firstDraw = firstDraw;
        setContentDescription("Street-level photo. Drag and pinch to look for clues, then choose a location on the map.");
        setClickable(true);
        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector detector) {
                float next = GeoMath.clamp(zoom * detector.getScaleFactor(), MIN_ZOOM, MAX_ZOOM);
                float focusX = detector.getFocusX() - getWidth() / 2f;
                float focusY = detector.getFocusY() - getHeight() / 2f;
                offsetX = (offsetX - focusX) * next / zoom + focusX;
                offsetY = (offsetY - focusY) * next / zoom + focusY;
                zoom = next;
                constrain();
                invalidate();
                return true;
            }
        });
    }

    /*
     * Provides button-driven zoom for accessibility and emulator testing, sharing the same
     * bounds and clamping logic as pinch gestures.
     *
     * Connects to: GeoMath.clamp(), ZoomablePhotoView.constrain(), and StreetPhotoView's
     * '+' / '−' zoom buttons.
     */
    void zoomBy(float factor) {
        zoom = GeoMath.clamp(zoom * factor, MIN_ZOOM, MAX_ZOOM);
        constrain();
        invalidate();
    }

    void resetZoom() {
        zoom = MIN_ZOOM;
        offsetX = 0;
        offsetY = 0;
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        constrain();
    }

    /*
     * Draws the bitmap centered at the origin after applying pan/zoom transforms, then fires
     * firstDraw once via post() so the round timer only starts after pixels are actually drawn.
     *
     * Connects to: ZoomablePhotoView.fitScale(), StreetPhotoView.emitReady(), and
     * GameViewModel.photoReady().
     */
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (getWidth() <= 0 || getHeight() <= 0) return;
        int save = canvas.save();
        canvas.clipRect(0, 0, getWidth(), getHeight());
        canvas.translate(getWidth() / 2f + offsetX, getHeight() / 2f + offsetY);
        float scale = fitScale() * zoom;
        canvas.scale(scale, scale);
        canvas.drawBitmap(bitmap, -bitmap.getWidth() / 2f, -bitmap.getHeight() / 2f, paint);
        canvas.restoreToCount(save);
        if (firstDraw != null) {
            Runnable callback = firstDraw;
            firstDraw = null;
            post(callback);
        }
    }

    /*
     * Feeds every event to ScaleGestureDetector first and only pans on single-finger moves so
     * lifting one finger after a pinch doesn't cause the image to jump (handled in POINTER_UP).
     * Requests parent touch lock with null checks so scrolling containers don't steal drags.
     *
     * Connects to: ZoomablePhotoView.constrain().
     */
    @Override public boolean onTouchEvent(MotionEvent event) {
        scaleDetector.onTouchEvent(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastX = event.getX();
                lastY = event.getY();
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                break;
            case MotionEvent.ACTION_MOVE:
                if (!scaleDetector.isInProgress() && event.getPointerCount() == 1) {
                    offsetX += event.getX() - lastX;
                    offsetY += event.getY() - lastY;
                    constrain();
                    invalidate();
                }
                lastX = event.getX();
                lastY = event.getY();
                break;
            case MotionEvent.ACTION_POINTER_UP:
                int remaining = event.getActionIndex() == 0 ? 1 : 0;
                if (remaining < event.getPointerCount()) {
                    lastX = event.getX(remaining);
                    lastY = event.getY(remaining);
                }
                break;
            case MotionEvent.ACTION_UP:
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                performClick();
                break;
            case MotionEvent.ACTION_CANCEL:
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                break;
            default:
                break;
        }
        return true;
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }

    /*
     * Uses Math.min() (letterbox fit) instead of Math.max() (crop) so players can see the full
     * street photo at 1x zoom without clues being cut off at the edges.
     *
     * Connects to: ZoomablePhotoView.onDraw() and ZoomablePhotoView.constrain().
     */
    private float fitScale() {
        return Math.min(getWidth() / (float) bitmap.getWidth(), getHeight() / (float) bitmap.getHeight());
    }

    /*
     * Clamps pan offsets to the overflow beyond the view bounds so the user can never drag
     * the photo completely off-screen into empty background.
     *
     * Connects to: GeoMath.clamp(), ZoomablePhotoView.fitScale(), onScale(), zoomBy(),
     * onSizeChanged(), and onTouchEvent().
     */
    private void constrain() {
        float maxX = Math.max(0, (bitmap.getWidth() * fitScale() * zoom - getWidth()) / 2);
        float maxY = Math.max(0, (bitmap.getHeight() * fitScale() * zoom - getHeight()) / 2);
        offsetX = GeoMath.clamp(offsetX, -maxX, maxX);
        offsetY = GeoMath.clamp(offsetY, -maxY, maxY);
    }
}