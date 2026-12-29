package com.sairahul.watchmaps.shared

import org.json.JSONObject
import java.util.Locale

/**
 * Parses a motorcycle route from the free FOSSGIS Valhalla server into [RouteData].
 * The FOSSGIS OSRM bike profile is a bicycle profile, so motorbike routes use Valhalla
 * with the "motorcycle" costing instead.
 */
object ValhallaRouteParser {
    fun parse(
        jsonText: String,
        destinationName: String,
        version: Int,
        profile: String = "bike"
    ): RouteData? {
        if (version <= 0) return null
        return runCatching {
            val root = JSONObject(jsonText)
            val trip = root.optJSONObject("trip") ?: return null
            val summary = trip.optJSONObject("summary") ?: JSONObject()
            val distanceKm = summary.optDouble("length", Double.NaN)
            val timeSec = summary.optDouble("time", Double.NaN)
            if (!distanceKm.isFinite() || distanceKm < 0 || !timeSec.isFinite() || timeSec < 0) return null
            val legs = trip.optJSONArray("legs") ?: return null
            if (legs.length() == 0) return null
            val leg = legs.getJSONObject(0)
            val shape = leg.optString("shape", "")
            if (shape.isEmpty()) return null
            val points = decodePolyline(shape, 6)
            if (points.size < 2) return null

            val steps = ArrayList<RouteStep>()
            var cumulativeMeters = 0.0
            val maneuvers = leg.optJSONArray("maneuvers") ?: org.json.JSONArray()
            for (i in 0 until maneuvers.length()) {
                val m = maneuvers.getJSONObject(i)
                val rawType = m.optInt("type", 0)
                val lengthKm = m.optDouble("length", 0.0).coerceAtLeast(0.0)
                val lengthSec = m.optDouble("time", 0.0).coerceAtLeast(0.0)
                val text = m.optString("instruction").trim().trimEnd('.').ifBlank { "Continue" }
                val (type, modifier) = mapManeuver(rawType)
                val index = m.optInt("begin_shape_index", 0).coerceIn(0, points.size - 1)
                val streets = m.optJSONArray("street_names")
                val street = if (streets != null && streets.length() > 0) streets.optString(0) else ""
                steps += RouteStep(
                    instruction = capitalize(text),
                    distanceMeters = lengthKm * 1000.0,
                    durationSeconds = lengthSec,
                    location = points[index],
                    type = type,
                    modifier = modifier,
                    name = street,
                    cumulativeStartMeters = cumulativeMeters
                )
                cumulativeMeters += lengthKm * 1000.0
            }
            if (steps.isEmpty()) {
                steps += RouteStep("Follow the route", distanceKm * 1000.0, timeSec, points.first(), "depart", "straight", "", 0.0)
                steps += RouteStep("Arrive at destination", 0.0, 0.0, points.last(), "arrive", "", "", distanceKm * 1000.0)
            }
            RouteData(
                version = version,
                distanceMeters = distanceKm * 1000.0,
                durationSeconds = timeSec,
                destinationName = destinationName.ifBlank { "Destination" },
                destination = points.last(),
                points = points,
                steps = steps,
                profile = profile
            )
        }.getOrNull()
    }

    /** Maps a Valhalla maneuver type number to the OSRM-style type and modifier strings we use. */
    fun mapManeuver(type: Int): Pair<String, String> = when (type) {
        1 -> "depart" to "straight"
        2 -> "depart" to "right"
        3 -> "depart" to "left"
        4, 5, 6 -> "arrive" to ""
        7, 8 -> "continue" to "straight"
        9 -> "turn" to "slight right"
        10 -> "turn" to "right"
        11 -> "turn" to "sharp right"
        12, 13 -> "turn" to "uturn"
        14 -> "turn" to "sharp left"
        15 -> "turn" to "left"
        16 -> "turn" to "slight left"
        17 -> "on ramp" to "straight"
        18 -> "on ramp" to "right"
        19 -> "on ramp" to "left"
        20 -> "off ramp" to "right"
        21 -> "off ramp" to "left"
        22 -> "continue" to "straight"
        23 -> "fork" to "right"
        24 -> "fork" to "left"
        25 -> "merge" to ""
        26 -> "roundabout" to ""
        27 -> "exit roundabout" to ""
        else -> "continue" to ""
    }

    /** Decodes a Google/Valhalla encoded polyline (precision 5 or 6) into lat/lon points. */
    fun decodePolyline(encoded: String, precision: Int): List<LatLon> {
        val out = ArrayList<LatLon>()
        var index = 0
        var lat = 0L
        var lon = 0L
        val factor = Math.pow(10.0, precision.toDouble())
        while (index < encoded.length) {
            var shift = 0
            var result = 0L
            var b: Int
            do {
                if (index >= encoded.length) return out
                b = encoded[index++].code - 63
                result = result or ((b and 0x1f).toLong() shl shift)
                shift += 5
            } while (b >= 0x20)
            lat += if ((result and 1L) != 0L) (result shr 1).inv() else (result shr 1)
            shift = 0
            result = 0L
            do {
                if (index >= encoded.length) return out
                b = encoded[index++].code - 63
                result = result or ((b and 0x1f).toLong() shl shift)
                shift += 5
            } while (b >= 0x20)
            lon += if ((result and 1L) != 0L) (result shr 1).inv() else (result shr 1)
            val point = LatLon(lat / factor, lon / factor)
            if (point.isValid) out += point
        }
        return out
    }

    private fun capitalize(text: String): String =
        text.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
}
