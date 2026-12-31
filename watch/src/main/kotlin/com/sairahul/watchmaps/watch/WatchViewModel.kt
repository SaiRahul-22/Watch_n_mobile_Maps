package com.sairahul.watchmaps.watch

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sairahul.watchmaps.shared.LatLon
import com.sairahul.watchmaps.shared.LiveState
import com.sairahul.watchmaps.shared.RouteCodec
import com.sairahul.watchmaps.shared.RouteData
import com.sairahul.watchmaps.shared.RouteProjector
import com.sairahul.watchmaps.shared.StateCodec
import com.sairahul.watchmaps.shared.TileCache
import com.sairahul.watchmaps.shared.TileKey
import com.sairahul.watchmaps.shared.TileMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

data class WatchUiState(
    /** Last live state from the phone. Kept on screen when the link drops. */
    val state: LiveState? = null,
    /** Last route for [LiveState.routeVersion]. Kept on screen when the link drops. */
    val route: RouteData? = null,
    val phoneConnected: Boolean = false,
    val center: LatLon = LatLon(20.0, 0.0),
    val zoom: Int = 16,
    val follow: Boolean = true,
    /** Decoded tiles in memory. Disk cache is separate and survives restarts. */
    val tiles: Map<TileKey, Bitmap> = emptyMap(),
    /** Smoothed car heading for the map icon. */
    val displayBearing: Float? = null
)

/**
 * State holder for the watch viewer.
 *
 * The watch never touches the internet and asks for no location permission. It links to the
 * phone through the Wear OS data layer (Bluetooth or Wi-Fi) and also through a local Wi-Fi
 * link, so it works even without Google Play services. The phone sends the location, route
 * and map tiles. All work stops between onUiVisible() and onUiHidden().
 */
class WatchViewModel(app: Application) : AndroidViewModel(app), WatchBridgeCallbacks, WatchLanCallbacks {
    private val prefs = app.getSharedPreferences("watchmaps_watch", Application.MODE_PRIVATE)
    private val routeFile = File(app.filesDir, "last_route.json")
    private val tileCache = TileCache(File(app.filesDir, "tiles_osm"), maxBytes = WATCH_CACHE_BYTES)

    private val _ui = MutableStateFlow(restore())
    val ui: StateFlow<WatchUiState> = _ui.asStateFlow()

    private val bridge = WearWatchBridge(app, viewModelScope, this)
    private val lan = LanWatchClient(viewModelScope, this)
    private val bt = BtWatchClient(app, viewModelScope, this)

    private var visible = false
    private var viewportHeightPx = 476
    private var tickerJob: Job? = null
    private var cameraJob: Job? = null
    private var cameraTarget: LatLon? = null
    private var headingTarget: Float? = null

    @Volatile
    private var lastPhoneSeenAtMs = 0L

    private var lastRouteRequestAtMs = 0L
    private var lastVisibleKeys: List<TileKey> = emptyList()
    private val tileLock = Any()
    private val lastTileRequestAt = HashMap<TileKey, Long>()

    // ---------------------------------------------------------------- lifecycle

    fun onUiVisible() {
        if (visible) return
        visible = true
        bridge.start()
        lan.start()
        bt.start()
        tickerJob?.cancel()
        tickerJob = viewModelScope.launch {
            while (isActive) {
                // Hello also nudges the phone to resend state + route after a missed update.
                bridge.sendHello()
                val now = System.currentTimeMillis()
                val wearConnected = now - lastPhoneSeenAtMs <= PHONE_TIMEOUT_MS
                val connected = wearConnected || lan.isConnected || bt.isConnected
                if (_ui.value.phoneConnected != connected) {
                    _ui.update { it.copy(phoneConnected = connected) }
                }
                if (connected) {
                    val s = _ui.value
                    val wantedVersion = s.state?.routeVersion ?: 0
                    if (wantedVersion > 0 && s.route?.version != wantedVersion) {
                        requestRouteThrottled(now)
                    }
                    if (lastVisibleKeys.isNotEmpty()) ensureTiles(lastVisibleKeys)
                }
                delay(TICK_MS)
            }
        }
    }

    fun onUiHidden() {
        if (!visible) return
        visible = false
        tickerJob?.cancel()
        tickerJob = null
        cameraJob?.cancel()
        cameraJob = null
        cameraTarget = null
        headingTarget = null
        bridge.stop()
        lan.stop()
        bt.stop()
        lastPhoneSeenAtMs = 0L
        _ui.update { it.copy(phoneConnected = false) }
    }

    override fun onCleared() {
        tickerJob?.cancel()
        cameraJob?.cancel()
        bridge.stop()
        lan.stop()
        bt.stop()
        super.onCleared()
    }

    // ---------------------------------------------------------------- camera

    /** Camera center for follow mode: the car sits near the bottom while a route is set. */
    private fun followTarget(point: LatLon, zoom: Int, hasRoute: Boolean): LatLon =
        if (hasRoute) TileMath.followCenter(point, zoom, viewportHeightPx * CAR_OFFSET_FRACTION) else point

    /** Keeps the car at the same height on every watch screen shape. */
    fun onViewportSize(width: Int, height: Int) {
        if (height <= 0 || height == viewportHeightPx) return
        viewportHeightPx = height
        val s = _ui.value
        val pos = s.state?.position
        val hasRoute = s.route != null || s.state?.routeVersion != 0
        if (s.follow && pos != null && hasRoute) {
            val target = followTarget(pos, s.zoom, true)
            cameraTarget = target
            _ui.update { it.copy(center = target) }
            startCameraLoop()
        }
    }

    fun zoomIn() {
        cameraJob?.cancel()
        cameraTarget = null
        _ui.update { s ->
            val z = (s.zoom + 1).coerceAtMost(TileMath.MAX_ZOOM)
            val pos = s.state?.position
            val c = if (s.follow && pos != null) followTarget(pos, z, s.route != null || s.state?.routeVersion != 0) else s.center
            cameraTarget = c
            s.copy(zoom = z, center = c)
        }
    }

    fun zoomOut() {
        cameraJob?.cancel()
        cameraTarget = null
        _ui.update { s ->
            val z = (s.zoom - 1).coerceAtLeast(TileMath.MIN_ZOOM)
            val pos = s.state?.position
            val c = if (s.follow && pos != null) followTarget(pos, z, s.route != null || s.state?.routeVersion != 0) else s.center
            cameraTarget = c
            s.copy(zoom = z, center = c)
        }
    }

    fun onDrag(dx: Float, dy: Float) {
        cameraJob?.cancel()
        cameraJob = null
        cameraTarget = null
        _ui.update {
            val moved = TileMath.panCenter(it.center, it.zoom, dx, dy)
            it.copy(center = moved, follow = false)
        }
    }

    /** Centers on the car (current location). If there is no fix yet, centers on the route instead. */
    fun recenter() {
        val s = _ui.value
        val pos = s.state?.position
        if (pos != null) {
            val z = s.zoom.coerceAtLeast(PREVIEW_ZOOM)
            val hasRoute = s.route != null || s.state?.routeVersion != 0
            val target = followTarget(pos, z, hasRoute)
            cameraJob?.cancel()
            cameraJob = null
            cameraTarget = target
            headingTarget = s.state?.bearingDegrees ?: headingTarget
            _ui.update { it.copy(zoom = z, center = target, follow = true) }
            startCameraLoop()
            return
        }
        val target = s.route?.destination ?: s.route?.points?.firstOrNull() ?: return
        _ui.update { it.copy(center = target, follow = true) }
    }

    // ---------------------------------------------------------------- tiles

    /** Called by the map UI whenever the visible tile set changes. */
    fun onVisibleTiles(keys: List<TileKey>) {
        lastVisibleKeys = keys
        ensureTiles(keys)
    }

    private fun ensureTiles(keys: List<TileKey>) {
        val unique = keys.distinct()
        if (unique.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val known = _ui.value.tiles
            val cache = tileCache
            val loaded = HashMap<TileKey, Bitmap>()
            val toRequest = ArrayList<TileKey>()
            for (key in unique) {
                if (known.containsKey(key)) continue
                val cached = cache.get(key)
                if (cached != null) {
                    val bitmap = decodeTile(cached)
                    if (bitmap != null) {
                        loaded[key] = bitmap
                        continue
                    }
                }
                // Not cached (or a corrupt cache entry): ask the phone, with a retry gap.
                var shouldRequest = false
                synchronized(tileLock) {
                    val last = lastTileRequestAt[key] ?: 0L
                    if (now - last >= TILE_RETRY_MS) {
                        lastTileRequestAt[key] = now
                        shouldRequest = true
                    }
                }
                if (shouldRequest) toRequest += key
            }
            if (loaded.isNotEmpty()) {
                withContext(Dispatchers.Main) { addTiles(loaded) }
            }
            for (key in toRequest) {
                if (lan.isConnected || bt.isConnected) {
                    // Direct link (Wi-Fi or Bluetooth): ask the phone for the tile.
                    val useLan = lan.isConnected
                    viewModelScope.launch(Dispatchers.IO) {
                        val bytes = if (useLan) lan.fetchTile(key) else bt.fetchTile(key)
                        if (bytes != null) {
                            onTileReceived(key, bytes, viaWear = false)
                        } else {
                            val sent = bridge.requestTile(key)
                            if (!sent) synchronized(tileLock) { lastTileRequestAt[key] = 0L }
                        }
                    }
                } else {
                    val sent = bridge.requestTile(key)
                    if (!sent) {
                        synchronized(tileLock) { lastTileRequestAt[key] = 0L }
                    }
                }
            }
            if (lastTileRequestAt.size > 512) {
                synchronized(tileLock) {
                    lastTileRequestAt.entries.removeAll { now - it.value > 5 * 60_000L }
                }
            }
        }
    }

    override fun onTileReceived(key: TileKey, bytes: ByteArray) {
        onTileReceived(key, bytes, viaWear = true)
    }

    private fun onTileReceived(key: TileKey, bytes: ByteArray, viaWear: Boolean) {
        if (viaWear) lastPhoneSeenAtMs = System.currentTimeMillis()
        viewModelScope.launch(Dispatchers.IO) {
            // A tile already on disk is never downloaded again. If the phone pre-sent a tile
            // the watch already has, keep the cached copy.
            val cache = tileCache
            val data = if (cache.contains(key)) {
                cache.get(key) ?: bytes
            } else {
                cache.put(key, bytes)
                bytes
            }
            val bitmap = decodeTile(data) ?: return@launch
            withContext(Dispatchers.Main) {
                addTiles(mapOf(key to bitmap))
                if (viaWear && !_ui.value.phoneConnected) _ui.update { it.copy(phoneConnected = true) }
            }
        }
    }

    private fun decodeTile(bytes: ByteArray): Bitmap? {
        return runCatching {
            val options = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inScaled = false
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        }.getOrNull()?.takeIf { it.width > 0 && it.height > 0 }
    }

    private fun addTiles(newTiles: Map<TileKey, Bitmap>) {
        _ui.update { s ->
            val map = LinkedHashMap<TileKey, Bitmap>(s.tiles)
            for ((key, bitmap) in newTiles) {
                map.remove(key)
                map[key] = bitmap
            }
            while (map.size > MAX_MEMORY_TILES) {
                val oldest = map.keys.firstOrNull() ?: break
                map.remove(oldest)
            }
            s.copy(tiles = map)
        }
    }

    // ---------------------------------------------------------------- phone state + route

    override fun onStateReceived(state: LiveState) {
        viewModelScope.launch(Dispatchers.Main.immediate) { applyState(state, viaWear = true) }
    }

    private fun applyState(state: LiveState, viaWear: Boolean) {
        if (!visible) return
        if (viaWear) lastPhoneSeenAtMs = System.currentTimeMillis()
        val old = _ui.value
        // Ignore an older state when the two links deliver updates out of order.
        if (old.state != null && state.sentAtMs > 0 && old.state.sentAtMs > 0 && state.sentAtMs < old.state.sentAtMs) {
            return
        }
        val started = state.navActive && old.state?.navActive != true
        val routeChanged = state.routeVersion != old.state?.routeVersion
        val position = state.position
        val destination = destinationOf(state)
        val hasRoute = state.routeVersion != 0

        var newRoute = old.route
        if (state.routeVersion == 0) {
            newRoute = null
        } else if (newRoute?.version != state.routeVersion) {
            newRoute = null
        }

        var follow = old.follow
        var zoom = old.zoom
        val resetView = started || (routeChanged && hasRoute)
        if (resetView) {
            // New route or a new journey: close north-up view that follows the car.
            follow = true
            zoom = PREVIEW_ZOOM
        }
        val target: LatLon? = when {
            follow && position != null -> followTarget(position, zoom, hasRoute)
            follow && started -> destination
            else -> null
        }
        // Heading-up: the phone sends the route travel bearing. Fall back to the route itself.
        val routeBearing = if (position != null && newRoute != null) {
            runCatching { RouteProjector.progress(position, newRoute).travelBearingDegrees }.getOrNull()
        } else {
            null
        }
        val bearing = state.bearingDegrees ?: routeBearing
        if (target != null) {
            cameraTarget = target
            headingTarget = bearing ?: headingTarget
        } else if (bearing != null) {
            headingTarget = bearing
        }

        _ui.update {
            it.copy(
                state = state,
                route = newRoute,
                phoneConnected = true,
                center = if (resetView && target != null) target else it.center,
                follow = follow,
                zoom = zoom,
                displayBearing = if (resetView && bearing != null) bearing else it.displayBearing
            )
        }
        if (target != null && follow) {
            if (resetView) {
                cameraJob?.cancel()
                cameraJob = null
            } else {
                startCameraLoop()
            }
        }
        persistState(state)
        if (state.routeVersion == 0) {
            deleteRouteFile()
        } else if (newRoute == null) {
            requestRouteThrottled(System.currentTimeMillis())
        }
    }

    override fun onRouteReceived(version: Int, bytes: ByteArray) {
        onRouteReceived(version, bytes, viaWear = true)
    }

    private fun onRouteReceived(version: Int, bytes: ByteArray, viaWear: Boolean) {
        if (viaWear) lastPhoneSeenAtMs = System.currentTimeMillis()
        viewModelScope.launch(Dispatchers.Main.immediate) {
            if (!visible) return@launch
            val route = RouteCodec.decode(bytes) ?: return@launch
            // The state message may arrive just after the channel; if so, the ticker asks again.
            if (route.version != version || _ui.value.state?.routeVersion != version) return@launch
            var followTargetPoint: LatLon? = null
            val routeBearing = _ui.value.state?.position?.let { pos ->
                runCatching { RouteProjector.progress(pos, route).travelBearingDegrees }.getOrNull()
            }
            val heading = _ui.value.state?.bearingDegrees ?: routeBearing
            _ui.update { s ->
                val pos = s.state?.position ?: route.points.firstOrNull()
                val hasRoute = s.state?.routeVersion != 0
                val zoom = if (s.state?.navActive == true || s.state?.routeVersion != 0) maxOf(s.zoom, PREVIEW_ZOOM) else s.zoom
                if (pos != null && s.follow) {
                    // Heading-up close view that follows the car, also in route preview.
                    followTargetPoint = followTarget(pos, zoom, hasRoute)
                    s.copy(
                        route = route,
                        phoneConnected = true,
                        center = followTargetPoint ?: s.center,
                        zoom = zoom,
                        follow = true,
                        displayBearing = heading ?: s.displayBearing
                    )
                } else {
                    s.copy(route = route, phoneConnected = true, displayBearing = heading ?: s.displayBearing)
                }
            }
            followTargetPoint?.let { target ->
                cameraTarget = target
                headingTarget = heading ?: headingTarget
                cameraJob?.cancel()
                cameraJob = null
            }
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { routeFile.writeBytes(bytes) }
            }
        }
    }

    private fun requestRouteThrottled(nowMs: Long) {
        if (nowMs - lastRouteRequestAtMs < ROUTE_REQUEST_GAP_MS) return
        lastRouteRequestAtMs = nowMs
        viewModelScope.launch {
            val version = _ui.value.state?.routeVersion ?: 0
            if (version > 0 && (lan.isConnected || bt.isConnected)) {
                val bytes = if (lan.isConnected) lan.fetchRoute(version) else bt.fetchRoute(version)
                if (bytes != null) {
                    onRouteReceived(version, bytes, viaWear = false)
                    return@launch
                }
            }
            bridge.requestRoute()
        }
    }

    private fun destinationOf(state: LiveState): LatLon? {
        val lat = state.destinationLat ?: return null
        val lon = state.destinationLon ?: return null
        return LatLon(lat, lon).takeIf { it.isValid }
    }

    // ---------------------------------------------------------------- LAN link callbacks

    override fun onLanState(state: LiveState) {
        viewModelScope.launch(Dispatchers.Main.immediate) { applyState(state, viaWear = false) }
    }

    override fun onLanRoute(version: Int, bytes: ByteArray) {
        onRouteReceived(version, bytes, viaWear = false)
    }

    override fun onLanTile(key: TileKey, bytes: ByteArray) {
        onTileReceived(key, bytes, viaWear = false)
    }

    // ---------------------------------------------------------------- smooth camera

    /**
     * Moves the watch map smoothly toward the latest position and heading. New fixes only
     * change the target, so movement stays continuous without jumps or lag.
     */
    private fun startCameraLoop() {
        if (!visible || cameraJob?.isActive == true) return
        cameraJob = viewModelScope.launch {
            while (isActive && visible) {
                val s = _ui.value
                if (!s.follow) break
                val target = cameraTarget
                val heading = headingTarget
                var nextCenter = s.center
                var nextBearing = s.displayBearing
                var changed = false
                if (target != null) {
                    val dLat = target.lat - s.center.lat
                    var dLon = target.lon - s.center.lon
                    while (dLon > 180.0) dLon -= 360.0
                    while (dLon < -180.0) dLon += 360.0
                    if (abs(dLat) > 0.0000002 || abs(dLon) > 0.0000002) {
                        nextCenter = LatLon(s.center.lat + dLat * FOLLOW_EASE, s.center.lon + dLon * FOLLOW_EASE)
                        changed = true
                    } else if (s.center.lat != target.lat || s.center.lon != target.lon) {
                        nextCenter = target
                        changed = true
                    }
                }
                if (heading != null) {
                    val current = s.displayBearing
                    if (current == null) {
                        nextBearing = heading
                        changed = true
                    } else {
                        var dB = heading - current
                        while (dB > 180f) dB -= 360f
                        while (dB < -180f) dB += 360f
                        if (abs(dB) > 0.5f) {
                            nextBearing = ((current + dB * FOLLOW_EASE) % 360f + 360f) % 360f
                            changed = true
                        } else if (current != heading) {
                            nextBearing = heading
                            changed = true
                        }
                    }
                }
                if (!changed) break
                _ui.update { it.copy(center = nextCenter, displayBearing = nextBearing) }
                delay(16L)
            }
            cameraJob = null
        }
    }

    // ---------------------------------------------------------------- persistence

    private fun restore(): WatchUiState {
        val restoredState = prefs.getString(KEY_STATE, null)?.let { text ->
            runCatching { StateCodec.decode(text.toByteArray(Charsets.UTF_8)) }.getOrNull()
        }
        val restoredRoute = if (routeFile.isFile) {
            runCatching { RouteCodec.decode(routeFile.readBytes()) }.getOrNull()
        } else {
            null
        }
        val route = if (restoredRoute != null && restoredState != null && restoredState.routeVersion == restoredRoute.version) {
            restoredRoute
        } else {
            null
        }
        val center = restoredState?.position ?: route?.destination ?: LatLon(20.0, 0.0)
        val zoom = if (restoredState?.navActive == true || restoredState?.routeVersion != 0) PREVIEW_ZOOM else 16
        return WatchUiState(
            state = restoredState,
            route = route,
            center = center,
            zoom = zoom,
            follow = true,
            displayBearing = restoredState?.bearingDegrees
        )
    }

    private fun persistState(state: LiveState) {
        val text = String(StateCodec.encode(state), Charsets.UTF_8)
        prefs.edit().putString(KEY_STATE, text).apply()
    }

    private fun deleteRouteFile() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { if (routeFile.exists()) routeFile.delete() }
        }
    }

    companion object {
        const val TICK_MS = 2_000L
        const val PHONE_TIMEOUT_MS = 10_000L
        const val TILE_RETRY_MS = 8_000L
        const val ROUTE_REQUEST_GAP_MS = 2_000L
        const val MAX_MEMORY_TILES = 36
        const val WATCH_CACHE_BYTES = 48L * 1024L * 1024L
        /** Close navigation zoom on the watch (integer zoom). */
        const val PREVIEW_ZOOM = 17
        /** Car sits this fraction of the screen height below the center (about 68% down). */
        const val CAR_OFFSET_FRACTION = 0.18f
        /** Camera easing per 16 ms frame for smooth watch map movement. */
        const val FOLLOW_EASE = 0.20f
        private const val KEY_STATE = "last_live_state"
    }
}
