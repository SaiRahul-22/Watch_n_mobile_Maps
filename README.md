# Watch Maps — phone navigation, watch viewer

Watch Maps is a two-app project for Android. The **phone app** does the work: location, place search, walking route, live progress, re-routing and watch tile serving. The **watch app** is a live viewer: map, route line, user marker, next turn, distance and time left. The watch has **no internet permission** and never downloads a map tile by itself.

Target watch: **Oppo Watch 46mm (OW19W8 / OW19W12), Wear OS 2.21, Android 9 (API 28), 402 × 476 rectangular screen, Snapdragon Wear 3100, 1 GB RAM, 8 GB storage.**

- Phone: Kotlin, Jetpack Compose, minSdk 26, targetSdk 34.
- Watch: Kotlin, Compose for Wear OS, minSdk 25, targetSdk 28.
- Shared: pure Kotlin/JVM module with tile math, protocol codecs, OSRM parsing, route projection, re-route logic, tile cache and rate limiter.
- Both apps use the same `applicationId` (`com.sairahul.watchmaps`) and the same signing key, so the Wear OS data layer can pair them.

## Download the APKs

The GitHub Release has both signed APKs:

- **Phone APK:** [WatchMaps-Phone-1.1.0.apk](https://github.com/SaiRahul-22/Watch_n_mobile_Maps/releases/download/v1.1.0/WatchMaps-Phone-1.1.0.apk)
- **Watch APK:** [WatchMaps-Watch-1.1.0.apk](https://github.com/SaiRahul-22/Watch_n_mobile_Maps/releases/download/v1.1.0/WatchMaps-Watch-1.1.0.apk)

Release page: <https://github.com/SaiRahul-22/Watch_n_mobile_Maps/releases/tag/v1.1.0>

### What changed in 1.1.0

- **Faster location fix:** the phone requests GPS and the network provider together and uses the newest last-known fix from any provider. This fixes the location button that stayed on "Looking for a GPS fix..." indoors.
- **Routing error fixed:** a route no longer starts from the world map center (which gave HTTP 400). If there is no fix yet, the app waits for one instead of failing.
- **Search suggestions:** places appear as you type. Pick one to see walking time and distance on the phone, and the route preview is sent to the watch.
- **Watch link sign:** the watch always shows a green **PHONE CONNECTED** or grey **PHONE NOT CONNECTED** badge at the top.
- **Watch route preview:** before you tap Start, the watch shows the route line, destination, distance and walking time.
- **Faster zoom:** more tile download threads and a larger in-memory tile cache on the phone map.
- **Clearer errors:** a place with no walking route says "No walking route found to this place." instead of a raw HTTP code.

Nothing is published on Google Play. Both apps are sideloaded.

## Install and connect — step by step

Do these steps in order. Keep the phone and the watch close to each other.

### 1. Install the phone app

1. On the Android phone, open the phone APK link above.
2. Download `WatchMaps-Phone-1.1.0.apk`.
3. Open the downloaded file. If Android asks, allow "Install unknown apps" for the browser or file manager.
4. Install and open **Watch Maps**.
5. Allow **Location** when the app asks. You can say "Not now" and still use the map and search. Tap the round location button later to ask again.

### 2. Prepare the watch for sideloading

1. On the watch, open **Settings → System → About** and tap **Build number** 7 times to unlock Developer options.
2. Open **Settings → Developer options** and turn on **ADB debugging**.
3. Connect the watch to the same Wi-Fi network as the phone.
4. On the watch, turn on **Debug over Wi-Fi** (in Developer options → Debugging over Wi-Fi). Keep the watch on this screen or note the IP address and port. The default port is **5555**.
5. Keep the watch screen on while installing.

### 3. Install the watch app with Wear Installer 2

1. On the phone, install **Wear Installer 2** (by Malcolm Bryant) from the Play Store, or use its APK if you already have it.
2. On the computer or phone, download `WatchMaps-Watch-1.1.0.apk` from the watch APK link above and put it on the phone.
3. Open **Wear Installer 2**, follow its setup steps, and enter the watch IP address and port **5555**. The watch and phone must be on the same Wi-Fi.
4. Select `WatchMaps-Watch-1.1.0.apk` and install it to the watch.
5. On the watch, find **Watch Maps** in the app list and open it.
6. When the watch asks for **Location**, allow it. This is optional. The watch uses its GPS only as a fallback when the phone has no fresh location. If you say no, everything else still works.

### 4. Connect the apps

1. Make sure the watch is paired with the phone with the Wear OS app. The Wear OS data layer uses Bluetooth or Wi-Fi; both is fine.
2. Open **Watch Maps on the phone**. It must stay in the foreground during a journey.
3. Look at the pill at the top of the phone map. It changes from **Watch not connected** to **Watch connected** when the watch app is open and the data layer link works.
4. Open **Watch Maps on the watch**. Within a few seconds the watch shows the map around the phone, and the top badge changes from grey **PHONE NOT CONNECTED** to green **PHONE CONNECTED**.

If the link does not connect:

- Keep both apps open and in the foreground.
- Check that the watch and phone are paired in the Wear OS app.
- Check that both apps were installed from this release. Both have package name `com.sairahul.watchmaps`.
- On phones with aggressive battery saving, allow Watch Maps to run in the foreground. Do not put the phone app in the background.
- On the phone, Google Play services is needed for the Wear OS data layer. The apps are not installed through Play.

## Use the apps

### Phone app

- **Map:** dark full-screen OpenStreetMap map. Drag to pan, pinch to zoom. The map follows you until you drag it away.
- **Round location button (bottom right):** centers the map on the phone location. Asks for Android 9-style runtime location permission when needed. If permission is blocked, it opens a dialog with a button to Android Settings.
- **Search button (bottom left):** type a place or address. Suggestions from Nominatim appear under the field as you type (after a short pause). Press **Search** or the keyboard search key for a full search.
  - Tap a suggestion or result to plan a walking route. The map zooms to the route and the bottom card shows distance and normal walking time.
  - The preview route, distance and time are sent to the watch right away, so the watch shows the route line and can follow it.
  - Tap **Start** on the phone to begin live navigation on both devices.
  - Tap the star to save a place. Saved and recent places appear when the search field is empty.
- **During navigation:** the bottom card shows the next turn, distance to it, distance left and time left. If you move more than 40 m off the route, the phone asks OSRM for a new route (at most once every 15 s). If the request fails, the old route stays on screen and the phone tries again later.
- **Arrival:** when you are within 25 m of the destination, the phone shows **Arrived** and the watch shows **Trip complete**. Tap **Done** on the phone to clear the route. The watch keeps the last map and route if the link drops. It clears the route only when the phone sends a stopped state.
- **Watch link pill (top left):** **Watch connected** or **Watch not connected**.
- **No internet banner:** shown at the top when the phone has no validated internet connection. The phone map keeps showing cached tiles. Search uses cached results if it has them. New routes need a connection.

### Watch app

- **Map:** full-screen dark map, drawn on a Compose `Canvas`. Drag to pan. The camera follows the user while follow mode is on.
- **`+` / `−` buttons (top right):** zoom in and zoom out. Targets are 50 dp, easy to press on the 1.91 inch screen.
- **`◎` button (top right, below zoom):** re-center on the user and turn follow mode back on.
- **Top left, link badge:** green dot and **PHONE CONNECTED** when the phone app is linked, grey dot and **PHONE NOT CONNECTED** when it is not.
- **Top left, next-turn card:** next instruction, distance to turn, and notes such as "Re-routing..." or "Phone offline: using saved route". Hidden when idle.
- **Bottom:** distance left, time left, destination, and the map attribution. The attribution **© OpenStreetMap contributors** is always visible.
- **Route preview:** after you pick a place on the phone, the watch fits the whole route on screen and shows its distance, walking time and destination with "Route ready · Start on phone".
- **Grey PHONE NOT CONNECTED badge:** shown when no state message has arrived for 10 s. The last map, route line, marker, next turn and summary stay on screen. Cached tiles remain visible and panning/zooming still works.
- **When the watch screen turns off or the app goes to the background:** the watch stops its ticker, tile requests, GPS fallback and UI updates. It reconnects when it is visible again.
- **When the phone app goes to the background:** the phone stops GPS, network monitoring, heartbeats and watch answers. The watch shows **PHONE NOT CONNECTED** after 10 s and keeps the last view. Bring the phone app back to the foreground to continue.

## How the phone and watch talk

Both apps use the **Wear OS data layer** (Google Play services on both devices).

| Purpose | Mechanism | Path / payload |
| --- | --- | --- |
| Watch is awake | Message, watch → phone, every 2 s | `/wm/hello`, `"1"` |
| Live state | Message, phone → watch, on each fix and every 3 s heartbeat | `/wm/state`, JSON `LiveState` |
| Ask for a tile | Message, watch → phone | `/wm/tile_request`, `"z/x/y"` |
| Tile image | Channel, phone → watch | `/wm/tile/z/x/y/requestId`, PNG/JPEG bytes |
| Route | Channel, phone → watch | `/wm/route/version/requestId`, JSON `RouteData` |
| Ask for the route again | Message, watch → phone | `/wm/request_route` |
| Watch GPS fallback | Message, watch → phone | `/wm/watch_location`, JSON `WatchLocation` |

Key rules:

- **Messages are for small commands and data** (under a few hundred bytes for state). **Channels are for tiles and routes.**
- **Tiles are requested by z/x/y only for tiles currently visible on the watch.** The watch checks its disk cache first. A tile already on disk is never requested again. If a tile is still missing, the watch retries after 8 s while the phone link is up.
- **The watch disk cache** is `filesDir/tiles/z/x/y.tile`, up to 48 MB, least-recently-used eviction. Decoded tiles are held in memory (up to 36 tiles) only for drawing.
- **Pre-send at navigation start:** when the user taps **Start**, the phone checks tiles that are **already in its own tile cache** along the route corridor (zooms 14–18, sampled about every 80 m, at most 160 tiles) and sends those to the watch over channels. It does **not** download new tiles ahead of time. OpenStreetMap's tile usage policy forbids bulk prefetching. Missing tiles are fetched on demand as you move.
- **Route delivery:** the phone sends the route over a channel when you pick a destination (preview), when navigation starts, on re-route, and whenever the watch asks. The watch accepts a route only when its version matches the `routeVersion` in the latest state message. If a channel beats the state message, the watch asks again; nothing is lost.
- **Route line and user marker:** the phone sends the route once as a list of points. The watch draws the line and moves the user marker itself on every state update (every 2–5 s while moving).
- **Phone location is the main source: GPS and the network provider run together, and the newest last-known fix is used at start. Watch GPS is only a fallback.** The state includes `locationSource` (`phone` or `watch`) and `locationAtMs`. The watch starts its own GPS only while navigating, while the phone link is up, and when the phone fix is older than 10 s, missing, or already coming from the watch. The phone accepts a watch fix only when its own phone fix is older than 8 s and the watch fix is no older than 30 s. When the phone GPS is fresh again, the watch GPS stops.
- **Battery:** the phone requests GPS every 2 s while moving and slows to every 5 s after 15 s still. Both apps stop active work when they are not visible. No background location service, no foreground service, no wake locks.
- **Offline:** the watch has no internet permission. If the phone has no internet, the phone still talks to the watch over the local data layer, keeps the current route and cached tiles, and shows a note when navigation is running. Re-routing needs the routing server. If it fails, the old route stays and the phone retries after its cooldown.

## Map, search and route services

| Service | Used for | Cost / key | Rules followed |
| --- | --- | --- | --- |
| **osmdroid 6.1.20 + OpenStreetMap raster tiles** (`tile.openstreetmap.org`) | Phone map and watch tiles | Free, no key | Real app User-Agent, one tile request at a time on the watch-tile path, on-demand tiles only, no bulk prefetch, disk caching, visible "© OpenStreetMap contributors" attribution on both maps, no Google Maps SDK. |
| **OpenStreetMap Nominatim** (`nominatim.openstreetmap.org/search`) | Place search and as-you-type suggestions on the phone | Free, no key | Suggestions wait for a 0.5 s typing pause, real User-Agent with app version and contact URL, one request at a time, at least 1.1 s between requests, results cached for 14 days in memory and on disk (up to 24 queries). Light personal use only. |
| **FOSSGIS OSRM walking profile** (`routing.openstreetmap.de/routed-foot`) | Walking route and re-route on the phone | Free, no key | One request at a time, at least 1.1 s apart, small in-memory route cache (16 entries), failures handled without crashing, retries only on later GPS fixes with a 15 s cooldown. |

### Why osmdroid + OSM raster tiles, not MapLibre + OpenFreeMap

The watch is the limiting device: Snapdragon Wear 3100, 1 GB RAM, 430 mAh battery. osmdroid with plain 256 × 256 raster tiles is lighter here and has fewer moving parts:

- The watch draws tiles directly on a Compose `Canvas` with the shared Web Mercator math. No native GL rendering engine, no vector style parser and no GPU-heavy frame pipeline are needed for a few PNG files.
- A tile is one small HTTP GET and one file in a simple `z/x/y.tile` disk cache. A cached tile can be checked with one file test before any request is made. This makes "never request a cached tile again" easy to enforce.
- Raster tiles work the same on the phone (osmdroid `MapView`) and in the watch's simple tile drawing. There is no separate style, glyph or sprite download to manage.
- OpenFreeMap + MapLibre GL is a good choice on a modern phone, but on this watch it would add a large native library, vector tile parsing and GPU memory use for little benefit at walking-map zoom levels.

The trade-off is that raster tiles are fixed-style and larger over the network than vector tiles. The night look is made by applying the same colour-matrix filter (invert, then lower saturation) to raw tiles on both devices. Raw tile bytes stay unchanged in the caches, so the phone can send the exact bytes the watch needs.

### What is live and what is an estimate

- **Live:** the user marker, the current position on the phone and watch, distance and time left, next-turn selection from the current position, and off-route detection.
- **Estimate:** route distance and duration from OSRM's normal walking profile. These use average walking speeds and OSM path data. **They are not live traffic and do not react to crowds, weather, closures or delays.**
- **Live traffic is not included.** It is not available for free without an API key or paid service, and the app does not fake it.
- **Re-routing** happens when the phone is more than 40 m from the route, at most once every 15 s. This is live position data plus a new request to OSRM, not live traffic.
- Arrival is detected when the phone is within 25 m of the destination.

## What is not included in v1

- No live traffic, no incident reports, no road closures, no crowd levels.
- No voice guidance, no vibration turn alerts, no spoken instructions.
- No offline map download or bulk tile prefetch. Only tiles you have viewed are cached. The phone map and the watch tile store use separate caches.
- No on-watch search or on-watch routing. The watch is a viewer and needs the phone app in the foreground for new state, routes and missing tiles.
- No walking turn-by-turn lane geometry beyond OSRM's steps, and no automatic alternate route choice. OSRM returns one walking route.
- If the phone has no internet while navigating, the app keeps the old route and cached tiles, but it cannot re-route or search until the connection returns.
- No Wear OS tiles service, no complications, no watch-face integration.
- No Play Store distribution, no in-app updates, no analytics and no crash reporting.
- No iOS app.
- The public Nominatim, OSRM/FOSSGIS and OSM tile services are best-effort community services. Heavy use or abuse can get a client blocked. This app is for personal, light use.

## Testing and verification

### Done in the cloud (Linux, JDK 17, Android SDK 34, build-tools 34.0.0)

- `./gradlew :shared:test` — **35 unit tests, 0 failures, 0 errors**. Coverage:
  - tile math: Web Mercator round trips, known tile keys, wrapping at the antimeridian, visible tiles for a 402 × 476 screen, drag direction, screen/lat-lon inverse, zoom limits;
  - phone–watch message format: `LiveState` round trips including nulls and unknown future fields, bad input rejection, `WatchLocation`, route codec, channel path parsing, protocol path constants;
  - route parsing: OSRM JSON with steps, cumulative step distances, instruction wording, fallback steps, bad responses;
  - re-route and progress logic: projection at start/middle/end, distance from route, next-turn selection, arrival, re-route threshold and cooldown, distance/duration formatting, bearing;
  - tile cache: put/get, oversized and empty rejection, LRU eviction, corrupt cache file handling, clear, rate-limiter spacing.
- `./gradlew :phone:assembleRelease :watch:assembleRelease` — **BUILD SUCCESSFUL**.
- Both release APKs were checked with `aapt2 dump badging` and `apksigner verify`:
  - Phone: `com.sairahul.watchmaps`, versionCode 2, versionName 1.1.0, minSdk 26, targetSdk 34.
  - Watch: `com.sairahul.watchmaps`, versionCode 2, versionName 1.1.0, minSdk 25, targetSdk 28. Its merged manifest has **no INTERNET permission**.
  - Both verify with APK Signature Scheme v2 and the **same signer certificate** (SHA-256 `4bd910acc219e8eadb710d16faef365bca709c5fb910de6cb7fc31eddce61862`).

### Not tested — needs your real phone and watch

I could not test on a real Oppo Watch 46mm or a real Android phone. The 1.1.0 fixes (faster location, suggestions, preview route on the watch, watch green/grey badge, faster tile loading) also need a real-device check. No emulator with Wear OS 2.21 and the Wear OS companion was available in the cloud. These items still need a real-device check:

- Installing both APKs with Wear Installer 2 over ADB on port 5555.
- Wear OS 2.21 data layer pairing: `Watch connected` pill, state heartbeats, tile channels, route channels and reconnects.
- Real GPS behavior, indoor/outdoor walking fixes, watch GPS fallback, battery use over a walk.
- Real map drawing on the 402 × 476 screen, dark filter readability, 50 dp button touch targets, and text clipping on long street names.
- Notification/permission dialogs on Wear OS 2.21 and on the phone's Android version.
- Live Nominatim and OSRM responses from your network. Both services were checked with plain HTTPS requests from the cloud during development, and the parsers have unit tests, but the full app flow has not run on a device.
- OSM tile usage from a real watch-facing workload.

If something fails on the device, the most useful details are: the phone model and Android version, the watch model and build number, whether the phone pill says connected, what the watch badge says, and a logcat from the phone (`adb logcat`) or the watch if you can get one.

## Repository structure

```
.
├── build.gradle.kts              root Gradle build
├── settings.gradle.kts           includes :shared, :phone, :watch
├── gradle.properties
├── gradlew, gradle/wrapper/      Gradle 8.7 wrapper
├── keystore/
│   ├── watchmaps-release.jks     shared signing keystore (public demo key)
│   └── keystore.properties       passwords and alias used by Gradle
├── shared/                       pure Kotlin/JVM shared module + unit tests
├── phone/                        Android phone app (Jetpack Compose + osmdroid)
├── watch/                        Wear OS viewer app (Compose for Wear OS + Canvas)
├── .github/workflows/
│   └── build-release.yml         tests, builds both APKs and publishes the GitHub Release
└── README.md
```

Key source files:

- `shared/.../TileMath.kt` — Web Mercator tile math and camera helpers.
- `shared/.../TileCache.kt` — disk tile cache and `MinIntervalLimiter`.
- `shared/.../Protocol.kt` — wire paths, `LiveState`, `RouteData`, `WatchLocation`, codecs.
- `shared/.../Route.kt` — route codec, route projection, next turn, `RerouteDecider`.
- `shared/.../OsrmRouteParser.kt` — OSRM JSON to route and human instructions.
- `phone/.../PhoneViewModel.kt` — location, search, routes, re-route, watch state and tiles.
- `phone/.../PhoneMap.kt` — osmdroid map, dark filter, overlays and camera.
- `phone/.../WearPhoneBridge.kt` — phone side of messages/channels.
- `phone/.../NominatimClient.kt`, `OsrmClient.kt`, `TileStore.kt` — service clients and tile cache.
- `watch/.../WatchViewModel.kt` — watch state, route/tile handling, GPS fallback decision, persistence.
- `watch/.../WatchScreen.kt` — Canvas map drawing and overlay UI.
- `watch/.../WearWatchBridge.kt` — watch side of messages/channels.

## Build from source

Requirements: JDK 17, Android SDK with platform 34 and build-tools 34.0.0, and `ANDROID_HOME` or `local.properties` pointing at the SDK.

```bash
# Unit tests for the shared logic
./gradlew :shared:test

# Both signed release APKs
./gradlew :phone:assembleRelease :watch:assembleRelease

# Outputs
# phone/build/outputs/apk/release/phone-release.apk
# watch/build/outputs/apk/release/watch-release.apk
```

The GitHub Actions workflow `.github/workflows/build-release.yml` runs the same tests and builds on every push to `main`. It copies the APKs to `WatchMaps-Phone-1.1.0.apk` and `WatchMaps-Watch-1.1.0.apk` and publishes or updates the `v1.1.0` GitHub Release.

## Signing key and future updates

`keystore/watchmaps-release.jks` is a public, unencrypted-in-repo demo signing key for this personal project. `keystore/keystore.properties` holds its passwords. Gradle reads it for both release builds. Both apps are signed with the same key, and the certificate SHA-256 is shown above.

- Keep this keystore for later versions. Increase `versionCode` (and `versionName`) in both `phone/build.gradle.kts` and `watch/build.gradle.kts`, then build again. Android installs the new APK as an update over the old one only when the signing certificate and package name match.
- Anyone can read this key because it is in a public repository. That is fine for personal sideloaded builds, but do not use this key for an app you publish or for anything valuable. If you later want a private key, generate a new one and uninstall the old apps first.

## Permissions

| App | Permission | Why |
| --- | --- | --- |
| Phone | `INTERNET` | OSM tiles, Nominatim search, OSRM routes |
| Phone | `ACCESS_NETWORK_STATE` | Show the "No internet" banner and use cached tiles only when offline |
| Phone | `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION` | Show the user on the map, plan routes from the current position, update navigation |
| Watch | `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION` | Optional watch GPS fallback only while navigating, the phone link is up, and the phone has no fresh fix. The watch has **no** `INTERNET` permission. |

## Data and attribution

Map data © OpenStreetMap contributors, available under the Open Database License (ODbL). Attribution "© OpenStreetMap contributors" is shown on the phone map and on the watch map, and links to <https://www.openstreetmap.org/copyright> on the phone. Nominatim search results come from OpenStreetMap data. Routes come from OSRM's walking profile hosted by FOSSGIS.

This app follows the public usage rules for OpenStreetMap tiles, Nominatim and OSRM on a best-effort basis for light personal use. If you fork it or use it heavily, review those rules and use your own tile/routing endpoints if needed.
