package com.sairahul.watchmaps.phone

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sairahul.watchmaps.shared.LatLon
import com.sairahul.watchmaps.shared.MapStyles
import com.sairahul.watchmaps.shared.formatDistance
import com.sairahul.watchmaps.shared.formatDuration
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.hypot

/** Colours for the dark and light themes. */
internal data class Palette(
    val bg: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val border: Color,
    val text: Color,
    val muted: Color,
    val accent: Color,
    val onAccent: Color,
    val green: Color,
    val greenCard: Color,
    val amber: Color,
    val red: Color,
    val redBg: Color,
    val onRed: Color,
    val scrim: Color
)

private val DarkPalette = Palette(
    bg = Color(0xFF0B1220),
    surface = Color(0xFF111A2B),
    surfaceHigh = Color(0xFF1B2A44),
    border = Color(0xFF26364F),
    text = Color(0xFFE8F0FA),
    muted = Color(0xFF9FB0C7),
    accent = Color(0xFF4FC3F7),
    onAccent = Color(0xFF00202E),
    green = Color(0xFF34D399),
    greenCard = Color(0xFF0B6E4F),
    amber = Color(0xFFFBBF24),
    red = Color(0xFFFF8A80),
    redBg = Color(0xFF3A1D24),
    onRed = Color(0xFFFFB4AB),
    scrim = Color(0xCC0B1220)
)

private val LightPalette = Palette(
    bg = Color(0xFFF1F3F6),
    surface = Color(0xFFFFFFFF),
    surfaceHigh = Color(0xFFF1F3F4),
    border = Color(0xFFE1E5EA),
    text = Color(0xFF1A1C1E),
    muted = Color(0xFF5F6368),
    accent = Color(0xFF1A73E8),
    onAccent = Color(0xFFFFFFFF),
    green = Color(0xFF188038),
    greenCard = Color(0xFF0B6E4F),
    amber = Color(0xFFB06000),
    red = Color(0xFFD93025),
    redBg = Color(0xFFFCE8E6),
    onRed = Color(0xFFB3261E),
    scrim = Color(0xCCFFFFFF)
)

private val LocalPalette = compositionLocalOf { DarkPalette }

@Composable
fun WatchMapsTheme(dark: Boolean, content: @Composable () -> Unit) {
    val palette = if (dark) DarkPalette else LightPalette
    val scheme = if (dark) {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = palette.onAccent,
            background = palette.bg,
            onBackground = palette.text,
            surface = palette.surface,
            onSurface = palette.text,
            surfaceVariant = palette.surfaceHigh,
            onSurfaceVariant = palette.text,
            error = palette.red
        )
    } else {
        lightColorScheme(
            primary = palette.accent,
            onPrimary = palette.onAccent,
            background = palette.bg,
            onBackground = palette.text,
            surface = palette.surface,
            onSurface = palette.text,
            surfaceVariant = palette.surfaceHigh,
            onSurfaceVariant = palette.text,
            error = palette.red
        )
    }
    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

@Composable
fun PhoneRoot(
    state: PhoneUiState,
    onOpenSearch: () -> Unit,
    onCloseSearch: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSearchSubmit: () -> Unit,
    onSelectPlace: (SearchResult, LatLon?) -> Unit,
    onToggleSaved: (SearchResult) -> Unit,
    onMyLocation: () -> Unit,
    onToggleDarkMode: () -> Unit,
    onSelectMapStyle: (String) -> Unit,
    onSelectMode: (TravelMode) -> Unit,
    onUserPanned: (LatLon, Double) -> Unit,
    onUserZoomed: (LatLon, Double) -> Unit,
    onMapLongPress: (LatLon) -> Unit,
    onPinNameChange: (String) -> Unit,
    onPinSave: () -> Unit,
    onPinDismiss: () -> Unit,
    onOpenLinkConverter: () -> Unit,
    onCloseLinkConverter: () -> Unit,
    onLinkInputChange: (String) -> Unit,
    onStartNavigation: () -> Unit,
    onStopNavigation: () -> Unit,
    onRetryRoute: (LatLon?) -> Unit,
    onClearMessage: () -> Unit,
    onPermissionAllow: () -> Unit,
    onPermissionDismiss: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val c = LocalPalette.current
    // Origin for a route when there is no GPS fix yet: wherever the user left the map.
    var mapCenter by remember { mutableStateOf(LatLon(20.0, 0.0)) }

    Box(Modifier.fillMaxSize().background(c.bg)) {
        PhoneMap(
            state = state,
            onUserPanned = { center, zoom ->
                mapCenter = center
                onUserPanned(center, zoom)
            },
            onUserZoomed = { center, zoom ->
                mapCenter = center
                onUserZoomed(center, zoom)
            },
            onMapLongPress = onMapLongPress,
            modifier = Modifier.fillMaxSize()
        )

        // Top: search bar, or the green turn-by-turn card while navigating.
        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            if (state.isNavigating) {
                NavTopCard(state)
            } else {
                SearchBarPill(
                    destinationName = state.destination?.name,
                    onClick = onOpenSearch
                )
                Spacer(Modifier.height(7.dp))
                ConnectionPill(connected = state.watchConnected, transport = state.watchTransport)
            }
            if (!state.networkAvailable) {
                Spacer(Modifier.height(6.dp))
                Banner("No internet. Showing cached map tiles. Search and new routes need a connection.", c.amber)
            }
            state.message?.let {
                Spacer(Modifier.height(6.dp))
                Banner(it, c.accent)
            }
            if (!state.isNavigating) {
                Spacer(Modifier.height(7.dp))
                MapStyleSelector(selectedId = state.mapStyleId, onSelect = onSelectMapStyle)
            }
        }

        // Right side: dark mode and current location, like map app floating buttons.
        // The location button is shown in normal view, destination mode and navigation.
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 12.dp, bottom = 90.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!state.isNavigating) {
                RoundMapButton(
                    symbol = "🔗",
                    description = "Convert a Google Maps link to latitude and longitude",
                    accent = false,
                    onClick = onOpenLinkConverter
                )
                RoundMapButton(
                    symbol = if (state.darkMode) "☀" else "☾",
                    description = if (state.darkMode) "Switch to light mode" else "Switch to dark mode",
                    accent = false,
                    onClick = onToggleDarkMode
                )
            }
            RoundMapButton(
                symbol = "◎",
                description = "Go to my location",
                accent = true,
                onClick = onMyLocation
            )
        }

        // Bottom: route preview, turn-by-turn summary, or arrived card.
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (state.isNavigating) {
                NavBottomBar(state = state, onStop = onStopNavigation)
                Spacer(Modifier.height(6.dp))
            } else {
                if (state.hasRoutePanel) {
                    RoutePanel(
                        state = state,
                        onStart = onStartNavigation,
                        onStop = onStopNavigation,
                        onRetry = { onRetryRoute(mapCenter) },
                        onSelectMode = onSelectMode
                    )
                    Spacer(Modifier.height(8.dp))
                }
            }
        }

        if (state.showSearchSheet) {
            SearchSheet(
                state = state,
                onClose = onCloseSearch,
                onQueryChange = onSearchQueryChange,
                onSubmit = onSearchSubmit,
                onSelectPlace = { place -> onSelectPlace(place, mapCenter) },
                onToggleSaved = onToggleSaved
            )
        }
    }

    LaunchedEffect(state.message) {
        if (state.message != null) {
            delay(4500L)
            onClearMessage()
        }
    }

    if (state.showPermissionDialog) {
        PermissionDialog(
            permanentlyDenied = state.permissionPermanentlyDenied,
            onAllow = onPermissionAllow,
            onDismiss = onPermissionDismiss,
            onOpenSettings = onOpenSettings
        )
    }
    if (state.showPinDialog && state.pinPoint != null) {
        PinNameDialog(
            state = state,
            onNameChange = onPinNameChange,
            onSave = onPinSave,
            onDismiss = onPinDismiss
        )
    }
    if (state.showLinkConverter) {
        LinkConverterDialog(
            state = state,
            onInputChange = onLinkInputChange,
            onClose = onCloseLinkConverter
        )
    }
}

@Composable
private fun SearchBarPill(destinationName: String?, onClick: () -> Unit) {
    val c = LocalPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .background(c.surface, RoundedCornerShape(26.dp))
            .border(1.dp, c.border, RoundedCornerShape(26.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.Search, contentDescription = null, tint = c.muted)
        Spacer(Modifier.width(10.dp))
        Text(
            text = if (destinationName != null) "Search places  ·  $destinationName" else "Search places",
            color = c.muted,
            fontSize = 16.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ConnectionPill(connected: Boolean, transport: String?) {
    val c = LocalPalette.current
    val dot = if (connected) c.green else c.amber
    val text = if (connected) {
        "Watch connected" + (transport?.let { " · $it" } ?: "")
    } else {
        "Watch not connected"
    }
    Row(
        modifier = Modifier
            .background(c.surface.copy(alpha = 0.94f), RoundedCornerShape(50))
            .border(1.dp, dot.copy(alpha = 0.5f), RoundedCornerShape(50))
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(8.dp).background(dot, CircleShape))
        Spacer(Modifier.width(7.dp))
        Text(text, color = c.text, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun Banner(text: String, color: Color) {
    val c = LocalPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(c.surface, RoundedCornerShape(12.dp))
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(text, color = color, fontSize = 12.sp)
    }
}

@Composable
private fun MapStyleSelector(selectedId: String, onSelect: (String) -> Unit) {
    val c = LocalPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        MapStyles.ALL.forEach { style ->
            val selected = style.id == selectedId
            val swatch = Color(android.graphics.Color.parseColor(style.navColor))
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (selected) c.accent.copy(alpha = 0.22f) else c.surface)
                    .border(1.dp, if (selected) c.accent else c.border, RoundedCornerShape(50))
                    .clickable(onClickLabel = "Map style ${style.name}") { onSelect(style.id) }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(9.dp).clip(CircleShape).background(swatch))
                Spacer(Modifier.width(5.dp))
                Text(
                    text = style.name,
                    color = if (selected) c.text else c.muted,
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun RoundMapButton(symbol: String, description: String, accent: Boolean, onClick: () -> Unit) {
    val c = LocalPalette.current
    Box(
        modifier = Modifier
            .size(52.dp)
            .clip(CircleShape)
            .background(c.surface)
            .border(1.dp, c.border, CircleShape)
            .clickable(onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = symbol,
            color = if (accent) c.accent else c.text,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 1
        )
    }
}

@Composable
private fun ModeChip(mode: TravelMode, selected: Boolean, timeText: String?, onClick: () -> Unit) {
    val c = LocalPalette.current
    val fg = if (selected) c.onAccent else c.text
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) c.accent else c.surfaceHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(modeGlyph(mode), fontSize = 13.sp, color = fg)
        Spacer(Modifier.width(4.dp))
        Text(mode.label, color = fg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        if (timeText != null) {
            Spacer(Modifier.width(4.dp))
            Text(timeText, color = fg.copy(alpha = 0.85f), fontSize = 12.sp)
        }
    }
}

private fun modeGlyph(mode: TravelMode): String = when (mode) {
    TravelMode.CAR -> "🚗"
    TravelMode.BIKE -> "🏍"
    TravelMode.FOOT -> "🚶"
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

private fun arrivalText(etaSeconds: Double?): String {
    val seconds = etaSeconds ?: 0.0
    if (seconds <= 0.0) return "Arriving now"
    val time = System.currentTimeMillis() + (seconds * 1000.0).toLong()
    val text = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(time))
    return "Arrive at $text"
}

@Composable
private fun RoutePanel(
    state: PhoneUiState,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onRetry: () -> Unit,
    onSelectMode: (TravelMode) -> Unit
) {
    val c = LocalPalette.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = c.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp)
    ) {
        Column(Modifier.padding(16.dp)) {
            when (state.status) {
                NavStatus.PREVIEW -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = state.destination?.name ?: state.route?.destinationName ?: "Destination",
                                color = c.text,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val sub = state.destination?.displayName.orEmpty()
                            if (sub.isNotBlank() && sub != state.destination?.name) {
                                Text(sub, color = c.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        TextButton(onClick = onStop, contentPadding = PaddingValues(8.dp)) {
                            Text("✕", color = c.muted, fontSize = 18.sp)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TravelMode.entries.forEach { mode ->
                            val modeRoute = state.modeRoutes[mode]
                            val loading = state.routingInProgress && state.mode == mode && modeRoute == null
                            ModeChip(
                                mode = mode,
                                selected = state.mode == mode,
                                timeText = modeRoute?.let { formatDuration(it.durationSeconds) } ?: if (loading) "…" else null,
                                onClick = { onSelectMode(mode) }
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    when {
                        state.routingInProgress && state.route == null -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = c.accent
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    if (state.userLocation == null) "Getting your location..."
                                    else "Finding a ${state.mode.routeNoun} route...",
                                    color = c.text,
                                    fontSize = 14.sp
                                )
                            }
                        }
                        state.route != null -> {
                            val route = state.route
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    text = formatDuration(route.durationSeconds),
                                    color = c.green,
                                    fontSize = 28.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "  ${formatDistance(route.distanceMeters)}",
                                    color = c.text,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(bottom = 4.dp)
                                )
                            }
                            Text(
                                "${state.mode.label} · normal time estimate, not live traffic",
                                color = c.muted,
                                fontSize = 11.sp
                            )
                            if (state.userLocation == null) {
                                Text(
                                    "Waiting for a GPS fix before you can start.",
                                    color = c.amber,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = onStart,
                                    enabled = state.userLocation != null,
                                    modifier = Modifier.weight(1f).height(50.dp),
                                    shape = RoundedCornerShape(25.dp)
                                ) { Text("Start", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
                                OutlinedButton(
                                    onClick = onStop,
                                    modifier = Modifier.weight(1f).height(50.dp),
                                    shape = RoundedCornerShape(25.dp)
                                ) { Text("Cancel") }
                            }
                        }
                        state.routingError != null -> {
                            Text(state.routingError, color = c.red, fontSize = 13.sp)
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = onRetry,
                                    modifier = Modifier.weight(1f).height(48.dp),
                                    shape = RoundedCornerShape(24.dp)
                                ) { Text("Retry") }
                                OutlinedButton(
                                    onClick = onStop,
                                    modifier = Modifier.weight(1f).height(48.dp),
                                    shape = RoundedCornerShape(24.dp)
                                ) { Text("Cancel") }
                            }
                        }
                        else -> Unit
                    }
                }
                NavStatus.ARRIVED -> {
                    Text("Arrived", color = c.green, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text(
                        state.destination?.name ?: state.route?.destinationName ?: "Destination",
                        color = c.text,
                        fontSize = 15.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "You reached the destination.",
                        color = c.muted,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                    Button(
                        onClick = onStop,
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp).height(48.dp),
                        shape = RoundedCornerShape(24.dp)
                    ) { Text("Done") }
                }
                NavStatus.IDLE, NavStatus.NAVIGATING -> Unit
            }
        }
    }
}

@Composable
private fun NavTopCard(state: PhoneUiState) {
    val c = LocalPalette.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = c.greenCard),
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TurnArrow(
                    type = state.nextTurnType,
                    turnModifier = state.nextTurnModifier,
                    color = Color.White,
                    size = 40.dp
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    state.nextTurnDistanceMeters?.let { distance ->
                        Text(
                            text = formatDistance(distance),
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Text(
                        text = state.nextTurnText ?: "Follow the route",
                        color = Color.White,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            state.thenTurnText?.let { then ->
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Then", color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.width(8.dp))
                    TurnArrow(
                        type = null,
                        turnModifier = state.thenTurnModifier,
                        color = Color.White,
                        size = 16.dp
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        then,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            if (state.offRoute || state.rerouting) {
                Spacer(Modifier.height(4.dp))
                Text(
                    if (state.rerouting) "Off route. Re-routing..." else "Off route. Trying again shortly...",
                    color = Color(0xFFFFE082),
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
private fun NavBottomBar(state: PhoneUiState, onStop: () -> Unit) {
    val c = LocalPalette.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = c.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(c.surfaceHigh)
                    .clickable(onClickLabel = "Stop navigation", onClick = onStop),
                contentAlignment = Alignment.Center
            ) {
                Text("✕", color = c.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = formatDuration(state.etaSeconds ?: 0.0),
                        color = c.green,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "  ·  ${formatDistance(state.distanceRemainingMeters ?: 0.0)}",
                        color = c.text,
                        fontSize = 15.sp,
                        modifier = Modifier.padding(bottom = 3.dp)
                    )
                }
                Text(arrivalText(state.etaSeconds), color = c.muted, fontSize = 12.sp)
                (state.route?.destinationName ?: state.destination?.name)?.let { name ->
                    Text(name, color = c.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.width(12.dp))
            Spacer(Modifier.size(48.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchSheet(
    state: PhoneUiState,
    onClose: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onSelectPlace: (SearchResult) -> Unit,
    onToggleSaved: (SearchResult) -> Unit
) {
    val c = LocalPalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = sheetState,
        containerColor = c.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 14.dp)
        ) {
            val clearIcon: (@Composable () -> Unit)? = if (state.searchQuery.isNotEmpty()) {
                {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "Clear text",
                        tint = c.muted,
                        modifier = Modifier.clickable { onQueryChange("") }
                    )
                }
            } else {
                null
            }
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = onQueryChange,
                modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                singleLine = true,
                placeholder = { Text("Search places, address or lat,lon") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = c.muted) },
                trailingIcon = clearIcon,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                shape = RoundedCornerShape(28.dp)
            )
            if (state.isSearching) {
                CircularProgressIndicator(
                    modifier = Modifier.padding(top = 10.dp).size(18.dp),
                    strokeWidth = 2.dp,
                    color = c.accent
                )
            }
            state.searchError?.let {
                Text(it, color = c.red, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            }

            val savedIds = state.savedPlaces.map { it.id }.toSet()
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .padding(top = 8.dp)
            ) {
                if (state.searchQuery.isBlank()) {
                    if (state.savedPlaces.isNotEmpty()) {
                        item(key = "label-saved") { SectionLabel("SAVED") }
                        items(state.savedPlaces, key = { "saved-" + it.id }) { place ->
                            PlaceRow(place, saved = true, onClick = { onSelectPlace(place) }, onToggleSaved = { onToggleSaved(place) })
                        }
                    }
                    if (state.recentPlaces.isNotEmpty()) {
                        item(key = "label-recent") { SectionLabel("RECENT") }
                        items(state.recentPlaces, key = { "recent-" + it.id }) { place ->
                            PlaceRow(place, saved = place.id in savedIds, onClick = { onSelectPlace(place) }, onToggleSaved = { onToggleSaved(place) })
                        }
                    }
                    if (state.savedPlaces.isEmpty() && state.recentPlaces.isEmpty()) {
                        item(key = "empty-hint") {
                            Text(
                                "Search for a place by name, address or pasted latitude,longitude (for example 17.3616, 78.4747). Long press the map to name a point and save it in Recent and Saved. Use the 🔗 button to turn a Google Maps link into coordinates. Results come from OpenStreetMap and are cached on this phone.",
                                color = c.muted,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(vertical = 14.dp)
                            )
                        }
                    }
                } else {
                    if (state.searchResults.isNotEmpty()) {
                        item(key = "label-results") { SectionLabel("SUGGESTIONS") }
                        items(state.searchResults, key = { "result-" + it.id }) { place ->
                            PlaceRow(place, saved = place.id in savedIds, onClick = { onSelectPlace(place) }, onToggleSaved = { onToggleSaved(place) })
                        }
                    } else if (state.searchQuery.trim().length < 2 && state.searchError == null) {
                        item(key = "type-more") {
                            Text(
                                "Type at least 2 characters to see suggestions.",
                                color = c.muted,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(vertical = 14.dp)
                            )
                        }
                    } else if (!state.isSearching && state.searchError == null && state.searchQuery.trim().length >= 2) {
                        item(key = "no-results") {
                            Text(
                                "No places found. Try a different name.",
                                color = c.muted,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(vertical = 14.dp)
                            )
                        }
                    }
                }
            }
            Text(
                "Map data © OpenStreetMap contributors · Suggestions by Photon (OpenStreetMap data). Press Search on the keyboard for a wider search. Results are cached.",
                color = c.muted,
                fontSize = 10.sp,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    val c = LocalPalette.current
    Text(
        text,
        color = c.muted,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
    )
}

@Composable
private fun PlaceRow(
    place: SearchResult,
    saved: Boolean,
    onClick: () -> Unit,
    onToggleSaved: () -> Unit
) {
    val c = LocalPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.Place, contentDescription = null, tint = c.muted, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            // A named map pin shows its coordinates first, with the given name below them.
            val isPin = place.id.startsWith("pin:")
            val title = if (isPin) place.displayName else place.name
            val subtitle = if (isPin) place.name else place.displayName
            Text(title, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank() && subtitle != title) {
                Text(subtitle, color = c.muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        TextButton(onClick = onToggleSaved, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)) {
            Text(if (saved) "★" else "☆", color = c.amber, fontSize = 24.sp)
        }
    }
}

@Composable
private fun PinNameDialog(
    state: PhoneUiState,
    onNameChange: (String) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit
) {
    val c = LocalPalette.current
    val point = state.pinPoint ?: return
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        titleContentColor = c.text,
        textContentColor = c.text,
        title = { Text("Name this place") },
        text = {
            Column {
                Text(
                    "Latitude, longitude: ${GoogleMapsLink.format(point)}",
                    color = c.muted,
                    fontSize = 13.sp
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = state.pinName,
                    onValueChange = onNameChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("For example: Home, Gym, Friend's house") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onSave() }),
                    shape = RoundedCornerShape(14.dp)
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "The point is saved in Recent and Saved. The name shows below its coordinates.",
                    color = c.muted,
                    fontSize = 12.sp
                )
            }
        },
        confirmButton = {
            Button(onClick = onSave) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun LinkConverterDialog(
    state: PhoneUiState,
    onInputChange: (String) -> Unit,
    onClose: () -> Unit
) {
    val c = LocalPalette.current
    val clipboard = LocalClipboardManager.current
    var copied by remember(state.linkCoords) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = c.surface,
        titleContentColor = c.text,
        textContentColor = c.text,
        title = { Text("Google Maps link to coordinates") },
        text = {
            Column {
                Text(
                    "Paste a Google Maps link. The latitude and longitude appear below. Tap them to copy, then paste them in Search.",
                    color = c.muted,
                    fontSize = 13.sp
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = state.linkInput,
                    onValueChange = onInputChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = false,
                    maxLines = 4,
                    placeholder = { Text("https://maps.app.goo.gl/...") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    shape = RoundedCornerShape(14.dp)
                )
                if (state.linkBusy) {
                    Row(
                        modifier = Modifier.padding(top = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = c.accent)
                        Spacer(Modifier.width(8.dp))
                        Text("Reading link...", color = c.text, fontSize = 13.sp)
                    }
                }
                state.linkError?.let {
                    Text(it, color = c.red, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                }
                state.linkCoords?.let { coords ->
                    Spacer(Modifier.height(12.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(c.surfaceHigh)
                            .border(1.dp, c.accent.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                            .clickable(onClickLabel = "Copy coordinates") {
                                clipboard.setText(AnnotatedString(coords))
                                copied = true
                            }
                            .padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            coords,
                            color = c.text,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (copied) "Copied. Paste it in the search bar." else "Tap to copy",
                            color = if (copied) c.green else c.accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) { Text("Close") }
        }
    )
}

@Composable
private fun PermissionDialog(
    permanentlyDenied: Boolean,
    onAllow: () -> Unit,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val c = LocalPalette.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        titleContentColor = c.text,
        textContentColor = c.text,
        title = { Text(if (permanentlyDenied) "Location is off" else "Use your location?") },
        text = {
            Text(
                if (permanentlyDenied) {
                    "Location permission is blocked. Open Android Settings for Watch Maps, allow Location, then come back. You can keep using the map and search without it."
                } else {
                    "Watch Maps uses your location only while this screen is open. It shows where you are and plans car, bike and walking routes. You can still search and pan the map if you say no."
                }
            )
        },
        confirmButton = {
            if (permanentlyDenied) {
                Button(onClick = onOpenSettings) { Text("Open settings") }
            } else {
                Button(onClick = onAllow) { Text("Allow") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Not now") }
        }
    )
}
