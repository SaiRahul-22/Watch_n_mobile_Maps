package com.sairahul.watchmaps.shared

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * Small local-network protocol used as a fallback when the Wear OS data layer is not available
 * (for example when Google Play services is missing). It only works between the watch and the
 * phone on the same Wi-Fi network.
 *
 * The watch broadcasts a discovery datagram. The phone answers with its TCP port. After that
 * the watch sends one text command per TCP connection and reads one framed reply:
 *   request:  "STATE\n", "ROUTE <version>\n", "TILE <z>/<x>/<y>\n" or "PING\n"
 *   reply:    "OK <length>\n" followed by <length> raw bytes (or "ERR <length>\n" + message)
 */
object LanWire {
    const val PORT = 8765
    const val DISCOVERY_PORT = 8766
    const val DISCOVER_REQUEST = "WATCHMAPS_DISCOVER_V1"
    const val DISCOVER_REPLY_PREFIX = "WATCHMAPS_PHONE_V1 "
    const val CMD_PING = "PING"
    const val CMD_STATE = "STATE"
    const val CMD_ROUTE_PREFIX = "ROUTE "
    const val CMD_TILE_PREFIX = "TILE "
    const val MAX_FRAME_BYTES = 2 * 1024 * 1024

    /** Service name and UUID for the direct Bluetooth link between the phone and the watch. */
    const val BT_SERVICE_NAME = "WatchMaps"
    const val BT_UUID_STRING = "6f1c6a2e-8f0b-4d5a-9c3e-2b7d1a4e9f10"
    val BT_UUID: java.util.UUID = java.util.UUID.fromString(BT_UUID_STRING)

    /** True when a discovery reply names a usable port. */
    fun parseDiscoveryReply(text: String): Int? {
        if (!text.startsWith(DISCOVER_REPLY_PREFIX)) return null
        val port = text.removePrefix(DISCOVER_REPLY_PREFIX).trim().toIntOrNull() ?: return null
        return if (port in 1..65535) port else null
    }

    /** Reads one ASCII line from [input], without the line ending. Returns null on error or limit. */
    fun readLine(input: InputStream, maxChars: Int = 64): String? {
        val out = ByteArrayOutputStream()
        while (out.size() <= maxChars) {
            val b = input.read()
            if (b < 0) return if (out.size() == 0) null else out.toString("US-ASCII")
            if (b == '\n'.code) return out.toString("US-ASCII").trimEnd('\r')
            out.write(b)
        }
        return null
    }

    fun writeFrame(out: OutputStream, ok: Boolean, payload: ByteArray) {
        val tag = if (ok) "OK" else "ERR"
        out.write("$tag ${payload.size}\n".toByteArray(Charsets.US_ASCII))
        out.write(payload)
        out.flush()
    }

    /** Reads one framed reply. Returns null for an error frame or malformed data. */
    fun readFrame(input: InputStream): ByteArray? {
        val header = readLine(input, 32) ?: return null
        val parts = header.split(' ')
        if (parts.size != 2 || parts[0] != "OK") return null
        val len = parts[1].toIntOrNull() ?: return null
        if (len < 0 || len > MAX_FRAME_BYTES) return null
        val data = ByteArray(len)
        var offset = 0
        while (offset < len) {
            val read = input.read(data, offset, len - offset)
            if (read < 0) return null
            offset += read
        }
        return data
    }
}
