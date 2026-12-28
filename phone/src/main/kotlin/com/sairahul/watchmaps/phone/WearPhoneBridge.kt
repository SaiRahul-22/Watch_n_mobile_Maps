package com.sairahul.watchmaps.phone

import android.content.Context
import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.NodeClient
import com.google.android.gms.wearable.Wearable
import com.sairahul.watchmaps.shared.RouteCodec
import com.sairahul.watchmaps.shared.RouteData
import com.sairahul.watchmaps.shared.StateCodec
import com.sairahul.watchmaps.shared.TileKey
import com.sairahul.watchmaps.shared.WatchLocationCodec
import com.sairahul.watchmaps.shared.Wire
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/** A connected watch node, as reported by the Wear OS data layer. */
data class WatchNode(val id: String, val name: String)

interface PhoneBridgeCallbacks {
    fun onWatchHello(nodeId: String)
    fun onTileRequest(nodeId: String, key: TileKey)
    fun onWatchLocation(location: com.sairahul.watchmaps.shared.WatchLocation)
    fun onRouteRequest(nodeId: String)
}

/**
 * Phone side of the Wear OS data layer link.
 *
 * Messages carry small commands and the live state. Channels carry tile images and the
 * route. The listener is registered once and only handles events while the phone UI is
 * visible, so nothing wakes up in the background.
 */
class WearPhoneBridge(
    context: Context,
    private val scope: kotlinx.coroutines.CoroutineScope,
    private val callbacks: PhoneBridgeCallbacks
) {
    private val nodeClient: NodeClient = Wearable.getNodeClient(context.applicationContext)
    private val messageClient: MessageClient = Wearable.getMessageClient(context.applicationContext)
    private val channelClient: ChannelClient = Wearable.getChannelClient(context.applicationContext)

    @Volatile
    private var active = false

    @Volatile
    private var listenerAdded = false
    private var listenerJob: Job? = null
    private val requestIds = java.util.concurrent.atomic.AtomicLong(0L)

    private val messageListener = MessageClient.OnMessageReceivedListener { event: MessageEvent ->
        if (active) handleMessage(event)
    }

    /** Marks the UI as visible and registers the message listener once. */
    fun start() {
        active = true
        if (listenerAdded || listenerJob?.isActive == true) return
        listenerJob = scope.launch(Dispatchers.IO) {
            listenerAdded = runCatching {
                messageClient.addListener(messageListener).await()
                true
            }.getOrDefault(false)
        }
    }

    /** Stops handling events. No network or location work is done by this bridge. */
    fun stop() {
        active = false
    }

    /** Connected watch nodes. Empty when Wear OS / Google Play services is unavailable. */
    suspend fun connectedWatchNodes(): List<WatchNode> = try {
        nodeClient.connectedNodes.await().map { WatchNode(it.id, it.displayName.orEmpty()) }
    } catch (_: Exception) {
        emptyList()
    }

    private fun handleMessage(event: MessageEvent) {
        when (event.path) {
            Wire.PATH_HELLO -> callbacks.onWatchHello(event.sourceNodeId)
            Wire.PATH_TILE_REQUEST -> {
                val key = TileKey.parse(String(event.data, Charsets.UTF_8)) ?: return
                callbacks.onTileRequest(event.sourceNodeId, key)
            }
            Wire.PATH_WATCH_LOCATION -> {
                val fix = WatchLocationCodec.decode(event.data) ?: return
                callbacks.onWatchLocation(fix)
            }
            Wire.PATH_ROUTE_REQUEST -> callbacks.onRouteRequest(event.sourceNodeId)
        }
    }

    suspend fun sendState(nodeIds: List<String>, state: com.sairahul.watchmaps.shared.LiveState): Int {
        if (nodeIds.isEmpty()) return 0
        val data = StateCodec.encode(state)
        var sent = 0
        for (id in nodeIds) {
            if (sendMessage(id, Wire.PATH_STATE, data)) sent++
        }
        return sent
    }

    suspend fun sendMessage(nodeId: String, path: String, data: ByteArray): Boolean {
        return try {
            messageClient.sendMessage(nodeId, path, data).await()
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Sends one tile image to [nodeId] over a channel with a unique path.
     * The watch closes the channel after reading. Returns false when the link is down.
     */
    suspend fun sendTile(nodeId: String, key: TileKey, bytes: ByteArray): Boolean {
        val path = Wire.tileChannelPath(key, requestIds.incrementAndGet())
        return try {
            val channel = channelClient.openChannel(nodeId, path).await()
            channelClient.getOutputStream(channel).await().use { output ->
                output.write(bytes)
                output.flush()
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    /** Sends the route over a channel. The path includes a unique suffix to avoid collisions. */
    suspend fun sendRoute(nodeId: String, route: RouteData): Boolean {
        val path = Wire.routeChannelPath(route.version, requestIds.incrementAndGet())
        val data = RouteCodec.encode(route)
        return try {
            val channel = channelClient.openChannel(nodeId, path).await()
            channelClient.getOutputStream(channel).await().use { output ->
                output.write(data)
                output.flush()
            }
            true
        } catch (_: Exception) {
            false
        }
    }
}
