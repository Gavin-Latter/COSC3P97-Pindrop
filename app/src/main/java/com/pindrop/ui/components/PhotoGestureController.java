package com.pindrop.ui.components;

import android.content.Context;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

/**
 * Shared drag-and-pinch MotionEvent state machine for ZoomablePhotoView and
 * PanoramaTextureView, preventing gesture jumps on multi-finger lift and parent scroll theft.
 */
final class PhotoGestureController {

    interface Listener {
        void onDrag(float dx, float dy);
        void onScale(float scaleFactor, float focusX, float focusY);
    }

    private final View target;
    private final Listener listener;
    private final ScaleGestureDetector scaleDetector;
    private float lastX;
    private float lastY;

    PhotoGestureController(Context context, View target, Listener listener) {
        this.target = target;
        this.listener = listener;
        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector detector) {
                listener.onScale(detector.getScaleFactor(), detector.getFocusX(), detector.getFocusY());
                return true;
            }
        });
    }

    /*
     * Feeds every event to ScaleGestureDetector first and only pans on single-finger moves
     * so lifting one finger after a pinch doesn't cause the view to jump (handled in
     * ACTION_POINTER_UP). Locks parent touch interception while dragging.
     *
     * Connects to: ZoomablePhotoView.onTouchEvent() and PanoramaTextureView.onTouchEvent().
     */
    boolean onTouchEvent(MotionEvent event) {
        scaleDetector.onTouchEvent(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastX = event.getX();
                lastY = event.getY();
                if (target.getParent() != null) target.getParent().requestDisallowInterceptTouchEvent(true);
                break;
            case MotionEvent.ACTION_MOVE:
                if (!scaleDetector.isInProgress() && event.getPointerCount() == 1) {
                    listener.onDrag(event.getX() - lastX, event.getY() - lastY);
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
                if (target.getParent() != null) target.getParent().requestDisallowInterceptTouchEvent(false);
                target.performClick();
                break;
            case MotionEvent.ACTION_CANCEL:
                if (target.getParent() != null) target.getParent().requestDisallowInterceptTouchEvent(false);
                break;
            default:
                break;
        }
        return true;
    }
}