package com.sairahul.watchmaps.watch

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import com.sairahul.watchmaps.shared.LatLon
import com.sairahul.watchmaps.shared.WatchLocation

/**
 * Watch GPS used only as a fallback while navigating and the phone has no fresh location.
 * The view model starts and stops this from the screen lifecycle, so it never runs when the
 * watch app is in the background or the screen is off.
 */
class WatchLocationFallback(
    context: Context,
    private val onLocation: (WatchLocation) -> Unit
) {
    private val locationManager =
        context.applicationContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private var running = false

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            if (!running) return
            val point = LatLon(location.latitude, location.longitude)
            if (!point.isValid) return
            onLocation(
                WatchLocation(
                    lat = point.lat,
                    lon = point.lon,
                    accuracyMeters = if (location.hasAccuracy()) location.accuracy else null,
                    bearingDegrees = if (location.hasBearing()) location.bearing else null,
                    speedMps = if (location.hasSpeed()) location.speed else null,
                    timeMs = if (location.time > 0L) location.time else System.currentTimeMillis()
                )
            )
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

        override fun onProviderEnabled(provider: String) {}

        override fun onProviderDisabled(provider: String) {
            // The next ticker pass picks another enabled provider or stops.
            stop()
        }
    }

    val isRunning: Boolean get() = running

    @SuppressLint("MissingPermission")
    fun start() {
        if (running) return
        val provider = bestProvider() ?: return
        try {
            locationManager.requestLocationUpdates(provider, UPDATE_INTERVAL_MS, 0f, listener, Looper.getMainLooper())
            running = true
        } catch (_: SecurityException) {
            running = false
        } catch (_: Exception) {
            running = false
        }
    }

    fun stop() {
        if (!running) return
        running = false
        try {
            locationManager.removeUpdates(listener)
        } catch (_: Exception) {
        }
    }

    private fun bestProvider(): String? {
        return try {
            when {
                locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
                locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        const val UPDATE_INTERVAL_MS = 1_500L
    }
}
