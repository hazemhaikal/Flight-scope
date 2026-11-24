package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.GpsOff
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.SatelliteAlt
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.map.OfflineMapCacheManager
import com.example.domain.model.GeoBounds
import com.example.domain.model.GpxTrackKind
import com.example.domain.model.MapDownloadState
import com.example.domain.model.MapLayerType
import com.example.domain.model.OfflineMapRegion
import com.example.ui.FlightScopeUiState
import com.example.ui.components.FlightTimelineDeck
import com.example.ui.components.GeographicMapView
import com.example.ui.components.formatLatLonCompact
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.AvionicsGreen
import com.example.ui.theme.AvionicsSlate
import com.example.ui.theme.BanditCrimson
import com.example.ui.theme.HudCyan
import com.example.ui.theme.HudPanelElevated
import com.example.ui.theme.HudPanelSurface
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.RadarGridLine
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WingmanViolet
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun MapScreen(
    uiState: FlightScopeUiState,
    cacheManager: OfflineMapCacheManager,
    onSelectMapLayer: (MapLayerType) -> Unit,
    onToggleFollowCursor: () -> Unit,
    onToggleForceOffline: () -> Unit,
    onViewportChanged: (Double, Double, Double, Float, Double, GeoBounds?) -> Unit,
    onDownloadCorridor: () -> Unit,
    onDeleteRegion: (String) -> Unit,
    onClearDownloadState: () -> Unit,
    onSelectAircraft: (String) -> Unit,
    onSelectGpxTrack: (Int) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeek: (Double) -> Unit,
    onRewind10s: () -> Unit,
    onForward10s: () -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onOpen3DScope: () -> Unit,
    onRequestImportAcmi: () -> Unit,
    onRequestImportGpx: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!uiState.hasActiveRecording) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(ObsidianBg)
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                color = HudPanelSurface,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .widthIn(max = 420.dp)
                    .fillMaxWidth()
                    .border(1.dp, RadarGridLine, RoundedCornerShape(16.dp))
                    .testTag("map_empty_state")
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Map,
                        contentDescription = null,
                        tint = HudCyan,
                        modifier = Modifier.size(36.dp)
                    )
                    Text(
                        text = "No flight recordings imported yet.",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "Import an ACMI or GPX recording from storage to visualize tracks, routes, waypoints, and offline map tiles.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = onRequestImportAcmi,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = HudCyan,
                            contentColor = ObsidianBg
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("map_import_acmi_button")
                    ) {
                        Icon(Icons.Default.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Import ACMI File")
                    }
                    Button(
                        onClick = onRequestImportGpx,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AvionicsGreen.copy(alpha = 0.18f),
                            contentColor = AvionicsGreen
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .border(1.dp, AvionicsGreen.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                            .testTag("map_import_gpx_button")
                    ) {
                        Icon(Icons.Default.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Import GPX")
                    }
                }
            }
        }
        return
    }

    var showOfflineDialog by remember { mutableStateOf(false) }
    var fitBoundsNonce by remember { mutableIntStateOf(0) }
    var zoomInNonce by remember { mutableIntStateOf(0) }
    var zoomOutNonce by remember { mutableIntStateOf(0) }
    var resetNorthNonce by remember { mutableIntStateOf(0) }

    val activeFlight = uiState.activeFlight
    val displayedGpx = uiState.displayedGpx
    val playback = uiState.playback
    val layer = uiState.selectedMapLayer
    val status = uiState.mapViewportStatus

    val headerTitle = activeFlight?.title ?: uiState.activeStandaloneGpx?.title ?: "Geographic Map"

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg)
    ) {
        val isWide = maxWidth >= 720.dp
        val isShortPortrait = !isWide && maxHeight < 600.dp

        val mainColumnModifier = if (isWide) {
            Modifier.fillMaxSize().padding(12.dp)
        } else if (isShortPortrait) {
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp)
        } else {
            Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)
        }

        if (isWide) {
            Row(
                modifier = mainColumnModifier,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1.45f).fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MapTopControlsBar(
                        title = headerTitle,
                        selectedLayer = layer,
                        isOfflineEffective = status.isOfflineEffective,
                        onSelectLayer = onSelectMapLayer,
                        onToggleOfflineMode = onToggleForceOffline,
                        onOpenCacheDialog = { showOfflineDialog = true },
                        onOpen3DScope = onOpen3DScope
                    )
                    MapViewportCard(
                        uiState = uiState,
                        cacheManager = cacheManager,
                        fitBoundsNonce = fitBoundsNonce,
                        zoomInNonce = zoomInNonce,
                        zoomOutNonce = zoomOutNonce,
                        resetNorthNonce = resetNorthNonce,
                        onSelectMapLayer = onSelectMapLayer,
                        onFitBounds = { fitBoundsNonce++ },
                        onZoomIn = { zoomInNonce++ },
                        onZoomOut = { zoomOutNonce++ },
                        onResetNorth = { resetNorthNonce++ },
                        onToggleFollowCursor = onToggleFollowCursor,
                        onViewportChanged = onViewportChanged,
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    )
                }
                Column(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MapSelectorsAndTelemetry(
                        uiState = uiState,
                        onSelectAircraft = onSelectAircraft,
                        onSelectGpxTrack = onSelectGpxTrack
                    )
                    Spacer(Modifier.weight(1f))
                    FlightTimelineDeck(
                        currentTimeSeconds = playback.currentTimeSeconds,
                        durationSeconds = uiState.activeDurationSeconds,
                        isPlaying = playback.isPlaying,
                        speedMultiplier = playback.speedMultiplier,
                        events = activeFlight?.events.orEmpty(),
                        onTogglePlayPause = onTogglePlayPause,
                        onSeek = onSeek,
                        onRewind10s = onRewind10s,
                        onForward10s = onForward10s,
                        onJumpToStart = { onSeek(0.0) },
                        onSelectSpeed = onSelectSpeed
                    )
                }
            }
        } else {
            Column(
                modifier = mainColumnModifier,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MapTopControlsBar(
                    title = headerTitle,
                    selectedLayer = layer,
                    isOfflineEffective = status.isOfflineEffective,
                    onSelectLayer = onSelectMapLayer,
                    onToggleOfflineMode = onToggleForceOffline,
                    onOpenCacheDialog = { showOfflineDialog = true },
                    onOpen3DScope = onOpen3DScope
                )
                MapSelectorsRow(
                    uiState = uiState,
                    onSelectAircraft = onSelectAircraft,
                    onSelectGpxTrack = onSelectGpxTrack
                )
                val mapModifier = if (isShortPortrait) {
                    Modifier.height(275.dp).fillMaxWidth()
                } else {
                    Modifier.weight(1f).fillMaxWidth()
                }
                MapViewportCard(
                    uiState = uiState,
                    cacheManager = cacheManager,
                    fitBoundsNonce = fitBoundsNonce,
                    zoomInNonce = zoomInNonce,
                    zoomOutNonce = zoomOutNonce,
                    resetNorthNonce = resetNorthNonce,
                    onSelectMapLayer = onSelectMapLayer,
                    onFitBounds = { fitBoundsNonce++ },
                    onZoomIn = { zoomInNonce++ },
                    onZoomOut = { zoomOutNonce++ },
                    onResetNorth = { resetNorthNonce++ },
                    onToggleFollowCursor = onToggleFollowCursor,
                    onViewportChanged = onViewportChanged,
                    modifier = mapModifier
                )
                MapTelemetryStrip(uiState = uiState)
                FlightTimelineDeck(
                    currentTimeSeconds = playback.currentTimeSeconds,
                    durationSeconds = uiState.activeDurationSeconds,
                    isPlaying = playback.isPlaying,
                    speedMultiplier = playback.speedMultiplier,
                    events = activeFlight?.events.orEmpty(),
                    onTogglePlayPause = onTogglePlayPause,
                    onSeek = onSeek,
                    onRewind10s = onRewind10s,
                    onForward10s = onForward10s,
                    onJumpToStart = { onSeek(0.0) },
                    onSelectSpeed = onSelectSpeed
                )
            }
        }
    }

    if (showOfflineDialog) {
        OfflineMapCacheDialog(
            uiState = uiState,
            onToggleForceOffline = onToggleForceOffline,
            onDownloadCorridor = onDownloadCorridor,
            onDeleteRegion = onDeleteRegion,
            onClearDownloadState = onClearDownloadState,
            onDismiss = { showOfflineDialog = false }
        )
    }
}

@Composable
private fun MapTopControlsBar(
    title: String,
    selectedLayer: MapLayerType,
    isOfflineEffective: Boolean,
    onSelectLayer: (MapLayerType) -> Unit,
    onToggleOfflineMode: () -> Unit,
    onOpenCacheDialog: () -> Unit,
    onOpen3DScope: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Surface(
            color = HudPanelSurface,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, RadarGridLine, RoundedCornerShape(14.dp))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = selectedLayer.attribution,
                        style = MaterialTheme.typography.labelSmall,
                        color = HudCyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("map_attribution_bar")
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onToggleOfflineMode,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("map_offline_toggle_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.CloudOff,
                            contentDescription = "Toggle offline map mode",
                            tint = if (isOfflineEffective) AmberCaution else TextSecondary
                        )
                    }
                    IconButton(
                        onClick = onOpenCacheDialog,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("map_offline_cache_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.CloudDownload,
                            contentDescription = "Offline map cache and downloads",
                            tint = HudCyan
                        )
                    }
                    IconButton(
                        onClick = onOpen3DScope,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("map_open_3d_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Public,
                            contentDescription = "Switch to 3D Scope view",
                            tint = AvionicsGreen
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MapLayerType.entries.forEach { layer ->
                val selected = layer == selectedLayer
                val accent = when (layer) {
                    MapLayerType.STANDARD -> HudCyan
                    MapLayerType.SATELLITE -> AvionicsGreen
                    MapLayerType.TOPOGRAPHICAL -> WingmanViolet
                    MapLayerType.ELEVATION -> AmberCaution
                }
                val icon = when (layer) {
                    MapLayerType.SATELLITE -> Icons.Default.SatelliteAlt
                    MapLayerType.TOPOGRAPHICAL -> Icons.Default.Terrain
                    else -> Icons.Default.Layers
                }
                FilterChip(
                    selected = selected,
                    onClick = { onSelectLayer(layer) },
                    leadingIcon = {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp)
                        )
                    },
                    label = {
                        Text(layer.label, style = MaterialTheme.typography.labelSmall)
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = AvionicsSlate,
                        labelColor = TextSecondary,
                        iconColor = TextSecondary,
                        selectedContainerColor = accent.copy(alpha = 0.20f),
                        selectedLabelColor = accent,
                        selectedLeadingIconColor = accent
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = selected,
                        borderColor = RadarGridLine,
                        selectedBorderColor = accent
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("map_layer_${layer.name.lowercase()}")
                )
            }
        }
    }
}

@Composable
private fun MapSelectorsRow(
    uiState: FlightScopeUiState,
    onSelectAircraft: (String) -> Unit,
    onSelectGpxTrack: (Int) -> Unit
) {
    val acTracks = uiState.activeFlight?.tracks.orEmpty()
    val gpxTracks = uiState.activeTargetGpx?.tracks.orEmpty()
    if (acTracks.size <= 1 && gpxTracks.size <= 1) return

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (acTracks.size > 1) {
            acTracks.forEach { track ->
                val selected = track.id == uiState.selectedAircraft?.id
                val color = track.colorRole.color
                FilterChip(
                    selected = selected,
                    onClick = { onSelectAircraft(track.id) },
                    label = { Text(track.callsign, style = MaterialTheme.typography.labelSmall) },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = AvionicsSlate,
                        labelColor = TextSecondary,
                        selectedContainerColor = color.copy(alpha = 0.2f),
                        selectedLabelColor = color
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("map_aircraft_chip_${track.callsign}")
                )
            }
        }
        if (gpxTracks.size > 1) {
            gpxTracks.forEachIndexed { idx, track ->
                val selected = idx == uiState.selectedGpxTrackIndex.coerceIn(0, gpxTracks.lastIndex)
                val accent = if (track.kind == GpxTrackKind.ROUTE) HudCyan else AvionicsGreen
                FilterChip(
                    selected = selected,
                    onClick = { onSelectGpxTrack(idx) },
                    label = {
                        Text(
                            "${track.kind.label}: ${track.name}",
                            style = MaterialTheme.typography.labelSmall
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = AvionicsSlate,
                        labelColor = TextSecondary,
                        selectedContainerColor = accent.copy(alpha = 0.2f),
                        selectedLabelColor = accent
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("map_gpx_track_chip_$idx")
                )
            }
        }
    }
}

@Composable
private fun MapSelectorsAndTelemetry(
    uiState: FlightScopeUiState,
    onSelectAircraft: (String) -> Unit,
    onSelectGpxTrack: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MapSelectorsRow(
            uiState = uiState,
            onSelectAircraft = onSelectAircraft,
            onSelectGpxTrack = onSelectGpxTrack
        )
        MapTelemetryStrip(uiState = uiState)
    }
}

@Composable
private fun MapViewportCard(
    uiState: FlightScopeUiState,
    cacheManager: OfflineMapCacheManager,
    fitBoundsNonce: Int,
    zoomInNonce: Int,
    zoomOutNonce: Int,
    resetNorthNonce: Int,
    onSelectMapLayer: (MapLayerType) -> Unit,
    onFitBounds: () -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onResetNorth: () -> Unit,
    onToggleFollowCursor: () -> Unit,
    onViewportChanged: (Double, Double, Double, Float, Double, GeoBounds?) -> Unit,
    modifier: Modifier = Modifier
) {
    val status = uiState.mapViewportStatus
    val selectedAircraftId = uiState.selectedAircraft?.id.orEmpty()

    Surface(
        shape = RoundedCornerShape(18.dp),
        modifier = modifier.border(1.dp, RadarGridLine, RoundedCornerShape(18.dp))
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            GeographicMapView(
                recording = uiState.activeFlight,
                gpxRecording = uiState.displayedGpx,
                gpxCurrentPoint = uiState.currentGpxPoint,
                selectedGpxTrackIndex = uiState.selectedGpxTrackIndex,
                selectedAircraftId = selectedAircraftId,
                currentTimeSeconds = uiState.playback.currentTimeSeconds,
                layer = uiState.selectedMapLayer,
                isOfflineEffective = status.isOfflineEffective,
                followCursor = uiState.mapFollowCursor,
                cacheManager = cacheManager,
                fitBoundsNonce = fitBoundsNonce,
                zoomInNonce = zoomInNonce,
                zoomOutNonce = zoomOutNonce,
                resetNorthNonce = resetNorthNonce,
                onViewportChanged = onViewportChanged,
                onUserPanMap = {
                    if (uiState.mapFollowCursor) {
                        onToggleFollowCursor()
                    }
                }
            )

            // Top-left overlay stack: instant Satellite <-> Topographical map toggle + offline banner
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.Start
            ) {
                SatelliteTopoToggleControl(
                    selectedLayer = uiState.selectedMapLayer,
                    onSelectLayer = onSelectMapLayer
                )

                // Offline tile status banner (clearly shows when map tiles are unavailable offline)
                when {
                    status.isMapDataUnavailableOffline -> {
                        Surface(
                            color = ObsidianBg.copy(alpha = 0.88f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .border(1.dp, AmberCaution.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                                .testTag("map_offline_banner")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = AmberCaution,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "OFFLINE — MAP DATA UNAVAILABLE (tracks still active)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AmberCaution
                                )
                            }
                        }
                    }
                    status.isPartialOfflineCache -> {
                        Surface(
                            color = ObsidianBg.copy(alpha = 0.86f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .border(1.dp, HudCyan.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                                .testTag("map_offline_banner")
                        ) {
                            Text(
                                text = "OFFLINE PARTIAL CACHE (${status.cachedTilesInViewport}/${status.expectedTilesInViewport} tiles)",
                                style = MaterialTheme.typography.labelSmall,
                                color = HudCyan,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                    status.isOfflineEffective && status.isFullyCachedOffline -> {
                        Surface(
                            color = ObsidianBg.copy(alpha = 0.86f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .border(1.dp, AvionicsGreen.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                                .testTag("map_offline_banner")
                        ) {
                            Text(
                                text = "OFFLINE READY (${status.cachedTilesInViewport} local tiles)",
                                style = MaterialTheme.typography.labelSmall,
                                color = AvionicsGreen,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            // Elevation ramp legend when Elevation visualization layer is active
            if (uiState.selectedMapLayer == MapLayerType.ELEVATION) {
                ElevationLegendOverlay(
                    uiState = uiState,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 10.dp, bottom = 38.dp)
                )
            }

            // Floating map interaction controls (zoom, fit, follow cursor, reset north)
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.End
            ) {
                MapControlFab(
                    icon = Icons.Default.Add,
                    description = "Zoom in map",
                    tint = TextPrimary,
                    onClick = onZoomIn,
                    testTag = "map_zoom_in_button"
                )
                MapControlFab(
                    icon = Icons.Default.Remove,
                    description = "Zoom out map",
                    tint = TextPrimary,
                    onClick = onZoomOut,
                    testTag = "map_zoom_out_button"
                )
                MapControlFab(
                    icon = Icons.Default.CenterFocusStrong,
                    description = "Fit active tracks on map",
                    tint = HudCyan,
                    onClick = onFitBounds,
                    testTag = "map_fit_bounds_button"
                )
                MapControlFab(
                    icon = if (uiState.mapFollowCursor) Icons.Default.GpsFixed else Icons.Default.GpsOff,
                    description = "Toggle follow playback cursor",
                    tint = if (uiState.mapFollowCursor) AvionicsGreen else TextSecondary,
                    onClick = onToggleFollowCursor,
                    testTag = "map_follow_cursor_button"
                )
                MapControlFab(
                    icon = Icons.Default.Explore,
                    description = "Reset map rotation north-up",
                    tint = AmberCaution,
                    onClick = onResetNorth,
                    testTag = "map_reset_north_button"
                )
            }
        }
    }
}

@Composable
private fun MapControlFab(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    tint: Color,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        onClick = onClick,
        color = HudPanelSurface.copy(alpha = 0.90f),
        shape = CircleShape,
        modifier = Modifier
            .size(48.dp)
            .border(1.dp, RadarGridLine, CircleShape)
            .testTag(testTag)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = description,
                tint = tint,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/**
 * Floating segmented toggle directly on the osmdroid map for switching instantaneously
 * between Satellite imagery and Topographical contour layers during flight playback.
 */
@Composable
private fun SatelliteTopoToggleControl(
    selectedLayer: MapLayerType,
    onSelectLayer: (MapLayerType) -> Unit,
    modifier: Modifier = Modifier
) {
    val isSatellite = selectedLayer == MapLayerType.SATELLITE
    val isTopo = selectedLayer == MapLayerType.TOPOGRAPHICAL

    Surface(
        color = HudPanelSurface.copy(alpha = 0.92f),
        shape = RoundedCornerShape(24.dp),
        modifier = modifier
            .border(1.dp, RadarGridLine, RoundedCornerShape(24.dp))
            .testTag("map_sat_topo_toggle")
    ) {
        Row(
            modifier = Modifier.padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                onClick = { onSelectLayer(MapLayerType.SATELLITE) },
                color = if (isSatellite) AvionicsGreen.copy(alpha = 0.22f) else Color.Transparent,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .then(
                        if (isSatellite) {
                            Modifier.border(1.dp, AvionicsGreen, RoundedCornerShape(20.dp))
                        } else {
                            Modifier
                        }
                    )
                    .testTag("map_toggle_satellite")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.SatelliteAlt,
                        contentDescription = "Switch to Satellite view",
                        tint = if (isSatellite) AvionicsGreen else TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "SAT",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold
                        ),
                        color = if (isSatellite) AvionicsGreen else TextSecondary
                    )
                }
            }

            Surface(
                onClick = { onSelectLayer(MapLayerType.TOPOGRAPHICAL) },
                color = if (isTopo) WingmanViolet.copy(alpha = 0.24f) else Color.Transparent,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .then(
                        if (isTopo) {
                            Modifier.border(1.dp, WingmanViolet, RoundedCornerShape(20.dp))
                        } else {
                            Modifier
                        }
                    )
                    .testTag("map_toggle_topographical")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Terrain,
                        contentDescription = "Switch to Topographical view",
                        tint = if (isTopo) WingmanViolet else TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "TOPO",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold
                        ),
                        color = if (isTopo) WingmanViolet else TextSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun ElevationLegendOverlay(
    uiState: FlightScopeUiState,
    modifier: Modifier = Modifier
) {
    val activeFlight = uiState.activeFlight
    val displayedGpx = uiState.displayedGpx
    val (minEle, maxEle) = remember(activeFlight?.id, displayedGpx?.id) {
        var lo = Double.POSITIVE_INFINITY
        var hi = Double.NEGATIVE_INFINITY
        var found = false
        activeFlight?.tracks?.forEach { t ->
            t.samples.forEach { s ->
                val alt = s.altitudeMeters
                if (alt.isFinite()) {
                    if (alt < lo) lo = alt
                    if (alt > hi) hi = alt
                    found = true
                }
            }
        }
        displayedGpx?.tracks?.forEach { t ->
            t.points.forEach { p ->
                val ele = p.elevationMeters
                if (ele != null && ele.isFinite()) {
                    if (ele < lo) lo = ele
                    if (ele > hi) hi = ele
                    found = true
                }
            }
        }
        if (found) lo to hi else null to null
    }

    Surface(
        color = ObsidianBg.copy(alpha = 0.88f),
        shape = RoundedCornerShape(10.dp),
        modifier = modifier
            .border(1.dp, RadarGridLine, RoundedCornerShape(10.dp))
            .testTag("map_elevation_legend")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (minEle != null && maxEle != null) {
                Text(
                    text = String.format(
                        Locale.US,
                        "ELEVATION: %.0fm – %.0fm MSL",
                        minEle,
                        maxEle
                    ),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = TextPrimary
                )
                Box(
                    modifier = Modifier
                        .width(160.dp)
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(HudCyan, AvionicsGreen, AmberCaution, BanditCrimson)
                            )
                        )
                )
            } else {
                Text(
                    text = "ELEVATION: No elevation data recorded",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
        }
    }
}

@Composable
private fun MapTelemetryStrip(
    uiState: FlightScopeUiState
) {
    val sample = uiState.currentTelemetry
    val gpxPoint = uiState.currentGpxPoint
    val status = uiState.mapViewportStatus

    val coordLabel: String
    val elevLabel: String

    when {
        sample != null -> {
            coordLabel = String.format(
                Locale.US,
                "%.5f°, %.5f°",
                sample.latitude,
                sample.longitude
            )
            elevLabel = String.format(
                Locale.US,
                "%.0f m (%,d ft)",
                sample.altitudeMeters,
                sample.altitudeFeet.roundToInt()
            )
        }
        gpxPoint != null -> {
            coordLabel = String.format(
                Locale.US,
                "%.5f°, %.5f°",
                gpxPoint.latitude,
                gpxPoint.longitude
            )
            elevLabel = gpxPoint.elevationMeters?.let { m ->
                String.format(Locale.US, "%.0f m (%,d ft)", m, (m * 3.28084).roundToInt())
            } ?: "No recorded elevation"
        }
        uiState.activeFlight != null -> {
            coordLabel = "${uiState.selectedAircraft?.callsign ?: "Unit"} inactive at cursor"
            elevLabel = "Not active in window"
        }
        else -> {
            coordLabel = formatLatLonCompact(status.centerLat, status.centerLon)
            elevLabel = "No cursor sample"
        }
    }

    val barMeters = (status.metersPerPixel * 120.0).coerceAtLeast(1.0)
    val scaleText = if (barMeters >= 1000.0) {
        String.format(Locale.US, "%.1f km/bar • Z%.1f • %.0f°", barMeters / 1000.0, status.zoomLevel, status.bearingDeg)
    } else {
        String.format(Locale.US, "%.0f m/bar • Z%.1f • %.0f°", barMeters, status.zoomLevel, status.bearingDeg)
    }

    Surface(
        color = HudPanelSurface,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, RadarGridLine, RoundedCornerShape(12.dp))
            .testTag("map_telemetry_strip")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "POS: $coordLabel",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Medium
                    ),
                    color = HudCyan,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "ELEV: $elevLabel",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Medium
                    ),
                    color = AvionicsGreen,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "SCALE: $scaleText",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = TextSecondary
                )
                Text(
                    text = if (status.isOfflineEffective) "OFFLINE" else "ONLINE",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (status.isOfflineEffective) AmberCaution else AvionicsGreen
                )
            }
        }
    }
}

@Composable
private fun OfflineMapCacheDialog(
    uiState: FlightScopeUiState,
    onToggleForceOffline: () -> Unit,
    onDownloadCorridor: () -> Unit,
    onDeleteRegion: (String) -> Unit,
    onClearDownloadState: () -> Unit,
    onDismiss: () -> Unit
) {
    val layer = uiState.selectedMapLayer
    val downloadState = uiState.mapDownloadState

    AlertDialog(
        onDismissRequest = {
            onClearDownloadState()
            onDismiss()
        },
        containerColor = HudPanelElevated,
        modifier = Modifier.testTag("offline_cache_dialog"),
        title = {
            Text(
                text = "Offline Maps & Tile Policy",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = ObsidianBg,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, RadarGridLine, RoundedCornerShape(10.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "${layer.label} Layer — ${layer.licenseName}",
                            style = MaterialTheme.typography.labelMedium,
                            color = HudCyan
                        )
                        Text(
                            text = layer.policyNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (layer.offlineDownloadAllowed) TextSecondary else AmberCaution
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Force Offline Mode", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                        Text("Block live tile downloads and test local cache only", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    }
                    Switch(
                        checked = uiState.mapForceOfflineMode,
                        onCheckedChange = { onToggleForceOffline() },
                        modifier = Modifier.testTag("force_offline_switch")
                    )
                }

                Button(
                    onClick = onDownloadCorridor,
                    enabled = layer.offlineDownloadAllowed && downloadState !is MapDownloadState.Downloading,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AvionicsGreen,
                        contentColor = ObsidianBg
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("map_download_corridor_button")
                ) {
                    Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        when {
                            layer.offlineDownloadAllowed -> "Download Active Corridor (${layer.label})"
                            layer == MapLayerType.STANDARD -> "Offline Download Disabled by OSM Policy"
                            else -> "Offline Download Disabled by ${layer.label} Policy"
                        }
                    )
                }

                when (downloadState) {
                    is MapDownloadState.Downloading -> {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Caching ${downloadState.completedTiles}/${downloadState.totalTiles} tiles...",
                                style = MaterialTheme.typography.labelSmall,
                                color = HudCyan
                            )
                            val frac = if (downloadState.totalTiles > 0) {
                                downloadState.completedTiles.toFloat() / downloadState.totalTiles.toFloat()
                            } else {
                                0f
                            }
                            LinearProgressIndicator(
                                progress = { frac },
                                modifier = Modifier.fillMaxWidth(),
                                color = HudCyan
                            )
                        }
                    }
                    is MapDownloadState.Completed -> {
                        Text(
                            text = "Cached ${downloadState.region.tileCount} tiles (${downloadState.region.sizeBytes / 1024} KB) offline.",
                            style = MaterialTheme.typography.labelSmall,
                            color = AvionicsGreen
                        )
                    }
                    is MapDownloadState.Failed -> {
                        Text(
                            text = downloadState.message,
                            style = MaterialTheme.typography.labelSmall,
                            color = AmberCaution
                        )
                    }
                    MapDownloadState.Idle -> Unit
                }

                Text(
                    text = "CACHED REGIONS (${uiState.offlineMapRegions.size})",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary
                )

                if (uiState.offlineMapRegions.isEmpty()) {
                    Text(
                        text = "No offline corridor tile packages cached yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                } else {
                    uiState.offlineMapRegions.forEach { region ->
                        OfflineRegionRow(
                            region = region,
                            onDelete = { onDeleteRegion(region.id) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onClearDownloadState()
                    onDismiss()
                },
                modifier = Modifier.testTag("offline_cache_close_button")
            ) {
                Text("CLOSE", color = HudCyan)
            }
        }
    )
}

@Composable
private fun OfflineRegionRow(
    region: OfflineMapRegion,
    onDelete: () -> Unit
) {
    Surface(
        color = ObsidianBg,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, RadarGridLine, RoundedCornerShape(10.dp))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${region.name} (${region.layerId})",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${region.tileCount} tiles • ${region.sizeBytes / 1024} KB • Z${region.minZoom}-${region.maxZoom}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("delete_region_${region.id}")
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "Delete cached region",
                    tint = BanditCrimson
                )
            }
        }
    }
}
