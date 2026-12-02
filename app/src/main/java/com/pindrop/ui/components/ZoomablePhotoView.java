package com.pindrop.ui.components;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

/** A fitted bitmap with bounded drag and pinch gestures, without location-revealing metadata. */
final class ZoomablePhotoView extends View {
    private final Bitmap bitmap;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final ScaleGestureDetector scaleDetector;
    private float zoom = 1;
    private float offsetX;
    private float offsetY;
    private float lastX;
    private float lastY;
    private Runnable firstDraw;

    ZoomablePhotoView(Context context, Bitmap bitmap, Runnable firstDraw) {
        super(context);
        this.bitmap = bitmap;
        this.firstDraw = firstDraw;
        setContentDescription("Street-level photo. Drag and pinch to look for clues, then choose a location on the map.");
        setClickable(true);
        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector detector) {
                float next = clamp(zoom * detector.getScaleFactor(), 1, 6);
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

    void zoomBy(float factor) { zoom = clamp(zoom * factor, 1, 6); constrain(); invalidate(); }
    void resetZoom() { zoom = 1; offsetX = offsetY = 0; invalidate(); }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) { super.onSizeChanged(w, h, oldw, oldh); constrain(); }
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
        if (firstDraw != null) { Runnable callback = firstDraw; firstDraw = null; post(callback); }
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        scaleDetector.onTouchEvent(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastX = event.getX(); lastY = event.getY();
                getParent().requestDisallowInterceptTouchEvent(true);
                break;
            case MotionEvent.ACTION_MOVE:
                if (!scaleDetector.isInProgress() && event.getPointerCount() == 1) {
                    offsetX += event.getX() - lastX; offsetY += event.getY() - lastY;
                    constrain(); invalidate();
                }
                lastX = event.getX(); lastY = event.getY();
                break;
            case MotionEvent.ACTION_POINTER_UP:
                int remaining = event.getActionIndex() == 0 ? 1 : 0;
                if (remaining < event.getPointerCount()) { lastX = event.getX(remaining); lastY = event.getY(remaining); }
                break;
            case MotionEvent.ACTION_UP:
                getParent().requestDisallowInterceptTouchEvent(false); performClick(); break;
            case MotionEvent.ACTION_CANCEL:
                getParent().requestDisallowInterceptTouchEvent(false); break;
            default: break;
        }
        return true;
    }

    @Override public boolean performClick() { super.performClick(); return true; }
    private float fitScale() { return Math.min(getWidth() / (float) bitmap.getWidth(), getHeight() / (float) bitmap.getHeight()); }
    private void constrain() {
        float maxX = Math.max(0, (bitmap.getWidth() * fitScale() * zoom - getWidth()) / 2);
        float maxY = Math.max(0, (bitmap.getHeight() * fitScale() * zoom - getHeight()) / 2);
        offsetX = clamp(offsetX, -maxX, maxX); offsetY = clamp(offsetY, -maxY, maxY);
    }
    private static float clamp(float value, float min, float max) { return Math.max(min, Math.min(max, value)); }
}
