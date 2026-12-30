package com.sairahul.watchmaps.shared

import org.json.JSONArray
import org.json.JSONObject

/**
 * Constants and small helpers for the phone <-> watch protocol.
 * Small updates use Wear messages; tiles and routes use Wear channels.
 */
object Wire {
    const val PROTOCOL_VERSION = 1

    /** Watch -> phone message. Data: "1". Sent every few seconds while the watch UI is visible. */
    const val PATH_HELLO = "/wm/hello"

    /** Phone -> watch message. Data: JSON encoded LiveState. Sent on changes and as a heartbeat. */
    const val PATH_STATE = "/wm/state"

    /** Watch -> phone message. Data: "z/x/y". */
    const val PATH_TILE_REQUEST = "/wm/tile_request"

    /** Phone -> watch channel. Channel path: /wm/tile/z/x/y/requestId. Data: image bytes. */
    const val PATH_TILE_CHANNEL_PREFIX = "/wm/tile/"

    /** Phone -> watch channel. Channel path: /wm/route/version. Data: JSON encoded RouteData. */
    const val PATH_ROUTE_CHANNEL_PREFIX = "/wm/route/"

    /** Watch -> phone message. Empty data. Asks the phone to send the current route again. */
    const val PATH_ROUTE_REQUEST = "/wm/request_route"

    /** Watch -> phone message. Data: JSON encoded WatchLocation. Fallback GPS from the watch. */
    const val PATH_WATCH_LOCATION = "/wm/watch_location"

    const val PATH_WATCH_VISIBLE = "/wm/watch_visible"

    fun tileChannelPath(key: TileKey, requestId: Long): String =
        "$PATH_TILE_CHANNEL_PREFIX${key.z}/${key.x}/${key.y}/$requestId"

    fun parseTileChannelPath(path: String): TileKey? {
        if (!path.startsWith(PATH_TILE_CHANNEL_PREFIX)) return null
        val parts = path.removePrefix(PATH_TILE_CHANNEL_PREFIX).split('/')
        if (parts.size < 3) return null
        return TileKey.parse(parts.take(3).joinToString("/"))
    }

    /**
     * Route channel path. [requestId] adds a unique suffix so a re-sent route never collides
     * with a channel that is still open. The watch reads only the first segment as the version.
     */
    fun routeChannelPath(version: Int, requestId: Long = 0L): String =
        if (requestId > 0L) "$PATH_ROUTE_CHANNEL_PREFIX$version/$requestId" else "$PATH_ROUTE_CHANNEL_PREFIX$version"

    /** Version in a route channel path, or null when the path is not a route channel. */
    fun parseRouteChannelPath(path: String): Int? {
        if (!path.startsWith(PATH_ROUTE_CHANNEL_PREFIX)) return null
        return path.removePrefix(PATH_ROUTE_CHANNEL_PREFIX).substringBefore('/').toIntOrNull()
    }
}

/** Small live state sent from the phone to the watch with Wear messages. */
data class LiveState(
    val protocol: Int = Wire.PROTOCOL_VERSION,
    val navActive: Boolean = false,
    val arrived: Boolean = false,
    val lat: Double? = null,
    val lon: Double? = null,
    val accuracyMeters: Float? = null,
    val bearingDegrees: Float? = null,
    val speedMps: Float? = null,
    /** "phone" or "watch". Null when there is no fix yet. */
    val locationSource: String? = null,
    /** Time of the newest location fix, used by the watch to decide when its GPS fallback is needed. */
    val locationAtMs: Long = 0L,
    val destinationName: String? = null,
    val destinationLat: Double? = null,
    val destinationLon: Double? = null,
    val distanceRemainingMeters: Double? = null,
    val etaSeconds: Double? = null,
    val nextTurnText: String? = null,
    val nextTurnDistanceMeters: Double? = null,
    val nextTurnType: String? = null,
    val nextTurnModifier: String? = null,
    val thenTurnText: String? = null,
    val thenTurnModifier: String? = null,
    /** "car", "bike" or "foot". */
    val profile: String? = null,
    /** Phone theme: true = dark map, false = light map. The watch follows it. */
    val darkMode: Boolean = true,
    /** Selected map style id (see MapStyles). The watch shows the same style. */
    val mapStyle: String = MapStyles.DEFAULT.id,
    /** Version of the route that belongs to this state. 0 means no route is shown. */
    val routeVersion: Int = 0,
    val offRoute: Boolean = false,
    /** Optional short note, e.g. "Re-routing..." or "Offline". */
    val message: String? = null,
    val sentAtMs: Long = 0L
) {
    val position: LatLon?
        get() {
            val la = lat
            val lo = lon
            return if (la != null && lo != null) LatLon(la, lo) else null
        }
}

/** A watch GPS fix, used only when the phone has no fresh location. */
data class WatchLocation(
    val lat: Double,
    val lon: Double,
    val accuracyMeters: Float? = null,
    val bearingDegrees: Float? = null,
    val speedMps: Float? = null,
    val timeMs: Long
) {
    val position: LatLon get() = LatLon(lat, lon)
}

object StateCodec {
    fun encode(state: LiveState): ByteArray = toJson(state).toString().toByteArray(Charsets.UTF_8)

    fun decode(bytes: ByteArray): LiveState? = runCatching {
        val json = JSONObject(String(bytes, Charsets.UTF_8))
        LiveState(
            protocol = json.optInt("protocol", 1),
            navActive = json.optBoolean("navActive", false),
            arrived = json.optBoolean("arrived", false),
            lat = json.nullableDouble("lat"),
            lon = json.nullableDouble("lon"),
            accuracyMeters = json.nullableDouble("accuracyMeters")?.toFloat(),
            bearingDegrees = json.nullableDouble("bearingDegrees")?.toFloat(),
            speedMps = json.nullableDouble("speedMps")?.toFloat(),
            locationSource = json.nullableString("locationSource"),
            locationAtMs = json.optLong("locationAtMs", 0L),
            destinationName = json.nullableString("destinationName"),
            destinationLat = json.nullableDouble("destinationLat"),
            destinationLon = json.nullableDouble("destinationLon"),
            distanceRemainingMeters = json.nullableDouble("distanceRemainingMeters"),
            etaSeconds = json.nullableDouble("etaSeconds"),
            nextTurnText = json.nullableString("nextTurnText"),
            nextTurnDistanceMeters = json.nullableDouble("nextTurnDistanceMeters"),
            nextTurnType = json.nullableString("nextTurnType"),
            nextTurnModifier = json.nullableString("nextTurnModifier"),
            thenTurnText = json.nullableString("thenTurnText"),
            thenTurnModifier = json.nullableString("thenTurnModifier"),
            profile = json.nullableString("profile"),
            darkMode = json.optBoolean("darkMode", true),
            mapStyle = json.optString("mapStyle", MapStyles.DEFAULT.id),
            routeVersion = json.optInt("routeVersion", 0),
            offRoute = json.optBoolean("offRoute", false),
            message = json.nullableString("message"),
            sentAtMs = json.optLong("sentAtMs", 0L)
        ).also { validate(it) }
    }.getOrNull()

    private fun validate(state: LiveState): Unit {
        require(state.lat == null || state.lat in -90.0..90.0)
        require(state.lon == null || state.lon in -180.0..180.0)
        require(state.destinationLat == null || state.destinationLat in -90.0..90.0)
        require(state.destinationLon == null || state.destinationLon in -180.0..180.0)
        require(state.routeVersion >= 0)
    }

    internal fun toJson(s: LiveState): JSONObject = JSONObject().apply {
        put("protocol", s.protocol)
        put("navActive", s.navActive)
        put("arrived", s.arrived)
        put("lat", s.lat ?: JSONObject.NULL)
        put("lon", s.lon ?: JSONObject.NULL)
        put("accuracyMeters", s.accuracyMeters ?: JSONObject.NULL)
        put("bearingDegrees", s.bearingDegrees ?: JSONObject.NULL)
        put("speedMps", s.speedMps ?: JSONObject.NULL)
        put("locationSource", s.locationSource ?: JSONObject.NULL)
        put("locationAtMs", s.locationAtMs)
        put("destinationName", s.destinationName ?: JSONObject.NULL)
        put("destinationLat", s.destinationLat ?: JSONObject.NULL)
        put("destinationLon", s.destinationLon ?: JSONObject.NULL)
        put("distanceRemainingMeters", s.distanceRemainingMeters ?: JSONObject.NULL)
        put("etaSeconds", s.etaSeconds ?: JSONObject.NULL)
        put("nextTurnText", s.nextTurnText ?: JSONObject.NULL)
        put("nextTurnDistanceMeters", s.nextTurnDistanceMeters ?: JSONObject.NULL)
        if (s.nextTurnType != null) put("nextTurnType", s.nextTurnType)
        if (s.nextTurnModifier != null) put("nextTurnModifier", s.nextTurnModifier)
        if (s.thenTurnText != null) put("thenTurnText", s.thenTurnText)
        if (s.thenTurnModifier != null) put("thenTurnModifier", s.thenTurnModifier)
        if (s.profile != null) put("profile", s.profile)
        put("darkMode", s.darkMode)
        put("mapStyle", s.mapStyle)
        put("routeVersion", s.routeVersion)
        put("offRoute", s.offRoute)
        put("message", s.message ?: JSONObject.NULL)
        put("sentAtMs", s.sentAtMs)
    }
}

object WatchLocationCodec {
    fun encode(location: WatchLocation): ByteArray = JSONObject().apply {
        put("lat", location.lat)
        put("lon", location.lon)
        put("accuracyMeters", location.accuracyMeters ?: JSONObject.NULL)
        put("bearingDegrees", location.bearingDegrees ?: JSONObject.NULL)
        put("speedMps", location.speedMps ?: JSONObject.NULL)
        put("timeMs", location.timeMs)
    }.toString().toByteArray(Charsets.UTF_8)

    fun decode(bytes: ByteArray): WatchLocation? = runCatching {
        val json = JSONObject(String(bytes, Charsets.UTF_8))
        val lat = json.getDouble("lat")
        val lon = json.getDouble("lon")
        require(lat in -90.0..90.0 && lon in -180.0..180.0)
        WatchLocation(
            lat = lat,
            lon = lon,
            accuracyMeters = json.nullableDouble("accuracyMeters")?.toFloat(),
            bearingDegrees = json.nullableDouble("bearingDegrees")?.toFloat(),
            speedMps = json.nullableDouble("speedMps")?.toFloat(),
            timeMs = json.optLong("timeMs", 0L)
        )
    }.getOrNull()
}

/** Minimal JSON helpers that treat JSON null as absent. */
internal fun JSONObject.nullableString(name: String): String? {
    if (!has(name) || isNull(name)) return null
    return optString(name).takeIf { it.isNotEmpty() && it != "null" }
}

internal fun JSONObject.nullableDouble(name: String): Double? {
    if (!has(name) || isNull(name)) return null
    val v = optDouble(name, Double.NaN)
    return if (v.isFinite()) v else null
}

internal fun JSONObject.putNullable(name: String, value: Any?) {
    put(name, value ?: JSONObject.NULL)
}

internal fun JSONArray.toDoubleList(): List<Double> {
    val out = ArrayList<Double>(length())
    for (i in 0 until length()) out += getDouble(i)
    return out
}
