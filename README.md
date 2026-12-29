# Watch Maps — phone navigation, watch viewer

Watch Maps is a two-app project for Android. The **phone app** does the work: location, place search, car/bike/walk routes, turn-by-turn guidance, re-routing and map tiles. The **watch app** is a live viewer: map, route line, user marker, next turn, distance, time left, ETA and a tiny speedometer. The watch downloads nothing from the internet and has **no location permission**.

Target watch: **Oppo Watch 46mm (OW19W8 / OW19W12), Wear OS 2.21, Android 9 (API 28), 402 × 476 rectangular screen.**

- Phone: Kotlin, Jetpack Compose, osmdroid, minSdk 26, targetSdk 34.
- Watch: Kotlin, Compose for Wear OS, minSdk 25, targetSdk 28.
- Shared: pure Kotlin/JVM module with tile math, protocol codecs, link helpers, OSRM/Valhalla parsing, route projection, re-route logic, tile cache and rate limiter.
- Both apps use the same `applicationId` (`com.sairahul.watchmaps`) and the same signing key.

## Download the APKs

- **Phone APK:** [WatchMaps-Phone-1.3.0.apk](https://github.com/SaiRahul-22/Watch_n_mobile_Maps/releases/download/v1.3.0/WatchMaps-Phone-1.3.0.apk)
- **Watch APK:** [WatchMaps-Watch-1.3.0.apk](https://github.com/SaiRahul-22/Watch_n_mobile_Maps/releases/download/v1.3.0/WatchMaps-Watch-1.3.0.apk)
- Release page: <https://github.com/SaiRahul-22/Watch_n_mobile_Maps/releases/tag/v1.3.0>

### What changed in 1.3.0

- **Direct Bluetooth link:** the watch now reaches the phone over direct Bluetooth (RFCOMM, fixed service UUID, same small request protocol as the Wi-Fi link). It works when the watch is paired with the phone, so no hotspot or router is needed. Wear OS data layer and same-Wi-Fi link still work too.
- **Phone sleeps while navigating:** setting a destination starts a foreground service with a partial wake and Wi-Fi lock. The phone screen still sleeps on its normal timer, but GPS, re-routing and the watch link stay alive. The watch screen stays on while a route is set (preview or navigating) and sleeps again on arrival or cancel.
- **Watch gestures and buttons:** two-finger pinch zoom works. The + and − buttons are small, transparent and in one horizontal row. Long press the location button to hide or show them.
- **Tiny speedometer and ETA:** a 46 dp round speed dial (km/h) sits on the right side of the watch map. A small ETA clock time is added to the bottom card.
- **Theme sync:** the light/dark theme chosen on the phone is sent to the watch; the watch map and cards switch too.
- **Coordinate search:** paste `17.3616, 78.4747`, `17.3616 78.4747`, `17.36N 78.47E`, `geo:17.36,78.47` or a Google Maps link. It becomes a destination with no name needed.
- **Bike is now a motorbike:** Bike uses the free FOSSGIS Valhalla `motorcycle` costing instead of the OSRM bicycle profile. Car = OSRM car, Walk = OSRM foot.
- **Better off-route recovery:** re-routing triggers sooner when you leave the route, with a shorter cooldown, and the new route goes to the watch at once.

### Earlier changes (1.2.1)

- OpenStreetMap tiles with no API key; dark mode inverts tiles on the device.
- Search bar with Photon suggestions as you type and tolerance for small spelling mistakes.
- Car, Bike and Walk buttons with time for each mode.
- Turn-by-turn on the phone and watch: green card with arrow, distance, street name, "Then ..." line, live time and distance.

## Install and connect — step by step

### 1. Install the phone app

1. Download `WatchMaps-Phone-1.3.0.apk` on the Android phone and install it. Allow "Install unknown apps" if Android asks.
2. Open **Watch Maps** and allow **Location**. On Android 12+ allow **Nearby devices** so the direct Bluetooth link can start.

### 2. Install the watch app

1. On the watch, enable Developer options and **ADB debugging** (Settings → System → About → tap Build number 7 times).
2. Connect the watch to the **same Wi-Fi network** as the phone and turn on **Debug over Wi-Fi** (default port 5555).
3. On the phone, open **Wear Installer 2**, enter the watch IP address and port 5555, choose `WatchMaps-Watch-1.3.0.apk` and install it.
4. Open **Watch Maps** on the watch. It does **not** ask for location permission.

### 3. How the watch and phone connect

The apps try three links at the same time:

1. **Wear OS data layer** — uses Bluetooth or Wi-Fi through Google Play services when the watch is paired in the Wear OS app.
2. **Direct Bluetooth link** — an RFCOMM socket between the watch and phone apps using the service name `WatchMaps`. Works when the devices are Bluetooth-paired, with no Wi-Fi or hotspot. The phone pill shows `Bluetooth`.
3. **Same-Wi-Fi link** — UDP discovery plus TCP on the local network. Works without Google Play services. The phone pill shows `Wi-Fi`.

Keep both apps open. The phone pill shows the active links, e.g. `Watch connected · Bluetooth` or `Wear + Wi-Fi`. The watch shows a green dot and "Connected" (grey "Not connected" when no link is up).

If they do not connect:

- Keep Bluetooth on for both devices and pair them in system Bluetooth settings (or in the Wear OS app).
- Or put both devices on the same Wi-Fi network with internet, without "client isolation".
- On Android 12+ allow Nearby devices for Watch Maps on the phone.

## Use the apps

### Phone app

- **Search bar (top):** tap and type. Suggestions appear as you type; small typos are matched. You can also paste a latitude,longitude pair or a map link.
- **Theme button (sun/moon):** switch dark/light map. The watch follows the same theme.
- **Location button:** center the map on your location.
- **Route card (bottom):** destination, Car / Bike (motorbike) / Walk chips with time for each mode, time and distance, **Start** and **Cancel**.
- **Turn-by-turn:** green top card with turn arrow, distance, street and "Then ...". Bottom bar with time left, distance left and arrival time. Tap **✕** to stop.
- **Phone screen can sleep:** once a destination is set, a notification "Watch Maps navigation is active" keeps GPS, re-routing and the watch link running. The watch stays on and keeps giving directions.
- **Off-route:** more than 30 m from the route triggers a new route with the same mode (at most once every 10 s). Arrival is within 25 m of the destination.

### Watch app

- **Map:** full-screen map that follows the phone's light/dark theme. Drag with one finger; pinch with two fingers to zoom.
- **Buttons:** small transparent `+` and `−` in one horizontal row at the top right, with `◎` below. Long press `◎` to hide or show `+` and `−`.
- **Connection dot (top left):** green "Connected", grey "Not connected".
- **Speedometer:** tiny round dial on the right side showing speed in km/h.
- **Route preview:** fits the whole route, shows mode, time, distance, ETA and "Start on phone".
- **Navigation:** top card with turn arrow, distance, instruction and "Then ...". Bottom card with live time left, distance left, ETA, mode and destination.
- **Awake during a route:** the watch screen stays on while a route is set, and sleeps again when the trip completes or is cancelled on the phone.

## How the phone and watch talk

| Purpose | Wear OS path | Wi-Fi / Bluetooth link |
| --- | --- | --- |
| Watch is awake | Message `/wm/hello` | Watch polls `STATE` every 1.2 s |
| Live state | Message `/wm/state` | `STATE` reply, JSON `LiveState` |
| Tile | Message `/wm/tile_request`, channel `/wm/tile/z/x/y/requestId` | `TILE z/x/y` reply, image bytes |
| Route | Channel `/wm/route/version/requestId` | `ROUTE version` reply, JSON `RouteData` |

- Tiles are requested only for tiles visible on the watch and are cached on the watch disk (`filesDir/tiles_osm`, up to 48 MB). A cached tile is never requested again.
- The phone runs its link servers while its UI is visible and while a destination is set.
- The watch uses `INTERNET` only for the local Wi-Fi link to the phone, and `BLUETOOTH` only for the direct Bluetooth link. It never downloads tiles, search results or routes from the internet itself.

## Services and data

| Service | Used for | Notes |
| --- | --- | --- |
| **OpenStreetMap tiles** (`tile.openstreetmap.org`) | Map tiles on the phone and tiles sent to the watch | Attribution "© OpenStreetMap contributors". Free, no API key. Dark mode uses a color filter on the device. |
| **Photon** (`photon.komoot.io`) | Search and as-you-type suggestions | OpenStreetMap geocoder. Debounced, one request at a time, cached for 14 days. Pasted coordinates need no network. |
| **FOSSGIS OSRM** (`routing.openstreetmap.de`) | Car (`routed-car`) and Walk (`routed-foot`) routes | One request at a time, at least 1.1 s apart, cached in memory. |
| **FOSSGIS Valhalla** (`valhalla1.openstreetmap.de`) | Bike = motorbike (`motorcycle` costing) | Falls back to OSRM car roads if Valhalla is unreachable. |

Times are normal estimates, not live traffic. No Google Maps, no paid keys.

## Permissions

| App | Permission | Why |
| --- | --- | --- |
| Phone | `INTERNET` | Map tiles, Photon search, routing, links to the watch |
| Phone | `ACCESS_NETWORK_STATE` | "No internet" banner and cached offline use |
| Phone | `ACCESS_WIFI_STATE` | Multicast lock for the Wi-Fi discovery broadcast |
| Phone | `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION` | Show the user on the map, plan routes, navigation while screen is off |
| Phone | `BLUETOOTH_CONNECT`, `BLUETOOTH` / `BLUETOOTH_ADMIN` (≤ Android 11) | Direct Bluetooth link to the watch |
| Phone | `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_LOCATION`, `WAKE_LOCK` | Keep GPS, re-routing and the watch link alive while the phone screen sleeps |
| Watch | `INTERNET` | Local Wi-Fi link to the phone only |
| Watch | `BLUETOOTH`, `BLUETOOTH_ADMIN` | Direct Bluetooth link to the paired phone app |

The watch has **no** location permission.

## Signing and updates

`keystore/watchmaps-release.jks` is a public demo signing key for this personal project. Both APKs are signed with the same key, so 1.3.0 installs as an update over 1.2.1, 1.2.0 and 1.1.0. Do not use this key for a published app.

## Build from source

```bash
./gradlew :shared:test
./gradlew :phone:assembleRelease :watch:assembleRelease
```

Outputs: `phone/build/outputs/apk/release/phone-release.apk` and `watch/build/outputs/apk/release/watch-release.apk`. The GitHub Actions workflow tests, builds and publishes release `v1.3.0` on each push to `main`.
