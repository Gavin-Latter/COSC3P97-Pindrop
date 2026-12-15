package com.pindrop.ui.components;

import android.view.View;

/**
 * Shared contract for flat and 360° photo views so StreetPhotoView can manage zoom,
 * fade-in, and lifecycle through one reference without branching on renderer type.
 */
interface PhotoRenderer {
    View asView();
    void zoomBy(float factor);
    void resetZoom();
    default void onResume() { }
    default void onPause() { }
    default void release() { }
}