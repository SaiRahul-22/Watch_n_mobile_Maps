package com.sairahul.watchmaps.watch

import android.content.Context
import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.NodeClient
import com.google.android.gms.wearable.Wearable
import com.sairahul.watchmaps.shared.LiveState
import com.sairahul.watchmaps.shared.StateCodec
import com.sairahul.watchmaps.shared.TileKey
import com.sairahul.watchmaps.shared.WatchLocation
import com.sairahul.watchmaps.shared.WatchLocationCodec
import com.sairahul.watchmaps.shared.Wire
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.io.ByteArrayOutputStream

interface WatchBridgeCallbacks {
    fun onStateReceived(state: LiveState)
    fun onTileReceived(key: TileKey, bytes: ByteArray)
    fun onRouteReceived(version: Int, bytes: ByteArray)
}

/**
 * Watch side of the Wear OS data layer link. The watch has no internet permission.
 *
 * Messages: hello, tile requests, route requests, watch GPS fallback and live state.
 * Channels: tile images and route payloads opened by the phone.
 *
 * Listeners are registered once. Events are only handled while the watch UI is visible.
 */
class WearWatchBridge(
    context: Context,
    private val scope: CoroutineScope,
    private val callbacks: WatchBridgeCallbacks
) {
    private val nodeClient: NodeClient = Wearable.getNodeClient(context.applicationContext)
    private val messageClient: MessageClient = Wearable.getMessageClient(context.applicationContext)
    private val channelClient: ChannelClient = Wearable.getChannelClient(context.applicationContext)

    @Volatile
    private var active = false

    @Volatile
    private var messageAdded = false

    @Volatile
    private var channelAdded = false
    private var listenerJob: Job? = null

    private val messageListener = MessageClient.OnMessageReceivedListener { event: MessageEvent ->
        if (!active) return@OnMessageReceivedListener
        if (event.path == Wire.PATH_STATE && event.data.size <= MAX_STATE_BYTES) {
            StateCodec.decode(event.data)?.let { callbacks.onStateReceived(it) }
        }
    }

    private val channelCallback = object : ChannelClient.ChannelCallback() {
        override fun onChannelOpened(channel: ChannelClient.Channel) {
            handleChannel(channel)
        }
    }

    fun start() {
        active = true
        if ((messageAdded && channelAdded) || listenerJob?.isActive == true) return
        listenerJob = scope.launch(Dispatchers.IO) {
            if (!messageAdded) {
                messageAdded = runCatching {
                    messageClient.addListener(messageListener).await()
                    true
                }.getOrDefault(false)
            }
            if (!channelAdded) {
                channelAdded = runCatching {
                    channelClient.registerChannelCallback(channelCallback).await()
                    true
                }.getOrDefault(false)
            }
        }
    }

    fun stop() {
        active = false
    }

    private fun handleChannel(channel: ChannelClient.Channel) {
        if (!active) return
        val tileKey = Wire.parseTileChannelPath(channel.path)
        val routeVersion = Wire.parseRouteChannelPath(channel.path)
        if (tileKey == null && routeVersion == null) return
        scope.launch(Dispatchers.IO) {
            var bytes: ByteArray? = null
            try {
                val input = channelClient.getInputStream(channel).await()
                input.use { stream ->
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(8 * 1024)
                    var total = 0
                    while (true) {
                        val read = stream.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_CHANNEL_BYTES) break
                        out.write(buffer, 0, read)
                    }
                    if (total <= MAX_CHANNEL_BYTES) bytes = out.toByteArray()
                }
            } catch (_: Exception) {
                bytes = null
            } finally {
                runCatching { channelClient.close(channel).await() }
            }
            val data = bytes
            if (data != null && data.isNotEmpty() && active) {
                if (tileKey != null) {
                    callbacks.onTileReceived(tileKey, data)
                } else if (routeVersion != null) {
                    callbacks.onRouteReceived(routeVersion, data)
                }
            }
        }
    }

    /**
     * Tells the phone app that this watch is awake and ready. Also makes the phone send its
     * current state and route again, which heals any missed update.
     *
     * @return true when the message was accepted for at least one connected node.
     */
    suspend fun sendHello(): Boolean = sendToAll(Wire.PATH_HELLO, "1".toByteArray(Charsets.UTF_8))

    suspend fun requestTile(key: TileKey): Boolean = sendToAll(Wire.PATH_TILE_REQUEST, key.id.toByteArray(Charsets.UTF_8))

    suspend fun requestRoute(): Boolean = sendToAll(Wire.PATH_ROUTE_REQUEST, ByteArray(0))

    suspend fun sendWatchLocation(location: WatchLocation): Boolean =
        sendToAll(Wire.PATH_WATCH_LOCATION, WatchLocationCodec.encode(location))

    private suspend fun sendToAll(path: String, data: ByteArray): Boolean {
        val nodes = try {
            nodeClient.connectedNodes.await()
        } catch (_: Exception) {
            return false
        }
        if (nodes.isEmpty()) return false
        var any = false
        for (node in nodes) {
            try {
                messageClient.sendMessage(node.id, path, data).await()
                any = true
            } catch (_: Exception) {
                // Try the other nodes. A watch typically has one phone node.
            }
        }
        return any
    }

    private companion object {
        const val MAX_STATE_BYTES = 16 * 1024
        const val MAX_CHANNEL_BYTES = 2 * 1024 * 1024
    }
}
