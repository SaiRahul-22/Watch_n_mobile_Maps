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

/**
 * Walking route client for the public FOSSGIS OSRM service.
 * One request at a time, at least 1.1 seconds apart, and a small in-memory route cache.
 * These are normal walking-time estimates from OSRM. They are not live traffic.
 */
class OsrmClient(
    private val client: OkHttpClient,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val mutex = Mutex()
    private val limiter = MinIntervalLimiter(MIN_INTERVAL_MS)
    private val cache = object : LinkedHashMap<String, RouteData>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, RouteData>?): Boolean = size > 16
    }

    suspend fun route(
        from: LatLon,
        to: LatLon,
        destinationName: String,
        version: Int
    ): Result<RouteData> = withContext(Dispatchers.IO) {
        if (!from.isValid || !to.isValid) return@withContext Result.failure(IOException("Invalid start or destination."))
        if (version <= 0) return@withContext Result.failure(IOException("Invalid route version."))
        val key = cacheKey(from, to)
        mutex.withLock {
            synchronized(cache) { cache[key] }?.let { cached ->
                return@withLock Result.success(cached.copy(version = version, destinationName = destinationName.ifBlank { cached.destinationName }))
            }
            val wait = limiter.reserveDelayMs()
            if (wait > 0) delay(wait)
            val coords = String.format(Locale.US, "%.6f,%.6f;%.6f,%.6f", from.lon, from.lat, to.lon, to.lat)
            val url = "${Net.OSRM_FOOT_BASE}/$coords?overview=full&geometries=geojson&steps=true&alternatives=false&continue_straight=false"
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
                            code == "NoRoute" -> "No walking route found to this place."
                            code == "InvalidQuery" || code == "InvalidValue" || code == "InvalidOptions" ->
                                "Could not plan a walking route to this place."
                            else -> "Routing failed (HTTP ${response.code}). Try again."
                        }
                        return@withLock Result.failure(IOException(message))
                    }
                    val body = response.body?.string().orEmpty()
                    val parsed = OsrmRouteParser.parse(
                        jsonText = body,
                        destinationName = destinationName,
                        version = version,
                        profile = "foot",
                        fallbackStart = from
                    ) ?: return@withLock Result.failure(IOException("No walking route found to this place."))
                    synchronized(cache) { cache[key] = parsed }
                    Result.success(parsed)
                }
            } catch (_: Exception) {
                Result.failure(IOException("No internet connection. Could not get a route."))
            }
        }
    }

    private fun cacheKey(from: LatLon, to: LatLon): String {
        // About 11 metres of rounding: close enough to reuse a route, far enough to avoid stale detours.
        fun r(v: Double) = (v * 10_000.0).roundToInt()
        return "${r(from.lat)},${r(from.lon)}->${r(to.lat)},${r(to.lon)}"
    }

    companion object {
        const val MIN_INTERVAL_MS = 1100L
    }
}
