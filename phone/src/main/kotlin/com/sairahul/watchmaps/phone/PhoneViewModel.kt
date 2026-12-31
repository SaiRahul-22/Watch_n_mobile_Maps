package com.sairahul.watchmaps.phone

import android.app.Application
import android.location.Location
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sairahul.watchmaps.shared.LatLon
import com.sairahul.watchmaps.shared.MapStyles
import com.sairahul.watchmaps.shared.LiveState
import com.sairahul.watchmaps.shared.NavAction
import com.sairahul.watchmaps.shared.RerouteDecider
import com.sairahul.watchmaps.shared.RouteData
import com.sairahul.watchmaps.shared.RouteProgress
import com.sairahul.watchmaps.shared.RouteProjector
import com.sairahul.watchmaps.shared.TileKey
import com.sairahul.watchmaps.shared.bearingDegrees
import com.sairahul.watchmaps.shared.haversineMeters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

enum class NavStatus { IDLE, PREVIEW, NAVIGATING, ARRIVED }

/** One-shot camera instruction for the osmdroid map. */
data class FocusRequest(
    val id: Long,
    val point: LatLon,
    val zoom: Double = 16.0,
    /** False for per-fix following: move the center but keep the zoom the user chose. */
    val applyZoom: Boolean = true,
    /** Reset the map to north-up (used when the user taps the location button). */
    val resetNorth: Boolean = false,
    /** Place the car below the screen center so the route and next turns stay visible. */
    val carAtBottom: Boolean = false,
    /** Turn the map heading-up so the travel direction points to the top of the screen. */
    val headingUp: Boolean = false,
    /** Travel bearing in degrees for heading-up rotation. 0 = north. */
    val bearing: Float? = null
)

data class PhoneUiState(
    val locationPermissionGranted: Boolean = false,
    val showPermissionDialog: Boolean = false,
    val permissionPermanentlyDenied: Boolean = false,
    val darkMode: Boolean = true,
    /** Selected map style id (see MapStyles). Synced to the watch. */
    val mapStyleId: String = MapStyles.DEFAULT.id,
    val userLocation: LatLon? = null,
    val userBearing: Float? = null,
    val speedMps: Float? = null,
    val locationSource: String? = null,
    val followUser: Boolean = true,
    val networkAvailable: Boolean = true,
    val watchConnected: Boolean = false,
    val watchName: String? = null,
    /** "Wi-Fi", "Bluetooth/Wi-Fi" or "Wear + Wi-Fi". Null when no watch is linked. */
    val watchTransport: String? = null,
    val mapCenter: LatLon? = null,
    val mapZoom: Double = 3.0,
    val focusRequest: FocusRequest? = null,
    val destination: SearchResult? = null,
    val route: RouteData? = null,
    val mode: TravelMode = TravelMode.FOOT,
    /** Routes already loaded for each travel mode for the current destination. */
    val modeRoutes: Map<TravelMode, RouteData> = emptyMap(),
    val status: NavStatus = NavStatus.IDLE,
    val routingInProgress: Boolean = false,
    val routingError: String? = null,
    val rerouting: Boolean = false,
    val offRoute: Boolean = false,
    val nextTurnText: String? = null,
    val nextTurnDistanceMeters: Double? = null,
    val nextTurnType: String? = null,
    val nextTurnModifier: String? = null,
    val thenTurnText: String? = null,
    val thenTurnModifier: String? = null,
    val distanceRemainingMeters: Double? = null,
    val etaSeconds: Double? = null,
    val message: String? = null,
    val showSearchSheet: Boolean = false,
    val searchQuery: String = "",
    val searchResults: List<SearchResult> = emptyList(),
    val isSearching: Boolean = false,
    val searchError: String? = null,
    val recentPlaces: List<SearchResult> = emptyList(),
    val savedPlaces: List<SearchResult> = emptyList(),
    /** Long-pressed map point waiting for a name. */
    val pinPoint: LatLon? = null,
    val showPinDialog: Boolean = false,
    val pinName: String = "",
    /** Google Maps link -> coordinates converter (phone only). */
    val showLinkConverter: Boolean = false,
    val linkInput: String = "",
    val linkCoords: String? = null,
    val linkError: String? = null,
    val linkBusy: Boolean = false
) {
    val isNavigating: Boolean get() = status == NavStatus.NAVIGATING
    val hasRoutePanel: Boolean get() = destination != null || status != NavStatus.IDLE || routingInProgress
}

/**
 * Holds all phone state for one UI session.
 *
 * Battery rules: GPS, the watch connection ticker, network monitoring and watch
 * communication only run between onUiVisible() and onUiHidden(). The phone app does no
 * background location work. The watch links over the Wear OS data layer (Bluetooth or
 * Wi-Fi with Google Play services) and, when that is not available, over the same Wi-Fi
 * network through a small local socket link.
 */
class PhoneViewModel(app: Application) : AndroidViewModel(app), PhoneBridgeCallbacks, LanPhoneCallbacks {
    private val prefs = app.getSharedPreferences("watchmaps_phone", Application.MODE_PRIVATE)
    private val http = Net.httpClient()
    private val tileStore = TileStore(File(app.filesDir, "watch_tiles_osm"), http)
    private val searchClient = PhotonClient(http, prefs)
    private val osrm = OsrmClient(http)
    private val networkMonitor = NetworkMonitor(app)

    private val _ui = MutableStateFlow(
        PhoneUiState(
            darkMode = prefs.getBoolean(KEY_DARK_MODE, true),
            mapStyleId = prefs.getString(KEY_MAP_STYLE, MapStyles.DEFAULT.id) ?: MapStyles.DEFAULT.id,
            recentPlaces = SearchResult.listFromJson(prefs.getString(KEY_RECENT, null)),
            savedPlaces = SearchResult.listFromJson(prefs.getString(KEY_SAVED, null))
        )
    )
    val ui: StateFlow<PhoneUiState> = _ui.asStateFlow()

    private val wear = WearPhoneBridge(app, viewModelScope, this)
    private val lanServer = LanPhoneServer(app, viewModelScope, this)
    private val btServer = BluetoothPhoneServer(app, viewModelScope, this)
    private val tracker = PhoneLocationTracker(app) { location -> onPhoneFix(location) }
    private val networkJob: Job = viewModelScope.launch {
        networkMonitor.online.collect { online ->
            _ui.update { it.copy(networkAvailable = online) }
        }
    }

    @Volatile
    private var lanLastSeenAtMs = 0L

    private var visible = false
    /** True from the moment a destination is set until arrival or cancel. Keeps the link + GPS up. */
    private var sessionActive = false
    private val linkActive: Boolean get() = visible || sessionActive
    private var tickerJob: Job? = null
    private var lastPhoneFixAtMs = 0L
    private var lastAnyFixAtMs = 0L
    private var lastFixPoint: LatLon? = null
    private var lastFixTimeMs = 0L
    private var lastRerouteAtMs = 0L
    private var rerouteInFlight = false
    private var routeRequestToken = 0
    private var focusCounter = 0L
    private var searchToken = 0
    private var suggestionJob: Job? = null
    private var linkJob: Job? = null
    private var linkToken = 0
    private var routeVersionCounter = prefs.getInt(KEY_ROUTE_VERSION, 0)

    // ---------------------------------------------------------------- lifecycle

    fun onUiVisible() {
        if (visible) return
        visible = true
        networkMonitor.start()
        wear.start()
        lanServer.start()
        btServer.start()
        if (_ui.value.locationPermissionGranted) tracker.start()
        startTicker()
        sendStateAsync()
    }

    fun onUiHidden() {
        if (!visible) return
        visible = false
        suggestionJob?.cancel()
        suggestionJob = null
        // A destination is set: keep GPS, the watch link and the foreground service alive
        // while the phone screen is off. Otherwise stop all background work.
        if (!sessionActive) stopLink()
    }

    private fun startTicker() {
        if (tickerJob?.isActive == true) return
        tickerJob = viewModelScope.launch {
            while (isActive) {
                btServer.restartIfNeeded()
                val nodes = refreshWatchConnection()
                if (linkActive && nodes.isNotEmpty()) {
                    wear.sendState(nodes.map { it.id }, buildLiveState())
                }
                delay(HEARTBEAT_MS)
            }
        }
    }

    private fun stopLink() {
        tickerJob?.cancel()
        tickerJob = null
        suggestionJob?.cancel()
        suggestionJob = null
        tracker.stop()
        networkMonitor.stop()
        wear.stop()
        lanServer.stop()
        btServer.stop()
        lanLastSeenAtMs = 0L
        _ui.update { it.copy(watchConnected = false, watchTransport = null) }
    }

    /** Starts or stops the background navigation session (foreground service + link + GPS). */
    private fun setSessionActive(active: Boolean) {
        if (sessionActive == active) return
        sessionActive = active
        val canRunBackground = active && _ui.value.locationPermissionGranted
        if (active) {
            if (canRunBackground) NavigationService.start(getApplication())
            if (_ui.value.locationPermissionGranted) tracker.start()
            if (!visible) {
                networkMonitor.start()
                wear.start()
                lanServer.start()
                btServer.start()
            }
            startTicker()
        } else {
            NavigationService.stop(getApplication())
            if (!visible) stopLink()
        }
    }

    override fun onCleared() {
        suggestionJob?.cancel()
        linkJob?.cancel()
        sessionActive = false
        NavigationService.stop(getApplication())
        stopLink()
        networkJob.cancel()
        super.onCleared()
    }

    // ---------------------------------------------------------------- permissions

    /** Shows the explanation dialog once after install. The system dialog follows after "Allow". */
    fun maybeAskPermissionOnFirstRun() {
        if (_ui.value.locationPermissionGranted) return
        if (prefs.getBoolean(KEY_ASKED_LOCATION, false)) return
        prefs.edit().putBoolean(KEY_ASKED_LOCATION, true).apply()
        _ui.update { it.copy(showPermissionDialog = true, permissionPermanentlyDenied = false) }
    }

    fun requestLocationPermission() {
        // Keep permissionPermanentlyDenied: after a permanent denial this opens the Settings hint.
        _ui.update { it.copy(showPermissionDialog = true) }
    }

    fun dismissPermissionDialog() {
        _ui.update { it.copy(showPermissionDialog = false) }
    }

    /** Called when the system permission dialog returns. */
    fun onLocationPermissionResult(granted: Boolean, permanentlyDenied: Boolean) {
        _ui.update {
            it.copy(
                showPermissionDialog = false,
                permissionPermanentlyDenied = if (granted) false else permanentlyDenied
            )
        }
        setLocationPermission(granted)
        if (!granted && !permanentlyDenied) {
            _ui.update { it.copy(message = "Location permission is off. The map and search still work.") }
        }
    }

    /** Called on start and after returning from Android Settings. */
    fun setLocationPermission(granted: Boolean) {
        _ui.update { it.copy(locationPermissionGranted = granted, showPermissionDialog = if (granted) false else it.showPermissionDialog) }
        if (visible) {
            if (granted) tracker.start() else tracker.stop()
        }
    }

    // ---------------------------------------------------------------- appearance

    fun toggleDarkMode() {
        _ui.update { state ->
            val dark = !state.darkMode
            prefs.edit().putBoolean(KEY_DARK_MODE, dark).apply()
            state.copy(darkMode = dark)
        }
        // Send the new theme to the watch at once.
        sendStateAsync()
    }

    fun setMapStyle(id: String) {
        val style = MapStyles.byId(id)
        if (_ui.value.mapStyleId == style.id) return
        prefs.edit().putString(KEY_MAP_STYLE, style.id).apply()
        _ui.update { it.copy(mapStyleId = style.id) }
        // Send the new map style to the watch at once.
        sendStateAsync()
    }

    // ---------------------------------------------------------------- location

    private fun onPhoneFix(location: Location) {
        val point = LatLon(location.latitude, location.longitude)
        if (!point.isValid) return
        lastPhoneFixAtMs = System.currentTimeMillis()
        val bearing = if (location.hasBearing()) location.bearing else null
        val speed = if (location.hasSpeed()) location.speed else null
        onPositionUpdate(point, bearing, speed, "phone")
    }

    private fun onPositionUpdate(point: LatLon, bearing: Float?, speed: Float?, source: String) {
        val state = _ui.value
        val previous = state.userLocation
        var effectiveBearing = bearing
        if ((effectiveBearing == null || effectiveBearing <= 0f) && previous != null) {
            if (haversineMeters(previous, point) >= 3.0) effectiveBearing = bearingDegrees(previous, point)
        }
        val now = System.currentTimeMillis()
        lastAnyFixAtMs = now
        // Speed for the tiny watch speedometer. Use the GPS speed when present,
        // otherwise derive it from the last fix.
        var effectiveSpeed = speed
        if (effectiveSpeed == null || effectiveSpeed < 0f) {
            val prev = lastFixPoint
            val dt = (now - lastFixTimeMs) / 1000.0
            if (prev != null && dt in 0.3..10.0) {
                effectiveSpeed = (haversineMeters(prev, point) / dt).toFloat()
            }
        }
        effectiveSpeed = effectiveSpeed?.takeIf { it.isFinite() }?.coerceIn(0f, 80f)
        lastFixPoint = point
        lastFixTimeMs = now
        _ui.update {
            it.copy(
                userLocation = point,
                userBearing = effectiveBearing,
                speedMps = effectiveSpeed ?: it.speedMps,
                locationSource = source,
                offRoute = it.offRoute
            )
        }
        when (state.status) {
            NavStatus.NAVIGATING -> updateNavigation(state, point, now)
            NavStatus.ARRIVED -> {
                // Stay on the arrival screen. No location-driven camera moves.
            }
            NavStatus.IDLE, NavStatus.PREVIEW -> {
                if (state.followUser) {
                    val showRoute = state.status == NavStatus.PREVIEW && state.route != null
                    if (showRoute) {
                        // Preview follow: heading-up with the car at the bottom, route ahead on top.
                        val heading = routeTravelBearing(point, state.route) ?: state.userBearing
                        emitFocus(
                            point,
                            state.mapZoom,
                            applyZoom = false,
                            carAtBottom = true,
                            headingUp = heading != null,
                            bearing = heading
                        )
                    } else {
                        emitFocus(point, if (state.mapZoom < 13.0) 16.0 else state.mapZoom)
                    }
                }
                sendStateAsync()
            }
        }
    }

    /** Centers the map on the user's location (asks for permission when needed). */
    fun myLocation() {
        val state = _ui.value
        if (!state.locationPermissionGranted) {
            requestLocationPermission()
            return
        }
        _ui.update { it.copy(followUser = true) }
        val point = state.userLocation
        if (point != null) {
            val zoom = when {
                state.status == NavStatus.NAVIGATING || state.status == NavStatus.PREVIEW -> 17.0
                else -> 16.0
            }
            val route = state.route
            val heading = if (route != null) routeTravelBearing(point, route) ?: state.userBearing else null
            emitFocus(
                point,
                zoom,
                resetNorth = route == null || heading == null,
                carAtBottom = route != null,
                headingUp = route != null && heading != null,
                bearing = heading
            )
        } else {
            if (visible) {
                if (tracker.isRunning) tracker.restart() else tracker.start()
            }
            _ui.update { it.copy(message = "Looking for a GPS fix...") }
        }
    }

    /** The user dragged the map with a finger. Stop auto-follow so the map stays where they put it. */
    fun onUserMapPanned(center: LatLon, zoom: Double) {
        _ui.update { it.copy(mapCenter = center, mapZoom = zoom, followUser = false) }
    }

    fun onUserMapZoomed(center: LatLon, zoom: Double) {
        _ui.update { it.copy(mapCenter = center, mapZoom = zoom) }
    }

    // ---------------------------------------------------------------- search

    fun openSearch() {
        searchToken++
        suggestionJob?.cancel()
        _ui.update {
            it.copy(
                showSearchSheet = true,
                searchQuery = "",
                searchResults = emptyList(),
                searchError = null,
                isSearching = false
            )
        }
    }

    fun closeSearch() {
        searchToken++
        suggestionJob?.cancel()
        _ui.update { it.copy(showSearchSheet = false, isSearching = false) }
    }

    /**
     * As-you-type suggestions from Photon. The query is debounced, then sent through the
     * one-at-a-time, rate-limited and cached client. The phone's location biases results
     * to places near the user.
     */
    fun onSearchQueryChanged(query: String) {
        searchToken++
        val token = searchToken
        suggestionJob?.cancel()
        val trimmed = query.trim()
        val near = _ui.value.userLocation
        _ui.update {
            it.copy(
                searchQuery = query,
                searchResults = if (trimmed.length < 2) emptyList() else it.searchResults,
                searchError = null,
                isSearching = false
            )
        }
        if (trimmed.length < 2) return
        // A pasted latitude/longitude pair needs no network and no debounce.
        searchClient.parseCoordinates(trimmed)?.let { coord ->
            _ui.update { if (token == searchToken) it.copy(searchResults = listOf(coord), isSearching = false, searchError = null) else it }
            return
        }
        suggestionJob = viewModelScope.launch {
            delay(SUGGEST_DEBOUNCE_MS)
            if (token != searchToken) return@launch
            // Cached suggestions work offline. An uncached suggestion needs a connection.
            if (!_ui.value.networkAvailable && searchClient.cached(trimmed, near) == null) return@launch
            _ui.update { if (token == searchToken) it.copy(isSearching = true, searchError = null) else it }
            val result = searchClient.search(trimmed, near)
            if (token != searchToken) return@launch
            result.fold(
                onSuccess = { places ->
                    _ui.update {
                        if (token == searchToken) {
                            it.copy(isSearching = false, searchResults = places, searchError = null)
                        } else {
                            it
                        }
                    }
                },
                onFailure = { error ->
                    _ui.update {
                        if (token == searchToken) {
                            it.copy(
                                isSearching = false,
                                searchError = error.message ?: "Search failed. Try again."
                            )
                        } else {
                            it
                        }
                    }
                }
            )
        }
    }

    /** Explicit search from the keyboard search key. */
    fun submitSearch() {
        val query = _ui.value.searchQuery.trim()
        if (query.length < 2) {
            _ui.update { it.copy(searchError = "Type at least 2 characters.") }
            return
        }
        // A pasted latitude/longitude pair is a valid destination without a network.
        searchClient.parseCoordinates(query)?.let { coord ->
            suggestionJob?.cancel()
            searchToken++
            _ui.update { it.copy(isSearching = false, searchResults = listOf(coord), searchError = null) }
            return
        }
        val near = _ui.value.userLocation
        // Cached searches still work offline. Only an uncached search needs a connection.
        if (!_ui.value.networkAvailable && searchClient.cached(query, near) == null) {
            _ui.update { it.copy(searchError = "No internet connection. Connect and try again.") }
            return
        }
        suggestionJob?.cancel()
        val token = ++searchToken
        _ui.update { it.copy(isSearching = true, searchError = null) }
        viewModelScope.launch {
            val result = searchClient.search(query, near)
            if (token != searchToken) return@launch
            result.fold(
                onSuccess = { places ->
                    _ui.update {
                        if (token == searchToken) {
                            it.copy(
                                isSearching = false,
                                searchResults = places,
                                searchError = if (places.isEmpty()) "No places found for \"$query\"." else null
                            )
                        } else {
                            it
                        }
                    }
                },
                onFailure = { error ->
                    _ui.update {
                        if (token == searchToken) {
                            it.copy(
                                isSearching = false,
                                searchResults = emptyList(),
                                searchError = error.message ?: "Search failed. Try again."
                            )
                        } else {
                            it
                        }
                    }
                }
            )
        }
    }

    fun toggleSaved(place: SearchResult) {
        val saved = _ui.value.savedPlaces
        val updated = if (saved.any { it.id == place.id }) {
            saved.filter { it.id != place.id }
        } else {
            (listOf(place) + saved.filter { it.id != place.id }).take(MAX_SAVED)
        }
        prefs.edit().putString(KEY_SAVED, SearchResult.listToJson(updated)).apply()
        _ui.update { it.copy(savedPlaces = updated) }
    }

    private fun addRecent(place: SearchResult) {
        val updated = (listOf(place) + _ui.value.recentPlaces.filter { it.id != place.id }).take(MAX_RECENT)
        prefs.edit().putString(KEY_RECENT, SearchResult.listToJson(updated)).apply()
        _ui.update { it.copy(recentPlaces = updated) }
    }

    // ---------------------------------------------------------------- named map pin

    /** Long press on the map: ask for a name before saving the point. */
    fun onMapLongPress(point: LatLon) {
        if (!point.isValid) return
        _ui.update { it.copy(pinPoint = point, showPinDialog = true, pinName = "") }
    }

    fun onPinNameChanged(name: String) {
        _ui.update { it.copy(pinName = name) }
    }

    fun dismissPinDialog() {
        _ui.update { it.copy(showPinDialog = false, pinPoint = null, pinName = "") }
    }

    /** Saves the long-pressed point with the given name in both Recent and Saved. */
    fun savePin() {
        val state = _ui.value
        val point = state.pinPoint ?: return
        val coords = GoogleMapsLink.format(point)
        val name = state.pinName.trim().ifBlank { coords }
        val id = "pin:" + String.format(Locale.US, "%.6f,%.6f", point.lat, point.lon)
        val place = SearchResult(id = id, name = name, displayName = coords, lat = point.lat, lon = point.lon)
        addRecent(place)
        val saved = _ui.value.savedPlaces
        val updatedSaved = (listOf(place) + saved.filter { it.id != place.id }).take(MAX_SAVED)
        prefs.edit().putString(KEY_SAVED, SearchResult.listToJson(updatedSaved)).apply()
        _ui.update {
            it.copy(
                savedPlaces = updatedSaved,
                pinPoint = null,
                showPinDialog = false,
                pinName = "",
                message = "Saved \"$name\" at $coords"
            )
        }
    }

    // ---------------------------------------------------------------- Google Maps link converter

    fun openLinkConverter() {
        linkJob?.cancel()
        linkToken++
        _ui.update {
            it.copy(
                showLinkConverter = true,
                linkInput = "",
                linkCoords = null,
                linkError = null,
                linkBusy = false
            )
        }
    }

    fun closeLinkConverter() {
        linkJob?.cancel()
        linkJob = null
        linkToken++
        _ui.update { it.copy(showLinkConverter = false, linkBusy = false) }
    }

    /** Reads coordinates at once for a full link, or follows a short link after a short pause. */
    fun onLinkInputChanged(text: String) {
        val token = ++linkToken
        linkJob?.cancel()
        linkJob = null
        val trimmed = text.trim()
        _ui.update { it.copy(linkInput = text, linkCoords = null, linkError = null, linkBusy = false) }
        if (trimmed.isEmpty()) return
        GoogleMapsLink.parse(trimmed)?.let { point ->
            _ui.update { if (token == linkToken) it.copy(linkCoords = GoogleMapsLink.format(point)) else it }
            return
        }
        if (!GoogleMapsLink.looksLikeLink(trimmed)) {
            _ui.update { if (token == linkToken) it.copy(linkError = "Paste a Google Maps link here.") else it }
            return
        }
        linkJob = viewModelScope.launch {
            delay(350L)
            if (token != linkToken) return@launch
            if (!_ui.value.networkAvailable) {
                _ui.update {
                    if (token == linkToken) {
                        it.copy(linkError = "No internet. A short link needs a connection. Paste the full link from Google Maps.")
                    } else {
                        it
                    }
                }
                return@launch
            }
            _ui.update { if (token == linkToken) it.copy(linkBusy = true, linkError = null) else it }
            val result = GoogleMapsLink.resolve(http, trimmed)
            if (token != linkToken) return@launch
            result.fold(
                onSuccess = { point ->
                    _ui.update {
                        if (token == linkToken) it.copy(linkBusy = false, linkCoords = GoogleMapsLink.format(point), linkError = null) else it
                    }
                },
                onFailure = { error ->
                    _ui.update {
                        if (token == linkToken) {
                            it.copy(linkBusy = false, linkCoords = null, linkError = error.message ?: "Could not read coordinates from this link.")
                        } else {
                            it
                        }
                    }
                }
            )
        }
    }

    // ---------------------------------------------------------------- routes

    /** Plans a route to [place] from the current location and shows the preview. */
    fun selectPlace(place: SearchResult, originFallback: LatLon?) {
        addRecent(place)
        searchToken++
        suggestionJob?.cancel()
        val token = ++routeRequestToken
        rerouteInFlight = false
        lastRerouteAtMs = 0L
        val selectedMode = _ui.value.mode
        _ui.update {
            it.copy(
                showSearchSheet = false,
                searchQuery = "",
                searchResults = emptyList(),
                searchError = null,
                isSearching = false,
                destination = place,
                route = null,
                modeRoutes = emptyMap(),
                status = NavStatus.PREVIEW,
                routingInProgress = true,
                routingError = null,
                rerouting = false,
                offRoute = false,
                nextTurnText = null,
                nextTurnDistanceMeters = null,
                nextTurnType = null,
                nextTurnModifier = null,
                thenTurnText = null,
                thenTurnModifier = null,
                distanceRemainingMeters = null,
                etaSeconds = null,
                followUser = true,
                message = null
            )
        }
        // Preview runs only while the phone UI is visible. Background service starts with navigation.
        sendStateAsync()
        planRoute(place, token, selectedMode)
    }

    /** Switches between Car, Bike and Walk. Reuses a completed route or plans a new one. */
    fun setMode(mode: TravelMode) {
        val state = _ui.value
        if (state.status == NavStatus.NAVIGATING) return
        val place = state.destination ?: return
        if (state.mode == mode && state.route != null) return
        val existing = state.modeRoutes[mode]
        if (existing != null) {
            applyPreviewRoute(place, mode, existing)
            return
        }
        val token = ++routeRequestToken
        rerouteInFlight = false
        _ui.update {
            it.copy(
                mode = mode,
                route = null,
                status = NavStatus.PREVIEW,
                routingInProgress = true,
                routingError = null,
                nextTurnText = null,
                nextTurnDistanceMeters = null,
                nextTurnType = null,
                nextTurnModifier = null,
                thenTurnText = null,
                thenTurnModifier = null,
                distanceRemainingMeters = null,
                etaSeconds = null,
                message = null
            )
        }
        sendStateAsync()
        planRoute(place, token, mode)
    }

    fun retryRoute(originFallback: LatLon?) {
        val state = _ui.value
        val place = state.destination ?: return
        val token = ++routeRequestToken
        _ui.update { it.copy(status = NavStatus.PREVIEW, routingInProgress = true, routingError = null, route = null) }
        planRoute(place, token, state.mode)
    }

    private fun applyPreviewRoute(place: SearchResult, mode: TravelMode, route: RouteData) {
        _ui.update {
            it.copy(
                mode = mode,
                route = route,
                status = NavStatus.PREVIEW,
                routingInProgress = false,
                routingError = null,
                destination = place,
                distanceRemainingMeters = route.distanceMeters,
                etaSeconds = route.durationSeconds,
                nextTurnText = null,
                nextTurnDistanceMeters = null,
                nextTurnType = null,
                nextTurnModifier = null,
                thenTurnText = null,
                thenTurnModifier = null,
                followUser = true
            )
        }
        focusOnRouteStart(route)
        viewModelScope.launch {
            sendStateNow()
            sendRouteToAll(route)
        }
    }

    private fun planRoute(place: SearchResult, token: Int, mode: TravelMode) {
        viewModelScope.launch {
            // The route always starts at the phone's real location, never at the world map center.
            if (_ui.value.userLocation == null) {
                if (token == routeRequestToken && _ui.value.locationPermissionGranted && visible) {
                    if (tracker.isRunning) tracker.restart() else tracker.start()
                }
                val deadline = System.currentTimeMillis() + FIX_WAIT_MS
                while (token == routeRequestToken && _ui.value.userLocation == null && System.currentTimeMillis() < deadline) {
                    delay(200L)
                }
                if (token != routeRequestToken) return@launch
                if (_ui.value.userLocation == null) {
                    _ui.update {
                        if (token == routeRequestToken) {
                            it.copy(
                                routingInProgress = false,
                                routingError = if (it.locationPermissionGranted) {
                                    "Waiting for a GPS fix. Go outside or near a window, then tap Retry."
                                } else {
                                    "Turn on location for Watch Maps to get distance and time to this place."
                                }
                            )
                        } else {
                            it
                        }
                    }
                    return@launch
                }
            }
            val origin = _ui.value.userLocation ?: return@launch
            if (!_ui.value.networkAvailable) {
                if (token == routeRequestToken) {
                    _ui.update { it.copy(routingInProgress = false, routingError = "No internet connection. Connect and try again.") }
                }
                return@launch
            }
            val version = nextRouteVersion()
            val result = osrm.route(origin, place.latLon, place.name, version, mode)
            if (token != routeRequestToken) return@launch
            result.fold(
                onSuccess = { route ->
                    if (token != routeRequestToken) return@fold
                    _ui.update {
                        it.copy(
                            route = route,
                            modeRoutes = it.modeRoutes + (mode to route),
                            status = NavStatus.PREVIEW,
                            routingInProgress = false,
                            routingError = null,
                            distanceRemainingMeters = route.distanceMeters,
                            etaSeconds = route.durationSeconds
                        )
                    }
                    focusOnRouteStart(route)
                    // Send the preview route and its distance/time to the watch right away.
                    sendStateNow()
                    sendRouteToAll(route)
                    fetchOtherModes(place, token, mode)
                },
                onFailure = { error ->
                    if (token != routeRequestToken) return@fold
                    _ui.update {
                        it.copy(
                            route = null,
                            routingInProgress = false,
                            routingError = error.message ?: "Could not get a route. Try again."
                        )
                    }
                }
            )
        }
    }

    /** Loads the other two travel modes in the background so all mode times are shown. */
    private fun fetchOtherModes(place: SearchResult, token: Int, firstMode: TravelMode) {
        viewModelScope.launch {
            for (m in TravelMode.entries) {
                if (m == firstMode) continue
                if (token != routeRequestToken) return@launch
                val current = _ui.value
                if (current.destination?.id != place.id) return@launch
                if (current.status != NavStatus.PREVIEW) return@launch
                if (current.modeRoutes.containsKey(m)) continue
                val origin = current.userLocation ?: return@launch
                val version = nextRouteVersion()
                val result = osrm.route(origin, place.latLon, place.name, version, m)
                if (token != routeRequestToken) return@launch
                result.onSuccess { route ->
                    if (token != routeRequestToken) return@onSuccess
                    _ui.update { st ->
                        if (st.destination?.id != place.id) return@update st
                        st.copy(modeRoutes = st.modeRoutes + (m to route))
                    }
                    // If the user picked this mode while it was loading, show it now.
                    val now = _ui.value
                    if (now.mode == m && now.status == NavStatus.PREVIEW && now.route == null && now.destination?.id == place.id) {
                        applyPreviewRoute(place, m, route)
                    }
                }
            }
        }
    }

    /** Starts live navigation with the previewed route. */
    fun startNavigation() {
        val state = _ui.value
        val route = state.route ?: return
        if (state.status != NavStatus.PREVIEW) return
        val position = state.userLocation
        if (position == null) {
            _ui.update { it.copy(message = "Waiting for a GPS fix. Make sure location is on.") }
            return
        }
        routeRequestToken++
        rerouteInFlight = false
        lastRerouteAtMs = System.currentTimeMillis()
        // Keep GPS, the watch link and the foreground service alive while driving.
        setSessionActive(true)
        val progress = RouteProjector.progress(position, route)
        _ui.update {
            it.copy(
                status = NavStatus.NAVIGATING,
                followUser = true,
                offRoute = false,
                rerouting = false,
                routingError = null,
                message = null
            ).withProgress(progress)
        }
        val heading = routeTravelBearing(position, route) ?: state.userBearing
        emitFocus(
            position,
            17.0,
            carAtBottom = true,
            headingUp = heading != null,
            bearing = heading
        )
        viewModelScope.launch {
            val current = _ui.value.route ?: return@launch
            sendRouteToAll(current)
            sendStateNow()
            preSendCachedTiles(current)
        }
    }

    fun stopNavigation() {
        routeRequestToken++
        rerouteInFlight = false
        _ui.update {
            it.copy(
                status = NavStatus.IDLE,
                destination = null,
                route = null,
                modeRoutes = emptyMap(),
                routingInProgress = false,
                routingError = null,
                rerouting = false,
                offRoute = false,
                nextTurnText = null,
                nextTurnDistanceMeters = null,
                nextTurnType = null,
                nextTurnModifier = null,
                thenTurnText = null,
                thenTurnModifier = null,
                distanceRemainingMeters = null,
                etaSeconds = null,
                message = null,
                followUser = false
            )
        }
        setSessionActive(false)
        _ui.value.userLocation?.let { point ->
            // Back to a plain north-up map after the route ends or is cancelled.
            emitFocus(point, _ui.value.mapZoom, applyZoom = false, resetNorth = true)
        }
        sendStateAsync()
    }

    private fun PhoneUiState.withProgress(progress: RouteProgress): PhoneUiState = copy(
        distanceRemainingMeters = progress.remainingMeters,
        etaSeconds = progress.remainingSeconds,
        nextTurnText = progress.nextTurnText,
        nextTurnDistanceMeters = progress.nextTurnDistanceMeters,
        nextTurnType = progress.nextTurnType,
        nextTurnModifier = progress.nextTurnModifier,
        thenTurnText = progress.thenTurnText,
        thenTurnModifier = progress.thenTurnModifier
    )

    /** Called for each fresh fix while navigating. Handles progress, arrival and re-routing. */
    private fun updateNavigation(state: PhoneUiState, point: LatLon, nowMs: Long) {
        val route = state.route ?: return
        val progress = RouteProjector.progress(point, route)
        val distanceToDestination = haversineMeters(point, route.destination)
        val action = RerouteDecider.decide(
            navigating = true,
            distanceToDestinationMeters = distanceToDestination,
            distanceFromRouteMeters = progress.distanceFromRouteMeters,
            nowMs = nowMs,
            lastRerouteAtMs = lastRerouteAtMs,
            requestInFlight = rerouteInFlight
        )
        when (action) {
            NavAction.ARRIVE -> {
                rerouteInFlight = false
                _ui.update {
                    it.copy(
                        status = NavStatus.ARRIVED,
                        rerouting = false,
                        offRoute = false,
                        followUser = false,
                        nextTurnText = "Arrived at destination",
                        nextTurnDistanceMeters = 0.0,
                        nextTurnType = "arrive",
                        nextTurnModifier = "",
                        thenTurnText = null,
                        thenTurnModifier = null,
                        distanceRemainingMeters = 0.0,
                        etaSeconds = 0.0,
                        message = null
                    )
                }
                // Destination reached: the phone and watch may sleep again.
                setSessionActive(false)
                sendStateAsync()
            }
            NavAction.REROUTE -> {
                rerouteInFlight = true
                lastRerouteAtMs = nowMs
                _ui.update {
                    it.copy(rerouting = true, offRoute = true).withProgress(progress)
                }
                val heading = navigationHeading(point, route)
                if (state.followUser) emitFocus(point, 17.0, applyZoom = false, carAtBottom = true, headingUp = heading != null, bearing = heading)
                sendStateAsync()
                requestReroute(route, point)
            }
            NavAction.NONE -> {
                val isOffRoute = rerouteInFlight || progress.distanceFromRouteMeters > RerouteDecider.OFF_ROUTE_METERS
                _ui.update {
                    it.copy(rerouting = rerouteInFlight, offRoute = isOffRoute).withProgress(progress)
                }
                val heading = navigationHeading(point, route)
                if (state.followUser) emitFocus(point, 17.0, applyZoom = false, carAtBottom = true, headingUp = heading != null, bearing = heading)
                sendStateAsync()
            }
        }
    }

    private fun requestReroute(oldRoute: RouteData, from: LatLon) {
        val token = routeRequestToken
        val version = nextRouteVersion()
        val mode = TravelMode.fromProfile(oldRoute.profile)
        viewModelScope.launch {
            val result = osrm.route(from, oldRoute.destination, oldRoute.destinationName, version, mode)
            if (token != routeRequestToken) return@launch
            result.fold(
                onSuccess = { newRoute ->
                    if (token != routeRequestToken || _ui.value.status != NavStatus.NAVIGATING) return@fold
                    rerouteInFlight = false
                    lastRerouteAtMs = System.currentTimeMillis()
                    val current = _ui.value
                    val progress = RouteProjector.progress(current.userLocation ?: from, newRoute)
                    _ui.update {
                        it.copy(
                            route = newRoute,
                            offRoute = false,
                            rerouting = false,
                            message = null
                        ).withProgress(progress)
                    }
                    sendRouteToAll(newRoute)
                    sendStateNow()
                },
                onFailure = {
                    if (token != routeRequestToken || _ui.value.status != NavStatus.NAVIGATING) return@fold
                    // Keep the old route on screen. The next fix after the cooldown retries.
                    rerouteInFlight = false
                    _ui.update { it.copy(rerouting = false, offRoute = true) }
                    sendStateAsync()
                }
            )
        }
    }

    private fun nextRouteVersion(): Int {
        routeVersionCounter += 1
        prefs.edit().putInt(KEY_ROUTE_VERSION, routeVersionCounter).apply()
        return routeVersionCounter
    }

    // ---------------------------------------------------------------- watch bridge

    private fun buildLiveState(): LiveState {
        val s = _ui.value
        val base = LiveState(
            lat = s.userLocation?.lat,
            lon = s.userLocation?.lon,
            bearingDegrees = s.userBearing,
            speedMps = s.speedMps,
            locationSource = s.locationSource,
            locationAtMs = lastAnyFixAtMs,
            darkMode = s.darkMode,
            mapStyle = s.mapStyleId,
            sentAtMs = System.currentTimeMillis()
        )
        return when (s.status) {
            NavStatus.IDLE, NavStatus.PREVIEW -> {
                val route = s.route
                val destination = route?.destination ?: s.destination?.latLon
                val previewProgress = if (s.status == NavStatus.PREVIEW && route != null && s.userLocation != null) {
                    RouteProjector.progress(s.userLocation, route)
                } else null
                base.copy(
                    navActive = false,
                    arrived = false,
                    bearingDegrees = if (s.status == NavStatus.PREVIEW && route != null && s.userLocation != null) {
                        routeTravelBearing(s.userLocation, route) ?: s.userBearing
                    } else {
                        s.userBearing
                    },
                    routeVersion = route?.version ?: 0,
                    destinationName = route?.destinationName ?: s.destination?.name,
                    destinationLat = destination?.lat,
                    destinationLon = destination?.lon,
                    distanceRemainingMeters = previewProgress?.remainingMeters ?: route?.distanceMeters,
                    etaSeconds = previewProgress?.remainingSeconds ?: route?.durationSeconds,
                    nextTurnText = previewProgress?.nextTurnText,
                    nextTurnDistanceMeters = previewProgress?.nextTurnDistanceMeters,
                    nextTurnType = previewProgress?.nextTurnType,
                    nextTurnModifier = previewProgress?.nextTurnModifier,
                    thenTurnText = previewProgress?.thenTurnText,
                    thenTurnModifier = previewProgress?.thenTurnModifier,
                    profile = route?.profile ?: s.mode.profile,
                    mapStyle = s.mapStyleId,
                    message = when {
                        !s.networkAvailable -> "Phone has no internet"
                        s.status == NavStatus.PREVIEW && route != null -> "Route ready. Start on phone."
                        else -> null
                    }
                )
            }
            NavStatus.NAVIGATING -> {
                val route = s.route
                base.copy(
                    navActive = true,
                    arrived = false,
                    bearingDegrees = if (route != null && s.userLocation != null) {
                        navigationHeading(s.userLocation, route) ?: s.userBearing
                    } else {
                        s.userBearing
                    },
                    routeVersion = route?.version ?: 0,
                    destinationName = route?.destinationName ?: s.destination?.name,
                    destinationLat = route?.destination?.lat,
                    destinationLon = route?.destination?.lon,
                    distanceRemainingMeters = s.distanceRemainingMeters,
                    etaSeconds = s.etaSeconds,
                    nextTurnText = s.nextTurnText,
                    nextTurnDistanceMeters = s.nextTurnDistanceMeters,
                    nextTurnType = s.nextTurnType,
                    nextTurnModifier = s.nextTurnModifier,
                    thenTurnText = s.thenTurnText,
                    thenTurnModifier = s.thenTurnModifier,
                    offRoute = s.offRoute,
                    profile = route?.profile ?: s.mode.profile,
                    darkMode = s.darkMode,
                    mapStyle = s.mapStyleId,
                    message = when {
                        s.rerouting -> "Re-routing..."
                        s.offRoute -> "Off route. Finding a new way..."
                        !s.networkAvailable -> "Phone offline: using saved route"
                        else -> null
                    }
                )
            }
            NavStatus.ARRIVED -> {
                val route = s.route
                base.copy(
                    navActive = false,
                    arrived = true,
                    routeVersion = route?.version ?: 0,
                    destinationName = route?.destinationName ?: s.destination?.name,
                    destinationLat = route?.destination?.lat,
                    destinationLon = route?.destination?.lon,
                    distanceRemainingMeters = 0.0,
                    etaSeconds = 0.0,
                    nextTurnText = "Arrived at destination",
                    nextTurnDistanceMeters = 0.0,
                    nextTurnType = "arrive",
                    profile = route?.profile ?: s.mode.profile,
                    darkMode = s.darkMode,
                    mapStyle = s.mapStyleId
                )
            }
        }
    }

    private fun routeForWatch(): RouteData? {
        val s = _ui.value
        val route = s.route ?: return null
        // Preview, live navigation and arrival all show the route on the watch.
        return if (s.status != NavStatus.IDLE) route else null
    }

    private fun sendStateAsync() {
        if (!linkActive) return
        viewModelScope.launch { sendStateNow() }
    }

    private suspend fun sendStateNow() {
        if (!linkActive) return
        val nodes = wear.connectedWatchNodes()
        if (nodes.isEmpty()) return
        wear.sendState(nodes.map { it.id }, buildLiveState())
    }

    private suspend fun sendRouteToAll(route: RouteData) {
        if (!linkActive) return
        for (node in wear.connectedWatchNodes()) {
            wear.sendRoute(node.id, route)
        }
    }

    /** Sends cached tiles already on the phone along the route. It never downloads new tiles. */
    private suspend fun preSendCachedTiles(route: RouteData) {
        val nodes = wear.connectedWatchNodes()
        if (nodes.isEmpty()) return
        val s = _ui.value
        tileStore.sendCachedTilesAlongRoute(route) { key, bytes ->
            if (!linkActive) return@sendCachedTilesAlongRoute false
            var any = false
            for (node in nodes) {
                if (wear.sendTile(node.id, key, bytes)) any = true
            }
            any
        }
    }

    private suspend fun refreshWatchConnection(): List<WatchNode> {
        val nodes = wear.connectedWatchNodes()
        val now = System.currentTimeMillis()
        val wearConnected = nodes.isNotEmpty()
        val lanConnected = linkActive && lanLastSeenAtMs > 0L && now - lanLastSeenAtMs <= LAN_TIMEOUT_MS
        val btConnected = btServer.isConnected
        val connected = wearConnected || lanConnected || btConnected
        val links = ArrayList<String>(3)
        if (wearConnected) links += "Wear"
        if (btConnected) links += "Bluetooth"
        if (lanConnected) links += "Wi-Fi"
        val transport = if (links.isEmpty()) null else links.joinToString(" + ")
        val name = if (wearConnected) nodes.firstOrNull()?.name?.takeIf { it.isNotBlank() } else null
        val wasConnected = _ui.value.watchConnected
        _ui.update {
            it.copy(
                watchConnected = connected,
                watchTransport = transport,
                watchName = if (wearConnected && name != null) name else it.watchName
            )
        }
        if (wearConnected && !wasConnected) {
            routeForWatch()?.let { route -> wear.sendRoute(nodes.first().id, route) }
        }
        return nodes
    }

    override fun onWatchHello(nodeId: String) {
        if (!linkActive) return
        viewModelScope.launch {
            _ui.update { it.copy(watchConnected = true, watchTransport = _ui.value.watchTransport ?: "Bluetooth/Wi-Fi") }
            routeForWatch()?.let { wear.sendRoute(nodeId, it) }
            wear.sendState(listOf(nodeId), buildLiveState())
        }
    }

    override fun onTileRequest(nodeId: String, key: TileKey) {
        if (!linkActive) return
        viewModelScope.launch {
            val bytes = tileStore.getTile(key) ?: return@launch
            if (linkActive) wear.sendTile(nodeId, key, bytes)
        }
    }

    override fun onRouteRequest(nodeId: String) {
        if (!linkActive) return
        viewModelScope.launch {
            routeForWatch()?.let { wear.sendRoute(nodeId, it) }
        }
    }

    // ---------------------------------------------------------------- LAN link callbacks

    override fun lanWatchSeen(remoteAddress: String) {
        lanLastSeenAtMs = System.currentTimeMillis()
        if (!linkActive) return
        if (!_ui.value.watchConnected || _ui.value.watchTransport == null) {
            viewModelScope.launch(Dispatchers.Main.immediate) {
                if (linkActive && !_ui.value.watchConnected) {
                    _ui.update { it.copy(watchConnected = true, watchTransport = it.watchTransport ?: "Bluetooth/Wi-Fi") }
                }
            }
        }
    }

    override fun lanState(): LiveState = buildLiveState()

    override fun lanRoute(version: Int): RouteData? {
        val route = routeForWatch() ?: return null
        return if (route.version == version) route else null
    }

    override suspend fun lanTile(key: TileKey): ByteArray? = tileStore.getTile(key)

    // ---------------------------------------------------------------- helpers

    /** Bearing along the route at [point], for a heading-up map. Null when there is no route. */
    private fun routeTravelBearing(point: LatLon, route: RouteData?): Float? {
        val r = route ?: return null
        if (r.points.size < 2) return null
        return runCatching { RouteProjector.progress(point, r).travelBearingDegrees }.getOrNull()
    }

    /**
     * Heading for the map during live navigation: the route direction while the car is on
     * the route, otherwise the GPS bearing. This keeps the road ahead pointing up.
     */
    private fun navigationHeading(point: LatLon, route: RouteData): Float? {
        val routeBearing = routeTravelBearing(point, route)
        val progress = runCatching { RouteProjector.progress(point, route) }.getOrNull()
        val onRoute = progress == null || progress.distanceFromRouteMeters <= 50.0
        if (routeBearing != null && (onRoute || _ui.value.userBearing == null)) return routeBearing
        return _ui.value.userBearing ?: routeBearing
    }

    /** Heading-up close camera on the route start with the car near the bottom. */
    private fun focusOnRouteStart(route: RouteData) {
        val point = _ui.value.userLocation ?: route.points.firstOrNull() ?: route.destination
        val heading = routeTravelBearing(point, route) ?: _ui.value.userBearing
        emitFocus(
            point,
            17.0,
            carAtBottom = true,
            headingUp = heading != null,
            bearing = heading
        )
    }

    private fun emitFocus(
        point: LatLon,
        zoom: Double,
        applyZoom: Boolean = true,
        resetNorth: Boolean = false,
        carAtBottom: Boolean = false,
        headingUp: Boolean = false,
        bearing: Float? = null
    ) {
        focusCounter += 1
        _ui.update {
            it.copy(
                focusRequest = FocusRequest(
                    focusCounter,
                    point,
                    zoom,
                    applyZoom,
                    resetNorth,
                    carAtBottom,
                    headingUp,
                    bearing
                )
            )
        }
    }

    fun clearMessage() {
        _ui.update { it.copy(message = null) }
    }

    companion object {
        const val HEARTBEAT_MS = 3_000L
        const val SUGGEST_DEBOUNCE_MS = 350L
        const val FIX_WAIT_MS = 20_000L
        const val PHONE_FRESH_MS = 8_000L
        const val LAN_TIMEOUT_MS = 9_000L
        private const val MAX_RECENT = 8
        private const val MAX_SAVED = 24
        private const val KEY_RECENT = "recent_places"
        private const val KEY_SAVED = "saved_places"
        private const val KEY_ROUTE_VERSION = "route_version_counter"
        private const val KEY_ASKED_LOCATION = "asked_location"
        private const val KEY_DARK_MODE = "dark_mode"
        private const val KEY_MAP_STYLE = "map_style"
    }
}
