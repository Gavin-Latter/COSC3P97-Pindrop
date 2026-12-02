package com.pindrop.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Shared native-view typography, colors and spacing. */
public final class Ui {
    public static final int DEEP = Color.rgb(16,30,37);
    public static final int INK = Color.rgb(23,42,52);
    public static final int PANEL = Color.rgb(32,57,69);
    public static final int MINT = Color.rgb(198,239,121);
    public static final int CORAL = Color.rgb(255,180,154);
    public static final int WHITE = Color.rgb(243,245,239);
    public static final int MUTED = Color.rgb(175,193,200);
    private Ui() { }
    public static int dp(Context context, float value) { return Math.round(value * context.getResources().getDisplayMetrics().density); }
    public static GradientDrawable background(Context context, int color, int radius) {
        GradientDrawable drawable = new GradientDrawable(); drawable.setColor(color); drawable.setCornerRadius(dp(context,radius)); return drawable;
    }
    public static GradientDrawable border(Context context, int color, int stroke) {
        GradientDrawable drawable = background(context,color,18); drawable.setStroke(dp(context,1),stroke); return drawable;
    }
    public static TextView text(Context context, String value, int size, int color, boolean bold) {
        TextView view = new TextView(context); view.setText(value); view.setTextSize(size); view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));
        view.setIncludeFontPadding(false); view.setLineSpacing(dp(context,4),1f); return view;
    }
    public static LinearLayout column(Context context) {
        LinearLayout view = new LinearLayout(context); view.setOrientation(LinearLayout.VERTICAL); return view;
    }
    public static LinearLayout row(Context context) {
        LinearLayout view = new LinearLayout(context); view.setOrientation(LinearLayout.HORIZONTAL); view.setGravity(Gravity.CENTER_VERTICAL); return view;
    }
    public static Button button(Context context, String label, boolean primary, Runnable action) {
        Button view = new Button(context); view.setText(label); view.setTextSize(16); view.setAllCaps(false);
        view.setTypeface(Typeface.create("sans-serif",Typeface.BOLD)); view.setTextColor(primary ? DEEP : WHITE);
        view.setBackground(primary ? background(context,MINT,20) : border(context,PANEL,MUTED));
        view.setPadding(dp(context,16),dp(context,10),dp(context,16),dp(context,10));
        view.setMinimumHeight(dp(context,54)); view.setOnClickListener(v -> action.run()); return view;
    }
    public static View gap(Context context, int size) { View view = new View(context); view.setLayoutParams(new LinearLayout.LayoutParams(1,dp(context,size))); return view; }
    public static void add(LinearLayout parent, View child, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1,-2); params.topMargin = dp(parent.getContext(),top); parent.addView(child,params);
    }
}
