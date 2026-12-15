package com.pindrop.ui.components;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;

import com.pindrop.data.GeoMath;

/** A fitted bitmap with bounded drag and pinch gestures, without location-revealing metadata. */
final class ZoomablePhotoView extends View implements PhotoRenderer {
    private static final float MIN_ZOOM = 1f;
    private static final float MAX_ZOOM = 6f;

    private final Bitmap bitmap;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final PhotoGestureController gestures;
    private float zoom = MIN_ZOOM;
    private float offsetX;
    private float offsetY;
    private Runnable firstDraw;

    /*
     * Delegates raw MotionEvent tracking to PhotoGestureController and adjusts offsetX/offsetY
     * around the pinch focal point so the spot between the player's fingers stays anchored.
     *
     * Connects to: PhotoGestureController, GeoMath.clamp(), constrain(), and
     * StreetPhotoView.showFlat().
     */
    ZoomablePhotoView(Context context, Bitmap bitmap, Runnable firstDraw) {
        super(context);
        this.bitmap = bitmap;
        this.firstDraw = firstDraw;
        setContentDescription("Street-level photo. Drag and pinch to look for clues, then choose a location on the map.");
        setClickable(true);
        gestures = new PhotoGestureController(context, this, new PhotoGestureController.Listener() {
            @Override public void onDrag(float dx, float dy) {
                offsetX += dx;
                offsetY += dy;
                constrain();
                invalidate();
            }

            @Override public void onScale(float scaleFactor, float focusX, float focusY) {
                float next = GeoMath.clamp(zoom * scaleFactor, MIN_ZOOM, MAX_ZOOM);
                float fx = focusX - getWidth() / 2f;
                float fy = focusY - getHeight() / 2f;
                offsetX = (offsetX - fx) * next / zoom + fx;
                offsetY = (offsetY - fy) * next / zoom + fy;
                zoom = next;
                constrain();
                invalidate();
            }
        });
    }

    @Override public View asView() { return this; }

    /*
     * Provides button-driven zoom for accessibility and emulator testing, sharing the same
     * bounds and clamping logic as pinch gestures.
     *
     * Connects to: GeoMath.clamp(), constrain(), and StreetPhotoView's '+' / '−' buttons.
     */
    @Override public void zoomBy(float factor) {
        zoom = GeoMath.clamp(zoom * factor, MIN_ZOOM, MAX_ZOOM);
        constrain();
        invalidate();
    }

    @Override public void resetZoom() {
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
     * Connects to: fitScale(), StreetPhotoView.emitReady(), and GameViewModel.photoReady().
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

    @Override public boolean onTouchEvent(MotionEvent event) {
        return gestures.onTouchEvent(event);
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }

    /*
     * Uses Math.min() (letterbox fit) instead of Math.max() (crop) so players can see the full
     * street photo at 1x zoom without clues being cut off at the edges.
     *
     * Connects to: onDraw() and constrain().
     */
    private float fitScale() {
        return Math.min(getWidth() / (float) bitmap.getWidth(), getHeight() / (float) bitmap.getHeight());
    }

    /*
     * Clamps pan offsets to the overflow beyond the view bounds so the user can never drag
     * the photo completely off-screen into empty background.
     *
     * Connects to: GeoMath.clamp(), fitScale(), zoomBy(), onSizeChanged(), and gestures.
     */
    private void constrain() {
        float maxX = Math.max(0, (bitmap.getWidth() * fitScale() * zoom - getWidth()) / 2);
        float maxY = Math.max(0, (bitmap.getHeight() * fitScale() * zoom - getHeight()) / 2);
        offsetX = GeoMath.clamp(offsetX, -maxX, maxX);
        offsetY = GeoMath.clamp(offsetY, -maxY, maxY);
    }
}