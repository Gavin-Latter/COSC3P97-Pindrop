package com.pindrop.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Decorative globe drawn by Android Canvas; no network assets are required. */
public final class GlobeView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF[] gridOvals;
    private final Path land = new Path();
    private final Path orbit = new Path();

    /*
     * Pre-builds all static grid RectFs, continent polygons, and the orbital Bezier curve
     * once in the constructor so onDraw() allocates zero objects during Home screen scrolling.
     *
     * Connects to: GlobeView.onDraw() and MainActivity.homeScreen().
     */
    public GlobeView(Context context) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);

        gridOvals = new RectF[]{
                new RectF(180 - 24, 24, 180 + 24, 186),
                new RectF(180 - 54, 24, 180 + 54, 186),
                new RectF(180 - 80, 24, 180 + 80, 186),
                new RectF(99, 105 - 17, 261, 105 + 17),
                new RectF(99, 105 - 43, 261, 105 + 43),
                new RectF(99, 105 - 65, 261, 105 + 65)
        };

        land.moveTo(119, 72);
        land.lineTo(150, 47);
        land.lineTo(166, 65);
        land.lineTo(157, 92);
        land.lineTo(177, 107);
        land.lineTo(157, 119);
        land.lineTo(155, 151);
        land.lineTo(138, 168);
        land.lineTo(132, 121);
        land.lineTo(115, 104);
        land.close();

        land.moveTo(183, 55);
        land.lineTo(218, 45);
        land.lineTo(242, 74);
        land.lineTo(218, 91);
        land.lineTo(196, 86);
        land.lineTo(217, 114);
        land.lineTo(204, 151);
        land.lineTo(185, 117);
        land.close();

        orbit.moveTo(63, 156);
        orbit.cubicTo(83, 187, 239, 107, 286, 54);
    }

    /*
     * Scales a fixed 360x210 virtual coordinate space to fit the view bounds while reusing
     * the pre-built Paint, RectF, and Path fields to avoid garbage-collection churn.
     *
     * Connects to: Ui (INK, PANEL, MINT, CORAL) and GlobeView constructor.
     */
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float scale = Math.min(getWidth() / 360f, getHeight() / 210f);
        canvas.save();
        canvas.translate((getWidth() - 360 * scale) / 2, (getHeight() - 210 * scale) / 2);
        canvas.scale(scale, scale);

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Ui.INK);
        canvas.drawCircle(180, 105, 94, paint);
        paint.setColor(Ui.PANEL);
        canvas.drawCircle(180, 105, 81, paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1);
        paint.setColor(0x668BAA54);
        canvas.drawCircle(180, 105, 81, paint);
        for (RectF oval : gridOvals) {
            canvas.drawOval(oval, paint);
        }

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF8FB16A);
        canvas.drawPath(land, paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.3f);
        paint.setColor(0xFF91B35D);
        canvas.drawPath(orbit, paint);

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Ui.MINT);
        canvas.drawCircle(205, 73, 5, paint);
        canvas.drawCircle(286, 54, 2, paint);
        paint.setColor(Ui.CORAL);
        canvas.drawCircle(82, 139, 2.5f, paint);

        canvas.restore();
    }
}