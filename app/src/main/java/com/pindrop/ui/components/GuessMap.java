package com.pindrop.ui.components;

import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.pindrop.data.GeoPoint;
import java.io.File;
import java.util.Arrays;
import org.osmdroid.config.Configuration;
import org.osmdroid.config.IConfigurationProvider;
import org.osmdroid.events.MapEventsReceiver;
import org.osmdroid.tileprovider.tilesource.TileSourceFactory;
import org.osmdroid.util.BoundingBox;
import org.osmdroid.views.CustomZoomButtonsController;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.MapEventsOverlay;
import org.osmdroid.views.overlay.Marker;
import org.osmdroid.views.overlay.Polyline;

/** A retained native map: changing a timer or opening the photo never resets its camera. */
public final class GuessMap extends FrameLayout {
    public interface OnGuessListener { void onGuess(GeoPoint point); }

    private final MapView map;
    private final Marker guessMarker;
    private final Marker answerMarker;
    private final Polyline route;
    private final Button pinCenter;
    private final LinearLayout legend;
    private GeoPoint guess;
    private GeoPoint answer;
    private OnGuessListener listener;
    private boolean resumed;
    private boolean released;
    private boolean localCameraApplied;
    private boolean cameraRestored;
    private boolean fitPending;

    public GuessMap(Context context) {
        super(context);
        setBackgroundColor(0xFFE4E9E5);
        IConfigurationProvider configuration = Configuration.getInstance();
        configuration.setUserAgentValue("Pindrop/1.0 (" + context.getPackageName() + "; Android geography game)");
        File base = new File(context.getCacheDir(), "maps");
        File tiles = new File(base, "tiles");
        tiles.mkdirs();
        configuration.setOsmdroidBasePath(base);
        configuration.setOsmdroidTileCache(tiles);
        map = new MapView(context);
        map.setTileSource(TileSourceFactory.MAPNIK);
        map.setMultiTouchControls(true);
        map.setMinZoomLevel(2.0);
        map.setMaxZoomLevel(19.0);
        map.getZoomController().setVisibility(CustomZoomButtonsController.Visibility.NEVER);
        map.setHorizontalMapRepetitionEnabled(true);
        map.setVerticalMapRepetitionEnabled(false);
        map.getController().setZoom(2.5);
        map.getController().setCenter(new org.osmdroid.util.GeoPoint(18.0, 0.0));
        map.setContentDescription("Interactive map. Drag to explore, pinch or use the zoom buttons, then tap to place a pin.");
        map.getOverlays().add(new MapEventsOverlay(new MapEventsReceiver() {
            @Override public boolean singleTapConfirmedHelper(org.osmdroid.util.GeoPoint point) {
                if (answer != null || point == null || released) return false;
                choose(new GeoPoint(clamp(point.getLatitude(), -85, 85), normalizeLongitude(point.getLongitude())));
                return true;
            }
            @Override public boolean longPressHelper(org.osmdroid.util.GeoPoint point) { return false; }
        }));
        addView(map, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        guessMarker = marker("Your guess", ComponentStyle.MINT);
        answerMarker = marker("Actual location", ComponentStyle.CORAL);
        route = new Polyline(map);
        route.getOutlinePaint().setColor(0xFF39514A);
        route.getOutlinePaint().setStrokeWidth(dp(3));
        route.setGeodesic(true);
        route.setInfoWindow(null);

        LinearLayout controls = new LinearLayout(context);
        controls.setOrientation(LinearLayout.VERTICAL);
        Button zoomIn = ComponentStyle.button(context, "+", "Zoom map in");
        zoomIn.setTextSize(24);
        zoomIn.setOnClickListener(v -> map.getController().zoomIn());
        controls.addView(zoomIn, new LinearLayout.LayoutParams(dp(48), dp(48)));
        Button zoomOut = ComponentStyle.button(context, "−", "Zoom map out");
        zoomOut.setTextSize(24);
        zoomOut.setOnClickListener(v -> map.getController().zoomOut());
        LinearLayout.LayoutParams zoomParams = new LinearLayout.LayoutParams(dp(48), dp(48));
        zoomParams.topMargin = dp(5);
        controls.addView(zoomOut, zoomParams);
        pinCenter = ComponentStyle.button(context, "Pin center", "Place your guess at the center of the map");
        pinCenter.setOnClickListener(v -> {
            if (answer == null) choose(new GeoPoint(clamp(map.getMapCenter().getLatitude(), -85, 85),
                    normalizeLongitude(map.getMapCenter().getLongitude())));
        });
        LinearLayout.LayoutParams pinParams = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(48));
        pinParams.topMargin = dp(7);
        controls.addView(pinCenter, pinParams);
        LayoutParams controlsParams = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        controlsParams.setMargins(dp(10), dp(10), dp(10), dp(10));
        addView(controls, controlsParams);

        legend = new LinearLayout(context);
        legend.setOrientation(LinearLayout.HORIZONTAL);
        legend.setPadding(dp(10), dp(7), dp(10), dp(7));
        legend.setBackground(ComponentStyle.background(context, 0xF7FFFFFF, 10));
        addLegendItem("Your guess", ComponentStyle.MINT);
        addLegendItem("Actual", ComponentStyle.CORAL);
        LayoutParams legendParams = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        legendParams.setMargins(dp(10), dp(10), dp(10), 0);
        addView(legend, legendParams);
        legend.setVisibility(GONE);

        TextView attribution = ComponentStyle.label(context, "© OpenStreetMap contributors", 10, ComponentStyle.NAVY);
        attribution.setPadding(dp(6), dp(4), dp(6), dp(4));
        attribution.setBackgroundColor(0xEEFFFFFF);
        attribution.setContentDescription("OpenStreetMap attribution. Opens the copyright page.");
        attribution.setOnClickListener(v -> {
            try { context.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.openstreetmap.org/copyright"))); }
            catch (android.content.ActivityNotFoundException ignored) { }
        });
        addView(attribution, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START));
    }

    public void setOnGuessListener(OnGuessListener listener) { this.listener = listener; }
    public MapView getMapView() { return map; }

    public void setGuess(GeoPoint point) {
        if (same(guess, point)) return;
        guess = point;
        updateOverlays();
        if (answer != null) { fitPending = true; post(this::fitResults); }
    }

    public void setAnswer(GeoPoint point) {
        if (same(answer, point)) return;
        answer = point;
        pinCenter.setVisibility(point == null ? VISIBLE : GONE);
        legend.setVisibility(point == null ? GONE : VISIBLE);
        updateOverlays();
        fitPending = point != null;
        if (fitPending) post(this::fitResults);
    }

    /** Sets only the initial Nearby camera, never an image's hidden location. */
    public void setLocalCenter(GeoPoint center) {
        if (center == null || localCameraApplied || cameraRestored || released) return;
        localCameraApplied = true;
        map.getController().setCenter(osm(center));
        map.getController().setZoom(9.0);
    }

    public Bundle saveCameraState() {
        Bundle state = new Bundle();
        state.putDouble("lat", map.getMapCenter().getLatitude());
        state.putDouble("lon", normalizeLongitude(map.getMapCenter().getLongitude()));
        state.putDouble("zoom", map.getZoomLevelDouble());
        return state;
    }

    public void restoreCameraState(Bundle state) {
        if (state == null || released) return;
        cameraRestored = true;
        map.getController().setCenter(new org.osmdroid.util.GeoPoint(clamp(state.getDouble("lat"), -85, 85), normalizeLongitude(state.getDouble("lon"))));
        map.getController().setZoom(clamp(state.getDouble("zoom", 2.5), 2, 19));
    }

    public void onResume() { if (!released && !resumed) { resumed = true; map.onResume(); } }
    public void onPause() { if (resumed) { resumed = false; map.onPause(); } }
    public void release() { if (!released) { onPause(); released = true; listener = null; map.onDetach(); } }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (fitPending) post(this::fitResults);
    }

    private void choose(GeoPoint point) {
        setGuess(point);
        if (listener != null) listener.onGuess(point);
    }

    private void updateOverlays() {
        map.getOverlays().remove(route);
        map.getOverlays().remove(guessMarker);
        map.getOverlays().remove(answerMarker);
        if (guess != null && answer != null) {
            route.setPoints(Arrays.asList(osm(guess), osm(answer)));
            map.getOverlays().add(route);
        }
        if (guess != null) { guessMarker.setPosition(osm(guess)); map.getOverlays().add(guessMarker); }
        if (answer != null) { answerMarker.setPosition(osm(answer)); map.getOverlays().add(answerMarker); }
        map.invalidate();
    }

    private void fitResults() {
        if (!fitPending || answer == null || released || map.getWidth() <= 0 || map.getHeight() <= 0) return;
        fitPending = false;
        if (guess == null) {
            map.getController().setCenter(osm(answer));
            map.getController().setZoom(10.0);
            return;
        }
        double longitudeSpan = Math.abs(guess.longitude - answer.longitude);
        if (longitudeSpan > 180) {
            double a = guess.longitude < 0 ? guess.longitude + 360 : guess.longitude;
            double b = answer.longitude < 0 ? answer.longitude + 360 : answer.longitude;
            map.getController().setCenter(new org.osmdroid.util.GeoPoint((guess.latitude + answer.latitude) / 2, normalizeLongitude((a + b) / 2)));
            double span = Math.max(0.02, Math.max(Math.abs(guess.latitude - answer.latitude), 360 - longitudeSpan));
            map.getController().setZoom(clamp(Math.log(360 / span) / Math.log(2) - 0.8, 2, 14));
        } else {
            map.zoomToBoundingBox(BoundingBox.fromGeoPoints(Arrays.asList(osm(guess), osm(answer))), false, dp(52), 14.0, null);
        }
    }

    private Marker marker(String title, int color) {
        Marker marker = new Marker(map);
        marker.setTitle(title);
        marker.setIcon(new PinDrawable(color, getResources().getDisplayMetrics().density));
        marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM);
        marker.setInfoWindow(null);
        return marker;
    }

    private void addLegendItem(String text, int color) {
        TextView label = ComponentStyle.label(getContext(), "● " + text, 11, ComponentStyle.NAVY);
        android.text.SpannableString styled = new android.text.SpannableString("● " + text);
        styled.setSpan(new android.text.style.ForegroundColorSpan(color), 0, 1, 0);
        label.setText(styled);
        label.setShadowLayer(dp(0.5f), 0, 0, 0xFF172A34);
        label.setPadding(0, 0, dp(10), 0);
        legend.addView(label);
    }

    private int dp(float value) { return ComponentStyle.dp(getContext(), value); }
    private static org.osmdroid.util.GeoPoint osm(GeoPoint point) { return new org.osmdroid.util.GeoPoint(point.latitude, point.longitude); }
    private static double normalizeLongitude(double longitude) { return ((longitude + 180) % 360 + 360) % 360 - 180; }
    private static double clamp(double value, double min, double max) { return Math.max(min, Math.min(max, value)); }
    private static boolean same(GeoPoint a, GeoPoint b) { return a == b || a != null && b != null && a.latitude == b.latitude && a.longitude == b.longitude; }

    private static final class PinDrawable extends Drawable {
        private final int color;
        private final int width;
        private final int height;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        PinDrawable(int color, float density) { this.color = color; width = Math.round(30 * density); height = Math.round(40 * density); }
        @Override public int getIntrinsicWidth() { return width; }
        @Override public int getIntrinsicHeight() { return height; }
        @Override public void draw(Canvas canvas) {
            int save = canvas.save();
            canvas.translate(getBounds().left, getBounds().top);
            canvas.scale(getBounds().width() / 30f, getBounds().height() / 40f);
            Path path = new Path();
            path.moveTo(15, 39);
            path.cubicTo(12, 33, 1, 23, 1, 15);
            path.cubicTo(1, -3, 29, -3, 29, 15);
            path.cubicTo(29, 23, 18, 33, 15, 39);
            path.close();
            paint.setStyle(Paint.Style.FILL); paint.setColor(color); canvas.drawPath(path, paint);
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(1.8f); paint.setColor(ComponentStyle.NAVY); canvas.drawPath(path, paint);
            paint.setStyle(Paint.Style.FILL); canvas.drawCircle(15, 14, 5, paint);
            canvas.restoreToCount(save);
        }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
