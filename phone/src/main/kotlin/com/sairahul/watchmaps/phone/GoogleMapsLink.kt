package com.sairahul.watchmaps.phone

import com.sairahul.watchmaps.shared.LatLon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLDecoder
import java.util.Locale

/**
 * Reads latitude and longitude from a Google Maps link pasted by the user.
 *
 * Full links work without the internet (for example ".../@17.3616,78.4747,17z" or
 * "?q=17.3616,78.4747"). Short share links (maps.app.goo.gl/...) need one network request
 * to follow the redirect and read the coordinates from the expanded link.
 */
object GoogleMapsLink {
    private val URL_IN_TEXT = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

    /** The place pin coordinates in a Google Maps link: "!3d17.3616!4d78.4747". */
    private val DATA_PIN = Regex("""!3d(-?\d{1,2}\.\d+)!4d(-?\d{1,3}\.\d+)""")

    /** The map view coordinates in a Google Maps link: "/@17.3616,78.4747,17z". */
    private val AT_POINT = Regex("""@(-?\d{1,2}\.\d+),(-?\d{1,3}\.\d+)""")

    /** Query parameters that hold a coordinate pair, with an optional "loc:" prefix. */
    private val QUERY_POINT = Regex(
        """[?&](?:q|query|destination|ll|center|sll|daddr)=(?:loc:)?(-?\d{1,2}\.\d+)\s*,\s*(-?\d{1,3}\.\d+)""",
        RegexOption.IGNORE_CASE
    )

    /** Fallback for a plain "lat, lon" text pasted in the box. */
    private val PLAIN_POINT = Regex("""^\s*(-?\d{1,2}\.\d+)\s*,\s*(-?\d{1,3}\.\d+)\s*$""")

    /** Extracts the first http(s) link from the text. Null when no link is present. */
    fun extractUrl(text: String): String? {
        val match = URL_IN_TEXT.find(text.trim()) ?: return null
        return match.value.trimEnd('.', ',', ';', ')', ']', '>', '"', '\'')
    }

    fun looksLikeLink(text: String): Boolean = extractUrl(text) != null

    /** Reads coordinates directly from a full link or from plain coordinates. No network. */
    fun parse(text: String): LatLon? {
        val candidate = extractUrl(text) ?: text.trim()
        return parseText(candidate)
    }

    internal fun parseText(text: String): LatLon? {
        val decoded = runCatching { URLDecoder.decode(text, "UTF-8") }.getOrDefault(text)
            .replace("\\u003d", "=")
            .replace("\\u0026", "&")
            .replace("\\/", "/")
        for (source in listOf(decoded, text)) {
            DATA_PIN.find(source)?.let { m ->
                point(m.groupValues[1], m.groupValues[2])?.let { return it }
            }
            AT_POINT.find(source)?.let { m ->
                point(m.groupValues[1], m.groupValues[2])?.let { return it }
            }
            QUERY_POINT.find(source)?.let { m ->
                point(m.groupValues[1], m.groupValues[2])?.let { return it }
            }
            PLAIN_POINT.matchEntire(source)?.let { m ->
                point(m.groupValues[1], m.groupValues[2])?.let { return it }
            }
        }
        return null
    }

    private fun point(latText: String, lonText: String): LatLon? {
        val lat = latText.toDoubleOrNull() ?: return null
        val lon = lonText.toDoubleOrNull() ?: return null
        val point = LatLon(lat, lon)
        return if (point.isValid) point else null
    }

    fun format(point: LatLon): String =
        String.format(Locale.US, "%.6f, %.6f", point.lat, point.lon)

    /**
     * Resolves a link to coordinates. A full link is parsed in memory; a short link is
     * opened once so the redirect gives the full Google Maps link.
     */
    suspend fun resolve(client: OkHttpClient, text: String): Result<LatLon> = withContext(Dispatchers.IO) {
        val url = extractUrl(text)
            ?: return@withContext Result.failure(IOException("Paste a Google Maps link first."))
        parseText(url)?.let { return@withContext Result.success(it) }
        val httpUrl = url.toHttpUrlOrNull()
            ?: return@withContext Result.failure(IOException("This is not a valid link. Copy the link from Google Maps again."))
        try {
            val request = Request.Builder()
                .url(httpUrl)
                .header("User-Agent", Net.USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .build()
            client.newCall(request).execute().use { response ->
                val finalUrl = response.request.url.toString()
                parseText(finalUrl)?.let { return@use Result.success(it) }
                val body = response.body?.string().orEmpty().take(600_000)
                parseText(body)?.let { return@use Result.success(it) }
                Result.failure(IOException("No latitude and longitude found in this link. Open the place in Google Maps and copy the full link."))
            }
        } catch (_: Exception) {
            Result.failure(IOException("Could not open this link. Check the internet connection and try again."))
        }
    }
}
