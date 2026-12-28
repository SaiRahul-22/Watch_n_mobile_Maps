package com.sairahul.watchmaps.phone

import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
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
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.util.concurrent.atomic.AtomicLong

/** Inverts the OSM raster tiles and lowers their saturation for a night map on the phone. */
internal fun darkMapColorFilter(): ColorMatrixColorFilter {
    val invert = ColorMatrix(
        floatArrayOf(
            -1f, 0f, 0f, 0f, 255f,
            0f, -1f, 0f, 0f, 255f,
            0f, 0f, -1f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f
        )
    )
    val desaturate = ColorMatrix().apply { setSaturation(0.45f) }
    invert.postConcat(desaturate)
    return ColorMatrixColorFilter(invert)
}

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
    val darkFilter = remember { darkMapColorFilter() }
    val userIcon = remember { ContextCompat.getDrawable(context, R.drawable.ic_user_marker) }
    val destinationIcon = remember { ContextCompat.getDrawable(context, R.drawable.ic_dest_marker) }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            MapView(ctx).apply {
                setTileSource(TileSourceFactory.MAPNIK)
                setMultiTouchControls(true)
                setBuiltInZoomControls(false)
                minZoomLevel = 2.0
                maxZoomLevel = 19.0
                setUseDataConnection(true)
                overlayManager.tilesOverlay.setColorFilter(darkFilter)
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

            // Rebuild only the overlays we own. The tile overlay stays untouched.
            map.overlays.removeAll { it is Polyline || it is Marker }
            val route = state.route
            if (route != null && state.status != NavStatus.IDLE) {
                val line = Polyline(map).apply {
                    setPoints(route.points.map { GeoPoint(it.lat, it.lon) })
                    outlinePaint.strokeWidth = 10f * density
                    outlinePaint.color = Color.parseColor("#4FC3F7")
                    outlinePaint.strokeCap = Paint.Cap.ROUND
                    outlinePaint.strokeJoin = Paint.Join.ROUND
                    setGeodesic(true)
                }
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
            // Jump straight to the route instead of animating through every zoom level.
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
