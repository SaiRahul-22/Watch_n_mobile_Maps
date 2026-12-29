package com.sairahul.watchmaps.phone

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.sairahul.watchmaps.shared.LanWire
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.util.UUID

/**
 * Direct Bluetooth link to the watch. It uses an insecure RFCOMM socket with a fixed UUID
 * and the same request protocol as the Wi-Fi link. It works when the watch is paired with
 * the phone over Bluetooth, without a shared Wi-Fi hotspot or router.
 */
class BluetoothPhoneServer(
    context: Context,
    private val scope: CoroutineScope,
    callbacks: LanPhoneCallbacks
) {
    private val appContext = context.applicationContext
    private val handler = LocalClientHandler(callbacks) { lastSeenAtMs = System.currentTimeMillis() }
    private val uuid: UUID = LanWire.BT_UUID

    @Volatile
    private var running = false

    @Volatile
    private var lastSeenAtMs = 0L

    private var job: Job? = null

    @Volatile
    private var serverSocket: BluetoothServerSocket? = null

    @Volatile
    private var clientSocket: BluetoothSocket? = null

    val isConnected: Boolean
        get() = running && lastSeenAtMs > 0L && System.currentTimeMillis() - lastSeenAtMs <= STALE_MS

    private fun hasPermission(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

    private fun adapter(): BluetoothAdapter? = try {
        val manager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        manager?.adapter
    } catch (_: Exception) {
        null
    }

    /** Starts the server when Bluetooth is on and permission is granted. Safe to call often. */
    fun start() {
        if (running) return
        if (!hasPermission()) return
        val bt = adapter() ?: return
        val enabled = try {
            bt.isEnabled
        } catch (_: Exception) {
            false
        }
        if (!enabled) return
        running = true
        job = scope.launch(Dispatchers.IO) { acceptLoop() }
    }

    /** Tries again after the user turns Bluetooth on or grants the Nearby devices permission. */
    fun restartIfNeeded() {
        if (!running) start()
    }

    fun stop() {
        running = false
        runCatching { clientSocket?.close() }
        clientSocket = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        job?.cancel()
        job = null
        lastSeenAtMs = 0L
    }

    private suspend fun acceptLoop() {
        while (running && scope.isActive) {
            var server: BluetoothServerSocket? = null
            try {
                val bt = adapter() ?: break
                server = bt.listenUsingInsecureRfcommWithServiceRecord(LanWire.BT_SERVICE_NAME, uuid)
                serverSocket = server
                val socket = server.accept()
                clientSocket = socket
                lastSeenAtMs = System.currentTimeMillis()
                try {
                    val input = BufferedInputStream(socket.inputStream)
                    val output = socket.outputStream
                    val remote = runCatching { socket.remoteDevice.address }.getOrNull() ?: "bluetooth"
                    while (running && scope.isActive) {
                        val handled = handler.handle(input, output, remote)
                        if (!handled) break
                        lastSeenAtMs = System.currentTimeMillis()
                    }
                } catch (_: Exception) {
                } finally {
                    runCatching { socket.close() }
                    clientSocket = null
                    lastSeenAtMs = 0L
                }
            } catch (_: Exception) {
                // Bluetooth is off, or the phone is not paired. Retry after a short gap.
                runCatching { server?.close() }
                serverSocket = null
                if (running) {
                    try {
                        kotlinx.coroutines.delay(RETRY_MS)
                    } catch (_: Exception) {
                        break
                    }
                }
            } finally {
                runCatching { server?.close() }
                if (serverSocket === server) serverSocket = null
            }
        }
    }

    private companion object {
        const val STALE_MS = 12_000L
        const val RETRY_MS = 3_000L
    }
}
