package com.sairahul.watchmaps.shared

import java.util.Locale
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** A latitude/longitude pair in degrees (WGS84). */
data class LatLon(val lat: Double, val lon: Double) {
    val isValid: Boolean
        get() = !lat.isNaN() && !lon.isNaN() && lat.isFinite() && lon.isFinite() &&
            lat in -90.0..90.0 && lon in -180.0..180.0
}

private const val EARTH_RADIUS_METERS = 6_371_008.8

/** Great-circle distance in meters between two points. */
fun haversineMeters(a: LatLon, b: LatLon): Double {
    val lat1 = Math.toRadians(a.lat)
    val lat2 = Math.toRadians(b.lat)
    val dLat = lat2 - lat1
    val dLon = Math.toRadians(b.lon - a.lon)
    val h = sin(dLat / 2).pow(2) + cos(lat1) * cos(lat2) * sin(dLon / 2).pow(2)
    return 2 * EARTH_RADIUS_METERS * asin(sqrt(h.coerceIn(0.0, 1.0)))
}

/** Initial compass bearing in degrees, 0 = north, clockwise. */
fun bearingDegrees(a: LatLon, b: LatLon): Float {
    val lat1 = Math.toRadians(a.lat)
    val lat2 = Math.toRadians(b.lat)
    val dLon = Math.toRadians(b.lon - a.lon)
    val y = sin(dLon) * cos(lat2)
    val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
    return normalizeBearing(Math.toDegrees(atan2(y, x)))
}

fun normalizeBearing(degrees: Number): Float {
    val d = degrees.toDouble() % 360.0
    return (if (d < 0) d + 360.0 else d).toFloat()
}

/** Short human readable distance, e.g. "80 m", "1.2 km", "12 km". */
fun formatDistance(meters: Double): String {
    if (meters.isNaN() || meters.isInfinite() || meters < 0) return "--"
    if (meters < 1000) {
        val rounded = if (meters < 100) meters.roundToInt() else (meters / 10).roundToInt() * 10
        return "$rounded m"
    }
    val km = meters / 1000.0
    return if (km < 10) String.format(Locale.US, "%.1f km", km) else "${km.roundToInt()} km"
}

/** Short human readable duration, e.g. "40 s", "12 min", "1 h 05 min". */
fun formatDuration(seconds: Double): String {
    if (seconds.isNaN() || seconds.isInfinite() || seconds < 0) return "--"
    if (seconds < 60) return "${seconds.roundToInt().coerceAtLeast(1)} s"
    val totalMinutes = (seconds / 60.0).roundToInt()
    if (totalMinutes < 60) return "$totalMinutes min"
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return if (minutes == 0) "$hours h" else String.format(Locale.US, "%d h %02d min", hours, minutes)
}

/** Returns true when [a] and [b] are less than [meters] apart. */
fun isWithin(a: LatLon, b: LatLon, meters: Double): Boolean = haversineMeters(a, b) <= abs(meters)
