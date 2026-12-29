package com.sairahul.watchmaps.watch

import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import com.sairahul.watchmaps.shared.LanWire
import com.sairahul.watchmaps.shared.StateCodec
import com.sairahul.watchmaps.shared.TileKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.OutputStream

/**
 * Direct Bluetooth link to the phone. The watch connects over RFCOMM to the phone app that
 * is paired with it, and asks for the live state, route and map tiles with the same small
 * protocol as the Wi-Fi link. It needs no Wi-Fi network, so the phone battery is not used
 * for a hotspot. It runs only while the watch UI is visible.
 */
class BtWatchClient(
    context: Context,
    private val scope: CoroutineScope,
    private val callbacks: WatchLanCallbacks
) {
    private val appContext = context.applicationContext
    private val mutex = Mutex()

    @Volatile
    private var running = false

    @Volatile
    private var socket: BluetoothSocket? = null

    @Volatile
    private var lastSeenAtMs = 0L

    private var input: BufferedInputStream? = null
    private var output: OutputStream? = null
    private var job: Job? = null

    val isConnected: Boolean
        get() = running && socket != null && System.currentTimeMillis() - lastSeenAtMs <= STALE_MS

    fun start() {
        if (running) return
        running = true
        job?.cancel()
        job = scope.launch(Dispatchers.IO) {
            while (running && isActive) {
                try {
                    if (socket == null) connect()
                    if (socket == null) {
                        delay(RETRY_MS)
                        continue
                    }
                    val stateBytes = request(LanWire.CMD_STATE, STATE_TIMEOUT_MS)
                    val state = stateBytes?.let { StateCodec.decode(it) }
                    if (state != null) {
                        lastSeenAtMs = System.currentTimeMillis()
                        callbacks.onLanState(state)
                    } else {
                        closeSocket()
                    }
                } catch (_: CancellationException) {
                    break
                } catch (_: Exception) {
                    closeSocket()
                }
                delay(POLL_MS)
            }
        }
    }

    fun stop() {
        running = false
        closeSocket()
        job?.cancel()
        job = null
        lastSeenAtMs = 0L
    }

    /** Fetches one map tile from the phone over Bluetooth. Returns null when the link is down. */
    suspend fun fetchTile(key: TileKey): ByteArray? {
        val bytes = request(LanWire.CMD_TILE_PREFIX + key.id, TILE_TIMEOUT_MS)
        if (bytes != null && bytes.isNotEmpty()) lastSeenAtMs = System.currentTimeMillis()
        return bytes
    }

    /** Fetches the current route from the phone over Bluetooth. */
    suspend fun fetchRoute(version: Int): ByteArray? {
        val bytes = request(LanWire.CMD_ROUTE_PREFIX + version, ROUTE_TIMEOUT_MS)
        if (bytes != null && bytes.isNotEmpty()) lastSeenAtMs = System.currentTimeMillis()
        return bytes
    }

    private fun connect() {
        val adapter = try {
            val manager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            manager?.adapter
        } catch (_: Exception) {
            null
        } ?: return
        val enabled = try {
            adapter.isEnabled
        } catch (_: Exception) {
            false
        }
        if (!enabled) return
        val devices = try {
            adapter.bondedDevices
        } catch (_: Exception) {
            null
        } ?: return
        for (device in devices) {
            var candidate: BluetoothSocket? = null
            try {
                candidate = device.createInsecureRfcommSocketToServiceRecord(LanWire.BT_UUID)
                candidate.connect()
                input = BufferedInputStream(candidate.inputStream)
                output = candidate.outputStream
                socket = candidate
                return
            } catch (_: Exception) {
                runCatching { candidate?.close() }
            }
        }
    }

    private fun closeSocket() {
        runCatching { socket?.close() }
        socket = null
        input = null
        output = null
    }

    private suspend fun request(command: String, timeoutMs: Int): ByteArray? = mutex.withLock {
        withContext(Dispatchers.IO) {
            val s = socket ?: return@withContext null
            val out = output ?: return@withContext null
            val inp = input ?: return@withContext null
            try {
                out.write((command + "\n").toByteArray(Charsets.US_ASCII))
                out.flush()
                LanWire.readFrame(inp)
            } catch (_: Exception) {
                closeSocket()
                null
            }
        }
    }

    private companion object {
        const val POLL_MS = 1_200L
        const val RETRY_MS = 1_500L
        const val STALE_MS = 6_000L
        const val STATE_TIMEOUT_MS = 3_000
        const val ROUTE_TIMEOUT_MS = 8_000
        const val TILE_TIMEOUT_MS = 20_000
    }
}
