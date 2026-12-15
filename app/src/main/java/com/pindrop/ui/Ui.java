package com.pindrop.ui;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/** Shared native-view typography, colors, layout scaffolds, and formatting helpers. */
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
     * Takes a float radius instead of int so both screen layouts and overlay components
     * (StreetPhotoView, GuessMap) can share one rounded-rectangle factory.
     *
     * Connects to: Ui.border(), Ui.styleButton(), Ui.compactButton(), Screens,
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
     * drawable as both content and mask so touch ripples clip cleanly to rounded corners.
     *
     * Connects to: Ui.styleButton(), Ui.compactButton(), and Screens.
     */
    public static Drawable ripple(Drawable content) {
        return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), content, content);
    }

    /*
     * Centralizes primary/secondary button coloring and ripple backgrounds so Ui.button(),
     * Home mode toggles, and Settings pills all share one styling path.
     *
     * Connects to: Ui.background(), Ui.border(), Ui.ripple(), Ui.button(), and Screens.
     */
    public static void styleButton(Context context, Button view, boolean primary) {
        view.setTextColor(primary ? DEEP : WHITE);
        Drawable shape = primary ? background(context, MINT, 20) : border(context, PANEL, MUTED);
        view.setBackground(ripple(shape));
    }

    /*
     * Centralizes external browser launching with a consistent Toast fallback so
     * MainActivity and GuessMap don't duplicate Intent.ACTION_VIEW try/catch blocks.
     *
     * Connects to: MainActivity (via Screens.Callbacks.onOpenUrl) and GuessMap.
     */
    public static void openUrl(Context context, String url) {
        try {
            context.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (RuntimeException ignored) {
            Toast.makeText(context, "No browser is available to open this link.", Toast.LENGTH_SHORT).show();
        }
    }

    /*
     * Disables default font padding and adds 4 dp line spacing so multi-line headings and body
     * copy align predictably across different Android device fonts.
     *
     * Connects to: Ui.centered() and Screens.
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

    public static TextView centered(Context context, String value, int size, int color, boolean bold) {
        TextView view = text(context, value, size, color, bold);
        view.setGravity(Gravity.CENTER);
        return view;
    }

    /*
     * Compact centered overlay caption (hints, loading text, map legend, OSM attribution)
     * that doesn't need multi-line spacing.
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

    public static Button button(Context context, String label, boolean primary, Runnable action) {
        return button(context, label, primary, View.NO_ID, action);
    }

    /*
     * Enforces a 54 dp minimum height, attaches an optional view ID (for UI tests), and
     * delegates colors/ripple to styleButton() so every screen shares one button factory.
     *
     * Connects to: Ui.styleButton(), Ui.link(), and Screens.
     */
    public static Button button(Context context, String label, boolean primary, int id, Runnable action) {
        Button view = new Button(context);
        view.setText(label);
        view.setTextSize(16);
        view.setAllCaps(false);
        view.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        styleButton(context, view, primary);
        view.setPadding(dp(context, 16), dp(context, 10), dp(context, 16), dp(context, 10));
        view.setMinimumHeight(dp(context, 54));
        if (id != View.NO_ID) view.setId(id);
        view.setOnClickListener(v -> action.run());
        return view;
    }

    public static Button link(Context context, String label, Runnable action) {
        Button view = button(context, label, false, View.NO_ID, action);
        view.setBackgroundColor(Color.TRANSPARENT);
        view.setTextColor(MINT);
        view.setTextSize(13);
        return view;
    }

    /*
     * Floating map/photo control button (+, −, Reset, Pin center, Retry). Clears Android's
     * default 88 dp button minWidth while keeping a 48 dp accessible tap target height.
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

    /*
     * Mounts a full-screen ScrollView with a padded vertical LinearLayout into root so every
     * scrolling screen shares consistent outer margins and viewport behavior.
     *
     * Connects to: Screens.
     */
    public static LinearLayout scrollPage(Context context, FrameLayout root, int padding) {
        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        root.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout content = column(context);
        content.setPadding(dp(context, padding), dp(context, 18), dp(context, padding), dp(context, 24));
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        return content;
    }

    /*
     * Pins a bottom CTA bar with a 1 dp PANEL top divider to the bottom of root and updates
     * the scroll page's bottom padding to match the bar's measured height so content never
     * gets hidden behind the footer.
     *
     * Connects to: Screens.addStickyFooter().
     */
    public static void stickyFooter(Context context, FrameLayout root, LinearLayout page,
                                    int pagePadding, LinearLayout footer) {
        LinearLayout footerWrap = column(context);
        footerWrap.setBackgroundColor(DEEP);
        View divider = new View(context);
        divider.setBackgroundColor(PANEL);
        footerWrap.addView(divider, new LinearLayout.LayoutParams(-1, dp(context, 1)));
        footerWrap.addView(footer, new LinearLayout.LayoutParams(-1, -2));
        root.addView(footerWrap, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        footerWrap.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) ->
                page.setPadding(dp(context, pagePadding), dp(context, 18), dp(context, pagePadding), b - t + dp(context, 20)));
    }

    public static void add(LinearLayout parent, View child, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(parent.getContext(), top);
        parent.addView(child, params);
    }

    public static String formatNumber(int value) {
        return String.format(Locale.getDefault(), "%,d", value);
    }

    public static String formatDistance(double km) {
        return km < 1 ? (int) (km * 1000) + " m" : String.format(Locale.getDefault(), "%,.1f km", km);
    }
}