package com.sairahul.watchmaps.phone

import android.content.Context
import android.net.wifi.WifiManager
import com.sairahul.watchmaps.shared.LanWire
import com.sairahul.watchmaps.shared.LiveState
import com.sairahul.watchmaps.shared.RouteCodec
import com.sairahul.watchmaps.shared.RouteData
import com.sairahul.watchmaps.shared.StateCodec
import com.sairahul.watchmaps.shared.TileKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.BufferedInputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

/** Callbacks the phone app provides to the local Wi-Fi link. */
interface LanPhoneCallbacks {
    fun lanState(): LiveState
    fun lanRoute(version: Int): RouteData?
    suspend fun lanTile(key: TileKey): ByteArray?
    fun lanWatchSeen(remoteAddress: String)
}

/**
 * Local Wi-Fi link to the watch, used together with the Wear OS data layer.
 *
 * The phone listens for a UDP discovery broadcast and then serves small requests over TCP:
 * live state, the current route and map tiles. Nothing leaves the local network and the
 * server only runs while the phone UI is visible.
 */
class LanPhoneServer(
    context: Context,
    private val scope: CoroutineScope,
    private val callbacks: LanPhoneCallbacks
) {
    private val appContext = context.applicationContext
    private var serverJob: Job? = null
    private var discoveryJob: Job? = null

    @Volatile
    private var running = false

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var discoverySocket: DatagramSocket? = null

    private var multicastLock: WifiManager.MulticastLock? = null

    fun start() {
        if (running) return
        running = true
        try {
            val wifi = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            // Some phones drop broadcast packets on Wi-Fi unless a multicast lock is held.
            multicastLock = wifi?.createMulticastLock("watchmaps-lan")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Exception) {
            multicastLock = null
        }

        serverJob = scope.launch(Dispatchers.IO) {
            try {
                val server = ServerSocket()
                server.reuseAddress = true
                server.bind(InetSocketAddress(LanWire.PORT))
                serverSocket = server
                while (running && isActive) {
                    val socket = try {
                        server.accept()
                    } catch (_: Exception) {
                        break
                    }
                    launch(Dispatchers.IO) { handleClient(socket) }
                }
            } catch (_: Exception) {
                // Port in use or Wi-Fi is off. The Wear OS link still works.
            }
        }

        discoveryJob = scope.launch(Dispatchers.IO) {
            try {
                val udp = DatagramSocket(null)
                udp.reuseAddress = true
                udp.broadcast = true
                udp.bind(InetSocketAddress(LanWire.DISCOVERY_PORT))
                discoverySocket = udp
                val buffer = ByteArray(128)
                while (running && isActive) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        udp.receive(packet)
                    } catch (_: Exception) {
                        break
                    }
                    val text = String(packet.data, packet.offset, packet.length, Charsets.US_ASCII).trim()
                    if (text != LanWire.DISCOVER_REQUEST) continue
                    val port = serverSocket?.localPort ?: continue
                    val reply = (LanWire.DISCOVER_REPLY_PREFIX + port).toByteArray(Charsets.US_ASCII)
                    try {
                        udp.send(DatagramPacket(reply, reply.size, packet.address, packet.port))
                    } catch (_: Exception) {
                    }
                }
            } catch (_: Exception) {
                // Discovery is optional. The watch retries.
            }
        }
    }

    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
        serverSocket = null
        runCatching { discoverySocket?.close() }
        discoverySocket = null
        serverJob?.cancel()
        serverJob = null
        discoveryJob?.cancel()
        discoveryJob = null
        runCatching { multicastLock?.release() }
        multicastLock = null
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = 10_000
            socket.tcpNoDelay = true
            val input = BufferedInputStream(socket.getInputStream())
            val output = socket.getOutputStream()
            val line = LanWire.readLine(input) ?: return
            val remote = socket.inetAddress?.hostAddress.orEmpty()
            callbacks.lanWatchSeen(remote)
            val command = line.trim()
            when {
                command == LanWire.CMD_PING -> LanWire.writeFrame(output, true, ByteArray(0))
                command == LanWire.CMD_STATE -> {
                    val data = StateCodec.encode(callbacks.lanState())
                    LanWire.writeFrame(output, true, data)
                }
                command.startsWith(LanWire.CMD_ROUTE_PREFIX) -> {
                    val version = command.removePrefix(LanWire.CMD_ROUTE_PREFIX).trim().toIntOrNull()
                    val route = version?.let { callbacks.lanRoute(it) }
                    if (route == null) {
                        LanWire.writeFrame(output, false, "No route".toByteArray(Charsets.UTF_8))
                    } else {
                        LanWire.writeFrame(output, true, RouteCodec.encode(route))
                    }
                }
                command.startsWith(LanWire.CMD_TILE_PREFIX) -> {
                    val key = TileKey.parse(command.removePrefix(LanWire.CMD_TILE_PREFIX).trim())
                    val bytes = key?.let { runBlocking { callbacks.lanTile(it) } }
                    if (bytes == null) {
                        LanWire.writeFrame(output, false, "No tile".toByteArray(Charsets.UTF_8))
                    } else {
                        LanWire.writeFrame(output, true, bytes)
                    }
                }
                else -> LanWire.writeFrame(output, false, "Unknown command".toByteArray(Charsets.UTF_8))
            }
        } catch (_: Exception) {
        } finally {
            runCatching { socket.close() }
        }
    }
}
