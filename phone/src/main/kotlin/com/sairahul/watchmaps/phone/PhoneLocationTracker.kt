package com.sairahul.watchmaps.phone

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.sairahul.watchmaps.shared.LatLon
import com.sairahul.watchmaps.shared.haversineMeters

/**
 * Foreground phone GPS tracker. It runs only between start() and stop().
 * Interval is 2 seconds while moving and slows to 5 seconds after 15 seconds still.
 * GPS is the primary provider; the network provider is used only when GPS is off.
 */
class PhoneLocationTracker(
    context: Context,
    private val onLocation: (Location) -> Unit
) {
    private val appContext = context.applicationContext
    private val locationManager = appContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private var intervalMs = MOVING_INTERVAL_MS
    private var lastPoint: LatLon? = null
    private var lastMovementAtMs = 0L
    private var restartScheduled = false

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            if (!running) return
            handle(location)
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

        override fun onProviderEnabled(provider: String) {}

        override fun onProviderDisabled(provider: String) {
            // If GPS is turned off while running, try the network provider.
            if (running) scheduleRestart()
        }
    }

    private val restartRunnable = Runnable {
        restartScheduled = false
        if (running) {
            removeUpdates()
            requestUpdates()
        }
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (running) return
        running = true
        lastPoint = null
        intervalMs = MOVING_INTERVAL_MS
        lastMovementAtMs = SystemClock.elapsedRealtime()
        val provider = bestProvider() ?: return
        // A recent last-known fix gives the UI and route search something immediately.
        try {
            val last = locationManager.getLastKnownLocation(provider)
            if (last != null && System.currentTimeMillis() - last.time in 0..LAST_KNOWN_MAX_AGE_MS) {
                handle(last, fromLastKnown = true)
            }
        } catch (_: SecurityException) {
        } catch (_: Exception) {
        }
        requestUpdates()
    }

    fun stop() {
        running = false
        handler.removeCallbacks(restartRunnable)
        restartScheduled = false
        removeUpdates()
    }

    val isRunning: Boolean get() = running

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

    @SuppressLint("MissingPermission")
    private fun requestUpdates() {
        val provider = bestProvider() ?: return
        try {
            locationManager.requestLocationUpdates(provider, intervalMs, 0f, listener, Looper.getMainLooper())
        } catch (_: SecurityException) {
            running = false
        } catch (_: Exception) {
            // Some watches/phones throw when a provider disappears; a restart is tried on the next tick.
        }
    }

    private fun removeUpdates() {
        try {
            locationManager.removeUpdates(listener)
        } catch (_: Exception) {
        }
    }

    private fun handle(location: Location, fromLastKnown: Boolean = false) {
        val point = LatLon(location.latitude, location.longitude)
        if (!point.isValid) return
        val now = SystemClock.elapsedRealtime()
        val previous = lastPoint
        if (previous == null) {
            lastMovementAtMs = now
            lastPoint = point
        } else {
            val moved = haversineMeters(previous, point)
            if (moved >= MOVING_DISTANCE_METERS) {
                lastPoint = point
                lastMovementAtMs = now
                if (intervalMs != MOVING_INTERVAL_MS) {
                    intervalMs = MOVING_INTERVAL_MS
                    if (!fromLastKnown) scheduleRestart()
                }
            } else if (now - lastMovementAtMs >= STILL_AFTER_MS && intervalMs != STILL_INTERVAL_MS) {
                intervalMs = STILL_INTERVAL_MS
                if (!fromLastKnown) scheduleRestart()
            }
        }
        onLocation(location)
    }

    private fun scheduleRestart() {
        if (restartScheduled) return
        restartScheduled = true
        // Debounce provider changes and interval switches so we do not thrash the GPS chip.
        handler.postDelayed(restartRunnable, 400L)
    }

    companion object {
        const val MOVING_INTERVAL_MS = 2_000L
        const val STILL_INTERVAL_MS = 5_000L
        const val MOVING_DISTANCE_METERS = 3.0
        const val STILL_AFTER_MS = 15_000L
        const val LAST_KNOWN_MAX_AGE_MS = 5L * 60L * 1000L
    }
}
