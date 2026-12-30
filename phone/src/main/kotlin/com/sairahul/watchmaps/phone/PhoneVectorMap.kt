package com.sairahul.watchmaps.phone

import android.graphics.PointF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.sairahul.watchmaps.shared.LatLon
import com.sairahul.watchmaps.shared.MapStyles
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sinh
import kotlin.math.tan

/**
 * Los Santos vector map for the phone, rendered with MapLibre from the free OpenFreeMap
 * vector tiles (OpenStreetMap data) and the Waypoint Los Santos style. The style draws real
 * roads and buildings with the dark/light palette of the Los Santos world. North-up follow
 * camera, route, destination and car overlays match the rest of the app.
 */
@Composable
fun PhoneVectorMap(
    state: PhoneUiState,
    onUserPanned: (LatLon, Double) -> Unit,
    modifier: Modifier = Modifier
) {
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var ready by remember { mutableStateOf(false) }
    var cameraTick by remember { mutableStateOf(0) }
    var heightPx by remember { mutableStateOf(0) }
    val suppressUntil = remember { AtomicLong(0L) }
    val styleId = MapStyles.LOS_SANTOS.id
    val dark = state.darkMode

    // Rebuild the map when the day/night style changes. MapLibre cannot swap colour
    // matrices, so a fresh style load is the simple, reliable way.
    key(dark) {
        val holder = remember(dark) { mutableStateOf<MapView?>(null) }
        DisposableEffect(dark) {
            onDispose {
                map = null
                ready = false
                holder.value?.let { mv ->
                    runCatching { mv.onPause() }
                    runCatching { mv.onStop() }
                    runCatching { mv.onDestroy() }
                }
                holder.value = null
            }
        }
        AndroidView(
            modifier = modifier.onSizeChanged { heightPx = it.height },
            factory = { ctx ->
                @Suppress("DEPRECATION")
                val options = MapLibreMapOptions()
                    .logoEnabled(false)
                    .attributionEnabled(false)
                    .rotateGesturesEnabled(true)
                    .tiltGesturesEnabled(false)
                    .zoomGesturesEnabled(true)
                val mv = MapView(ctx, options)
                mv.onCreate(null)
                mv.onStart()
                mv.onResume()
                holder.value = mv
                val styleJson = ctx.assets.open(if (dark) "los_santos_night.json" else "los_santos_day.json")
                    .bufferedReader().use { it.readText() }
                mv.getMapAsync { m ->
                    map = m
                    m.uiSettings.setLogoEnabled(false)
                    m.uiSettings.setAttributionEnabled(false)
                    m.uiSettings.setCompassEnabled(false)
                    m.uiSettings.setRotateGesturesEnabled(true)
                    m.uiSettings.setTiltGesturesEnabled(false)
                    m.uiSettings.setZoomGesturesEnabled(true)
                    m.setMinZoomPreference(2.0)
                    m.setMaxZoomPreference(19.0)
                    m.setStyle(styleJson, Style.OnStyleLoaded {
                        ready = true
                        val point = state.userLocation ?: state.route?.points?.firstOrNull() ?: LatLon(20.0, 0.0)
                        val zoom = if (state.route != null || state.isNavigating) 17.0 else 3.0
                        m.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(point.lat, point.lon), zoom))
                    })
                    m.addOnCameraMoveListener { cameraTick++ }
                    m.addOnCameraIdleListener {
                        if (System.currentTimeMillis() > suppressUntil.get()) {
                            val pos = m.cameraPosition
                            val target = pos.target
                            if (target != null) {
                                val center = LatLon(target.latitude, target.longitude)
                                onUserPanned(center, pos.zoom)
                            }
                        }
                    }
                }
                mv
            },
            update = { /* camera and style are updated by the effects below */ }
        )
    }

    val focus = state.focusRequest
    LaunchedEffect(focus?.id, map, ready, dark) {
        val m = map
        if (focus == null || m == null || !ready) return@LaunchedEffect
        val now = System.currentTimeMillis()
        val bearing = if (focus.resetNorth) 0.0 else m.cameraPosition.bearing
        val zoom = if (focus.applyZoom) focus.zoom else m.cameraPosition.zoom
        val target = cameraTarget(focus.point, zoom, heightPx, focus.carAtBottom, bearing)
        val latLng = LatLng(target.lat, target.lon)
        if (focus.resetNorth || focus.applyZoom || state.isNavigating) {
            suppressUntil.set(now + 900L)
            if (focus.resetNorth) {
                m.moveCamera(
                    CameraUpdateFactory.newCameraPosition(
                        CameraPosition.Builder().target(latLng).zoom(zoom).tilt(0.0).bearing(0.0).build()
                    )
                )
            } else {
                m.animateCamera(
                    CameraUpdateFactory.newCameraPosition(
                        CameraPosition.Builder().target(latLng).zoom(zoom).tilt(0.0).bearing(bearing).build()
                    ),
                    350
                )
            }
        } else {
            suppressUntil.set(now + 900L)
            m.animateCamera(CameraUpdateFactory.newLatLngZoom(latLng, zoom), 500)
        }
    }

    // Overlay layer above the vector map: route line, destination and car/user marker.
    val tick = cameraTick
    val style = MapStyles.byId(styleId)
    Box(modifier = Modifier.fillMaxSize()) {
        if (map != null) {
            Canvas(Modifier.fillMaxSize()) {
                // Reading tick keeps the overlay in sync while the camera moves.
                @Suppress("UNUSED_VARIABLE") val cameraFrame = tick
                val m = map ?: return@Canvas
                val projection = m.projection

                fun project(point: LatLon): Offset {
                    val p: PointF = projection.toScreenLocation(LatLng(point.lat, point.lon))
                    return Offset(p.x, p.y)
                }

                val route = state.route
                val routeVisible = route != null && state.status != NavStatus.IDLE
                if (route != null && routeVisible) {
                    val points = route.points
                    val step = if (points.size > 1200) points.size / 1200 else 1
                    val path = Path()
                    var first = true
                    var i = 0
                    while (i < points.size) {
                        val o = project(points[i])
                        if (first) {
                            path.moveTo(o.x, o.y)
                            first = false
                        } else {
                            path.lineTo(o.x, o.y)
                        }
                        i += step
                    }
                    val last = project(points.last())
                    if (!first) path.lineTo(last.x, last.y)

                    val lineColor = Color(android.graphics.Color.parseColor(style.routeColor))
                    val casing = Color(0xCC0B1220)
                    drawPath(
                        path = path,
                        color = casing,
                        style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                    drawPath(
                        path = path,
                        color = lineColor,
                        style = Stroke(width = 4.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )

                    val dest = project(route.destination)
                    drawCircle(Color.White, radius = 8.dp.toPx(), center = dest)
                    drawCircle(Color(0xFFFF8A80), radius = 6.dp.toPx(), center = dest)
                    drawCircle(Color.White, radius = 1.6.dp.toPx(), center = dest)
                }

                state.userLocation?.let { point ->
                    val center = project(point)
                    val showCar = state.hasRoutePanel
                    if (showCar) {
                        val carColor = Color(android.graphics.Color.parseColor(style.navColor))
                        val bearing = (state.userBearing ?: 0f).toFloat()
                        rotate(degrees = bearing, pivot = center) {
                            drawCircle(
                                Color.Black.copy(alpha = 0.25f),
                                radius = 15.dp.toPx(),
                                center = Offset(center.x, center.y + 1.dp.toPx())
                            )
                            drawRoundRect(
                                color = carColor,
                                topLeft = Offset(center.x - 7.dp.toPx(), center.y - 15.dp.toPx()),
                                size = Size(14.dp.toPx(), 30.dp.toPx()),
                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(5.dp.toPx())
                            )
                            drawRoundRect(
                                color = Color(0xFF263238),
                                topLeft = Offset(center.x - 5.dp.toPx(), center.y - 9.dp.toPx()),
                                size = Size(10.dp.toPx(), 5.dp.toPx()),
                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.5.dp.toPx())
                            )
                            drawRoundRect(
                                color = Color(0xFF263238),
                                topLeft = Offset(center.x - 5.dp.toPx(), center.y + 1.dp.toPx()),
                                size = Size(10.dp.toPx(), 7.dp.toPx()),
                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.5.dp.toPx())
                            )
                        }
                    } else {
                        drawCircle(Color(0x3838B6FF), radius = 15.dp.toPx(), center = center)
                        val bearing = state.userBearing
                        if (bearing != null) {
                            rotate(degrees = bearing.toFloat(), pivot = center) {
                                val arrow = Path().apply {
                                    moveTo(center.x, center.y - 22.dp.toPx())
                                    lineTo(center.x - 6.dp.toPx(), center.y - 10.dp.toPx())
                                    lineTo(center.x + 6.dp.toPx(), center.y - 10.dp.toPx())
                                    close()
                                }
                                drawPath(arrow, Color(0xFF4FC3F7))
                            }
                        }
                        drawCircle(Color.White, radius = 8.5.dp.toPx(), center = center)
                        drawCircle(Color(0xFF2196F3), radius = 5.5.dp.toPx(), center = center)
                    }
                }
            }
        }
    }
}

/**
 * Camera center for [point]. When [carAtBottom] is true and the map is north-up, the center
 * moves north so the car sits about 14% of the screen height below the middle.
 */
private fun cameraTarget(point: LatLon, zoom: Double, heightPx: Int, carAtBottom: Boolean, bearing: Double): LatLon {
    if (!carAtBottom || heightPx <= 0 || bearing != 0.0) return point
    return try {
        val shiftPx = heightPx * 0.14
        val worldSize = 512.0 * 2.0.pow(zoom)
        val x = (point.lon + 180.0) / 360.0 * worldSize
        val latRad = Math.toRadians(point.lat)
        val y = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * worldSize
        val newY = (y - shiftPx).coerceIn(0.0, worldSize - 1e-6)
        val lat = Math.toDegrees(atan(sinh(PI * (1.0 - 2.0 * newY / worldSize))))
        val lon = ((x / worldSize * 360.0 - 180.0 + 540.0) % 360.0) - 180.0
        LatLon(lat, lon)
    } catch (_: Exception) {
        point
    }
}
