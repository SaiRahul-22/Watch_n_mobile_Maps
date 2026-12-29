package com.sairahul.watchmaps.phone

import com.sairahul.watchmaps.shared.LatLon
import com.sairahul.watchmaps.shared.MinIntervalLimiter
import com.sairahul.watchmaps.shared.OsrmRouteParser
import com.sairahul.watchmaps.shared.RouteData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.Locale
import kotlin.math.roundToInt

/** Travel modes offered in the route panel. */
enum class TravelMode(val profile: String, val label: String) {
    CAR("car", "Car"),
    BIKE("bike", "Bike"),
    FOOT("foot", "Walk");

    val baseUrl: String
        get() = when (this) {
            CAR -> Net.OSRM_CAR_BASE
            BIKE -> Net.OSRM_BIKE_BASE
            FOOT -> Net.OSRM_FOOT_BASE
        }

    val routeNoun: String
        get() = when (this) {
            CAR -> "driving"
            BIKE -> "cycling"
            FOOT -> "walking"
        }

    companion object {
        fun fromProfile(profile: String?): TravelMode =
            entries.firstOrNull { it.profile == profile } ?: FOOT
    }
}

/**
 * Route client for the public FOSSGIS OSRM service (car, bike and foot profiles).
 * One request at a time, at least 1.1 seconds apart, and a small in-memory route cache.
 * Times are normal OSRM estimates. They are not live traffic.
 */
class OsrmClient(
    private val client: OkHttpClient,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val mutex = Mutex()
    private val limiter = MinIntervalLimiter(MIN_INTERVAL_MS)
    private val cache = object : LinkedHashMap<String, RouteData>(24, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, RouteData>?): Boolean = size > 24
    }

    suspend fun route(
        from: LatLon,
        to: LatLon,
        destinationName: String,
        version: Int,
        mode: TravelMode = TravelMode.FOOT
    ): Result<RouteData> = withContext(Dispatchers.IO) {
        if (!from.isValid || !to.isValid) return@withContext Result.failure(IOException("Invalid start or destination."))
        if (version <= 0) return@withContext Result.failure(IOException("Invalid route version."))
        val key = cacheKey(from, to, mode)
        mutex.withLock {
            synchronized(cache) { cache[key] }?.let { cached ->
                return@withLock Result.success(
                    cached.copy(
                        version = version,
                        destinationName = destinationName.ifBlank { cached.destinationName }
                    )
                )
            }
            val wait = limiter.reserveDelayMs()
            if (wait > 0) delay(wait)
            val coords = String.format(Locale.US, "%.6f,%.6f;%.6f,%.6f", from.lon, from.lat, to.lon, to.lat)
            val url = "${mode.baseUrl}/$coords?overview=full&geometries=geojson&steps=true&alternatives=false&continue_straight=false"
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", Net.USER_AGENT)
                .header("Accept", "application/json")
                .build()
            try {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        val errorBody = response.body?.string().orEmpty()
                        val code = runCatching { JSONObject(errorBody).optString("code") }.getOrNull()
                        val message = when {
                            response.code == 429 -> "Routing service is busy. Try again in a moment."
                            code == "NoRoute" -> "No ${mode.routeNoun} route found to this place."
                            code == "InvalidQuery" || code == "InvalidValue" || code == "InvalidOptions" ->
                                "Could not plan a ${mode.routeNoun} route to this place."
                            else -> "Routing failed (HTTP ${response.code}). Try again."
                        }
                        return@withLock Result.failure(IOException(message))
                    }
                    val body = response.body?.string().orEmpty()
                    val parsed = OsrmRouteParser.parse(
                        jsonText = body,
                        destinationName = destinationName,
                        version = version,
                        profile = mode.profile,
                        fallbackStart = from
                    ) ?: return@withLock Result.failure(IOException("No ${mode.routeNoun} route found to this place."))
                    synchronized(cache) { cache[key] = parsed }
                    Result.success(parsed)
                }
            } catch (_: Exception) {
                Result.failure(IOException("No internet connection. Could not get a route."))
            }
        }
    }

    private fun cacheKey(from: LatLon, to: LatLon, mode: TravelMode): String {
        // About 11 metres of rounding: close enough to reuse a route, far enough to avoid stale detours.
        fun r(v: Double) = (v * 10_000.0).roundToInt()
        return "${mode.profile}:${r(from.lat)},${r(from.lon)}->${r(to.lat)},${r(to.lon)}"
    }

    companion object {
        const val MIN_INTERVAL_MS = 1100L
    }
}
