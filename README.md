# Pindrop

An Android geography game: inspect a street photo, place a pin on the map, and earn points for getting close. The application is written in Java with native Android Views, Mapillary imagery, and an OpenStreetMap map rendered by osmdroid. Gradle configuration uses Groovy build scripts.

## Run in Android Studio

1. Open this repository's root folder in Android Studio. The project targets API 37 and supports Android 6.0 / API 23 onward. Its wrapper uses Gradle 9.6.0 and its daemon configuration requests Java 25; application source and bytecode target Java 11. Use the installed Android SDK platform 37 and Java 25 toolchain.
2. After updating to the Java version of the project, click **Sync Now**, or **File → Sync Project with Gradle Files**, then rebuild the project. Select the `debug` build variant for `app`.
3. Select an existing emulator or connected Android device, select the `app` configuration, and click **Run**.
4. Open **Settings** (or tap the summary stats card on the Home screen) to choose Practice or Live, game length, timer, horizon, and photo type. The default game has five rounds and 60 seconds per round.

For the course, Android 6.0 / API 23 runtime support is the requirement: `minSdk` remains 23, and the Java app is tested on that version. The newer `compileSdk` is used by the AndroidX dependencies during compilation; it does not require an API 37 phone or emulator to run the app.

The app works without a Mapillary token in **Practice**: five bundled flat photos from Tokyo, San Francisco, Amsterdam, Paris, and Cape Town. Practice offers 1, 3, or 5 rounds and does not repeat a photo within a game. The photos are bundled, but loading uncached map tiles still needs internet access.

## Live imagery

Pindrop uses a Bring-Your-Own-Token (BYOT) flow for live play. Register an application through [Mapillary's developer dashboard](https://www.mapillary.com/dashboard/developers), obtain its **client access token** (not the client secret), and enter it in the app's **Settings**. Tokens are stored exclusively on-device, encrypted with a non-exportable AES-GCM key held in Android Keystore (`TokenStore`); app backups are disabled. Never commit a real token to version control.

- **Worldwide** samples a curated set of 24 urban regions with good coverage, then picks an eligible image. It is not a uniform sample of the Earth's surface.
- **Nearby · 50 km** requests foreground location permission when starting a game and acquires a single unpersisted location fix (15-second timeout, max 2-minute age, max 5 km accuracy). Every selected image must be within 50 km of the acquired location; sampled search areas can have gaps in coverage. Location services must be enabled. Permission failures, unavailable fixes, and sparse imagery offer a retry path.
- **Flat photos** support dragging, pinch zoom (1×–6×), and on-screen zoom/reset controls. **360° panoramas** request spherical Mapillary imagery with OpenSfM `computed_rotation` metadata for horizon-leveled OpenGL ES 2.0 rendering; an 8-second rendering watchdog and flat-photo fallback are provided if 360° rendering fails. Nearby and panoramas require Live mode.
- Live games offer 1, 3, 5, 10, or 20 rounds. The timer choices are 30, 60, 90, 120, or 180 seconds per round. The monotonic clock starts only after the photo renders its first frame. When time expires, the current pin is scored; no pin earns zero.

## How it works: API, image fetching, and rendering

Each live round runs through a three-stage off-UI-thread pipeline so networking, decoding, and GPU work never block Android's main thread.

### 1. Mapillary API search and prefetching
When a round starts, `GameViewModel` dispatches a search to a 2-thread worker executor via `PhotoRepository`:

- **Region sampling:** Worldwide mode shuffles 24 curated urban regions and offsets each center by up to 1.5 km. Nearby mode picks the user's fix plus 11 area-uniform random points (`sqrt(random) × 47 km`) so search boxes cover the 50 km disk evenly. `GeoMath.searchBoxes()` converts each center into a 0.05° × 0.05° bounding box, splitting boxes that cross the antimeridian.
- **Graph API request (`MapillaryClient`):** Sends an HTTPS `GET` to `https://graph.mapillary.com/images` requesting `limit=50`, `is_pano`, and only the fields needed (`id`, `computed_geometry`, `geometry`, `thumb_2048_url`, `thumb_1024_url`, `creator`, `camera_type`, `computed_rotation`). Requests include `Authorization: OAuth <token>`, disable HTTP redirects so the token is never forwarded to third-party hosts, cap response bodies at 1.5M characters, and clamp connect/read timeouts (8s/10s) to a 45-second overall search budget.
- **Error handling and filtering (`MapillaryPhotoParser`):** Auth failures (HTTP 401/403, API codes 102/190) and rate limits (HTTP 429, codes 4/17/32/613) stop retries immediately with an actionable message; 5xx errors, timeouts, and empty boxes retry the next sampled region. Returned records are kept only if they have a numeric ID not yet played in this game, valid coordinates (preferring `computed_geometry`), an HTTPS `thumb_2048_url` or `thumb_1024_url`, and a non-empty creator username for CC BY-SA attribution. In 360° mode, panoramas without OpenSfM `computed_rotation` data are skipped so every spherical round can be horizon-leveled.
- **Next-round prefetch:** As soon as a round's metadata resolves, `GameViewModel` speculatively fetches the next round's metadata in the background so transitions between rounds feel instant.

### 2. Image fetching and decoding
Once `StreetPhotoView` receives a `StreetPhoto`, it loads the image on a separate 2-thread `IMAGES` executor via `PhotoBitmapLoader`:

- Checks a shared 24 MB in-memory `LruCache` keyed by URI.
- Reads bundled Practice photos from Android assets (`file:///android_asset/` or `asset:///`) or downloads live thumbnails over HTTPS (15s connect / 20s read timeout, 24 MB size cap). The Mapillary OAuth token is **never** attached to image downloads.
- Decodes in two passes: reads image bounds first (`inJustDecodeBounds = true`), then calculates a power-of-2 `inSampleSize` so width and height are ≤ 2048 px. This satisfies OpenGL ES 2.0's guaranteed max texture size and keeps memory bounded on Android 6.0 / API 23 devices.

### 3. Rendering and timer start
`StreetPhotoView` mounts either `ZoomablePhotoView` or `PanoramaTextureView` behind the shared `PhotoRenderer` interface and `PhotoGestureController` (unifying drag, pinch zoom, and the `−` / `+` / `Reset` controls):

- **Flat photos (`ZoomablePhotoView`):** Renders the letterbox-fitted bitmap on an Android `Canvas` with 1×–6× zoom and bounded panning.
- **360° panoramas (`PanoramaTextureView` + `SphereRenderer`):** Uses a `TextureView` instead of `GLSurfaceView` so rounded-corner outline clipping works on API 23, backed by a dedicated `HandlerThread` managing EGL14 and OpenGL ES 2.0 on demand (coalescing drag frames with an `AtomicBoolean`). `SphereRenderer` uploads the equirectangular bitmap as a 2D texture and runs a full-screen fragment-shader ray-caster. It converts Mapillary's 3-float OpenSfM `computed_rotation` axis-angle vector via Rodrigues' formula into a 3×3 `uLevel` matrix to level tilted camera horizons and orient the initial camera yaw down the street.
- **Fair countdown and fallback:** The active renderer mounts at `0.01f` alpha so Android still draws the first frame. Only after the first Canvas draw or `eglSwapBuffers()` completes does `StreetPhotoView` fade the image in over 180 ms, cancel the 8-second OpenGL watchdog, and notify `GameViewModel.photoReady()` to start the round timer. If hardware acceleration or OpenGL fails (or times out), the error panel offers a **View flat photo** fallback using the already-decoded bitmap.

## Playing and scoring

Inspect the photo, open the map, drag or zoom, and tap to place a pin. **Pin center** offers another way to select the map center. Submit the guess to reveal both pins, their connecting line, distance, photo attribution, and round score. After the last round, review the total and per-round breakdown, replay, or return home. Settings and the personal best are stored on the device; the current session uses a `ViewModel` and `SessionBundleCodec` for state restoration across configuration changes.

Distances use the haversine great-circle formula with Earth radius 6,371.0088 km. Each round awards up to 5,000 points:

```text
distance <= 0.025 km: 5,000
otherwise: round(5,000 × exp(-distanceKm / scale))
scale = 2,000 km in Worldwide; 15 km in Nearby
```

Scores are clamped to 0–5,000. A five-round game's maximum is 25,000.

## Build and checks

From the repository root on Windows:

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

Debug APK: `app/build/outputs/apk/debug/app-debug.apk`. With an emulator or Android device connected:

```powershell
.\gradlew.bat :app:connectedDebugAndroidTest
```

The Java debug and unsigned release builds, 14 Java unit tests, and Android lint passed. All eight Java device tests passed on Android 6.0 / API 23, covering a complete practice game, Activity recreation, timeouts, saved state, encrypted settings, and rendered panorama pixels changing after a drag. The converted Java app was also tested with live worldwide flat photos, a real 360° panorama and map overlay, and nearby play around an emulator location in Toronto. The nearby image was approximately 61 m from the injected location, within the 50 km limit. Physical-device GPS and long play sessions remain untested.

If Gradle's device-test report collector encounters an API 23 output-directory issue, tests can also be run directly with Android's instrumentation runner after building the debug app and test APK:

```powershell
.\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest
adb -s YOUR_DEVICE install -r app/build/outputs/apk/debug/app-debug.apk
adb -s YOUR_DEVICE install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s YOUR_DEVICE shell am instrument -w com.pindrop.test/androidx.test.runner.AndroidJUnitRunner
```

## Code layout

| Location | Responsibility |
| --- | --- |
| `MainActivity.java` | Thin lifecycle shell: edge-to-edge insets, location permissions, back handling, and exit prompts |
| `Screens.java` | Home, Settings, Play, Result, Final, Loading, and Error screens with in-place updates |
| `GameViewModel.java`, `GameState.java`, `Screen.java` | LiveData game state machine, worker executors, monotonic timer, and next-round prefetch |
| `data/PhotoRepository.java`, `MapillaryClient.java`, `MapillaryPhotoParser.java` | Practice-deck routing, region sampling, Mapillary Graph API HTTP client, and JSON parsing |
| `data/GeoMath.java`, `PracticeDeck.java`, models | Haversine/scoring math, antimeridian search boxes, practice deck, and immutable game models |
| `platform/SettingsStore.java`, `TokenStore.java`, `SessionBundleCodec.java`, `LocationProvider.java` | Preferences/best-score storage, Android Keystore AES-GCM token encryption, `Bundle` state codec, and foreground GPS |
| `ui/Ui.java`, `GlobeView.java` | Shared dark-theme view builders, styling helpers, sticky footer, and Home globe illustration |
| `ui/components/GuessMap.java`, `PinDrawable.java` | osmdroid map, pin selection, answer reveal, distance line, and custom teardrop pin |
| `ui/components/StreetPhotoView.java`, `PhotoBitmapLoader.java`, `PhotoRenderer.java`, `PhotoGestureController.java` | Async photo loading/caching, shared zoom/drag gestures, watchdog, and flat fallback |
| `ui/components/ZoomablePhotoView.java`, `PanoramaTextureView.java`, `SphereRenderer.java` | Flat letterbox viewer and OpenGL ES 2.0 horizon-leveled 360° spherical renderer |
| `app/src/main/assets/practice/` | Practice photos and their attribution/license manifest |
| `build.gradle`, `settings.gradle`, `app/build.gradle` | Groovy build, repositories, Android configuration, and dependencies |

Paths in the first ten rows are relative to `app/src/main/java/com/pindrop/`.

## Maps, imagery, and credits

The map uses standard OpenStreetMap tiles through osmdroid, with an identifying app User-Agent, device cache, and visible **© OpenStreetMap contributors** attribution linked to the [copyright page](https://www.openstreetmap.org/copyright). Use the standard service for interactive viewing in accordance with its [tile usage policy](https://operations.osmfoundation.org/policies/tiles/); large-scale distribution should use a suitable tile provider. The app does not prefetch map regions or offer offline map downloads.

Round results credit each photograph's contributor and link to the original image and license. Bundled photograph sources, camera coordinates, resizing notes, and individual licenses are listed in [practice/CREDITS.md](app/src/main/assets/practice/CREDITS.md). The practice photographs retain their respective Creative Commons licenses; they are separate assets from the application code.

Primary references: [Mapillary API documentation](https://www.mapillary.com/developer/api-documentation/) (may require login), [official Mapillary SDK entity API](https://mapillary.github.io/mapillary-python-sdk/docs/mapillary.config.api/mapillary.config.api.entities/), [Mapillary attribution guidance](https://help.mapillary.com/hc/en-us/articles/115001770409-CC-BY-SA-license-for-open-data), and [osmdroid](https://github.com/osmdroid/osmdroid).
