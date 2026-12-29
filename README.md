# Watch Maps — phone navigation, watch viewer

Watch Maps is a two-app project for Android. The **phone app** does the work: location, place search, car/bike/walk routes, turn-by-turn guidance, re-routing and map tiles. The **watch app** is a live viewer: map, route line, user marker, next turn, distance and time left. The watch downloads nothing from the internet and has **no location permission**.

Target watch: **Oppo Watch 46mm (OW19W8 / OW19W12), Wear OS 2.21, Android 9 (API 28), 402 × 476 rectangular screen.**

- Phone: Kotlin, Jetpack Compose, osmdroid, minSdk 26, targetSdk 34.
- Watch: Kotlin, Compose for Wear OS, minSdk 25, targetSdk 28.
- Shared: pure Kotlin/JVM module with tile math, protocol codecs, LAN link helpers, OSRM parsing, route projection, re-route logic, tile cache and rate limiter.
- Both apps use the same `applicationId` (`com.sairahul.watchmaps`) and the same signing key.

## Download the APKs

- **Phone APK:** [WatchMaps-Phone-1.2.0.apk](https://github.com/SaiRahul-22/Watch_n_mobile_Maps/releases/download/v1.2.0/WatchMaps-Phone-1.2.0.apk)
- **Watch APK:** [WatchMaps-Watch-1.2.0.apk](https://github.com/SaiRahul-22/Watch_n_mobile_Maps/releases/download/v1.2.0/WatchMaps-Watch-1.2.0.apk)
- Release page: <https://github.com/SaiRahul-22/Watch_n_mobile_Maps/releases/tag/v1.2.0>

### What changed in 1.2.0

- **New map look:** CARTO dark and light basemaps (OpenStreetMap data) instead of inverted OSM tiles. The map now looks like a modern navigation map, not a distorted photo negative.
- **Theme button and location button:** a floating sun/moon button switches dark and light mode. The round current-location button centers the map on you.
- **Search bar with suggestions:** a search bar sits at the top. Photon suggests places as you type and tolerates small spelling mistakes. Suggestions are biased to places near you. Saved and recent places are also shown.
- **Car, Bike and Walk buttons:** every destination shows all three modes with their time. Tap a mode to switch. Routes come from the FOSSGIS OSRM car, bike and foot profiles.
- **Turn-by-turn on the phone:** a green card at the top shows the turn arrow, distance and street name, with a "Then ..." line. A bottom bar shows live time left, distance left and arrival time. An X button stops navigation.
- **Live data on the watch:** route line, next turn with arrow, distance and time left update live. The bottom card shows mode and destination. A route preview is sent as soon as you pick a place.
- **Phone–watch link fixed for both transports:** the apps first use the Wear OS data layer (over Bluetooth or Wi-Fi, needs Google Play services on both devices). If that layer is missing, they connect directly over the **same Wi-Fi network**. A green dot shows when connected, grey when not.
- **Watch privacy:** the watch no longer asks for location permission and has no location access. Route progress comes from the phone location only.

## Install and connect — step by step

### 1. Install the phone app

1. Download `WatchMaps-Phone-1.2.0.apk` on the Android phone and install it. Allow "Install unknown apps" if Android asks.
2. Open **Watch Maps** and allow **Location**.

### 2. Install the watch app

1. On the watch, enable Developer options and **ADB debugging** (Settings → System → About → tap Build number 7 times).
2. Connect the watch to the **same Wi-Fi network** as the phone and turn on **Debug over Wi-Fi** (default port 5555).
3. On the phone, open **Wear Installer 2**, enter the watch IP address and port 5555, choose `WatchMaps-Watch-1.2.0.apk` and install it.
4. Open **Watch Maps** on the watch. It does **not** ask for location permission.

### 3. How the watch and phone connect

The apps try two links at the same time:

1. **Wear OS data layer** — uses Bluetooth or Wi-Fi through Google Play services. It works when the watch is paired with the phone in the Wear OS app and Google Play services is available on both devices. This is the normal path.
2. **Same Wi-Fi link** — the watch finds the phone with a UDP broadcast on the local Wi-Fi network and then asks it for the state, route and tiles over a TCP socket. This works **without Google Play services and without Bluetooth**, as long as both devices are on the same Wi-Fi network and the router does not block device-to-device traffic (no "AP isolation").

Open both apps and keep the phone app in the foreground. The phone pill shows **Watch connected · Wi-Fi** or **Watch connected · Bluetooth/Wi-Fi**. The watch shows a green dot and "Connected" (grey "Not connected" when the link is down).

If they do not connect:

- Put both devices on the same Wi-Fi network with internet, and turn off "client isolation" or "guest network" on the router.
- Or pair the watch with the phone in the Wear OS app and check that Google Play services works on both devices.
- Keep both apps in the foreground. Both stop their link when they go to the background to save battery.

## Use the apps

### Phone app

- **Search bar (top):** tap it and type. Suggestions appear as you type; small typos are matched. Tap a place to plan a route.
- **Theme button (sun/moon):** switch between dark and light map.
- **Location button (bottom of the right-hand buttons):** center the map on your location.
- **Route card (bottom):** destination name, Car / Bike / Walk chips with time for each mode, the selected mode's time and distance, **Start** and **Cancel**.
- **Turn-by-turn:** after Start, the top card shows the next turn arrow, distance and street name, plus "Then ..." for the following turn. The bottom bar shows time left, distance left and arrival time. Tap **✕** to stop.
- **Saved and recent places:** tap the star on a result to save it. Saved and recent places show when the search field is empty.
- **Off-route:** if you move more than 40 m from the route, the phone plans a new route with the same mode (at most once every 15 s). Arrival is detected within 25 m of the destination.

### Watch app

- **Map:** full-screen dark map. Drag to pan. `+`, `−` and `◎` buttons sit at the top right.
- **Connection dot (top left):** green with "Connected", grey with "Not connected".
- **Route preview:** after you pick a place on the phone, the watch fits the whole route on screen and shows mode, time, distance and "Route ready · Start on phone".
- **Navigation:** the top card shows the turn arrow, distance to the turn, instruction and "Then ...". The bottom card shows live time left, distance left, mode and destination.
- **No location access:** the watch does not ask for location permission and never uses its own GPS. The phone sends the location, route and tiles.
- **Battery:** the watch stops its link, tile requests and UI updates when the screen turns off or the app goes to the background. The phone stops GPS and its link server in the background too.

## How the phone and watch talk

| Purpose | Wear OS path | Same-Wi-Fi fallback |
| --- | --- | --- |
| Watch is awake | Message `/wm/hello` | Watch polls `STATE` every 1.2 s |
| Live state | Message `/wm/state` | `STATE` reply, JSON `LiveState` |
| Tile | Message `/wm/tile_request`, channel `/wm/tile/z/x/y/requestId` | `TILE z/x/y` reply, image bytes |
| Route | Channel `/wm/route/version/requestId` | `ROUTE version` reply, JSON `RouteData` |

- Tiles are requested only for tiles visible on the watch and are cached on the watch disk (`filesDir/tiles_carto`, up to 48 MB). A cached tile is never requested again.
- The phone only runs the LAN server and the Wear bridge while its UI is visible.
- The watch uses `INTERNET` permission only for the local Wi-Fi link to the phone on the same network. It never downloads tiles, search results or routes from the internet itself.

## Services and data

| Service | Used for | Notes |
| --- | --- | --- |
| **CARTO basemaps** (`basemaps.cartocdn.com`) | Dark (`dark_all`) and light (`rastertiles/voyager`) map tiles on the phone, and `dark_all` tiles on the watch | Built from OpenStreetMap data. Attribution "© OpenStreetMap contributors © CARTO" on both maps. Free public service, no key. |
| **Photon** (`photon.komoot.io`) | Search and as-you-type suggestions | OpenStreetMap geocoder. Allows autocomplete and fuzzy spelling. Requests are debounced (350 ms), one at a time, cached for 14 days on the phone. Sends the query and, when known, a location bias. |
| **FOSSGIS OSRM** (`routing.openstreetmap.de`) | Car (`routed-car`), Bike (`routed-bike`) and Walk (`routed-foot`) routes | One request at a time, at least 1.1 s apart, cached in memory. Times are normal estimates, not live traffic. No Google Maps, no paid keys, no fake live traffic. |

Reference analysis that shaped this release:

- **Waypoint** (`the-geeky-couldron/waypoint`): uses MapLibre + OpenFreeMap, Photon for autocomplete, OSRM/Valhalla for modes, and Ferrostar for guidance. Its notes say Nominatim must not be used for autocomplete. We used the same Photon idea, and OSRM profiles for Car/Bike/Walk. We stayed with osmdroid raster tiles because the Wear 3100 watch needs a light tile path.
- **maps.reclaim.city / findmybus.live**: live bus maps based on GTFS and GTFS-Realtime (APSRTC, TGSRTC). That is bus tracking data, not a base map or navigation service. No data from them is used here.

## Permissions

| App | Permission | Why |
| --- | --- | --- |
| Phone | `INTERNET` | Map tiles, Photon search, OSRM routes, LAN link to the watch |
| Phone | `ACCESS_NETWORK_STATE` | "No internet" banner and cached offline use |
| Phone | `ACCESS_WIFI_STATE` | Multicast lock so the phone receives the watch Wi-Fi discovery broadcast |
| Phone | `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION` | Show the user on the map and plan routes from the current position |
| Watch | `INTERNET` | Local Wi-Fi link to the phone only (no internet data is fetched by the watch). |

The watch has **no** location permission.

## Signing and updates

`keystore/watchmaps-release.jks` is a public demo signing key for this personal project. Both APKs are signed with the same key, so 1.2.0 installs as an update over 1.1.0. Do not use this key for a published app.

## Build from source

```bash
./gradlew :shared:test
./gradlew :phone:assembleRelease :watch:assembleRelease
```

Outputs: `phone/build/outputs/apk/release/phone-release.apk` and `watch/build/outputs/apk/release/watch-release.apk`. The GitHub Actions workflow tests, builds and publishes release `v1.2.0` on each push to `main`.
