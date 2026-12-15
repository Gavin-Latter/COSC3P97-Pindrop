package com.pindrop.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Shared native-view typography, colors, and spacing for screens and components. */
public final class Ui {
    public static final int DEEP = Color.rgb(16, 30, 37);
    public static final int INK = Color.rgb(23, 42, 52);
    public static final int PANEL = Color.rgb(32, 57, 69);
    public static final int MINT = Color.rgb(198, 239, 121);
    public static final int CORAL = Color.rgb(255, 180, 154);
    public static final int WHITE = Color.rgb(243, 245, 239);
    public static final int MUTED = Color.rgb(175, 193, 200);

    private Ui() { }

    public static int dp(Context context, float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    /*
     * Takes a float radius instead of int so both MainActivity screens and overlay components
     * (StreetPhotoView, GuessMap) can share one rounded-rectangle factory.
     *
     * Connects to: Ui.border(), Ui.button(), Ui.compactButton(), MainActivity,
     * StreetPhotoView, and GuessMap.
     */
    public static GradientDrawable background(Context context, int color, float radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(context, radius));
        return drawable;
    }

    public static GradientDrawable border(Context context, int color, int stroke) {
        GradientDrawable drawable = background(context, color, 18);
        drawable.setStroke(dp(context, 1), stroke);
        return drawable;
    }

    /*
     * Wraps a shape drawable in a RippleDrawable (API 21+, safe for minSdk 23) using the same
     * drawable as both content and mask so the touch ripple clips cleanly to rounded corners.
     *
     * Connects to: Ui.button() and Ui.compactButton().
     */
    public static Drawable ripple(Drawable content) {
        return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), content, content);
    }

    /*
     * Disables default font padding and adds 4 dp line spacing so multi-line headings and body
     * copy align predictably across different Android device fonts.
     *
     * Connects to: MainActivity (all screen builders and centered()).
     */
    public static TextView text(Context context, String value, int size, int color, boolean bold) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        view.setIncludeFontPadding(false);
        view.setLineSpacing(dp(context, 4), 1f);
        return view;
    }

    /*
     * Migrated from ComponentStyle.label() for compact centered overlay captions (hints,
     * loading text, map legend, and OSM attribution) that don't need multi-line spacing.
     *
     * Connects to: StreetPhotoView and GuessMap.
     */
    public static TextView label(Context context, String text, float size, int color) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setGravity(Gravity.CENTER);
        return view;
    }

    public static LinearLayout column(Context context) {
        LinearLayout view = new LinearLayout(context);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }

    public static LinearLayout row(Context context) {
        LinearLayout view = new LinearLayout(context);
        view.setOrientation(LinearLayout.HORIZONTAL);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }

    /*
     * Enforces a 54 dp minimum height and wraps the background in ripple() for accessible,
     * full-width primary/secondary screen actions.
     *
     * Connects to: Ui.background(), Ui.border(), Ui.ripple(), and MainActivity.action().
     */
    public static Button button(Context context, String label, boolean primary, Runnable action) {
        Button view = new Button(context);
        view.setText(label);
        view.setTextSize(16);
        view.setAllCaps(false);
        view.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        view.setTextColor(primary ? DEEP : WHITE);
        Drawable shape = primary ? background(context, MINT, 20) : border(context, PANEL, MUTED);
        view.setBackground(ripple(shape));
        view.setPadding(dp(context, 16), dp(context, 10), dp(context, 16), dp(context, 10));
        view.setMinimumHeight(dp(context, 54));
        view.setOnClickListener(v -> action.run());
        return view;
    }

    /*
     * Migrated from ComponentStyle.button() for floating map/photo controls (+, −, Reset,
     * Pin center, Retry). Clears Android's default 88 dp button minWidth while keeping a 48 dp
     * accessible tap target height and adding ripple feedback.
     *
     * Connects to: Ui.background(), Ui.ripple(), StreetPhotoView, and GuessMap.
     */
    public static Button compactButton(Context context, String text, String description) {
        Button button = new Button(context);
        button.setText(text);
        button.setTextSize(13);
        button.setTextColor(WHITE);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setAllCaps(false);
        button.setContentDescription(description);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(dp(context, 48));
        button.setMinimumHeight(dp(context, 48));
        button.setPadding(dp(context, 10), 0, dp(context, 10), 0);
        button.setBackground(ripple(background(context, PANEL, 12)));
        return button;
    }

    public static void add(LinearLayout parent, View child, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(parent.getContext(), top);
        parent.addView(child, params);
    }
}