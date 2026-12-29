package com.sairahul.watchmaps.phone

import com.sairahul.watchmaps.shared.LanWire
import com.sairahul.watchmaps.shared.RouteCodec
import com.sairahul.watchmaps.shared.StateCodec
import com.sairahul.watchmaps.shared.TileKey
import kotlinx.coroutines.runBlocking
import java.io.InputStream
import java.io.OutputStream

/**
 * Serves the small local request protocol (STATE, ROUTE, TILE, PING) for one watch link.
 * Used by both the same-Wi-Fi server and the direct Bluetooth server.
 */
class LocalClientHandler(
    private val callbacks: LanPhoneCallbacks,
    private val onActivity: () -> Unit = {}
) {
    /**
     * Reads commands from [input] and writes replies to [output] until the client closes.
     * @return true when at least one command was handled before the client closed.
     */
    fun handle(input: InputStream, output: OutputStream, remote: String): Boolean {
        var handledAny = false
        while (true) {
            val line = LanWire.readLine(input) ?: return handledAny
            val command = line.trim()
            if (command.isEmpty()) continue
            handledAny = true
            onActivity()
            callbacks.lanWatchSeen(remote)
            try {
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
                return true
            }
        }
    }
}
