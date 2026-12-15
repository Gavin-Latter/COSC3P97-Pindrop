package com.pindrop.ui.components;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;

import com.pindrop.ui.Ui;

/** Vector teardrop map pin rendered in Ui.MINT (guess) or Ui.CORAL (actual location). */
final class PinDrawable extends Drawable {
    private final int color;
    private final int width;
    private final int height;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    /*
     * Pre-builds the teardrop pin Path once in a 30x40 virtual coordinate space so
     * draw() never allocates a new Path while the user pans or zooms the map.
     *
     * Connects to: GuessMap.marker() (guessMarker and answerMarker).
     */
    PinDrawable(int color, float density) {
        this.color = color;
        width = Math.round(30 * density);
        height = Math.round(40 * density);
        path.moveTo(15, 39);
        path.cubicTo(12, 33, 1, 23, 1, 15);
        path.cubicTo(1, -3, 29, -3, 29, 15);
        path.cubicTo(29, 23, 18, 33, 15, 39);
        path.close();
    }

    @Override public int getIntrinsicWidth() { return width; }
    @Override public int getIntrinsicHeight() { return height; }

    /*
     * Scales the pre-built 30x40 pin path into the drawable bounds and strokes it with
     * Ui.DEEP so both Mint and Coral pins stay legible over light map tiles.
     *
     * Connects to: Ui.DEEP and GuessMap.updateOverlays().
     */
    @Override public void draw(Canvas canvas) {
        int save = canvas.save();
        canvas.translate(getBounds().left, getBounds().top);
        canvas.scale(getBounds().width() / 30f, getBounds().height() / 40f);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        canvas.drawPath(path, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.8f);
        paint.setColor(Ui.DEEP);
        canvas.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL);
        canvas.drawCircle(15, 14, 5, paint);
        canvas.restoreToCount(save);
    }

    @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
    @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}