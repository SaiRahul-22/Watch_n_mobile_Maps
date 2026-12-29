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
    val tiles: Map<TileKey, Bitmap> = emptyMap()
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
    private var tickerJob: Job? = null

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
        bridge.stop()
        lan.stop()
        bt.stop()
        lastPhoneSeenAtMs = 0L
        _ui.update { it.copy(phoneConnected = false) }
    }

    override fun onCleared() {
        tickerJob?.cancel()
        bridge.stop()
        lan.stop()
        bt.stop()
        super.onCleared()
    }

    // ---------------------------------------------------------------- camera

    fun zoomIn() {
        _ui.update { it.copy(zoom = (it.zoom + 1).coerceAtMost(TileMath.MAX_ZOOM)) }
    }

    fun zoomOut() {
        _ui.update { it.copy(zoom = (it.zoom - 1).coerceAtLeast(TileMath.MIN_ZOOM)) }
    }

    fun onDrag(dx: Float, dy: Float) {
        _ui.update {
            val moved = TileMath.panCenter(it.center, it.zoom, dx, dy)
            it.copy(center = moved, follow = false)
        }
    }

    /** Centers on the user. If there is no user fix yet, centers on the route instead. */
    fun recenter() {
        val s = _ui.value
        val target = s.state?.position ?: s.route?.destination ?: s.route?.points?.firstOrNull() ?: return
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
            val loaded = HashMap<TileKey, Bitmap>()
            val toRequest = ArrayList<TileKey>()
            for (key in unique) {
                if (known.containsKey(key)) continue
                val cached = tileCache.get(key)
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
            val data = if (tileCache.contains(key)) {
                tileCache.get(key) ?: bytes
            } else {
                tileCache.put(key, bytes)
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
        val position = state.position
        val destination = destinationOf(state)

        var newRoute = old.route
        if (state.routeVersion == 0) {
            newRoute = null
        } else if (newRoute?.version != state.routeVersion) {
            newRoute = null
        }

        var center = old.center
        var follow = old.follow
        var zoom = old.zoom
        if (started) {
            // A new journey on the phone: zoom in and follow the user on the watch.
            follow = true
            zoom = 16
            center = position ?: destination ?: center
        } else if (follow && position != null) {
            center = position
        }

        _ui.update {
            it.copy(
                state = state,
                route = newRoute,
                phoneConnected = true,
                center = center,
                follow = follow,
                zoom = zoom
            )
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
            _ui.update { s ->
                val preview = s.state?.navActive != true && s.state?.arrived != true
                if (preview) {
                    // Preview route: fit the whole route on screen until navigation starts.
                    val (fitCenter, fitZoom) = routeFit(route)
                    s.copy(route = route, phoneConnected = true, center = fitCenter, zoom = fitZoom, follow = false)
                } else {
                    s.copy(route = route, phoneConnected = true)
                }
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

    /** Center and integer zoom that show the whole route inside the 402 x 476 screen. */
    private fun routeFit(route: RouteData): Pair<LatLon, Int> {
        val points = route.points
        if (points.isEmpty()) return route.destination to 16
        var minLat = 90.0
        var maxLat = -90.0
        var minLon = 180.0
        var maxLon = -180.0
        for (p in points) {
            if (p.lat < minLat) minLat = p.lat
            if (p.lat > maxLat) maxLat = p.lat
            if (p.lon < minLon) minLon = p.lon
            if (p.lon > maxLon) maxLon = p.lon
        }
        val center = LatLon((minLat + maxLat) / 2.0, (minLon + maxLon) / 2.0)
        for (z in 16 downTo TileMath.MIN_ZOOM) {
            val dx = TileMath.lonToWorldX(maxLon, z) - TileMath.lonToWorldX(minLon, z)
            val dy = TileMath.latToWorldY(minLat, z) - TileMath.latToWorldY(maxLat, z)
            if (dx <= 360.0 && dy <= 380.0) return center to z
        }
        return center to TileMath.MIN_ZOOM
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
        return WatchUiState(state = restoredState, route = route, center = center, zoom = 16, follow = true)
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
        private const val KEY_STATE = "last_live_state"
    }
}
