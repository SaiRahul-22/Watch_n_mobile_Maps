package com.sairahul.watchmaps.watch

import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.ui.geometry.Offset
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
import com.sairahul.watchmaps.shared.RouteData
import com.sairahul.watchmaps.shared.TileKey
import com.sairahul.watchmaps.shared.TileMath
import com.sairahul.watchmaps.shared.formatDistance
import com.sairahul.watchmaps.shared.formatDuration

private object WatchColors {
    val Bg = Color(0xFF0B1220)
    val Card = Color(0xE60B1220)
    val Text = Color(0xFFF0F6FC)
    val Soft = Color(0xFFCBD8E8)
    val Muted = Color(0xFF9FB0C7)
    val Accent = Color(0xFF4FC3F7)
    val Green = Color(0xFF34D399)
    val Grey = Color(0xFF9AA7B8)
    val Amber = Color(0xFFFFD54F)
    val Red = Color(0xFFFF8A80)
    val GreenCard = Color(0xF20B6E4F)
}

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

/**
 * Full-screen live map for the 402 x 476 rectangular watch screen.
 * Tiles are drawn on a Compose Canvas with the shared tile math. Drag pans; big + / - / recenter
 * buttons sit at the top right so they never overlap the route summary.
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

    val tilePaint = remember {
        Paint().apply {
            isAntiAlias = true
            isFilterBitmap = true
            // OSM tiles are light. Invert them on the watch for a dark night map.
            colorFilter = android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix(floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f
            )))
        }
    }
    val dragModifier = Modifier.pointerInput(Unit) {
        detectDragGestures { change, dragAmount ->
            change.consume()
            onDrag(dragAmount.x, dragAmount.y)
        }
    }

    Box(Modifier.fillMaxSize().background(WatchColors.Bg)) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged {
                    widthPx = it.width
                    heightPx = it.height
                }
                .then(dragModifier)
        ) {
            // 1. Cached tiles. Missing tiles stay as dark background; the phone is asked for them.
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
                val lineColor = routeColor(route.profile)
                drawPath(
                    path = path,
                    color = Color(0xCC000000),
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
                drawCircle(WatchColors.Red, radius = 6.dp.toPx(), center = center)
                drawCircle(Color.White, radius = 1.6.dp.toPx(), center = center)
            }

            // 4. User marker on top.
            state.state?.position?.let { position ->
                val (ux, uy) = TileMath.latLonToScreen(position, state.center, state.zoom, size.width, size.height)
                val userCenter = Offset(ux, uy)
                drawCircle(WatchColors.Accent.copy(alpha = 0.22f), radius = 15.dp.toPx(), center = userCenter)
                val bearing = state.state.bearingDegrees
                if (bearing != null) {
                    rotate(degrees = bearing, pivot = userCenter) {
                        val arrow = Path().apply {
                            moveTo(ux, uy - 22.dp.toPx())
                            lineTo(ux - 6.dp.toPx(), uy - 10.dp.toPx())
                            lineTo(ux + 6.dp.toPx(), uy - 10.dp.toPx())
                            close()
                        }
                        drawPath(arrow, WatchColors.Accent)
                    }
                }
                drawCircle(Color.White, radius = 8.5.dp.toPx(), center = userCenter)
                drawCircle(Color(0xFF2196F3), radius = 5.5.dp.toPx(), center = userCenter)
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
            val dotColor = if (connected) WatchColors.Green else WatchColors.Grey
            Row(
                modifier = Modifier
                    .background(Color(0xE60B1220), RoundedCornerShape(50))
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
                    live.arrived -> GlassCard {
                        Text("Arrived", color = WatchColors.Green, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text(
                            "You reached ${live.destinationName ?: "your destination"}",
                            color = WatchColors.Soft,
                            fontSize = 10.5.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    live.navActive -> NextTurnCard(live = live, routeMissing = state.route == null)
                }
            }
        }

        // Big map buttons at the top right. 50 dp targets are easy to hit on a 1.91 inch screen.
        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 8.dp, end = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            MapButton(symbol = "+", description = "Zoom in", onClick = onZoomIn)
            MapButton(symbol = "−", description = "Zoom out", onClick = onZoomOut)
            MapButton(symbol = "◎", description = "Re-center on my location", onClick = onRecenter)
        }

        // Bottom: distance, time left, destination and attribution.
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(start = 10.dp, end = 10.dp, bottom = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            when (val live = state.state) {
                null -> HintPill(if (state.phoneConnected) "Waiting for the phone app..." else "Open Watch Maps on your phone")
                else -> when {
                    live.arrived -> GlassCard {
                        Text("Trip complete", color = WatchColors.Green, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text(
                            live.destinationName ?: "Destination",
                            color = WatchColors.Soft,
                            fontSize = 9.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    live.navActive -> GlassCard {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                text = formatDuration(live.etaSeconds ?: 0.0),
                                color = WatchColors.Green,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                            Text(
                                text = "  ·  ${formatDistance(live.distanceRemainingMeters ?: 0.0)}",
                                color = WatchColors.Text,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                        Text(
                            text = "${modeLabel(live.profile)} · ${live.destinationName ?: "Destination"}",
                            color = WatchColors.Muted,
                            fontSize = 9.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    state.route != null -> {
                        val route = state.route
                        GlassCard {
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    text = formatDuration(route.durationSeconds),
                                    color = WatchColors.Text,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                                Text(
                                    text = "  ·  ${formatDistance(route.distanceMeters)}",
                                    color = WatchColors.Soft,
                                    fontSize = 12.sp,
                                    maxLines = 1
                                )
                            }
                            Text(
                                text = "${modeLabel(route.profile)} · ${live.destinationName ?: route.destinationName}",
                                color = WatchColors.Muted,
                                fontSize = 9.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Route ready · Start on phone",
                                color = WatchColors.Accent,
                                fontSize = 8.5.sp,
                                maxLines = 1
                            )
                        }
                    }
                    else -> HintPill(if (state.phoneConnected) "Search a place on your phone" else "Open Watch Maps on your phone")
                }
            }
            Spacer(Modifier.height(3.dp))
            Text(
                text = "© OpenStreetMap contributors",
                color = WatchColors.Soft,
                fontSize = 8.sp,
                maxLines = 1,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .background(Color(0xCC0B1220), RoundedCornerShape(50))
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun NextTurnCard(live: LiveState, routeMissing: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(WatchColors.GreenCard, RoundedCornerShape(14.dp))
            .border(1.dp, WatchColors.Green.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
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
            Text(note, color = WatchColors.Amber, fontSize = 8.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (routeMissing) {
            Text("Loading route...", color = WatchColors.Muted, fontSize = 8.5.sp, maxLines = 1)
        }
    }
}

@Composable
private fun GlassCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(WatchColors.Card, RoundedCornerShape(14.dp))
            .border(1.dp, WatchColors.Accent.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        content = content
    )
}

@Composable
private fun HintPill(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(WatchColors.Card, RoundedCornerShape(14.dp))
            .border(1.dp, WatchColors.Accent.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = WatchColors.Text, fontSize = 11.sp, textAlign = TextAlign.Center, maxLines = 2)
    }
}

@Composable
private fun MapButton(symbol: String, description: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(50.dp)
            .clip(CircleShape)
            .background(Color(0xE6111A2B))
            .border(1.5.dp, WatchColors.Accent.copy(alpha = 0.55f), CircleShape)
            .clickable(role = Role.Button, onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = symbol,
            color = WatchColors.Text,
            fontSize = 23.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 1
        )
    }
}
