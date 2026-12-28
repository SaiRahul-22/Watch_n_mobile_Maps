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
 *
 * GPS and the network provider are both requested at the same time, so an indoor phone
 * still gets a quick Wi-Fi/cell fix while GPS warms up. The newest last-known fix from
 * any provider is delivered immediately. Interval is 2 seconds while moving and slows to
 * 5 seconds after 15 seconds still.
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

        override fun onProviderEnabled(provider: String) {
            if (running) scheduleRestart()
        }

        override fun onProviderDisabled(provider: String) {
            // If one provider is turned off while running, re-register the remaining ones.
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

    private val retryRunnable = Runnable {
        if (running) requestUpdates()
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (running) return
        val providers = enabledProviders()
        if (providers.isEmpty()) {
            // No provider is on right now. Leave running=false so the next call can retry.
            running = false
            return
        }
        running = true
        lastPoint = null
        intervalMs = MOVING_INTERVAL_MS
        lastMovementAtMs = SystemClock.elapsedRealtime()
        // A recent last-known fix from any provider gives the UI and routes something at once.
        val last = newestLastKnown(providers)
        if (last != null) {
            handle(last, fromLastKnown = true)
        }
        requestUpdates()
    }

    fun stop() {
        running = false
        handler.removeCallbacks(restartRunnable)
        handler.removeCallbacks(retryRunnable)
        restartScheduled = false
        removeUpdates()
    }

    /** Restarts the listeners. Used when the user taps the location button and no fix has arrived yet. */
    @SuppressLint("MissingPermission")
    fun restart() {
        if (!running) {
            start()
            return
        }
        removeUpdates()
        val last = newestLastKnown(enabledProviders())
        if (last != null) handle(last, fromLastKnown = true)
        requestUpdates()
    }

    val isRunning: Boolean get() = running

    private fun enabledProviders(): List<String> {
        val out = ArrayList<String>(2)
        try {
            if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) out += LocationManager.GPS_PROVIDER
        } catch (_: Exception) {
        }
        try {
            if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) out += LocationManager.NETWORK_PROVIDER
        } catch (_: Exception) {
        }
        return out
    }

    @SuppressLint("MissingPermission")
    private fun newestLastKnown(providers: List<String>): Location? {
        var best: Location? = null
        val candidates = LinkedHashSet<String>(providers)
        candidates += LocationManager.PASSIVE_PROVIDER
        for (provider in candidates) {
            val location = try {
                locationManager.getLastKnownLocation(provider)
            } catch (_: SecurityException) {
                null
            } catch (_: Exception) {
                null
            } ?: continue
            val age = System.currentTimeMillis() - location.time
            if (age !in 0..LAST_KNOWN_MAX_AGE_MS) continue
            if (best == null || location.time > best.time) best = location
        }
        return best
    }

    @SuppressLint("MissingPermission")
    private fun requestUpdates() {
        handler.removeCallbacks(retryRunnable)
        val providers = enabledProviders()
        if (providers.isEmpty()) {
            // Providers can appear a moment later (for example right after boot or a settings change).
            handler.postDelayed(retryRunnable, PROVIDER_RETRY_MS)
            return
        }
        var registered = false
        for (provider in providers) {
            try {
                locationManager.requestLocationUpdates(provider, intervalMs, 0f, listener, Looper.getMainLooper())
                registered = true
            } catch (_: SecurityException) {
                running = false
                return
            } catch (_: Exception) {
                // Some phones throw when a provider disappears; the other provider still works.
            }
        }
        if (!registered) {
            handler.removeCallbacks(retryRunnable)
            handler.postDelayed(retryRunnable, PROVIDER_RETRY_MS)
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
        handler.removeCallbacks(restartRunnable)
        handler.postDelayed(restartRunnable, 400L)
    }

    companion object {
        const val MOVING_INTERVAL_MS = 2_000L
        const val STILL_INTERVAL_MS = 5_000L
        const val MOVING_DISTANCE_METERS = 3.0
        const val STILL_AFTER_MS = 15_000L
        const val LAST_KNOWN_MAX_AGE_MS = 5L * 60L * 1000L
        const val PROVIDER_RETRY_MS = 2_000L
    }
}
