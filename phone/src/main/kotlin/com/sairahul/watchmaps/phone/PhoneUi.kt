package com.sairahul.watchmaps.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sairahul.watchmaps.shared.LatLon
import com.sairahul.watchmaps.shared.formatDistance
import com.sairahul.watchmaps.shared.formatDuration
import kotlinx.coroutines.delay

private object UiColors {
    val Bg = Color(0xFF0B1220)
    val Surface = Color(0xFF111A2B)
    val SurfaceHigh = Color(0xFF1B2A44)
    val Text = Color(0xFFE8F0FA)
    val Muted = Color(0xFF9FB0C7)
    val Accent = Color(0xFF4FC3F7)
    val AccentDark = Color(0xFF00202E)
    val Green = Color(0xFF34D399)
    val Amber = Color(0xFFFBBF24)
    val Red = Color(0xFFFF8A80)
    val RedBg = Color(0xFF3A1D24)
}

private val WatchMapsColors = darkColorScheme(
    primary = UiColors.Accent,
    onPrimary = UiColors.AccentDark,
    background = UiColors.Bg,
    onBackground = UiColors.Text,
    surface = UiColors.Surface,
    onSurface = UiColors.Text,
    surfaceVariant = UiColors.SurfaceHigh,
    onSurfaceVariant = UiColors.Text,
    error = UiColors.Red
)

@Composable
fun WatchMapsTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = WatchMapsColors, content = content)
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
    onUserPanned: (LatLon, Double) -> Unit,
    onUserZoomed: (LatLon, Double) -> Unit,
    onStartNavigation: () -> Unit,
    onStopNavigation: () -> Unit,
    onRetryRoute: (LatLon?) -> Unit,
    onClearMessage: () -> Unit,
    onPermissionAllow: () -> Unit,
    onPermissionDismiss: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val uriHandler = LocalUriHandler.current
    // Origin for a route when there is no GPS fix yet: wherever the user left the map.
    var mapCenter by remember { mutableStateOf(LatLon(20.0, 0.0)) }

    Box(Modifier.fillMaxSize().background(UiColors.Bg)) {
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
            modifier = Modifier.fillMaxSize()
        )

        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            ConnectionPill(connected = state.watchConnected, watchName = state.watchName)
            if (!state.networkAvailable) {
                Banner("No internet. Showing cached map tiles. Search and new routes need a connection.", UiColors.Amber)
            }
            state.message?.let { Banner(it, UiColors.Accent) }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (state.hasRoutePanel) {
                RoutePanel(
                    state = state,
                    onStart = onStartNavigation,
                    onStop = onStopNavigation,
                    onRetry = { onRetryRoute(mapCenter) }
                )
                Spacer(Modifier.height(8.dp))
            }
            Text(
                text = "© OpenStreetMap contributors",
                color = UiColors.Text,
                fontSize = 10.sp,
                modifier = Modifier
                    .background(Color(0xCC0B1220), RoundedCornerShape(50))
                    .clickable { runCatching { uriHandler.openUri(Net.MAP_COPYRIGHT_URL) } }
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onOpenSearch,
                    modifier = Modifier.height(56.dp),
                    shape = RoundedCornerShape(28.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = UiColors.SurfaceHigh, contentColor = UiColors.Text),
                    contentPadding = PaddingValues(horizontal = 22.dp)
                ) {
                    Icon(Icons.Default.Search, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Search", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
                Button(
                    onClick = onMyLocation,
                    modifier = Modifier.size(56.dp),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = UiColors.SurfaceHigh, contentColor = UiColors.Accent),
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Icon(Icons.Default.LocationOn, contentDescription = "My location", modifier = Modifier.size(28.dp))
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
}

@Composable
private fun ConnectionPill(connected: Boolean, watchName: String?) {
    val dot = if (connected) UiColors.Green else UiColors.Amber
    val text = if (connected) {
        "Watch connected" + (watchName?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
    } else {
        "Watch not connected"
    }
    Row(
        modifier = Modifier
            .background(Color(0xDD0B1220), RoundedCornerShape(50))
            .border(1.dp, dot.copy(alpha = 0.45f), RoundedCornerShape(50))
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(8.dp).background(dot, CircleShape))
        Spacer(Modifier.width(7.dp))
        Text(text, color = UiColors.Text, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun Banner(text: String, color: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .background(Color(0xEE111A2B), RoundedCornerShape(12.dp))
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(text, color = color, fontSize = 12.sp)
    }
}

@Composable
private fun RoutePanel(
    state: PhoneUiState,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onRetry: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xF2111A2B))
    ) {
        Column(Modifier.padding(14.dp)) {
            when (state.status) {
                NavStatus.PREVIEW -> {
                    Text(
                        text = state.destination?.name ?: state.route?.destinationName ?: "Destination",
                        color = UiColors.Text,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(5.dp))
                    when {
                        state.routingInProgress -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = UiColors.Accent)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    if (state.userLocation == null) "Getting your location..." else "Finding a walking route...",
                                    color = UiColors.Text,
                                    fontSize = 13.sp
                                )
                            }
                        }
                        state.route != null -> {
                            val route = state.route
                            Text(
                                "${formatDistance(route.distanceMeters)}  ·  ${formatDuration(route.durationSeconds)}",
                                color = UiColors.Text,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text("Walk · normal time estimate, not live traffic", color = UiColors.Muted, fontSize = 11.sp)
                            if (state.userLocation == null) {
                                Text(
                                    "Waiting for a GPS fix before you can start.",
                                    color = UiColors.Amber,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = onStart,
                                    enabled = state.userLocation != null,
                                    modifier = Modifier.weight(1f).height(46.dp),
                                    shape = RoundedCornerShape(23.dp)
                                ) { Text("Start") }
                                OutlinedButton(
                                    onClick = onStop,
                                    modifier = Modifier.weight(1f).height(46.dp),
                                    shape = RoundedCornerShape(23.dp)
                                ) { Text("Cancel") }
                            }
                        }
                        state.routingError != null -> {
                            Text(state.routingError, color = UiColors.Red, fontSize = 13.sp)
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = onRetry,
                                    modifier = Modifier.weight(1f).height(46.dp),
                                    shape = RoundedCornerShape(23.dp)
                                ) { Text("Retry") }
                                OutlinedButton(
                                    onClick = onStop,
                                    modifier = Modifier.weight(1f).height(46.dp),
                                    shape = RoundedCornerShape(23.dp)
                                ) { Text("Cancel") }
                            }
                        }
                    }
                }
                NavStatus.NAVIGATING -> {
                    Text(
                        text = state.nextTurnText ?: "Follow the route",
                        color = UiColors.Text,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    state.nextTurnDistanceMeters?.let {
                        Text("in ${formatDistance(it)}", color = UiColors.Accent, fontSize = 13.sp)
                    }
                    Spacer(Modifier.height(5.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(formatDistance(state.distanceRemainingMeters ?: 0.0), color = UiColors.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text("  ·  ${formatDuration(state.etaSeconds ?: 0.0)} left", color = UiColors.Text, fontSize = 15.sp)
                    }
                    state.destination?.let {
                        Text("to ${it.name}", color = UiColors.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (state.offRoute || state.rerouting) {
                        Text(
                            if (state.rerouting) "Off route. Re-routing..." else "Off route. Trying again shortly...",
                            color = UiColors.Amber,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 3.dp)
                        )
                    }
                    Text("Normal walking estimate, not live traffic", color = UiColors.Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 2.dp))
                    Button(
                        onClick = onStop,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(44.dp),
                        shape = RoundedCornerShape(22.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = UiColors.RedBg, contentColor = Color(0xFFFFB4AB))
                    ) { Text("Stop navigation") }
                }
                NavStatus.ARRIVED -> {
                    Text("Arrived", color = UiColors.Green, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(
                        state.destination?.name ?: state.route?.destinationName ?: "Destination",
                        color = UiColors.Text,
                        fontSize = 14.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text("You reached the destination.", color = UiColors.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                    Button(
                        onClick = onStop,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(44.dp),
                        shape = RoundedCornerShape(22.dp)
                    ) { Text("Done") }
                }
                NavStatus.IDLE -> Unit
            }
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
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = sheetState,
        containerColor = UiColors.Surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = onQueryChange,
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    placeholder = { Text("Place or address") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                    shape = RoundedCornerShape(14.dp)
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = onSubmit,
                    enabled = state.searchQuery.trim().length >= 2 && !state.isSearching,
                    modifier = Modifier.height(56.dp),
                    shape = RoundedCornerShape(16.dp)
                ) { Text("Search") }
            }
            if (state.isSearching) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), color = UiColors.Accent)
            }
            state.searchError?.let {
                Text(it, color = UiColors.Red, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            }

            val savedIds = state.savedPlaces.map { it.id }.toSet()
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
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
                                "Search for a place by name. Suggestions appear as you type. Results come from OpenStreetMap and are cached on this phone.",
                                color = UiColors.Muted,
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
                                color = UiColors.Muted,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(vertical = 14.dp)
                            )
                        }
                    } else if (!state.isSearching && state.searchError == null && state.searchQuery.trim().length >= 2) {
                        item(key = "no-results") {
                            Text(
                                "No places found. Try a different name.",
                                color = UiColors.Muted,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(vertical = 14.dp)
                            )
                        }
                    }
                }
            }
            Text(
                "Places from OpenStreetMap Nominatim. Suggestions update as you type. One request at a time. Results are cached.",
                color = UiColors.Muted,
                fontSize = 10.sp,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        color = UiColors.Muted,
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(place.name, color = UiColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (place.displayName.isNotBlank() && place.displayName != place.name) {
                Text(place.displayName, color = UiColors.Muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        TextButton(onClick = onToggleSaved, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)) {
            Text(if (saved) "★" else "☆", color = UiColors.Amber, fontSize = 24.sp)
        }
    }
}

@Composable
private fun PermissionDialog(
    permanentlyDenied: Boolean,
    onAllow: () -> Unit,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = UiColors.Surface,
        titleContentColor = UiColors.Text,
        textContentColor = UiColors.Text,
        title = { Text(if (permanentlyDenied) "Location is off" else "Use your location?") },
        text = {
            Text(
                if (permanentlyDenied) {
                    "Location permission is blocked. Open Android Settings for Watch Maps, allow Location, then come back. You can keep using the map and search without it."
                } else {
                    "Watch Maps uses your location only while this screen is open. It shows where you are and plans walking routes. You can still search and pan the map if you say no."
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
