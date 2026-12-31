package com.sairahul.watchmaps.phone

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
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
import com.sairahul.watchmaps.shared.TileMath
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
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
    private var rotationAccum = 0f

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_UP -> {
                lastAngle = null
                rotationAccum = 0f
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (ev.pointerCount >= 2) {
                lastAngle = angleOf(ev)
                rotationAccum = 0f
            }
            MotionEvent.ACTION_MOVE -> if (ev.pointerCount >= 2) {
                val angle = angleOf(ev)
                val last = lastAngle
                if (last != null) {
                    var delta = angle - last
                    while (delta > 180f) delta -= 360f
                    while (delta < -180f) delta += 360f
                    // Small angle noise during a pinch must not turn the map.
                    rotationAccum += delta
                    if (kotlin.math.abs(rotationAccum) >= 6f) {
                        // Same direction as the fingers: clockwise fingers turn the map clockwise.
                        val next = (mapOrientation + rotationAccum) % 360f
                        mapOrientation = if (next < 0f) next + 360f else next
                        rotationAccum = 0f
                    }
                }
                lastAngle = angle
            } else {
                lastAngle = null
                rotationAccum = 0f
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

/** Car position below the phone screen center while a route is shown (fraction of height). */
private const val CAR_SCREEN_OFFSET_FRACTION = 0.08f

private fun tileFilter(style: MapStyle, dark: Boolean): ColorMatrixColorFilter =
    ColorMatrixColorFilter(ColorMatrix(MapStyles.tileMatrix(style.id, dark)))

/**
 * Top-view car icon for the phone map. It uses the map style colour and keeps dark windows,
 * wheels and lights, so the car shape stays clear even on a small screen marker.
 */
private fun makeCarMarker(context: Context, bodyColor: Int, density: Float): Drawable {
    val w = (30f * density).roundToInt().coerceAtLeast(1)
    val h = (42f * density).roundToInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    bitmap.density = context.resources.displayMetrics.densityDpi
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val radius = 4f * density
    fun rect(l: Float, t: Float, r: Float, b: Float) = RectF(w * l, h * t, w * r, h * b)

    // Soft shadow under the car.
    paint.color = Color.argb(70, 0, 0, 0)
    canvas.drawOval(rect(0.14f, 0.09f, 0.86f, 0.97f), paint)

    // Four wheels.
    paint.color = Color.rgb(20, 20, 20)
    canvas.drawRoundRect(rect(0.07f, 0.27f, 0.25f, 0.42f), radius, radius, paint)
    canvas.drawRoundRect(rect(0.75f, 0.27f, 0.93f, 0.42f), radius, radius, paint)
    canvas.drawRoundRect(rect(0.07f, 0.60f, 0.25f, 0.76f), radius, radius, paint)
    canvas.drawRoundRect(rect(0.75f, 0.60f, 0.93f, 0.76f), radius, radius, paint)

    // Body with a thin light outline so it stays visible on dark and light maps.
    paint.color = bodyColor
    canvas.drawRoundRect(rect(0.16f, 0.05f, 0.84f, 0.95f), radius * 1.6f, radius * 1.6f, paint)
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 1.2f * density
    paint.color = Color.argb(210, 255, 255, 255)
    canvas.drawRoundRect(rect(0.17f, 0.06f, 0.83f, 0.94f), radius * 1.5f, radius * 1.5f, paint)
    paint.style = Paint.Style.FILL

    // Front windscreen, roof window and rear window.
    paint.color = Color.rgb(28, 42, 54)
    canvas.drawRoundRect(rect(0.25f, 0.15f, 0.75f, 0.29f), radius * 0.8f, radius * 0.8f, paint)
    canvas.drawRoundRect(rect(0.28f, 0.34f, 0.72f, 0.62f), radius, radius, paint)
    canvas.drawRoundRect(rect(0.27f, 0.67f, 0.73f, 0.81f), radius * 0.8f, radius * 0.8f, paint)

    // Headlights at the front (top) and red tail lights at the back (bottom).
    paint.color = Color.rgb(255, 248, 205)
    canvas.drawRoundRect(rect(0.19f, 0.07f, 0.33f, 0.115f), radius * 0.4f, radius * 0.4f, paint)
    canvas.drawRoundRect(rect(0.67f, 0.07f, 0.81f, 0.115f), radius * 0.4f, radius * 0.4f, paint)
    paint.color = Color.rgb(255, 82, 82)
    canvas.drawRoundRect(rect(0.20f, 0.89f, 0.33f, 0.93f), radius * 0.4f, radius * 0.4f, paint)
    canvas.drawRoundRect(rect(0.67f, 0.89f, 0.80f, 0.93f), radius * 0.4f, radius * 0.4f, paint)

    // Small white arrow on the bonnet points forward (always to the top of the screen).
    paint.color = Color.argb(220, 0, 0, 0)
    canvas.drawRect(rect(0.46f, 0.31f, 0.54f, 0.34f), paint)
    paint.color = Color.WHITE
    canvas.drawRect(rect(0.47f, 0.325f, 0.53f, 0.355f), paint)
    return BitmapDrawable(context.resources, bitmap)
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
    onMapLongPress: (LatLon) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    var mapView by remember { mutableStateOf<MapView?>(null) }
    val suppressUntil = remember { AtomicLong(0L) }
    val userIcon = remember { ContextCompat.getDrawable(context, R.drawable.ic_user_marker) }
    val destinationIcon = remember { ContextCompat.getDrawable(context, R.drawable.ic_dest_marker) }
    val carMarkers = remember { mutableMapOf<Int, Drawable>() }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            RotatingMapView(ctx).apply {
                val initialStyle = MapStyles.byId(state.mapStyleId)
                setTileSource(osmSource)
                mapOverlay.setColorFilter(tileFilter(initialStyle, state.darkMode))
                setTilesScaledToDpi(true)
                setMultiTouchControls(true)
                setBuiltInZoomControls(false)
                // One world only: panning stops at the map edge, no repeated worlds.
                overlayManager.tilesOverlay.setHorizontalWrapEnabled(false)
                overlayManager.tilesOverlay.setVerticalWrapEnabled(false)
                // BoundingBox(latNorth, lonEast, latSouth, lonWest): one world, no repeat.
                setScrollableAreaLimitDouble(BoundingBox(85.0, 180.0, -85.0, -180.0))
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
                // Long press on the map: ask for a name and save the place.
                overlays.add(
                    MapEventsOverlay(object : MapEventsReceiver {
                        override fun singleTapConfirmedHelper(p: GeoPoint): Boolean = false

                        override fun longPressHelper(p: GeoPoint): Boolean {
                            val point = LatLon(p.latitude, p.longitude)
                            if (point.isValid) onMapLongPress(point)
                            return true
                        }
                    })
                )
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
                    // Flat markers stay upright on screen while the map turns heading-up.
                    setFlat(true)
                    setRotation(0f)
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
                        val bodyColor = Color.parseColor(style.navColor)
                        icon = carMarkers.getOrPut(bodyColor) { makeCarMarker(context, bodyColor, density) }
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        // The car points to the top of the screen because the map is heading-up.
                        setFlat(true)
                        setRotation(0f)
                    } else {
                        icon = userIcon
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        setFlat(true)
                        setRotation(0f)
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
        val bearing = focus.bearing
        // Heading-up: turn the map so the travel direction points to the top of the screen.
        // osmdroid rotates clockwise for a positive orientation, so use -bearing.
        if (focus.headingUp && bearing != null) {
            val next = ((360f - bearing % 360f) % 360f + 360f) % 360f
            if (map.mapOrientation != next) map.mapOrientation = next
        } else if (focus.resetNorth) {
            map.mapOrientation = 0f
        }
        val zoom = if (focus.applyZoom) focus.zoom else map.zoomLevelDouble
        val target = LatLon(focus.point.lat, focus.point.lon)
        // In navigation and route preview the car sits a little below the center and above
        // the bottom route panel, so it is always visible. osmdroid scales tiles to the screen
        // density, so TileMath pixels are screen pixels divided by density.
        val tileScale = map.resources.displayMetrics.density
        val offsetPx = map.height * CAR_SCREEN_OFFSET_FRACTION / tileScale
        val cameraTarget = if (focus.carAtBottom && offsetPx > 0f) {
            val heading = if (focus.headingUp && bearing != null) bearing else 0f
            val center = TileMath.followCenterBearing(target, zoom, heading, offsetPx)
            GeoPoint(center.lat, center.lon)
        } else {
            GeoPoint(target.lat, target.lon)
        }
        if (!focus.applyZoom) {
            // Per-fix follow: move to the new position at once, keep the zoom the user chose.
            suppressUntil.set(SystemClock.elapsedRealtime() + 120L)
            map.controller.setCenter(cameraTarget)
        } else if (state.isNavigating || focus.carAtBottom) {
            suppressUntil.set(SystemClock.elapsedRealtime() + 300L)
            map.controller.setCenter(cameraTarget)
            map.controller.setZoom(zoom)
        } else {
            suppressUntil.set(SystemClock.elapsedRealtime() + 800L)
            map.controller.animateTo(cameraTarget, zoom, 300L)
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
    config.cacheMapTileCount = 64.toShort()
    config.tileDownloadMaxQueueSize = 128.toShort()
    config.tileFileSystemMaxQueueSize = 64.toShort()
    config.tileFileSystemCacheMaxBytes = 160L * 1024L * 1024L
    config.tileFileSystemCacheTrimBytes = 140L * 1024L * 1024L
}
