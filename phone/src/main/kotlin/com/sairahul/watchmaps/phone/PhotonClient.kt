package com.sairahul.watchmaps.phone

import android.content.SharedPreferences
import com.sairahul.watchmaps.shared.MinIntervalLimiter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Locale

/** A place shown in search results and stored in saved/recent lists. */
data class SearchResult(
    val id: String,
    val name: String,
    val displayName: String,
    val lat: Double,
    val lon: Double
) {
    val latLon get() = com.sairahul.watchmaps.shared.LatLon(lat, lon)

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("displayName", displayName)
        put("lat", lat)
        put("lon", lon)
    }

    companion object {
        fun fromJson(json: JSONObject): SearchResult? = runCatching {
            val lat = json.getDouble("lat")
            val lon = json.getDouble("lon")
            require(lat in -90.0..90.0 && lon in -180.0..180.0)
            SearchResult(
                id = json.getString("id"),
                name = json.optString("name", "Place"),
                displayName = json.optString("displayName", ""),
                lat = lat,
                lon = lon
            )
        }.getOrNull()

        fun listToJson(list: List<SearchResult>): String = JSONArray().apply {
            for (place in list) put(place.toJson())
        }.toString()

        fun listFromJson(text: String?): List<SearchResult> {
            if (text.isNullOrBlank()) return emptyList()
            return runCatching {
                val array = JSONArray(text)
                val out = ArrayList<SearchResult>(array.length())
                for (i in 0 until array.length()) {
                    fromJson(array.getJSONObject(i))?.let { out += it }
                }
                out
            }.getOrDefault(emptyList())
        }
    }
}

/**
 * Photon place search client.
 *
 * Photon is an OpenStreetMap geocoder that supports as-you-type search and small spelling
 * mistakes, so suggestions work while typing. Requests are sent one at a time with a small
 * gap, and every result is cached in memory and on disk.
 */
class PhotonClient(
    private val client: OkHttpClient,
    private val prefs: SharedPreferences,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private data class CacheEntry(val savedAtMs: Long, val results: List<SearchResult>)

    private val mutex = Mutex()
    private val limiter = MinIntervalLimiter(MIN_INTERVAL_MS)
    private val memory = LinkedHashMap<String, CacheEntry>(24, 0.75f, true)
    private val disk = LinkedHashMap<String, CacheEntry>()

    init {
        loadDiskCache()
    }

    /** Returns cached results without touching the network, or null when there is no usable entry. */
    @Synchronized
    fun cached(query: String, near: com.sairahul.watchmaps.shared.LatLon? = null): List<SearchResult>? {
        val key = cacheKey(query, near)
        if (key.isEmpty()) return null
        val entry = memory[key] ?: disk[key]?.also { memory[key] = it }
        if (entry == null) return null
        if (clock() - entry.savedAtMs > CACHE_TTL_MS) {
            memory.remove(key)
            disk.remove(key)
            saveDiskCache()
            return null
        }
        return entry.results
    }

    suspend fun search(
        query: String,
        near: com.sairahul.watchmaps.shared.LatLon? = null
    ): Result<List<SearchResult>> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.length < 2) return@withContext Result.success(emptyList())
        cached(trimmed, near)?.let { return@withContext Result.success(it) }

        mutex.withLock {
            cached(trimmed, near)?.let { return@withLock Result.success(it) }
            val wait = limiter.reserveDelayMs()
            if (wait > 0) delay(wait)

            val builder = Net.PHOTON_SEARCH.toHttpUrlOrNull()?.newBuilder()
                ?.addQueryParameter("q", trimmed)
                ?.addQueryParameter("limit", "8")
                ?.addQueryParameter("lang", "en")
            if (builder != null && near != null) {
                builder.addQueryParameter("lat", String.format(Locale.US, "%.5f", near.lat))
                builder.addQueryParameter("lon", String.format(Locale.US, "%.5f", near.lon))
                builder.addQueryParameter("zoom", "12")
            }
            val url = builder?.build() ?: return@withLock Result.failure(IOException("Bad search address."))
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", Net.USER_AGENT)
                .header("Accept", "application/json")
                .build()

            try {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        val message = when (response.code) {
                            429 -> "Search is busy. Wait a moment and try again."
                            403 -> "Search service refused the request."
                            else -> "Search failed (HTTP ${response.code}). Try again."
                        }
                        return@withLock Result.failure(IOException(message))
                    }
                    val body = response.body?.string().orEmpty()
                    val parsed = parseResults(body)
                    putCache(trimmed, near, parsed)
                    Result.success(parsed)
                }
            } catch (_: Exception) {
                Result.failure(IOException("No internet connection. Check Wi-Fi or mobile data."))
            }
        }
    }

    private fun parseResults(body: String): List<SearchResult> {
        val root = JSONObject(body)
        val features: JSONArray = root.optJSONArray("features") ?: JSONArray()
        val out = ArrayList<SearchResult>(features.length())
        val seen = HashSet<String>()
        for (i in 0 until features.length()) {
            val feature = features.optJSONObject(i) ?: continue
            val props = feature.optJSONObject("properties") ?: JSONObject()
            val geometry = feature.optJSONObject("geometry") ?: continue
            val coords = geometry.optJSONArray("coordinates") ?: continue
            if (coords.length() < 2) continue
            val lon = coords.optDouble(0, Double.NaN)
            val lat = coords.optDouble(1, Double.NaN)
            if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0) continue

            val street = listOf(props.optString("housenumber"), props.optString("street"))
                .filter { it.isNotBlank() }.joinToString(" ")
            val name = props.optString("name").ifBlank { street }.ifBlank { props.optString("city") }
                .ifBlank { props.optString("state") }.ifBlank { "Place" }
            val addressParts = ArrayList<String>()
            fun add(value: String, skipIfSame: Boolean = false) {
                val v = value.trim()
                if (v.isEmpty()) return
                if (skipIfSame && v.equals(name, ignoreCase = true)) return
                if (v !in addressParts) addressParts += v
            }
            add(street, skipIfSame = true)
            add(props.optString("district"), skipIfSame = true)
            add(props.optString("city"), skipIfSame = true)
            add(props.optString("county"), skipIfSame = true)
            add(props.optString("state"), skipIfSame = true)
            add(props.optString("postcode"))
            add(props.optString("country"))
            val displayName = addressParts.joinToString(", ")

            val osmType = props.optString("osm_type")
            val osmId = props.optString("osm_id")
            val id = if (osmType.isNotBlank() && osmId.isNotBlank()) {
                "osm:$osmType$osmId"
            } else {
                "geo:" + String.format(Locale.US, "%.5f,%.5f", lat, lon)
            }
            if (!seen.add(id)) continue
            out += SearchResult(id = id, name = name, displayName = displayName, lat = lat, lon = lon)
        }
        return out
    }

    @Synchronized
    private fun putCache(query: String, near: com.sairahul.watchmaps.shared.LatLon?, results: List<SearchResult>) {
        val key = cacheKey(query, near)
        val entry = CacheEntry(clock(), results)
        memory[key] = entry
        disk[key] = entry
        while (memory.size > MAX_MEMORY) {
            val eldest = memory.entries.iterator().next().key
            memory.remove(eldest)
        }
        while (disk.size > MAX_DISK) {
            val oldest = disk.entries.minByOrNull { it.value.savedAtMs }?.key ?: break
            disk.remove(oldest)
        }
        saveDiskCache()
    }

    private fun normalize(query: String): String =
        query.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")

    private fun cacheKey(query: String, near: com.sairahul.watchmaps.shared.LatLon?): String {
        val q = normalize(query)
        if (q.isEmpty()) return ""
        // About 11 km cells: nearby searches share suggestions, far-away searches do not.
        val nearKey = near?.let { String.format(Locale.US, "%.1f,%.1f", it.lat, it.lon) } ?: "-"
        return "$nearKey|$q"
    }

    @Synchronized
    private fun loadDiskCache() {
        val raw = prefs.getString(PREF_KEY, null) ?: return
        runCatching {
            val root = JSONObject(raw)
            val keys = root.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val obj = root.optJSONObject(key) ?: continue
                val savedAt = obj.optLong("t", 0L)
                val arr = obj.optJSONArray("r") ?: JSONArray()
                val list = ArrayList<SearchResult>(arr.length())
                for (i in 0 until arr.length()) {
                    val row = arr.optJSONArray(i) ?: continue
                    if (row.length() < 5) continue
                    val lat = row.optDouble(3, Double.NaN)
                    val lon = row.optDouble(4, Double.NaN)
                    if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0) continue
                    list += SearchResult(row.optString(0), row.optString(1), row.optString(2), lat, lon)
                }
                val entry = CacheEntry(savedAt, list)
                if (clock() - savedAt <= CACHE_TTL_MS) disk[key] = entry
            }
        }
    }

    @Synchronized
    private fun saveDiskCache() {
        val root = JSONObject()
        for ((key, entry) in disk) {
            val arr = JSONArray()
            for (r in entry.results) {
                arr.put(JSONArray().put(r.id).put(r.name).put(r.displayName).put(r.lat).put(r.lon))
            }
            root.put(key, JSONObject().put("t", entry.savedAtMs).put("r", arr))
        }
        prefs.edit().putString(PREF_KEY, root.toString()).apply()
    }

    companion object {
        const val MIN_INTERVAL_MS = 350L
        const val CACHE_TTL_MS = 14L * 24L * 60L * 60L * 1000L
        private const val MAX_MEMORY = 40
        private const val MAX_DISK = 24
        private const val PREF_KEY = "photon_search_cache_v1"
    }
}
