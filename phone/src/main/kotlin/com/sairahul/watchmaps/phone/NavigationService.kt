package com.sairahul.watchmaps.phone

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * Keeps the phone side of navigation alive while the phone screen is off.
 *
 * Started only when live navigation starts and stopped on arrival or cancel. It holds a
 * partial wake lock with a limited time (no Wi-Fi high-performance lock), so a lost service
 * cannot drain the battery forever. The service also stops when the user swipes the app
 * away from recents.
 */
class NavigationService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, buildNotification())
        acquireWakeLock()
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        releaseWakeLock()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    @Suppress("WakelockTimeout")
    private fun acquireWakeLock() {
        try {
            if (wakeLock == null) {
                val power = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "watchmaps:nav").apply {
                    setReferenceCounted(false)
                    // Safety limit: the CPU can stay awake for at most 45 minutes.
                    acquire(MAX_WAKE_MS)
                }
            } else if (wakeLock?.isHeld != true) {
                wakeLock?.acquire(MAX_WAKE_MS)
            }
        } catch (_: Exception) {
            wakeLock = null
        }
    }

    private fun releaseWakeLock() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wakeLock = null
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Active navigation",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Shown while a route is active so the watch keeps getting directions."
                    setShowBadge(false)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    private fun buildNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_dest_marker)
            .setContentTitle("Watch Maps navigation is active")
            .setContentText("Your watch keeps getting directions while the phone screen is off.")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setOngoing(true)
            .setShowWhen(false)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "watchmaps_nav"
        const val NOTIFICATION_ID = 4201
        const val MAX_WAKE_MS = 45L * 60L * 1000L

        /** Starts (or keeps) the foreground service. Call only when live navigation starts. */
        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(
                    context.applicationContext,
                    Intent(context.applicationContext, NavigationService::class.java)
                )
            } catch (_: Exception) {
            }
        }

        fun stop(context: Context) {
            try {
                context.applicationContext.stopService(
                    Intent(context.applicationContext, NavigationService::class.java)
                )
            } catch (_: Exception) {
            }
        }
    }
}
