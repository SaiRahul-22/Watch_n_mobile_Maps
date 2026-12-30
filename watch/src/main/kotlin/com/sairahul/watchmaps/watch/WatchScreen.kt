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
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.Text
import com.sairahul.watchmaps.shared.LiveState
import com.sairahul.watchmaps.shared.MapStyles
import com.sairahul.watchmaps.shared.RouteData
import com.sairahul.watchmaps.shared.TileKey
import com.sairahul.watchmaps.shared.TileMath
import com.sairahul.watchmaps.shared.formatDistance
import com.sairahul.watchmaps.shared.formatDuration
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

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
    val greenCard: Color,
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
    greenCard = Color(0xF20B6E4F),
    buttonBg = Color(0x33111A2B),
    buttonBorder = Color(0x994FC3F7),
    casing = Color(0xCC000000),
    attributionBg = Color(0xCC0B1220),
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
    greenCard = Color(0xF20B6E4F),
    buttonBg = Color(0x55FFFFFF),
    buttonBorder = Color(0xAA1A73E8),
    casing = Color(0xCCFFFFFF),
    attributionBg = Color(0xCCFFFFFF),
    dotBg = Color(0xE6FFFFFF)
)

private fun modeLabel(profile: String?): String = when (profile) {
    "car" -> "Car"
    "bike" -> "Bike"
    else -> "Walk"
}

private fun routeColor(profile: String?): Color = when (profile) {
    "car" -> Color(0xFF4FC3F7)
    "bike" -> Color(0xFF34D399)
    else -> Color(0xFFFFB300)
}

private fun turnGlyph(type: String?, modifier: String?): String {
    val m = modifier.orEmpty()
    val t = type.orEmpty()
    return when {
        t == "arrive" -> "⚑"
        t == "roundabout" || t == "rotary" || t == "exit roundabout" || t == "exit rotary" -> "↻"
        m == "uturn" -> "↩"
        m == "sharp left" || m == "left" -> "←"
        m == "slight left" -> "↖"
        m == "sharp right" || m == "right" -> "→"
        m == "slight right" -> "↗"
        else -> "↑"
    }
}

private fun clockTime(etaSeconds: Double?): String {
    if (etaSeconds == null || etaSeconds <= 0.0) return ""
    val time = System.currentTimeMillis() + (etaSeconds * 1000.0).toLong()
    return SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(time))
}

/**
 * Full-screen live map for the 402 x 476 rectangular watch screen.
 * Tiles are drawn on a Compose Canvas with the shared tile math. One finger drags, two fingers
 * pinch to zoom. Small transparent + / - buttons sit in one horizontal row; a long press on
 * the location button hides or shows them. While a route is active a tiny round speedometer
 * shows the speed in km/h.
 */
@Composable
fun WatchScreen(
    state: WatchUiState,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onRecenter: () -> Unit,
    onDrag: (Float, Float) -> Unit,
    onVisibleTiles: (List<TileKey>) -> Unit
) {
    var widthPx by remember { mutableStateOf(0) }
    var heightPx by remember { mutableStateOf(0) }
    var showZoomButtons by remember { mutableStateOf(true) }
    var zoomAccum by remember { mutableStateOf(0f) }

    val dark = state.state?.darkMode ?: true
    val colors = if (dark) DarkWatch else LightWatch
    val mapStyle = MapStyles.byId(state.state?.mapStyle)

    val visible = remember(state.center, state.zoom, widthPx, heightPx) {
        if (widthPx <= 0 || heightPx <= 0) {
            emptyList()
        } else {
            TileMath.visibleTiles(state.center, state.zoom, widthPx.toFloat(), heightPx.toFloat())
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
            // The default style follows the light/dark theme. The other game styles have
            // their own colour matrix. The phone sends the selected style in LiveState.
            colorFilter = if (mapStyle.id == MapStyles.DEFAULT.id) {
                if (dark) {
                    ColorMatrixColorFilter(
                        ColorMatrix(
                            floatArrayOf(
                                -1f, 0f, 0f, 0f, 255f,
                                0f, -1f, 0f, 0f, 255f,
                                0f, 0f, -1f, 0f, 255f,
                                0f, 0f, 0f, 1f, 0f
                            )
                        )
                    )
                } else {
                    null
                }
            } else {
                ColorMatrixColorFilter(ColorMatrix(mapStyle.matrix))
            }
        }
    }
    val gestureModifier = Modifier.pointerInput(Unit) {
        detectTransformGestures { _, pan, zoom, _ ->
            if (pan.x != 0f || pan.y != 0f) onDrag(pan.x, pan.y)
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
        }
    }

    Box(Modifier.fillMaxSize().background(colors.bg)) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged {
                    widthPx = it.width
                    heightPx = it.height
                }
                .then(gestureModifier)
        ) {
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
            val route = state.route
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
                val center = Offset(dx, dy)
                drawCircle(Color.White, radius = 8.dp.toPx(), center = center)
                drawCircle(colors.red, radius = 6.dp.toPx(), center = center)
                drawCircle(Color.White, radius = 1.6.dp.toPx(), center = center)
            }

            // 4. User marker on top. A car in the map style colour while a destination is set.
            state.state?.position?.let { position ->
                val (ux, uy) = TileMath.latLonToScreen(position, state.center, state.zoom, size.width, size.height)
                val userCenter = Offset(ux, uy)
                val carColor = Color(android.graphics.Color.parseColor(mapStyle.navColor))
                if (route != null) {
                    val bearing = state.state.bearingDegrees ?: 0f
                    rotate(degrees = bearing, pivot = userCenter) {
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
                    }
                } else {
                    drawCircle(colors.accent.copy(alpha = 0.22f), radius = 15.dp.toPx(), center = userCenter)
                    val bearing = state.state.bearingDegrees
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

        // Top left: small phone link dot and the next turn. Right side is kept free for the map buttons.
        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .padding(start = 10.dp, end = 66.dp, top = 8.dp)
        ) {
            val connected = state.phoneConnected
            val dotColor = if (connected) colors.green else colors.grey
            Row(
                modifier = Modifier
                    .background(colors.dotBg, RoundedCornerShape(50))
                    .border(1.dp, dotColor.copy(alpha = 0.55f), RoundedCornerShape(50))
                    .padding(horizontal = 7.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(8.dp).background(dotColor, CircleShape))
                Spacer(Modifier.width(5.dp))
                Text(
                    text = if (connected) "Connected" else "Not connected",
                    color = dotColor,
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
            Spacer(Modifier.height(5.dp))
            when (val live = state.state) {
                null -> Unit
                else -> when {
                    live.arrived -> GlassCard(colors) {
                        Text("Arrived", color = colors.green, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text(
                            "You reached ${live.destinationName ?: "your destination"}",
                            color = colors.soft,
                            fontSize = 10.5.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    live.navActive -> NextTurnCard(live = live, routeMissing = state.route == null, colors = colors)
                }
            }
        }

        // Compact transparent map buttons. + and - are horizontal; long press the location
        // button to hide or show them so the map stays clear.
        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 8.dp, end = 10.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (showZoomButtons) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MapButton(symbol = "+", description = "Zoom in", colors = colors, compact = true, onClick = onZoomIn)
                    MapButton(symbol = "−", description = "Zoom out", colors = colors, compact = true, onClick = onZoomOut)
                }
            }
            MapButton(
                symbol = "◎",
                description = "Re-center on my location",
                colors = colors,
                compact = false,
                onClick = onRecenter,
                onLongClick = { showZoomButtons = !showZoomButtons }
            )
        }

        // Tiny round speedometer on the right side, shown while the phone sends speed.
        state.state?.let { live ->
            live.speedMps?.let { speed ->
                MiniSpeedometer(
                    speedMps = speed,
                    colors = colors,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 6.dp)
                )
            }
        }

        // Bottom: distance, time left, ETA, destination and attribution.
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(start = 10.dp, end = 10.dp, bottom = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            when (val live = state.state) {
                null -> HintPill(if (state.phoneConnected) "Waiting for the phone app..." else "Open Watch Maps on your phone", colors)
                else -> when {
                    live.arrived -> GlassCard(colors) {
                        Text("Trip complete", color = colors.green, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text(
                            live.destinationName ?: "Destination",
                            color = colors.soft,
                            fontSize = 9.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    live.navActive -> GlassCard(colors) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                text = formatDuration(live.etaSeconds ?: 0.0),
                                color = colors.green,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                            Text(
                                text = "  ·  ${formatDistance(live.distanceRemainingMeters ?: 0.0)}",
                                color = colors.text,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                        val eta = clockTime(live.etaSeconds)
                        val sub = buildString {
                            if (eta.isNotEmpty()) append("ETA $eta · ")
                            append(modeLabel(live.profile))
                            append(" · ")
                            append(live.destinationName ?: "Destination")
                        }
                        Text(
                            text = sub,
                            color = colors.muted,
                            fontSize = 8.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    state.route != null -> {
                        val route = state.route
                        GlassCard(colors) {
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    text = formatDuration(route.durationSeconds),
                                    color = colors.text,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                                Text(
                                    text = "  ·  ${formatDistance(route.distanceMeters)}",
                                    color = colors.soft,
                                    fontSize = 12.sp,
                                    maxLines = 1
                                )
                            }
                            Text(
                                text = "${modeLabel(route.profile)} · ${live.destinationName ?: route.destinationName}",
                                color = colors.muted,
                                fontSize = 9.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val eta = clockTime(route.durationSeconds)
                            Text(
                                text = if (eta.isNotEmpty()) "ETA $eta · Start on phone" else "Route ready · Start on phone",
                                color = colors.accent,
                                fontSize = 8.5.sp,
                                maxLines = 1
                            )
                        }
                    }
                    else -> HintPill(if (state.phoneConnected) "Search a place on your phone" else "Open Watch Maps on your phone", colors)
                }
            }
            Spacer(Modifier.height(3.dp))
            Text(
                text = "© OpenStreetMap contributors",
                color = colors.soft,
                fontSize = 8.sp,
                maxLines = 1,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .background(colors.attributionBg, RoundedCornerShape(50))
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            )
        }
    }
}

/** Very small round speed dial in km/h. It takes only 46 dp of space. */
@Composable
private fun MiniSpeedometer(speedMps: Float, colors: WatchPalette, modifier: Modifier = Modifier) {
    val kmh = (speedMps * 3.6f).coerceIn(0f, 160f)
    val fraction = (kmh / 120f).coerceIn(0f, 1f)
    Box(modifier = modifier.size(46.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 3.5.dp.toPx()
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
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Text(
                text = "km/h",
                color = colors.muted,
                fontSize = 6.sp,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun NextTurnCard(live: LiveState, routeMissing: Boolean, colors: WatchPalette) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.greenCard, RoundedCornerShape(14.dp))
            .border(1.dp, colors.green.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
            .padding(horizontal = 9.dp, vertical = 7.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = turnGlyph(live.nextTurnType, live.nextTurnModifier),
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.width(26.dp)
            )
            Spacer(Modifier.width(5.dp))
            Column(Modifier.weight(1f)) {
                live.nextTurnDistanceMeters?.let { distance ->
                    Text(
                        text = "in ${formatDistance(distance)}",
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
                Text(
                    text = live.nextTurnText ?: "Follow the route",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        live.thenTurnText?.let { then ->
            Spacer(Modifier.height(2.dp))
            Text(
                text = "Then ${turnGlyph(null, live.thenTurnModifier)} $then",
                color = Color.White.copy(alpha = 0.82f),
                fontSize = 8.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        live.message?.let { note ->
            Text(note, color = colors.amber, fontSize = 8.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (routeMissing) {
            Text("Loading route...", color = colors.muted, fontSize = 8.5.sp, maxLines = 1)
        }
    }
}

@Composable
private fun GlassCard(colors: WatchPalette, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.card, RoundedCornerShape(14.dp))
            .border(1.dp, colors.cardBorder, RoundedCornerShape(14.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        content = content
    )
}

@Composable
private fun HintPill(text: String, colors: WatchPalette) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.card, RoundedCornerShape(14.dp))
            .border(1.dp, colors.cardBorder, RoundedCornerShape(14.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = colors.text, fontSize = 11.sp, textAlign = TextAlign.Center, maxLines = 2)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MapButton(
    symbol: String,
    description: String,
    colors: WatchPalette,
    compact: Boolean = false,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    val buttonSize = if (compact) 38.dp else 42.dp
    val modifier = Modifier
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
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Text(
            text = symbol,
            color = colors.text,
            fontSize = if (compact) 18.sp else 19.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 1
        )
    }
}
