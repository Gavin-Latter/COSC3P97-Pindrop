package com.pindrop.ui.components;

import android.content.Context;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.pindrop.data.GeoMath;
import com.pindrop.data.GeoPoint;
import com.pindrop.ui.Ui;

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

import java.io.File;
import java.util.Arrays;
import java.util.Objects;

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
                choose(new GeoPoint(GeoMath.clamp(point.getLatitude(), -85, 85),
                        GeoMath.normalizeLongitude(point.getLongitude())));
                return true;
            }
            @Override public boolean longPressHelper(org.osmdroid.util.GeoPoint point) { return false; }
        }));
        addView(map, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        guessMarker = marker("Your guess", Ui.MINT);
        answerMarker = marker("Actual location", Ui.CORAL);
        route = new Polyline(map);
        route.getOutlinePaint().setColor(0xFF39514A);
        route.getOutlinePaint().setStrokeWidth(Ui.dp(context, 3));
        route.setGeodesic(true);
        route.setInfoWindow(null);

        LinearLayout controls = new LinearLayout(context);
        controls.setOrientation(LinearLayout.VERTICAL);
        Button zoomIn = Ui.compactButton(context, "+", "Zoom map in");
        zoomIn.setTextSize(24);
        zoomIn.setOnClickListener(v -> map.getController().zoomIn());
        controls.addView(zoomIn, new LinearLayout.LayoutParams(Ui.dp(context, 48), Ui.dp(context, 48)));
        Button zoomOut = Ui.compactButton(context, "−", "Zoom map out");
        zoomOut.setTextSize(24);
        zoomOut.setOnClickListener(v -> map.getController().zoomOut());
        LinearLayout.LayoutParams zoomParams = new LinearLayout.LayoutParams(Ui.dp(context, 48), Ui.dp(context, 48));
        zoomParams.topMargin = Ui.dp(context, 5);
        controls.addView(zoomOut, zoomParams);
        pinCenter = Ui.compactButton(context, "Pin center", "Place your guess at the center of the map");
        pinCenter.setOnClickListener(v -> {
            if (answer == null) choose(new GeoPoint(
                    GeoMath.clamp(map.getMapCenter().getLatitude(), -85, 85),
                    GeoMath.normalizeLongitude(map.getMapCenter().getLongitude())));
        });
        LinearLayout.LayoutParams pinParams = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, Ui.dp(context, 48));
        pinParams.topMargin = Ui.dp(context, 7);
        controls.addView(pinCenter, pinParams);
        LayoutParams controlsParams = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        controlsParams.setMargins(Ui.dp(context, 10), Ui.dp(context, 10), Ui.dp(context, 10), Ui.dp(context, 10));
        addView(controls, controlsParams);

        legend = new LinearLayout(context);
        legend.setOrientation(LinearLayout.HORIZONTAL);
        legend.setPadding(Ui.dp(context, 10), Ui.dp(context, 7), Ui.dp(context, 10), Ui.dp(context, 7));
        legend.setBackground(Ui.background(context, 0xF7FFFFFF, 10));
        addLegendItem("Your guess", Ui.MINT);
        addLegendItem("Actual", Ui.CORAL);
        LayoutParams legendParams = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        legendParams.setMargins(Ui.dp(context, 10), Ui.dp(context, 10), Ui.dp(context, 10), 0);
        addView(legend, legendParams);
        legend.setVisibility(GONE);

        TextView attribution = Ui.label(context, "© OpenStreetMap contributors", 10, Ui.DEEP);
        attribution.setPadding(Ui.dp(context, 6), Ui.dp(context, 4), Ui.dp(context, 6), Ui.dp(context, 4));
        attribution.setBackgroundColor(0xEEFFFFFF);
        attribution.setContentDescription("OpenStreetMap attribution. Opens the copyright page.");
        attribution.setOnClickListener(v -> Ui.openUrl(context, "https://www.openstreetmap.org/copyright"));
        addView(attribution, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START));
    }

    public void setOnGuessListener(OnGuessListener listener) { this.listener = listener; }
    public MapView getMapView() { return map; }

    /*
     * Uses Objects.equals() so null-safe equality delegates directly to GeoPoint.equals().
     * Skips redundant overlay redraws when the timer refreshes state with the same guess.
     *
     * Connects to: GeoPoint.equals(), choose(), Screens.Play.update(), and Screens.Result.
     */
    public void setGuess(GeoPoint point) {
        if (Objects.equals(guess, point)) return;
        guess = point;
        updateOverlays();
        if (answer != null) { fitPending = true; post(this::fitResults); }
    }

    /*
     * Uses Objects.equals() to delegate equality to GeoPoint.equals() while safely
     * handling null (active gameplay) vs non-null (result screen).
     *
     * Connects to: GeoPoint.equals() and Screens.Result.showRound().
     */
    public void setAnswer(GeoPoint point) {
        if (Objects.equals(answer, point)) return;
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

    /*
     * Uses GeoMath.normalizeLongitude() so wrapped world-map panning always saves a
     * canonical [-180, 180] longitude into the instance-state Bundle.
     *
     * Connects to: GeoMath.normalizeLongitude(), restoreCameraState(), and Screens.Play.
     */
    public Bundle saveCameraState() {
        Bundle state = new Bundle();
        state.putDouble("lat", map.getMapCenter().getLatitude());
        state.putDouble("lon", GeoMath.normalizeLongitude(map.getMapCenter().getLongitude()));
        state.putDouble("zoom", map.getZoomLevelDouble());
        return state;
    }

    /*
     * Uses GeoMath.clamp() and GeoMath.normalizeLongitude() to guard against out-of-bounds
     * Web Mercator latitudes (±85°) or invalid zoom levels when restoring a saved camera Bundle.
     *
     * Connects to: GeoMath.clamp(), GeoMath.normalizeLongitude(), saveCameraState(), and
     * Screens.Play.show().
     */
    public void restoreCameraState(Bundle state) {
        if (state == null || released) return;
        cameraRestored = true;
        map.getController().setCenter(new org.osmdroid.util.GeoPoint(
                GeoMath.clamp(state.getDouble("lat"), -85, 85),
                GeoMath.normalizeLongitude(state.getDouble("lon"))));
        map.getController().setZoom(GeoMath.clamp(state.getDouble("zoom", 2.5), 2, 19));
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

    /*
     * Manually computes the midpoint and zoom when the guess and answer cross the ±180°
     * antimeridian (where osmdroid's BoundingBox zooms out too far), using
     * GeoMath.normalizeLongitude() and GeoMath.clamp() to keep the camera valid.
     *
     * Connects to: GeoMath.normalizeLongitude(), GeoMath.clamp(), setGuess(), setAnswer(),
     * and onSizeChanged().
     */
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
            map.getController().setCenter(new org.osmdroid.util.GeoPoint(
                    (guess.latitude + answer.latitude) / 2,
                    GeoMath.normalizeLongitude((a + b) / 2)));
            double span = Math.max(0.02, Math.max(Math.abs(guess.latitude - answer.latitude), 360 - longitudeSpan));
            map.getController().setZoom(GeoMath.clamp(Math.log(360 / span) / Math.log(2) - 0.8, 2, 14));
        } else {
            map.zoomToBoundingBox(BoundingBox.fromGeoPoints(Arrays.asList(osm(guess), osm(answer))), false, Ui.dp(getContext(), 52), 14.0, null);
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
        TextView label = Ui.label(getContext(), "● " + text, 11, Ui.DEEP);
        android.text.SpannableString styled = new android.text.SpannableString("● " + text);
        styled.setSpan(new android.text.style.ForegroundColorSpan(color), 0, 1, 0);
        label.setText(styled);
        label.setShadowLayer(Ui.dp(getContext(), 0.5f), 0, 0, 0xFF172A34);
        label.setPadding(0, 0, Ui.dp(getContext(), 10), 0);
        legend.addView(label);
    }

    private static org.osmdroid.util.GeoPoint osm(GeoPoint point) {
        return new org.osmdroid.util.GeoPoint(point.latitude, point.longitude);
    }
}