package com.pindrop.platform;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import com.pindrop.data.GeoPoint;
import java.util.ArrayList;
import java.util.List;

/** One foreground location request, canceled on navigation; no location is persisted. */
public final class LocationProvider {
    public interface Callback {
        void onSuccess(GeoPoint point);
        void onError(String message);
    }

    private final Context context;
    private final LocationManager manager;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private LocationListener listener;
    private Runnable timeout;
    private Callback callback;
    private long generation;

    public LocationProvider(Context context) {
        this.context = context.getApplicationContext();
        manager = (LocationManager) this.context.getSystemService(Context.LOCATION_SERVICE);
    }

    /** Both callbacks run on the main thread. Starting a request cancels its predecessor. */
    @SuppressLint("MissingPermission")
    public void currentLocation(Callback callback) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            handler.post(() -> currentLocation(callback));
            return;
        }
        cancel();
        this.callback = callback;
        final long requestGeneration = generation;
        boolean coarse = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        boolean precise = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        if (!coarse && !precise) { fail("Allow location access to play within 50 km of you."); return; }
        if (manager == null) { fail("Device location is unavailable. Please choose Worldwide."); return; }
        List<String> providers = new ArrayList<>();
        try {
            for (String provider : manager.getProviders(true)) {
                if (LocationManager.NETWORK_PROVIDER.equals(provider) || "fused".equals(provider)
                        || (precise && LocationManager.GPS_PROVIDER.equals(provider))) providers.add(provider);
            }
        } catch (SecurityException ignored) { fail("Location permission changed. Allow location access and try again."); return; }
        if (providers.isEmpty()) { fail("Turn on device location, then try local mode again."); return; }
        Location cached = null;
        for (String provider : providers) {
            try {
                Location candidate = manager.getLastKnownLocation(provider);
                if (usable(candidate) && (cached == null || candidate.getAccuracy() < cached.getAccuracy())) cached = candidate;
            } catch (SecurityException | IllegalArgumentException ignored) { /* Try another permitted provider. */ }
        }
        if (cached != null) { succeed(cached); return; }
        listener = new LocationListener() {
            @Override public void onLocationChanged(Location location) {
                if (requestGeneration == generation && usable(location)) succeed(location);
            }
            @Override public void onProviderEnabled(String provider) { }
            @Override public void onProviderDisabled(String provider) { }
            @Override public void onStatusChanged(String provider, int status, Bundle extras) { }
        };
        int registered = 0;
        for (String provider : providers) {
            try { manager.requestLocationUpdates(provider, 1000L, 0f, listener, Looper.getMainLooper()); registered++; }
            catch (SecurityException | IllegalArgumentException ignored) { /* Providers may change during registration. */ }
        }
        if (registered == 0) { fail("Device location is unavailable. Check location permission and try again."); return; }
        timeout = () -> {
            if (requestGeneration == generation) fail("Could not find your location. Move near a window, check device location, and try again.");
        };
        handler.postDelayed(timeout, 15_000L);
    }

    public void cancel() {
        if (Looper.myLooper() != Looper.getMainLooper()) { handler.post(this::cancel); return; }
        generation++;
        if (timeout != null) handler.removeCallbacks(timeout);
        timeout = null;
        if (manager != null && listener != null) {
            try { manager.removeUpdates(listener); } catch (SecurityException | IllegalArgumentException ignored) { }
        }
        listener = null;
        callback = null;
    }

    private void succeed(Location location) {
        Callback target = callback;
        GeoPoint point = new GeoPoint(location.getLatitude(), location.getLongitude());
        cancel();
        if (target != null) target.onSuccess(point);
    }

    private void fail(String message) {
        Callback target = callback;
        cancel();
        if (target != null) target.onError(message);
    }

    private static boolean usable(Location location) {
        if (location == null) return false;
        double latitude = location.getLatitude(), longitude = location.getLongitude();
        long age = SystemClock.elapsedRealtimeNanos() - location.getElapsedRealtimeNanos();
        return !Double.isNaN(latitude) && !Double.isInfinite(latitude) && !Double.isNaN(longitude) && !Double.isInfinite(longitude)
                && latitude >= -90 && latitude <= 90 && longitude >= -180 && longitude <= 180
                && age >= 0 && age <= 120_000_000_000L && location.hasAccuracy()
                && location.getAccuracy() >= 0 && location.getAccuracy() <= 5000f;
    }
}
