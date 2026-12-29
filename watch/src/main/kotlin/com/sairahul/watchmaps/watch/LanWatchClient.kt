package com.sairahul.watchmaps.watch

import com.sairahul.watchmaps.shared.LanWire
import com.sairahul.watchmaps.shared.LiveState
import com.sairahul.watchmaps.shared.StateCodec
import com.sairahul.watchmaps.shared.TileKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException

/** Callbacks from the local Wi-Fi link to the phone. */
interface WatchLanCallbacks {
    fun onLanState(state: LiveState)
    fun onLanRoute(version: Int, bytes: ByteArray)
    fun onLanTile(key: TileKey, bytes: ByteArray)
}

/**
 * Local Wi-Fi link to the phone. It finds the phone with a UDP broadcast on the same Wi-Fi
 * network and then asks for the live state, the route and map tiles over a small TCP link.
 *
 * It runs only while the watch UI is visible. It is a fallback for the Wear OS data layer
 * and needs no Google Play services. The watch still downloads nothing from the internet.
 */
class LanWatchClient(
    private val scope: CoroutineScope,
    private val callbacks: WatchLanCallbacks
) {
    @Volatile
    private var running = false

    @Volatile
    private var host: String? = null

    @Volatile
    private var port: Int = LanWire.PORT

    @Volatile
    private var lastSeenAtMs = 0L

    private var job: Job? = null

    val isConnected: Boolean
        get() = running && host != null && System.currentTimeMillis() - lastSeenAtMs <= STALE_MS

    fun start() {
        if (running) return
        running = true
        job?.cancel()
        job = scope.launch(Dispatchers.IO) {
            while (running && isActive) {
                try {
                    if (host == null) discover()
                    val target = host
                    if (target == null) {
                        delay(RETRY_MS)
                        continue
                    }
                    val stateBytes = request(target, port, LanWire.CMD_STATE, STATE_TIMEOUT_MS)
                    val state = stateBytes?.let { StateCodec.decode(it) }
                    if (state != null) {
                        lastSeenAtMs = System.currentTimeMillis()
                        callbacks.onLanState(state)
                    } else {
                        drop(target)
                    }
                } catch (_: CancellationException) {
                    break
                } catch (_: Exception) {
                    drop(host)
                }
                delay(POLL_MS)
            }
        }
    }

    fun stop() {
        running = false
        host = null
        lastSeenAtMs = 0L
        job?.cancel()
        job = null
    }

    /** Fetches one map tile from the phone. Returns null when the link is down. */
    suspend fun fetchTile(key: TileKey): ByteArray? = withContext(Dispatchers.IO) {
        val target = host ?: return@withContext null
        val bytes = request(target, port, LanWire.CMD_TILE_PREFIX + key.id, TILE_TIMEOUT_MS)
        if (bytes != null && bytes.isNotEmpty()) lastSeenAtMs = System.currentTimeMillis()
        bytes
    }

    /** Fetches the current route from the phone. */
    suspend fun fetchRoute(version: Int): ByteArray? = withContext(Dispatchers.IO) {
        val target = host ?: return@withContext null
        val bytes = request(target, port, LanWire.CMD_ROUTE_PREFIX + version, ROUTE_TIMEOUT_MS)
        if (bytes != null && bytes.isNotEmpty()) lastSeenAtMs = System.currentTimeMillis()
        bytes
    }

    private fun drop(failedHost: String?) {
        if (failedHost != null && host == failedHost) {
            host = null
            lastSeenAtMs = 0L
        }
    }

    private fun discover() {
        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket()
            socket.broadcast = true
            socket.soTimeout = DISCOVERY_TIMEOUT_MS
            val payload = LanWire.DISCOVER_REQUEST.toByteArray(Charsets.US_ASCII)
            val broadcast = InetAddress.getByName("255.255.255.255")
            socket.send(DatagramPacket(payload, payload.size, broadcast, LanWire.DISCOVERY_PORT))
            val buffer = ByteArray(128)
            val deadline = System.currentTimeMillis() + DISCOVERY_TIMEOUT_MS * 2
            while (System.currentTimeMillis() < deadline) {
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    break
                }
                val text = String(packet.data, packet.offset, packet.length, Charsets.US_ASCII).trim()
                val replyPort = LanWire.parseDiscoveryReply(text) ?: continue
                val address = packet.address?.hostAddress ?: continue
                host = address
                port = replyPort
                break
            }
        } catch (_: Exception) {
            // The Wear OS link may still work.
        } finally {
            runCatching { socket?.close() }
        }
    }

    private fun request(address: String, targetPort: Int, command: String, timeoutMs: Int): ByteArray? {
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(address, targetPort), CONNECT_TIMEOUT_MS)
                socket.soTimeout = timeoutMs
                socket.tcpNoDelay = true
                val out = socket.getOutputStream()
                out.write((command + "\n").toByteArray(Charsets.US_ASCII))
                out.flush()
                LanWire.readFrame(BufferedInputStream(socket.getInputStream()))
            }
        } catch (_: Exception) {
            null
        }
    }

    private companion object {
        const val POLL_MS = 1_200L
        const val RETRY_MS = 500L
        const val STALE_MS = 6_000L
        const val CONNECT_TIMEOUT_MS = 1_500
        const val DISCOVERY_TIMEOUT_MS = 1_200
        const val STATE_TIMEOUT_MS = 3_000
        const val ROUTE_TIMEOUT_MS = 8_000
        const val TILE_TIMEOUT_MS = 20_000
    }
}
