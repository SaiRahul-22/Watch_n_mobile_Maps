package com.sairahul.watchmaps.phone

import android.content.Context
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.os.SystemClock
import android.view.MotionEvent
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
import com.sairahul.watchmaps.shared.MapStyle
import com.sairahul.watchmaps.shared.MapStyles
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
import kotlin.math.atan2
import kotlin.math.roundToInt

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

private val osmSource = OsmTileSource("OSM-Standard", Net.TILE_LIGHT_URL)

/**
 * osmdroid MapView that also supports free 360-degree two-finger rotation in every mode.
 * One finger pans, two fingers pinch-zoom (osmdroid) and rotate (this class).
 */
class RotatingMapView(context: Context) : MapView(context) {
    private var lastAngle: Float? = null

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_UP -> lastAngle = null
            MotionEvent.ACTION_POINTER_DOWN -> if (ev.pointerCount >= 2) {
                lastAngle = angleOf(ev)
            }
            MotionEvent.ACTION_MOVE -> if (ev.pointerCount >= 2) {
                val angle = angleOf(ev)
                val last = lastAngle
                if (last != null) {
                    var delta = angle - last
                    while (delta > 180f) delta -= 360f
                    while (delta < -180f) delta += 360f
                    if (kotlin.math.abs(delta) > 0.05f) {
                        mapOrientation = (mapOrientation - delta + 360f) % 360f
                    }
                }
                lastAngle = angle
            } else {
                lastAngle = null
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun angleOf(ev: MotionEvent): Float {
        val dx = ev.getX(1) - ev.getX(0)
        val dy = ev.getY(1) - ev.getY(0)
        return Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
    }
}

private fun tileFilter(style: MapStyle, dark: Boolean): ColorMatrixColorFilter? {
    // The default style follows the light/dark theme. The other game styles have their own look.
    if (style.id == MapStyles.DEFAULT.id) {
        return if (dark) {
            ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f
            )))
        } else null
    }
    return ColorMatrixColorFilter(ColorMatrix(style.matrix))
}

/**
 * osmdroid map for the phone. Pan and pinch work with touch. Two fingers also rotate the map
 * through a full 360 degrees, also while a destination is selected.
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
    val carIcon = remember { ContextCompat.getDrawable(context, R.drawable.ic_nav_car) }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            RotatingMapView(ctx).apply {
                setTileSource(osmSource)
                mapOverlay.setColorFilter(tileFilter(MapStyles.byId(state.mapStyleId), state.darkMode))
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
            val style = MapStyles.byId(state.mapStyleId)

            if (map.tileProvider.tileSource.name() != osmSource.name()) {
                map.setTileSource(osmSource)
            }
            map.mapOverlay.setColorFilter(tileFilter(style, state.darkMode))

            // Rebuild only the overlays we own. The tile overlay stays untouched.
            map.overlays.removeAll { it is Polyline || it is Marker }
            val route = state.route
            val routeVisible = route != null && state.status != NavStatus.IDLE
            if (route != null && routeVisible) {
                // Wide dark casing under a bright line, like a navigation map.
                val casing = Polyline(map).apply {
                    setPoints(route.points.map { GeoPoint(it.lat, it.lon) })
                    outlinePaint.strokeWidth = 15f * density
                    outlinePaint.color = Color.parseColor("#CC0B1220")
                    outlinePaint.strokeCap = Paint.Cap.ROUND
                    outlinePaint.strokeJoin = Paint.Join.ROUND
                    setGeodesic(true)
                }
                val line = Polyline(map).apply {
                    setPoints(route.points.map { GeoPoint(it.lat, it.lon) })
                    outlinePaint.strokeWidth = 10f * density
                    outlinePaint.color = Color.parseColor(style.routeColor)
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
                // Car cursor in the map style colour while a destination is set; blue dot otherwise.
                val showCar = state.hasRoutePanel
                val marker = Marker(map).apply {
                    position = GeoPoint(point.lat, point.lon)
                    if (showCar) {
                        icon = carIcon?.constantState?.newDrawable()?.mutate()
                        icon?.setTint(Color.parseColor(style.navColor))
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    } else {
                        icon = userIcon
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    }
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
        if (focus.resetNorth) {
            map.mapOrientation = 0f
        }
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
    config.tileDownloadThreads = 4.toShort()
    config.tileFileSystemThreads = 4.toShort()
    config.cacheMapTileCount = 48.toShort()
    config.tileDownloadMaxQueueSize = 64.toShort()
    config.tileFileSystemMaxQueueSize = 32.toShort()
    config.tileFileSystemCacheMaxBytes = 160L * 1024L * 1024L
    config.tileFileSystemCacheTrimBytes = 140L * 1024L * 1024L
}
