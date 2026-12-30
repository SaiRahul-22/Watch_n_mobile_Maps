package com.sairahul.watchmaps.phone

import com.sairahul.watchmaps.shared.MapStyles
import com.sairahul.watchmaps.shared.MinIntervalLimiter
import com.sairahul.watchmaps.shared.RouteData
import com.sairahul.watchmaps.shared.TileCache
import com.sairahul.watchmaps.shared.TileKey
import com.sairahul.watchmaps.shared.TileMath
import com.sairahul.watchmaps.shared.haversineMeters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.Locale

/**
 * On-demand tile store for tiles that the watch asks for.
 *
 * Rules followed here:
 *  - one request at a time, with a small gap between requests;
 *  - a real User-Agent that names this app;
 *  - every successful tile is cached on disk and returned from cache forever (LRU);
 *  - only tiles the user is looking at are fetched. Nothing is downloaded ahead of time.
 */
class TileStore(
    cacheDir: File,
    private val client: OkHttpClient,
    maxBytes: Long = 96L * 1024L * 1024L
) {
    // One disk cache per tile server so dark and light tiles never mix.
    private val caches = mapOf(
        MapStyles.TILE_SOURCE_OSM to TileCache(File(cacheDir, MapStyles.TILE_SOURCE_OSM), maxBytes = maxBytes),
        MapStyles.TILE_SOURCE_CARTO_DARK to TileCache(File(cacheDir, MapStyles.TILE_SOURCE_CARTO_DARK), maxBytes = maxBytes)
    )
    private val mutex = Mutex()
    private val limiter = MinIntervalLimiter(120L)

    private fun cacheFor(source: String): TileCache = caches[source] ?: caches.getValue(MapStyles.TILE_SOURCE_OSM)

    private fun urlFor(source: String): String =
        if (source == MapStyles.TILE_SOURCE_CARTO_DARK) Net.TILE_CARTO_DARK_URL else Net.TILE_DARK_URL

    /** Returns PNG/JPEG bytes for [key] from the tile server that matches [source]. */
    suspend fun getTile(key: TileKey, source: String = MapStyles.TILE_SOURCE_OSM): ByteArray? = withContext(Dispatchers.IO) {
        val cache = cacheFor(source)
        cache.get(key)?.let { return@withContext it }
        mutex.withLock {
            cache.get(key)?.let { return@withLock it }
            val wait = limiter.reserveDelayMs()
            if (wait > 0) delay(wait)
            val url = String.format(Locale.US, urlFor(source), key.z, key.x, key.y)
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", Net.USER_AGENT)
                .header("Accept", "image/png,image/jpeg,image/webp;q=0.8,*/*;q=0.5")
                .build()
            try {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@withLock null
                    val bytes = response.body?.bytes() ?: return@withLock null
                    if (bytes.isEmpty() || bytes.size > MAX_TILE_BYTES) return@withLock null
                    val contentType = response.header("Content-Type").orEmpty()
                    if (contentType.isNotEmpty() && !contentType.startsWith("image/")) return@withLock null
                    if (!looksLikeImage(bytes)) return@withLock null
                    cache.put(key, bytes)
                    bytes
                }
            } catch (_: Exception) {
                null
            }
        }
    }

    suspend fun cachedTile(key: TileKey, source: String = MapStyles.TILE_SOURCE_OSM): ByteArray? = withContext(Dispatchers.IO) { cacheFor(source).get(key) }

    /**
     * Sends tiles that are ALREADY in the phone cache along [route] to the watch.
     * This is not a download: OSM's tile usage policy forbids bulk prefetching, so tiles
     * that were never viewed on the phone/watch are not fetched here. The watch requests
     * those on demand as the user moves.
     *
     * @return number of tiles handed to [send].
     */
    suspend fun sendCachedTilesAlongRoute(
        route: RouteData,
        source: String = MapStyles.TILE_SOURCE_OSM,
        limit: Int = 160,
        send: suspend (TileKey, ByteArray) -> Boolean
    ): Int = withContext(Dispatchers.IO) {
        val cache = cacheFor(source)
        val zooms = listOf(14, 15, 16, 17, 18)
        val keys = LinkedHashSet<TileKey>()
        var distanceSinceSample = 0.0
        var previous = route.points.first()
        keys += zooms.map { TileMath.tileKeyFor(previous.lat, previous.lon, it) }
        for (point in route.points.drop(1)) {
            distanceSinceSample += haversineMeters(previous, point)
            if (distanceSinceSample >= 80.0) {
                for (z in zooms) keys += TileMath.tileKeyFor(point.lat, point.lon, z)
                distanceSinceSample = 0.0
            }
            previous = point
        }
        for (z in zooms) keys += TileMath.tileKeyFor(previous.lat, previous.lon, z)

        var sent = 0
        for (key in keys) {
            if (sent >= limit) break
            val bytes = cache.get(key) ?: continue
            if (send(key, bytes)) sent++
        }
        sent
    }

    private fun looksLikeImage(bytes: ByteArray): Boolean {
        if (bytes.size < 12) return false
        val png = bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()
        val jpeg = bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()
        val webp = bytes[0] == 0x52.toByte() && bytes[1] == 0x49.toByte() && bytes[2] == 0x46.toByte() && bytes[3] == 0x46.toByte() &&
            bytes[8] == 0x57.toByte() && bytes[9] == 0x45.toByte() && bytes[10] == 0x42.toByte() && bytes[11] == 0x50.toByte()
        return png || jpeg || webp
    }

    companion object {
        const val MAX_TILE_BYTES = 1_500_000
    }
}
