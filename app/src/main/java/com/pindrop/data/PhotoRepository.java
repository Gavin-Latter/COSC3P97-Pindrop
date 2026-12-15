package com.pindrop.data;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.Set;

/** Blocking repository: coordinates practice-deck selection and live region sampling. */
public final class PhotoRepository {
    private static final long SEARCH_BUDGET_NANOS = 45_000_000_000L;
    private static final List<GeoPoint> WORLD_REGIONS = Collections.unmodifiableList(Arrays.asList(
            new GeoPoint(52.372, 4.893), new GeoPoint(48.858, 2.347), new GeoPoint(51.507, -0.128),
            new GeoPoint(40.714, -74.006), new GeoPoint(37.788, -122.409), new GeoPoint(43.653, -79.383),
            new GeoPoint(35.660, 139.701), new GeoPoint(37.566, 126.978), new GeoPoint(25.033, 121.565),
            new GeoPoint(-33.868, 151.209), new GeoPoint(-37.814, 144.963), new GeoPoint(-36.848, 174.763),
            new GeoPoint(-33.920, 18.424), new GeoPoint(-23.550, -46.633), new GeoPoint(-34.604, -58.382),
            new GeoPoint(19.433, -99.133), new GeoPoint(38.722, -9.139), new GeoPoint(41.389, 2.170),
            new GeoPoint(59.329, 18.069), new GeoPoint(52.520, 13.405), new GeoPoint(60.170, 24.938),
            new GeoPoint(1.290, 103.852), new GeoPoint(13.756, 100.501), new GeoPoint(50.075, 14.438)
    ));

    private final Random random;
    private final MapillaryClient client;

    public PhotoRepository() { this(new Random(), new MapillaryClient()); }

    public PhotoRepository(Random random) { this(random, new MapillaryClient()); }

    PhotoRepository(Random random, MapillaryClient client) {
        this.random = Objects.requireNonNull(random, "random");
        this.client = Objects.requireNonNull(client, "client");
    }

    /*
     * Routes Practice rounds to the bundled PracticeDeck and live rounds through a
     * 45-second deadline-bounded region loop, delegating HTTP and JSON work to
     * MapillaryClient so this class only owns selection and retry policy.
     *
     * Connects to: PracticeDeck.photos, GeoMath.searchBoxes(), GeoMath.distanceKm(),
     * MapillaryClient.query(), searchCenters(), checkInterrupted(), and
     * GameViewModel (loadNext() & prepareNext()).
     */
    public StreetPhoto nextPhoto(String token, GameSettings settings, GeoPoint localCenter,
                                 Set<String> excludedIds) throws PhotoLoadException {
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(excludedIds, "excludedIds");
        checkInterrupted();
        if (settings.practice) {
            if (settings.mode == GameMode.LOCAL) {
                throw new PhotoLoadException("Local mode needs live Mapillary photos. Choose World practice, or add a token in Settings and turn practice off.");
            }
            if (settings.panorama) {
                throw new PhotoLoadException("The practice deck contains flat photos. Turn panoramas off, or use live Mapillary photos.");
            }
            List<StreetPhoto> remaining = new ArrayList<>();
            for (StreetPhoto photo : PracticeDeck.photos) {
                if (!excludedIds.contains(photo.id)) remaining.add(photo);
            }
            // UI limits practice games to PracticeDeck.photos.size() rounds; a later caller can deliberately cycle the deck.
            List<StreetPhoto> deck = remaining.isEmpty() ? PracticeDeck.photos : remaining;
            return deck.get(random.nextInt(deck.size()));
        }
        String cleanToken = token == null ? "" : token.trim();
        if (cleanToken.isEmpty()) {
            throw new PhotoLoadException("Add your Mapillary client access token in Settings, or turn on practice mode.");
        }
        if (cleanToken.indexOf('\r') >= 0 || cleanToken.indexOf('\n') >= 0) {
            throw new PhotoLoadException("The Mapillary token contains a line break. Paste the client access token again in Settings.");
        }

        if (!isValidToken(cleanToken)) {
            throw new PhotoLoadException("The Mapillary token contains invalid characters or spaces. Paste the client access token again in Settings.");
        }

        if (settings.mode == GameMode.LOCAL && localCenter == null) {
            throw new PhotoLoadException("Local mode needs your location. Allow location access and try again.");
        }

        List<GeoPoint> centers = searchCenters(settings.mode, localCenter);
        PhotoLoadException lastFailure = null;
        long deadline = System.nanoTime() + SEARCH_BUDGET_NANOS;
        for (GeoPoint center : centers) {
            checkInterrupted();
            if (System.nanoTime() >= deadline) break;
            for (SearchBox box : GeoMath.searchBoxes(center)) {
                checkInterrupted();
                if (System.nanoTime() >= deadline) break;
                List<StreetPhoto> photos;
                try {
                    photos = client.query(cleanToken, box, settings.panorama, deadline);
                } catch (PhotoLoadException cancelled) {
                    throw cancelled;
                } catch (MapillaryClient.ApiFailure failure) {
                    checkInterrupted();
                    // Auth and request-limit failures need action, not repeated region requests.
                    if (failure.stopRetries) throw new PhotoLoadException(failure.getMessage());
                    lastFailure = new PhotoLoadException(failure.getMessage());
                    continue;
                } catch (SocketTimeoutException timeout) {
                    checkInterrupted();
                    lastFailure = new PhotoLoadException("Mapillary took too long to respond. Check your connection and retry.");
                    continue;
                } catch (IOException failure) {
                    checkInterrupted();
                    // Transport messages can contain request details; never show them to players.
                    lastFailure = new PhotoLoadException("Could not reach Mapillary. Check your internet connection and retry.");
                    continue;
                } catch (Exception failure) {
                    checkInterrupted();
                    lastFailure = new PhotoLoadException("Mapillary returned an unreadable response. Try again shortly.");
                    continue;
                }
                checkInterrupted();
                List<StreetPhoto> eligible = new ArrayList<>();
                for (StreetPhoto photo : photos) {
                    if (!excludedIds.contains(photo.id) && photo.isPanorama == settings.panorama
                            && (settings.mode != GameMode.LOCAL
                            || GeoMath.distanceKm(localCenter, photo.location) <= GeoMath.LOCAL_RADIUS_KM)) {
                        eligible.add(photo);
                    }
                }
                if (!eligible.isEmpty()) return eligible.get(random.nextInt(eligible.size()));
            }
        }
        checkInterrupted();
        if (lastFailure != null) throw lastFailure;
        String kind = settings.panorama ? "panoramas" : "street photos";
        if (settings.mode == GameMode.LOCAL) {
            throw new PhotoLoadException("No new " + kind + " were found in the sampled areas within 50 km. Retry for different areas, try flat photos, or choose World mode.");
        }
        throw new PhotoLoadException("No new " + kind + " were found in the sampled regions. Retry to search different regions.");
    }

    /*
     * Refreshes an expired Mapillary CDN thumbnail URL for a single image ID under a 15-second
     * budget, reusing isValidToken() and player-safe exception mapping so transport details
     * never leak to the UI.
     *
     * Connects to: isValidToken(), MapillaryClient.refreshImageUrl(), checkInterrupted(), and
     * GameViewModel.refreshPhotoUrl().
     */
    public String refreshImageUrl(String token, String imageId) throws PhotoLoadException {
        checkInterrupted();
        String cleanToken = token == null ? "" : token.trim();
        if (!isValidToken(cleanToken)) {
            throw new PhotoLoadException("Add a valid Mapillary client access token in Settings.");
        }
        try {
            return client.refreshImageUrl(cleanToken, imageId, System.nanoTime() + 15_000_000_000L);
        } catch (PhotoLoadException cancelled) {
            throw cancelled;
        } catch (MapillaryClient.ApiFailure failure) {
            throw new PhotoLoadException(failure.getMessage());
        } catch (SocketTimeoutException timeout) {
            throw new PhotoLoadException("Mapillary took too long to refresh the photo link. Check your connection and retry.");
        } catch (IOException failure) {
            throw new PhotoLoadException("Could not reach Mapillary to refresh the photo. Check your connection and retry.");
        }
    }


    /*
     * Uses sqrt(random) radius weighting in LOCAL mode so sampled points are uniformly
     * distributed by area across the 47 km disk rather than clustering at the center.
     *
     * Connects to: GeoMath.destination() and nextPhoto().
     */
    private List<GeoPoint> searchCenters(GameMode mode, GeoPoint localCenter) {
        List<GeoPoint> centers = new ArrayList<>();
        if (mode == GameMode.LOCAL) {
            centers.add(localCenter);
            for (int i = 0; i < 11; i++) {
                centers.add(GeoMath.destination(localCenter, Math.sqrt(random.nextDouble()) * 47.0,
                        random.nextDouble() * 360));
            }
        } else {
            List<GeoPoint> regions = new ArrayList<>(WORLD_REGIONS);
            Collections.shuffle(regions, random);
            for (int i = 0; i < 12; i++) {
                centers.add(GeoMath.destination(regions.get(i), random.nextDouble() * 1.5,
                        random.nextDouble() * 360));
            }
        }
        return centers;
    }

    /*
     * Validates that a trimmed token is non-empty, within the 4096-character limit, and
     * composed solely of visible ASCII (0x21–0x7E) using a simple char loop instead of regex
     * so malformed tokens fail fast before HttpURLConnection.setRequestProperty() can throw
     * an IllegalArgumentException and trigger 12 wasted region retries.
     *
     * Connects to: PhotoRepository.nextPhoto() and TokenStore.saveToken().
     */
    public static boolean isValidToken(String token) {
        if (token == null || token.isEmpty() || token.length() > 4096) return false;
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            if (c < 0x21 || c > 0x7E) return false;
        }
        return true;
    }

    /*
     * Shared package-private cancellation guard reused by MapillaryClient so both classes
     * abort promptly with the same PhotoLoadException when a worker Future is cancelled.
     *
     * Connects to: nextPhoto(), MapillaryClient.query(), and MapillaryClient.readBody().
     */
    static void checkInterrupted() throws PhotoLoadException {
        if (Thread.currentThread().isInterrupted()) throw new PhotoLoadException("Photo search was cancelled.");
    }
}