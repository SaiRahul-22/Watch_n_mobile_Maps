package com.sairahul.watchmaps.watch

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.Text
import com.sairahul.watchmaps.shared.LiveState
import com.sairahul.watchmaps.shared.MapStyle
import com.sairahul.watchmaps.shared.MapStyles
import com.sairahul.watchmaps.shared.TileKey
import com.sairahul.watchmaps.shared.TileMath
import com.sairahul.watchmaps.shared.formatDistance
import com.sairahul.watchmaps.shared.formatDuration
import com.sairahul.watchmaps.shared.normalizeBearing
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/** Colours for the dark and light watch themes. The phone theme is followed. */
private data class WatchPalette(
    val bg: Color,
    val card: Color,
    val cardBorder: Color,
    val text: Color,
    val soft: Color,
    val muted: Color,
    val accent: Color,
    val green: Color,
    val grey: Color,
    val amber: Color,
    val red: Color,
    val glass: Color,
    val glassBorder: Color,
    val glassHighlight: Color,
    val buttonBg: Color,
    val buttonBorder: Color,
    val casing: Color,
    val attributionBg: Color,
    val dotBg: Color
)

private val DarkWatch = WatchPalette(
    bg = Color(0xFF0B1220),
    card = Color(0xE60B1220),
    cardBorder = Color(0x384FC3F7),
    text = Color(0xFFF0F6FC),
    soft = Color(0xFFCBD8E8),
    muted = Color(0xFF9FB0C7),
    accent = Color(0xFF4FC3F7),
    green = Color(0xFF34D399),
    grey = Color(0xFF9AA7B8),
    amber = Color(0xFFFFD54F),
    red = Color(0xFFFF8A80),
    glass = Color(0x4D101828),
    glassBorder = Color(0x8CFFFFFF),
    glassHighlight = Color(0x26FFFFFF),
    buttonBg = Color(0x55111A2B),
    buttonBorder = Color(0x994FC3F7),
    casing = Color(0xCC000000),
    attributionBg = Color(0x660B1220),
    dotBg = Color(0xE60B1220)
)

private val LightWatch = WatchPalette(
    bg = Color(0xFFEFF3F7),
    card = Color(0xF2FFFFFF),
    cardBorder = Color(0x331A73E8),
    text = Color(0xFF15202B),
    soft = Color(0xFF34495E),
    muted = Color(0xFF5F6B7A),
    accent = Color(0xFF1A73E8),
    green = Color(0xFF188038),
    grey = Color(0xFF7A8796),
    amber = Color(0xFFB06000),
    red = Color(0xFFD93025),
    glass = Color(0x4D0B1220),
    glassBorder = Color(0x8CFFFFFF),
    glassHighlight = Color(0x26FFFFFF),
    buttonBg = Color(0x88FFFFFF),
    buttonBorder = Color(0xAA1A73E8),
    casing = Color(0xCCFFFFFF),
    attributionBg = Color(0x66FFFFFF),
    dotBg = Color(0xE6FFFFFF)
)

private fun modeLabel(profile: String?): String = when (profile) {
    "car" -> "Car"
    "bike" -> "Bike"
    else -> "Walk"
}

/**
 * Turn arrow drawn on a small canvas. The shape follows the attached reference: a thick
 * arrow with a bent stem for left/right turns, plus separate slight, sharp and U-turn arrows.
 */
@Composable
private fun TurnArrow(type: String?, turnModifier: String?, color: Color, size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val unit = minOf(w, h) / 24f
        fun sx(v: Float) = v / 24f * w
        fun sy(v: Float) = v / 24f * h
        val stroke = Stroke(width = unit * 3.4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun strokePath(path: Path) = drawPath(path, color, style = stroke)
        fun head(tipX: Float, tipY: Float, dirX: Float, dirY: Float) {
            val len = hypot(dirX.toDouble(), dirY.toDouble()).toFloat().coerceAtLeast(0.001f)
            val ux = dirX / len
            val uy = dirY / len
            val baseX = tipX - ux * 6.4f
            val baseY = tipY - uy * 6.4f
            val nx = -uy
            val ny = ux
            val p = Path().apply {
                moveTo(sx(tipX), sy(tipY))
                lineTo(sx(baseX + nx * 4.4f), sy(baseY + ny * 4.4f))
                lineTo(sx(baseX - nx * 4.4f), sy(baseY - ny * 4.4f))
                close()
            }
            drawPath(p, color)
        }
        val t = type.orEmpty().lowercase()
        val m = turnModifier.orEmpty().lowercase()
        when {
            t == "arrive" -> {
                val pole = Path().apply {
                    moveTo(sx(6.5f), sy(21.5f))
                    lineTo(sx(6.5f), sy(4.5f))
                }
                strokePath(pole)
                val flag = Path().apply {
                    moveTo(sx(7.2f), sy(4.0f))
                    lineTo(sx(19.0f), sy(7.2f))
                    lineTo(sx(7.2f), sy(10.6f))
                    close()
                }
                drawPath(flag, color)
            }
            t == "roundabout" || t == "rotary" || t == "exit roundabout" || t == "exit rotary" -> {
                drawArc(
                    color = color,
                    startAngle = 40f,
                    sweepAngle = 280f,
                    useCenter = false,
                    topLeft = Offset(sx(5.5f), sy(5.5f)),
                    size = Size(sx(13f), sy(13f)),
                    style = stroke
                )
                head(20.4f, 12.0f, 0.66f, 0.75f)
            }
            m == "uturn" -> {
                val p = Path().apply {
                    moveTo(sx(8f), sy(21.5f))
                    lineTo(sx(8f), sy(11f))
                    cubicTo(sx(8f), sy(4.5f), sx(16f), sy(4.5f), sx(16f), sy(11f))
                    lineTo(sx(16f), sy(15.5f))
                }
                strokePath(p)
                head(16f, 21.5f, 0f, 1f)
            }
            m == "slight right" -> {
                val p = Path().apply {
                    moveTo(sx(8f), sy(21.5f))
                    lineTo(sx(8f), sy(14.5f))
                    quadraticBezierTo(sx(8f), sy(10.5f), sx(12f), sy(8.8f))
                    lineTo(sx(16.4f), sy(7.9f))
                }
                strokePath(p)
                head(21.5f, 3.5f, 0.72f, -0.69f)
            }
            m == "slight left" -> {
                val p = Path().apply {
                    moveTo(sx(16f), sy(21.5f))
                    lineTo(sx(16f), sy(14.5f))
                    quadraticBezierTo(sx(16f), sy(10.5f), sx(12f), sy(8.8f))
                    lineTo(sx(7.6f), sy(7.9f))
                }
                strokePath(p)
                head(2.5f, 3.5f, -0.72f, -0.69f)
            }
            m == "sharp right" -> {
                val p = Path().apply {
                    moveTo(sx(7f), sy(21.5f))
                    lineTo(sx(7f), sy(14.5f))
                    quadraticBezierTo(sx(7f), sy(9.8f), sx(12f), sy(10.0f))
                    lineTo(sx(16.0f), sy(10.2f))
                }
                strokePath(p)
                head(21.5f, 13.5f, 0.86f, 0.51f)
            }
            m == "sharp left" -> {
                val p = Path().apply {
                    moveTo(sx(17f), sy(21.5f))
                    lineTo(sx(17f), sy(14.5f))
                    quadraticBezierTo(sx(17f), sy(9.8f), sx(12f), sy(10.0f))
                    lineTo(sx(8.0f), sy(10.2f))
                }
                strokePath(p)
                head(2.5f, 13.5f, -0.86f, 0.51f)
            }
            m == "left" -> {
                val p = Path().apply {
                    moveTo(sx(17.5f), sy(21.5f))
                    lineTo(sx(17.5f), sy(13f))
                    quadraticBezierTo(sx(17.5f), sy(7.5f), sx(12f), sy(7.5f))
                    lineTo(sx(8f), sy(7.5f))
                }
                strokePath(p)
                head(1.5f, 7.5f, -1f, 0f)
            }
            m == "right" -> {
                val p = Path().apply {
                    moveTo(sx(6.5f), sy(21.5f))
                    lineTo(sx(6.5f), sy(13f))
                    quadraticBezierTo(sx(6.5f), sy(7.5f), sx(12f), sy(7.5f))
                    lineTo(sx(16f), sy(7.5f))
                }
                strokePath(p)
                head(22.5f, 7.5f, 1f, 0f)
            }
            else -> {
                val p = Path().apply {
                    moveTo(sx(12f), sy(21.5f))
                    lineTo(sx(12f), sy(9.5f))
                }
                strokePath(p)
                head(12f, 2.5f, 0f, -1f)
            }
        }
    }
}

private fun clockTime(etaSeconds: Double?): String {
    if (etaSeconds == null || etaSeconds <= 0.0) return ""
    val time = System.currentTimeMillis() + (etaSeconds * 1000.0).toLong()
    return SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(time))
}

/**
 * Full-screen live map for the 402 x 476 rectangular watch screen.
 * Layout follows the drawing: connected dot and next turn on top, car on the map,
 * a row with speedometer, +, - and location just above the bottom trip card.
 * When a destination is set the map is heading-up (travel direction at the top) with the
 * car near the bottom, so the road ahead is visible. Without a route it is north-up.
 * One finger drags, two fingers pinch to zoom.
 * Long press the location button to hide or show the + and - buttons.
 */
@Composable
fun WatchScreen(
    state: WatchUiState,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onRecenter: () -> Unit,
    onDrag: (Float, Float) -> Unit,
    onVisibleTiles: (List<TileKey>) -> Unit,
    onViewportSize: (Int, Int) -> Unit = { _, _ -> }
) {
    var widthPx by remember { mutableStateOf(0) }
    var heightPx by remember { mutableStateOf(0) }
    var showZoomButtons by remember { mutableStateOf(true) }
    var zoomAccum by remember { mutableStateOf(0f) }

    val dark = state.state?.darkMode ?: true
    val colors = if (dark) DarkWatch else LightWatch
    val mapStyle = MapStyles.byId(state.state?.mapStyle)

    val liveForMap = state.state
    val hasRouteForMap = state.route != null || liveForMap?.routeVersion != 0
    val headingForMap = if (hasRouteForMap) normalizeBearing(state.displayBearing ?: liveForMap?.bearingDegrees ?: 0f) else 0f
    val positionForPivot = liveForMap?.position
    val pivotForMap = if (widthPx > 0 && heightPx > 0 && positionForPivot != null) {
        val (px, py) = TileMath.latLonToScreen(positionForPivot, state.center, state.zoom, widthPx.toFloat(), heightPx.toFloat())
        Offset(px, py)
    } else {
        Offset(widthPx / 2f, heightPx / 2f)
    }
    val visible = remember(state.center, state.zoom, widthPx, heightPx, headingForMap, pivotForMap.x, pivotForMap.y) {
        if (widthPx <= 0 || heightPx <= 0) {
            emptyList()
        } else {
            // The heading-up map turns the tiles around the car pivot (not the screen center).
            // Turn the four screen corners back to map space and cover the whole box, so no
            // corner or side stays black at any heading or car position.
            val radians = Math.toRadians(headingForMap.toDouble())
            val c = cos(radians).toFloat()
            val s = sin(radians).toFloat()
            var minX = Float.MAX_VALUE
            var minY = Float.MAX_VALUE
            var maxX = -Float.MAX_VALUE
            var maxY = -Float.MAX_VALUE
            val corners = listOf(
                Pair(0f, 0f),
                Pair(widthPx.toFloat(), 0f),
                Pair(widthPx.toFloat(), heightPx.toFloat()),
                Pair(0f, heightPx.toFloat())
            )
            for ((screenX, screenY) in corners) {
                val dx = screenX - pivotForMap.x
                val dy = screenY - pivotForMap.y
                val mapX = pivotForMap.x + dx * c - dy * s
                val mapY = pivotForMap.y + dx * s + dy * c
                if (mapX < minX) minX = mapX
                if (mapY < minY) minY = mapY
                if (mapX > maxX) maxX = mapX
                if (mapY > maxY) maxY = mapY
            }
            val pad = 24f
            TileMath.visibleTilesInScreenRect(
                state.center,
                state.zoom,
                widthPx.toFloat(),
                heightPx.toFloat(),
                minX - pad,
                minY - pad,
                maxX + pad,
                maxY + pad
            )
        }
    }
    val visibleKeys = remember(visible) { visible.map { it.key } }
    LaunchedEffect(visibleKeys) {
        if (visibleKeys.isNotEmpty()) onVisibleTiles(visibleKeys)
    }

    val tilePaint = remember(dark, mapStyle.id) {
        Paint().apply {
            isAntiAlias = true
            isFilterBitmap = true
            colorFilter = ColorMatrixColorFilter(ColorMatrix(MapStyles.tileMatrix(mapStyle.id, dark)))
        }
    }
    // Map gesture: drag with one finger, pinch with two fingers. Every touch is consumed
    // so Wear OS does not close the app on a swipe. The left-edge swipe exit is disabled.
    val gestureModifier = Modifier.pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            while (true) {
                val event = awaitPointerEvent()
                val pressed = event.changes.filter { it.pressed }
                if (pressed.isEmpty()) {
                    event.changes.forEach { it.consume() }
                    break
                }
                if (pressed.size >= 2) {
                    val zoom = event.calculateZoom()
                    val pan = event.calculatePan()
                    event.changes.forEach { it.consume() }
                    if (zoom != 1f) {
                        zoomAccum += (zoom - 1f)
                        while (zoomAccum >= 0.35f) {
                            zoomAccum -= 0.35f
                            onZoomIn()
                        }
                        while (zoomAccum <= -0.35f) {
                            zoomAccum += 0.35f
                            onZoomOut()
                        }
                    }
                    if (pan.x != 0f || pan.y != 0f) onDrag(pan.x, pan.y)
                } else {
                    val change = pressed.first()
                    val delta = change.position - change.previousPosition
                    change.consume()
                    if (delta.x != 0f || delta.y != 0f) onDrag(delta.x, delta.y)
                }
            }
        }
    }

    Box(Modifier.fillMaxSize().background(colors.bg).then(gestureModifier)) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged {
                    widthPx = it.width
                    heightPx = it.height
                    onViewportSize(it.width, it.height)
                }
        ) {
            val live = state.state
            val route = state.route
            val hasRoute = route != null || live?.routeVersion != 0
            // Heading-up while a destination is set: the travel direction points to the top.
            val heading = headingForMap
            val position = live?.position
            // Rotate tiles, route and destination around the car, so the car stays in place.
            rotate(degrees = -heading, pivot = pivotForMap) {
                // 1. Cached tiles. Missing tiles stay as background; the phone is asked for them.
                drawIntoCanvas { canvas ->
                    val native = canvas.nativeCanvas
                    for (placement in visible) {
                        val bitmap = state.tiles[placement.key] ?: continue
                        val left = placement.left
                        val top = placement.top
                        native.drawBitmap(
                            bitmap,
                            null,
                            RectF(left, top, left + placement.sizePx, top + placement.sizePx),
                            tilePaint
                        )
                    }
                }

                // 2. Route line with a dark outline for contrast over any tile.
                if (route != null && route.points.size >= 2) {
                    val path = Path()
                    route.points.forEachIndexed { index, point ->
                        val (x, y) = TileMath.latLonToScreen(point, state.center, state.zoom, size.width, size.height)
                        if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    val lineColor = Color(android.graphics.Color.parseColor(mapStyle.routeColor))
                    drawPath(
                        path = path,
                        color = colors.casing,
                        style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                    drawPath(
                        path = path,
                        color = lineColor,
                        style = Stroke(width = 4.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )

                    // 3. Destination marker.
                    val (dx, dy) = TileMath.latLonToScreen(route.destination, state.center, state.zoom, size.width, size.height)
                    val destCenter = Offset(dx, dy)
                    drawCircle(Color.White, radius = 8.dp.toPx(), center = destCenter)
                    drawCircle(colors.red, radius = 6.dp.toPx(), center = destCenter)
                    drawCircle(Color.White, radius = 1.6.dp.toPx(), center = destCenter)
                }
            }

            // 4. User marker on top. A car in the map style colour while a destination is set.
            if (position != null) {
                val (ux, uy) = TileMath.latLonToScreen(position, state.center, state.zoom, size.width, size.height)
                val userCenter = Offset(ux, uy)
                val carColor = Color(android.graphics.Color.parseColor(mapStyle.navColor))
                if (hasRoute) {
                    // Heading-up map: the car always points to the top of the screen.
                    drawCircle(Color.Black.copy(alpha = 0.25f), radius = 15.dp.toPx(), center = Offset(ux, uy + 1.dp.toPx()))
                    // Wheels
                    for (wx in listOf(-9f, 6f)) {
                        for (wy in listOf(-10f, 6f)) {
                            drawRoundRect(
                                color = Color(0xFF1A1A1A),
                                topLeft = Offset(ux + wx.dp.toPx(), uy + wy.dp.toPx()),
                                size = Size(3.dp.toPx(), 8.dp.toPx()),
                                cornerRadius = CornerRadius(1.dp.toPx())
                            )
                        }
                    }
                    // Body
                    drawRoundRect(
                        color = carColor,
                        topLeft = Offset(ux - 7.dp.toPx(), uy - 15.dp.toPx()),
                        size = Size(14.dp.toPx(), 30.dp.toPx()),
                        cornerRadius = CornerRadius(5.dp.toPx())
                    )
                    // Small front/back marks: white headlights at the front (top), red tail
                    // lights at the back (bottom), and a tiny chevron on the bonnet.
                    drawRoundRect(
                        color = Color(0xFFFFF7CC),
                        topLeft = Offset(ux - 6.dp.toPx(), uy - 14.6.dp.toPx()),
                        size = Size(2.8.dp.toPx(), 1.8.dp.toPx()),
                        cornerRadius = CornerRadius(0.9.dp.toPx())
                    )
                    drawRoundRect(
                        color = Color(0xFFFFF7CC),
                        topLeft = Offset(ux + 3.2.dp.toPx(), uy - 14.6.dp.toPx()),
                        size = Size(2.8.dp.toPx(), 1.8.dp.toPx()),
                        cornerRadius = CornerRadius(0.9.dp.toPx())
                    )
                    drawRoundRect(
                        color = Color(0xFFFF5252),
                        topLeft = Offset(ux - 6.dp.toPx(), uy + 12.8.dp.toPx()),
                        size = Size(2.8.dp.toPx(), 1.8.dp.toPx()),
                        cornerRadius = CornerRadius(0.9.dp.toPx())
                    )
                    drawRoundRect(
                        color = Color(0xFFFF5252),
                        topLeft = Offset(ux + 3.2.dp.toPx(), uy + 12.8.dp.toPx()),
                        size = Size(2.8.dp.toPx(), 1.8.dp.toPx()),
                        cornerRadius = CornerRadius(0.9.dp.toPx())
                    )
                    val chevronOuter = Path().apply {
                        moveTo(ux, uy - 13.8.dp.toPx())
                        lineTo(ux - 2.8.dp.toPx(), uy - 10.4.dp.toPx())
                        lineTo(ux + 2.8.dp.toPx(), uy - 10.4.dp.toPx())
                        close()
                    }
                    drawPath(chevronOuter, Color(0xCC000000))
                    val chevronInner = Path().apply {
                        moveTo(ux, uy - 12.8.dp.toPx())
                        lineTo(ux - 1.6.dp.toPx(), uy - 10.9.dp.toPx())
                        lineTo(ux + 1.6.dp.toPx(), uy - 10.9.dp.toPx())
                        close()
                    }
                    drawPath(chevronInner, Color.White)
                    // Windscreen and roof
                    drawRoundRect(
                        color = Color(0xFF263238),
                        topLeft = Offset(ux - 5.dp.toPx(), uy - 9.dp.toPx()),
                        size = Size(10.dp.toPx(), 5.dp.toPx()),
                        cornerRadius = CornerRadius(1.5.dp.toPx())
                    )
                    drawRoundRect(
                        color = Color(0xFF263238),
                        topLeft = Offset(ux - 5.dp.toPx(), uy + 1.dp.toPx()),
                        size = Size(10.dp.toPx(), 7.dp.toPx()),
                        cornerRadius = CornerRadius(1.5.dp.toPx())
                    )
                } else {
                    drawCircle(colors.accent.copy(alpha = 0.22f), radius = 15.dp.toPx(), center = userCenter)
                    val bearing = state.displayBearing ?: live?.bearingDegrees
                    if (bearing != null) {
                        rotate(degrees = bearing, pivot = userCenter) {
                            val arrow = Path().apply {
                                moveTo(ux, uy - 22.dp.toPx())
                                lineTo(ux - 6.dp.toPx(), uy - 10.dp.toPx())
                                lineTo(ux + 6.dp.toPx(), uy - 10.dp.toPx())
                                close()
                            }
                            drawPath(arrow, colors.accent)
                        }
                    }
                    drawCircle(Color.White, radius = 8.5.dp.toPx(), center = userCenter)
                    drawCircle(Color(0xFF2196F3), radius = 5.5.dp.toPx(), center = userCenter)
                }
            }
        }

        // Top row: connected dot on the left, green turn card on the right (like the drawing).
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, top = 8.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val connected = state.phoneConnected
            val dotColor = if (connected) colors.green else colors.grey
            Row(
                modifier = Modifier
                    .padding(top = 2.dp)
                    .background(colors.dotBg, RoundedCornerShape(50))
                    .border(1.dp, dotColor.copy(alpha = 0.55f), RoundedCornerShape(50))
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(7.dp).background(dotColor, CircleShape))
                Spacer(Modifier.width(4.dp))
                Text(
                    text = if (connected) "Connected" else "Offline",
                    color = dotColor,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
            val live = state.state
            if (live != null) {
                when {
                    live.arrived -> GlassCard(colors, Modifier.width(118.dp)) {
                        Text("Arrived", color = colors.green, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text(
                            live.destinationName ?: "Destination",
                            color = colors.soft,
                            fontSize = 8.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    live.navActive || (state.route != null && live.nextTurnText != null) ->
                        NextTurnCard(
                            live = live,
                            routeMissing = state.route == null,
                            colors = colors,
                            modifier = Modifier.width(124.dp)
                        )
                }
            }
        }

        // Bottom stack, like the drawing: controls row, trip card, tiny attribution.
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, bottom = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val live = state.state
            val route = state.route
            val showSpeed = live?.speedMps != null || live?.navActive == true
            // Speed stays in the left corner and location stays in the right corner even
            // when the + and - buttons are hidden with a long press.
            Box(modifier = Modifier.fillMaxWidth().height(38.dp)) {
                if (showSpeed) {
                    MiniSpeedometer(
                        speedMps = live?.speedMps ?: 0f,
                        colors = colors,
                        modifier = Modifier.align(Alignment.CenterStart).size(38.dp)
                    )
                }
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    // The + and - buttons stay visible during a route too. A long press on the
                    // location button hides or shows them at any time. Pinch zoom also works.
                    if (showZoomButtons) {
                        MapButton(symbol = "+", description = "Zoom in", colors = colors, compact = true, onClick = onZoomIn)
                        MapButton(symbol = "−", description = "Zoom out", colors = colors, compact = true, onClick = onZoomOut)
                    }
                }
                MapButton(
                    symbol = "◎",
                    description = "Re-center on my location",
                    colors = colors,
                    compact = true,
                    modifier = Modifier.align(Alignment.CenterEnd),
                    onClick = onRecenter,
                    onLongClick = { showZoomButtons = !showZoomButtons }
                )
            }
            Spacer(Modifier.height(5.dp))
            when {
                live == null -> Unit
                live.arrived -> GlassCard(colors) {
                    Text("Trip complete", color = colors.green, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text(
                        live.destinationName ?: "Destination",
                        color = colors.soft,
                        fontSize = 8.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                live.navActive -> TripCard(
                    timeText = formatDuration(live.etaSeconds ?: 0.0),
                    distanceText = formatDistance(live.distanceRemainingMeters ?: 0.0),
                    sub = buildString {
                        val eta = clockTime(live.etaSeconds)
                        if (eta.isNotEmpty()) append("ETA $eta · ")
                        append(modeLabel(live.profile))
                        append(" · ")
                        append(live.destinationName ?: "Destination")
                    },
                    colors = colors
                )
                route != null -> TripCard(
                    timeText = formatDuration(live?.etaSeconds ?: route.durationSeconds),
                    distanceText = formatDistance(live?.distanceRemainingMeters ?: route.distanceMeters),
                    sub = buildString {
                        val eta = clockTime(live?.etaSeconds ?: route.durationSeconds)
                        if (eta.isNotEmpty()) append("ETA $eta · ")
                        append(modeLabel(route.profile))
                        append(" · ")
                        append(live.destinationName ?: route.destinationName)
                    },
                    colors = colors
                )
                // No placeholder card in idle mode: the map stays clean.
                else -> Unit
            }
        }
    }
}

/** Trip card matching the drawing: "2 min · 1.0 km" then "ETA 6:38 pm · Car · KFC". */
@Composable
private fun TripCard(timeText: String, distanceText: String, sub: String, colors: WatchPalette) {
    GlassCard(colors) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.Bottom
        ) {
            Text(
                text = timeText,
                color = colors.green,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Text(
                text = "  ·  $distanceText",
                color = colors.text,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
        Text(
            text = sub,
            color = colors.muted,
            fontSize = 8.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/** Very small round speed dial in km/h. */
@Composable
private fun MiniSpeedometer(speedMps: Float, colors: WatchPalette, modifier: Modifier = Modifier) {
    val kmh = (speedMps * 3.6f).coerceIn(0f, 160f)
    val fraction = (kmh / 120f).coerceIn(0f, 1f)
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 3.dp.toPx()
            val inset = stroke / 2f + 1.dp.toPx()
            val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
            drawArc(
                color = colors.muted.copy(alpha = 0.35f),
                startAngle = 135f,
                sweepAngle = 270f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
            drawArc(
                color = if (kmh > 80f) colors.amber else colors.green,
                startAngle = 135f,
                sweepAngle = 270f * fraction,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = kmh.roundToInt().toString(),
                color = colors.text,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Text(
                text = "km/h",
                color = colors.muted,
                fontSize = 5.sp,
                maxLines = 1
            )
        }
    }
}

/** Crystal-glass turn card: distance, drawn turn arrow, turn text and "Then ..." line. */
@Composable
private fun NextTurnCard(live: LiveState, routeMissing: Boolean, colors: WatchPalette, modifier: Modifier = Modifier) {
    // Text shadow keeps the white text clear over the translucent glass.
    val textShadow = TextStyle(shadow = Shadow(color = Color(0xCC000000), offset = Offset(0f, 1f), blurRadius = 5f))
    Column(
        modifier = modifier
            .background(
                Brush.verticalGradient(listOf(colors.glassHighlight, colors.glass, colors.glass, colors.glassHighlight)),
                RoundedCornerShape(12.dp)
            )
            .border(1.dp, colors.glassBorder, RoundedCornerShape(12.dp))
            .padding(horizontal = 7.dp, vertical = 6.dp)
    ) {
        live.nextTurnDistanceMeters?.let { distance ->
            Text(
                text = "in ${formatDistance(distance)}",
                color = Color.White.copy(alpha = 0.9f),
                fontSize = 8.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                style = textShadow
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TurnArrow(
                type = live.nextTurnType,
                turnModifier = live.nextTurnModifier,
                color = Color.White,
                size = 25.dp
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = live.nextTurnText ?: "Follow the route",
                color = Color.White,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
                style = textShadow
            )
        }
        live.thenTurnText?.let { then ->
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Then",
                    color = Color.White.copy(alpha = 0.88f),
                    fontSize = 7.5.sp,
                    maxLines = 1,
                    style = textShadow
                )
                Spacer(Modifier.width(4.dp))
                TurnArrow(
                    type = null,
                    turnModifier = live.thenTurnModifier,
                    color = Color.White,
                    size = 11.dp
                )
                Spacer(Modifier.width(3.dp))
                Text(
                    text = then,
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = 7.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                    style = textShadow
                )
            }
        }
        live.message?.let { note ->
            Text(note, color = colors.amber, fontSize = 7.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, style = textShadow)
        }
        if (routeMissing) {
            Text("Loading route...", color = Color.White.copy(alpha = 0.85f), fontSize = 7.5.sp, maxLines = 1, style = textShadow)
        }
    }
}

@Composable
private fun GlassCard(colors: WatchPalette, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.card, RoundedCornerShape(14.dp))
            .border(1.dp, colors.cardBorder, RoundedCornerShape(14.dp))
            .padding(horizontal = 9.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        content()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MapButton(
    symbol: String,
    description: String,
    colors: WatchPalette,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    val buttonSize = if (compact) 36.dp else 42.dp
    val buttonModifier = modifier
        .size(buttonSize)
        .clip(CircleShape)
        .background(colors.buttonBg)
        .border(1.dp, colors.buttonBorder, CircleShape)
        .then(
            if (onLongClick != null) {
                Modifier.combinedClickable(
                    role = Role.Button,
                    onClickLabel = description,
                    onLongClickLabel = "Hide or show zoom buttons",
                    onLongClick = onLongClick,
                    onClick = onClick
                )
            } else {
                Modifier.clickable(role = Role.Button, onClickLabel = description, onClick = onClick)
            }
        )
    Box(modifier = buttonModifier, contentAlignment = Alignment.Center) {
        Text(
            text = symbol,
            color = colors.text,
            fontSize = if (compact) 17.sp else 19.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 1
        )
    }
}
