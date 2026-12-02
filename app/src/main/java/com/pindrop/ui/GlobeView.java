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
    public GlobeView(Context context) { super(context); setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); }
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float scale = Math.min(getWidth()/360f,getHeight()/210f);
        canvas.save(); canvas.translate((getWidth()-360*scale)/2,(getHeight()-210*scale)/2); canvas.scale(scale,scale);
        paint.setStyle(Paint.Style.FILL); paint.setColor(Ui.INK); canvas.drawCircle(180,105,94,paint);
        paint.setColor(Ui.PANEL); canvas.drawCircle(180,105,81,paint);
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(1); paint.setColor(0x668BAA54);
        canvas.drawCircle(180,105,81,paint);
        for (int size : new int[]{24,54,80}) canvas.drawOval(new RectF(180-size,24,180+size,186),paint);
        for (int height : new int[]{17,43,65}) canvas.drawOval(new RectF(99,105-height,261,105+height),paint);
        Path land = new Path(); land.moveTo(119,72); land.lineTo(150,47); land.lineTo(166,65); land.lineTo(157,92);
        land.lineTo(177,107); land.lineTo(157,119); land.lineTo(155,151); land.lineTo(138,168); land.lineTo(132,121); land.lineTo(115,104); land.close();
        land.moveTo(183,55); land.lineTo(218,45); land.lineTo(242,74); land.lineTo(218,91); land.lineTo(196,86);
        land.lineTo(217,114); land.lineTo(204,151); land.lineTo(185,117); land.close();
        paint.setStyle(Paint.Style.FILL); paint.setColor(0xFF8FB16A); canvas.drawPath(land,paint);
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(1.3f); paint.setColor(0xFF91B35D);
        Path orbit = new Path(); orbit.moveTo(63,156); orbit.cubicTo(83,187,239,107,286,54); canvas.drawPath(orbit,paint);
        paint.setStyle(Paint.Style.FILL); paint.setColor(Ui.MINT); canvas.drawCircle(205,73,5,paint); canvas.drawCircle(286,54,2,paint);
        paint.setColor(Ui.CORAL); canvas.drawCircle(82,139,2.5f,paint); canvas.restore();
    }
}
