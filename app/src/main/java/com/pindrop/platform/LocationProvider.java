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
    private static final long TIMEOUT_MS = 15_000L;
    private static final long MAX_AGE_NANOS = 120_000_000_000L; // 2 minutes
    private static final float MAX_ACCURACY_METERS = 5000f;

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

    /*
     * Marshals onto the main thread and increments a generation counter (via cancel()) so
     * stale GPS callbacks or timeouts from an earlier game can never fire into a new one.
     * Checks cached last-known fixes first for an instant start, falling back to a single
     * bounded 15-second live request across all permitted providers.
     *
     * Connects to: LocationProvider.cancel(), LocationProvider.usable(), succeed(), fail(),
     * and GameViewModel.start().
     */
    @SuppressLint("MissingPermission")
    public void currentLocation(Callback callback) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            handler.post(() -> currentLocation(callback));
            return;
        }
        cancel();
        this.callback = callback;
        final long requestGeneration = generation;
        boolean coarse = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        boolean precise = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        if (!coarse && !precise) {
            fail("Allow location access to play within 50 km of you.");
            return;
        }
        if (manager == null) {
            fail("Device location is unavailable. Please choose Worldwide.");
            return;
        }
        List<String> providers = new ArrayList<>();
        try {
            for (String provider : manager.getProviders(true)) {
                if (LocationManager.NETWORK_PROVIDER.equals(provider) || "fused".equals(provider)
                        || (precise && LocationManager.GPS_PROVIDER.equals(provider))) {
                    providers.add(provider);
                }
            }
        } catch (SecurityException ignored) {
            fail("Location permission changed. Allow location access and try again.");
            return;
        }
        if (providers.isEmpty()) {
            fail("Turn on device location, then try local mode again.");
            return;
        }
        Location cached = null;
        for (String provider : providers) {
            try {
                Location candidate = manager.getLastKnownLocation(provider);
                if (usable(candidate) && (cached == null || candidate.getAccuracy() < cached.getAccuracy())) {
                    cached = candidate;
                }
            } catch (SecurityException | IllegalArgumentException ignored) {
                /* Try another permitted provider. */
            }
        }
        if (cached != null) {
            succeed(cached);
            return;
        }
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
            try {
                manager.requestLocationUpdates(provider, 1000L, 0f, listener, Looper.getMainLooper());
                registered++;
            } catch (SecurityException | IllegalArgumentException ignored) {
                /* Providers may change during registration. */
            }
        }
        if (registered == 0) {
            fail("Device location is unavailable. Check location permission and try again.");
            return;
        }
        timeout = () -> {
            if (requestGeneration == generation) {
                fail("Could not find your location. Move near a window, check device location, and try again.");
            }
        };
        handler.postDelayed(timeout, TIMEOUT_MS);
    }

    /*
     * Increments generation and tears down both the timeout runnable and LocationManager
     * listener so the GPS radio is never left running after leaving or finishing a request.
     *
     * Connects to: LocationProvider.currentLocation(), succeed(), fail(), and
     * GameViewModel.cancelWork().
     */
    public void cancel() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            handler.post(this::cancel);
            return;
        }
        generation++;
        if (timeout != null) handler.removeCallbacks(timeout);
        timeout = null;
        if (manager != null && listener != null) {
            try { manager.removeUpdates(listener); }
            catch (SecurityException | IllegalArgumentException ignored) { }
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

    /*
     * Delegates coordinate range validation to GeoPoint.isValid() so bounds checks live in one
     * place, and filters out stale (>2 min) or overly coarse (>5 km) fixes using monotonic
     * elapsedRealtimeNanos() (immune to wall-clock changes).
     *
     * Connects to: GeoPoint.isValid() and LocationProvider.currentLocation().
     */
    private static boolean usable(Location location) {
        if (location == null) return false;
        long age = SystemClock.elapsedRealtimeNanos() - location.getElapsedRealtimeNanos();
        return GeoPoint.isValid(location.getLatitude(), location.getLongitude())
                && age >= 0 && age <= MAX_AGE_NANOS
                && location.hasAccuracy()
                && location.getAccuracy() >= 0
                && location.getAccuracy() <= MAX_ACCURACY_METERS;
    }
}