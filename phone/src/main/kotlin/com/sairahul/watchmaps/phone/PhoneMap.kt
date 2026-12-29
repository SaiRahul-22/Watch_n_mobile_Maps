package com.sairahul.watchmaps.phone

import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.sairahul.watchmaps.shared.LatLon
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/** OpenStreetMap standard raster basemap with an explicit z/x/y URL template (no API key). */
private class OsmTileSource(name: String, private val urlTemplate: String) : OnlineTileSourceBase(
    name,
    0,
    19,
    256,
    ".png",
    arrayOf("https://tile.openstreetmap.org/"),
    "© OpenStreetMap contributors"
) {
    override fun getTileURLString(pTileIndex: Long): String = String.format(
        Locale.US,
        urlTemplate,
        MapTileIndex.getZoom(pTileIndex),
        MapTileIndex.getX(pTileIndex),
        MapTileIndex.getY(pTileIndex)
    )
}

/** One tile source for both themes. Dark mode inverts the tiles on the device with a color filter. */
private val osmSource = OsmTileSource("OSM-Standard", Net.TILE_LIGHT_URL)

/**
 * osmdroid map for the phone. Pan and pinch work with touch. The camera follows the user
 * only when [PhoneUiState.followUser] is true; the view model sends one-shot focus requests.
 */
@Composable
fun PhoneMap(
    state: PhoneUiState,
    onUserPanned: (LatLon, Double) -> Unit,
    onUserZoomed: (LatLon, Double) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    var mapView by remember { mutableStateOf<MapView?>(null) }
    val suppressUntil = remember { AtomicLong(0L) }
    val userIcon = remember { ContextCompat.getDrawable(context, R.drawable.ic_user_marker) }
    val destinationIcon = remember { ContextCompat.getDrawable(context, R.drawable.ic_dest_marker) }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            MapView(ctx).apply {
                setTileSource(osmSource)
                mapOverlay.setColorFilter(if (state.darkMode) org.osmdroid.views.overlay.TilesOverlay.INVERT_COLORS else null)
                setTilesScaledToDpi(true)
                setMultiTouchControls(true)
                setBuiltInZoomControls(false)
                minZoomLevel = 2.0
                maxZoomLevel = 19.0
                setUseDataConnection(true)
                controller.setZoom(3.0)
                controller.setCenter(GeoPoint(20.0, 0.0))
                suppressUntil.set(SystemClock.elapsedRealtime() + 1_500L)
                addMapListener(object : MapListener {
                    override fun onScroll(event: ScrollEvent?): Boolean {
                        if (event != null && SystemClock.elapsedRealtime() > suppressUntil.get()) {
                            val center = mapCenter
                            onUserPanned(LatLon(center.latitude, center.longitude), zoomLevelDouble)
                        }
                        return false
                    }

                    override fun onZoom(event: ZoomEvent?): Boolean {
                        if (event != null && SystemClock.elapsedRealtime() > suppressUntil.get()) {
                            val center = mapCenter
                            onUserZoomed(LatLon(center.latitude, center.longitude), zoomLevelDouble)
                        }
                        return false
                    }
                })
                onResume()
                mapView = this
            }
        },
        update = { map ->
            map.setUseDataConnection(state.networkAvailable)

            if (map.tileProvider.tileSource.name() != osmSource.name()) {
                map.setTileSource(osmSource)
            }
            map.mapOverlay.setColorFilter(
                if (state.darkMode) org.osmdroid.views.overlay.TilesOverlay.INVERT_COLORS else null
            )

            // Rebuild only the overlays we own. The tile overlay stays untouched.
            map.overlays.removeAll { it is Polyline || it is Marker }
            val route = state.route
            if (route != null && state.status != NavStatus.IDLE) {
                // Wide dark casing under a bright line, like a navigation map.
                val casing = Polyline(map).apply {
                    setPoints(route.points.map { GeoPoint(it.lat, it.lon) })
                    outlinePaint.strokeWidth = 15f * density
                    outlinePaint.color = Color.parseColor("#CC0B1220")
                    outlinePaint.strokeCap = Paint.Cap.ROUND
                    outlinePaint.strokeJoin = Paint.Join.ROUND
                    setGeodesic(true)
                }
                val lineColor = when (TravelMode.fromProfile(route.profile)) {
                    TravelMode.CAR -> "#4FC3F7"
                    TravelMode.BIKE -> "#34D399"
                    TravelMode.FOOT -> "#FFB300"
                }
                val line = Polyline(map).apply {
                    setPoints(route.points.map { GeoPoint(it.lat, it.lon) })
                    outlinePaint.strokeWidth = 9f * density
                    outlinePaint.color = Color.parseColor(lineColor)
                    outlinePaint.strokeCap = Paint.Cap.ROUND
                    outlinePaint.strokeJoin = Paint.Join.ROUND
                    setGeodesic(true)
                }
                map.overlays.add(casing)
                map.overlays.add(line)
            }
            val destinationPoint = route?.destination ?: state.destination?.latLon
            if (destinationPoint != null && state.status != NavStatus.IDLE) {
                val marker = Marker(map).apply {
                    position = GeoPoint(destinationPoint.lat, destinationPoint.lon)
                    icon = destinationIcon
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                    setOnMarkerClickListener { _, _ -> true }
                    title = state.destination?.name ?: route?.destinationName.orEmpty()
                }
                map.overlays.add(marker)
            }
            state.userLocation?.let { point ->
                val marker = Marker(map).apply {
                    position = GeoPoint(point.lat, point.lon)
                    icon = userIcon
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    setOnMarkerClickListener { _, _ -> true }
                    title = ""
                }
                map.overlays.add(marker)
            }
            map.invalidate()
        }
    )

    val focus = state.focusRequest
    val map = mapView
    LaunchedEffect(focus?.id, map) {
        if (focus == null || map == null) return@LaunchedEffect
        val target = GeoPoint(focus.point.lat, focus.point.lon)
        val fit = focus.fitRoute
        if (fit != null && fit.points.size >= 2) {
            suppressUntil.set(SystemClock.elapsedRealtime() + 900L)
            val points = fit.points.map { GeoPoint(it.lat, it.lon) }
            // Leave room for the top search bar and the bottom route panel.
            map.zoomToBoundingBox(BoundingBox.fromGeoPoints(points), false, 110)
        } else if (!focus.applyZoom) {
            // Per-fix follow: jump to the new position, keep the user's zoom level.
            suppressUntil.set(SystemClock.elapsedRealtime() + 80L)
            map.controller.setCenter(target)
        } else if (state.isNavigating) {
            suppressUntil.set(SystemClock.elapsedRealtime() + 80L)
            map.controller.setCenter(target)
            map.controller.setZoom(focus.zoom)
        } else {
            suppressUntil.set(SystemClock.elapsedRealtime() + 800L)
            map.controller.animateTo(target, focus.zoom, 300L)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            mapView?.onPause()
        }
    }
}

/** Loads the osmdroid configuration once per process. Cache lives in the app's private folder. */
fun configureOsmdroid(context: android.content.Context) {
    val config = Configuration.getInstance()
    config.load(context, android.preference.PreferenceManager.getDefaultSharedPreferences(context))
    config.userAgentValue = Net.USER_AGENT
    config.osmdroidBasePath = java.io.File(context.filesDir, "osmdroid")
    config.osmdroidTileCache = java.io.File(config.osmdroidBasePath, "tiles")
    // Faster zoom and pan: more parallel tile downloads, more tiles kept in memory,
    // and a bounded disk cache so the map does not fill the phone storage.
    config.tileDownloadThreads = 4.toShort()
    config.tileFileSystemThreads = 4.toShort()
    config.cacheMapTileCount = 48.toShort()
    config.tileDownloadMaxQueueSize = 64.toShort()
    config.tileFileSystemMaxQueueSize = 32.toShort()
    config.tileFileSystemCacheMaxBytes = 160L * 1024L * 1024L
    config.tileFileSystemCacheTrimBytes = 140L * 1024L * 1024L
}
