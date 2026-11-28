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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.VerticalAlignBottom
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.example.ui.ViewportFullscreenState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.map.OfflineMapCacheManager
import com.example.domain.model.AircraftShape
import com.example.domain.model.AircraftTrack
import com.example.domain.model.CameraPreset
import com.example.domain.model.GpxRecording
import com.example.domain.model.GpxTrackKind
import com.example.domain.model.MapLayerType
import com.example.domain.model.ViewportGestureMode
import com.example.engine.render3d.RendererDiagnosticsSnapshot
import com.example.ui.FlightScopeUiState
import com.example.ui.components.AircraftTelemetryPanel
import com.example.ui.components.FlightTimelineDeck
import com.example.ui.components.FlightViewport3D
import com.example.ui.components.GpxTelemetryPanel
import com.example.ui.components.RendererDiagnosticsDialog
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
import java.util.Locale

@Composable
fun ViewportScreen(
    uiState: FlightScopeUiState,
    onSelectAircraft: (String) -> Unit,
    onSelectGpxTrack: (Int) -> Unit,
    onSelectCameraPreset: (CameraPreset) -> Unit,
    onOrbitDrag: (Float, Float) -> Unit,
    onPanDrag: (Float, Float) -> Unit,
    onPinchZoom: (Float) -> Unit,
    onToggleGestureMode: (ViewportGestureMode) -> Unit,
    onResetCamera: () -> Unit,
    onToggleTrails: () -> Unit,
    onToggleFuturePath: () -> Unit,
    onToggleDropLines: () -> Unit,
    onToggleGrid: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeek: (Double) -> Unit,
    onRewind10s: () -> Unit,
    onForward10s: () -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onToggleGpxTimestampSync: (String) -> Unit,
    onAssociateGpx: (acmiId: String, gpxId: String, syncByTimestamp: Boolean) -> Unit = { _, _, _ -> },
    onOpenLibrary: () -> Unit,
    onRequestImportAcmi: () -> Unit,
    onRequestImportGpx: () -> Unit,
    onAdjustFreeCameraAlt: (Float) -> Unit = {},
    onDiagnosticsUpdated: (RendererDiagnosticsSnapshot) -> Unit = {},
    onClearParsingErrors: () -> Unit = {},
    cacheManager: OfflineMapCacheManager? = null,
    onSelectMapLayer: (MapLayerType) -> Unit = {},
    onCustomizeAircraft: (trackId: String, newCallsign: String, newShape: AircraftShape, newAircraftType: String) -> Unit = { _, _, _, _ -> },
    onResetAircraftCustomization: (trackId: String) -> Unit = {},
    onCustomizeGpxTrack: (trackIndex: Int, newName: String, newShape: AircraftShape, newAircraftType: String) -> Unit = { _, _, _, _ -> },
    onResetGpxTrackCustomization: (trackIndex: Int) -> Unit = {},
    onCycleTerrainRelief: () -> Unit = {},
    onCycleAircraftScale: () -> Unit = {},
    onCycleGroundCalibration: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val activeFlight = uiState.activeFlight
    val activeGpx = uiState.activeStandaloneGpx
    val playback = uiState.playback

    var diagnostics by remember { mutableStateOf(uiState.rendererDiagnostics) }
    var showDiagnosticsDialog by remember { mutableStateOf(false) }
    var showCustomizeAircraftDialog by remember { mutableStateOf(false) }
    var showCustomizeGpxDialog by remember { mutableStateOf(false) }

    val fullscreen = ViewportFullscreenState.active && uiState.hasActiveRecording
    val hostView = LocalView.current
    DisposableEffect(fullscreen) {
        val win = (hostView.context as? android.app.Activity)?.window
        if (win != null) {
            val ctl = WindowCompat.getInsetsController(win, hostView)
            if (fullscreen) {
                ctl.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                ctl.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                ctl.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose { }
    }
    DisposableEffect(Unit) {
        onDispose {
            ViewportFullscreenState.active = false
            val win = (hostView.context as? android.app.Activity)?.window
            if (win != null) WindowCompat.getInsetsController(win, hostView).show(WindowInsetsCompat.Type.systemBars())
        }
    }
    BackHandler(enabled = fullscreen) { ViewportFullscreenState.active = false }

    if (!uiState.hasActiveRecording) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(ObsidianBg)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MissionControlTopStrip(
                title = "FlightScope 3D Scope",
                theater = if (uiState.isLoading) "Checking local recordings..." else "No flight or GPX recording loaded",
                cameraPreset = playback.cameraPreset,
                showTrails = playback.showTrailHistory,
                showFuture = playback.showFuturePath,
                showDropLines = playback.showDropLines,
                showGrid = playback.showGroundGrid,
                hasGpuError = diagnostics.gpuErrors.isNotEmpty() || uiState.parsingErrors.isNotEmpty(),
                onSelectCameraPreset = onSelectCameraPreset,
                onToggleTrails = onToggleTrails,
                onToggleFuturePath = onToggleFuturePath,
                onToggleDropLines = onToggleDropLines,
                onToggleGrid = onToggleGrid,
                onOpenDiagnostics = { showDiagnosticsDialog = true },
                onOpenLibrary = onOpenLibrary,
                onAdjustFreeCameraAlt = onAdjustFreeCameraAlt
            )

            Surface(
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .border(1.dp, RadarGridLine, RoundedCornerShape(18.dp))
            ) {
                FlightViewport3D(
                    recording = null,
                    gpxRecording = null,
                    gpxCurrentPoint = null,
                    selectedGpxTrackIndex = 0,
                    gpxOverlayAllowed = false,
                    playback = playback,
                    onOrbitDrag = onOrbitDrag,
                    onPanDrag = onPanDrag,
                    onPinchZoom = onPinchZoom,
                    onToggleGestureMode = onToggleGestureMode,
                    onResetCamera = onResetCamera,
                    onSelectAircraft = onSelectAircraft,
                    onRequestImportAcmi = onRequestImportAcmi,
                    onRequestImportGpx = onRequestImportGpx,
                    onDiagnosticsUpdated = {
                        diagnostics = it
                        onDiagnosticsUpdated(it)
                    }
                )
            }
        }

        if (showDiagnosticsDialog) {
            RendererDiagnosticsDialog(
                uiState = uiState,
                diagnostics = diagnostics,
                activeCameraPreset = playback.cameraPreset,
                parsingErrors = uiState.parsingErrors,
                onClearParsingErrors = onClearParsingErrors,
                onDismiss = { showDiagnosticsDialog = false }
            )
        }
        return
    }

    val headerTitle = activeFlight?.title ?: activeGpx?.title ?: "FlightScope"
    val headerSubtitle = activeFlight?.theater ?: activeGpx?.let { gpx ->
        "${formatLatLonCompact(gpx.referenceLat, gpx.referenceLon)}  •  GPX ${gpx.gpxVersion} (${gpx.totalRawPointAllTracks} pts, ${gpx.waypoints.size} wpt)"
    }.orEmpty()
    val linkedGpx = uiState.associatedGpx
    val selectableGpx = uiState.activeTargetGpx

    if (fullscreen) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(ObsidianBg)
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                FlightViewport3D(
                    recording = activeFlight,
                    gpxRecording = uiState.displayedGpx,
                    gpxCurrentPoint = uiState.currentGpxPoint,
                    selectedGpxTrackIndex = uiState.selectedGpxTrackIndex,
                    gpxOverlayAllowed = uiState.canOverlayGpxInScene,
                    playback = playback,
                    onOrbitDrag = onOrbitDrag,
                    onPanDrag = onPanDrag,
                    onPinchZoom = onPinchZoom,
                    onToggleGestureMode = onToggleGestureMode,
                    onResetCamera = onResetCamera,
                    onSelectAircraft = onSelectAircraft,
                    onRequestImportAcmi = onRequestImportAcmi,
                    onRequestImportGpx = onRequestImportGpx,
                    onDiagnosticsUpdated = {
                        diagnostics = it
                        onDiagnosticsUpdated(it)
                    },
                    mapLayer = uiState.selectedMapLayer,
                    isOfflineEffective = uiState.mapForceOfflineMode,
                    cacheManager = cacheManager,
                    onSelectMapLayer = onSelectMapLayer,
                    onCycleTerrainRelief = onCycleTerrainRelief,
                    onCycleAircraftScale = onCycleAircraftScale,
                    onCycleGroundCalibration = onCycleGroundCalibration,
                    isFullscreen = true,
                    onToggleFullscreen = { ViewportFullscreenState.active = false }
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(HudPanelSurface)
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier.size(36.dp).testTag("fullscreen_play_pause")
                ) {
                    Icon(
                        imageVector = if (playback.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (playback.isPlaying) "Pause" else "Play",
                        tint = HudCyan
                    )
                }
                val dur = uiState.activeDurationSeconds.coerceAtLeast(1.0)
                Slider(
                    value = playback.currentTimeSeconds.toFloat().coerceIn(0f, dur.toFloat()),
                    onValueChange = { onSeek(it.toDouble()) },
                    valueRange = 0f..dur.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = HudCyan,
                        activeTrackColor = HudCyan,
                        inactiveTrackColor = RadarGridLine
                    ),
                    modifier = Modifier.weight(1f).testTag("fullscreen_scrubber")
                )
                Text(
                    text = "%d:%02d".format((playback.currentTimeSeconds / 60).toInt(), (playback.currentTimeSeconds % 60).toInt()),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    modifier = Modifier.padding(start = 6.dp, end = 4.dp)
                )
            }
        }
        return
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg)
    ) {
        val isWide = maxWidth >= 720.dp
        val isShortPortrait = !isWide && maxHeight < 580.dp

        if (isWide) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(
                    modifier = Modifier
                        .weight(1.55f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MissionControlTopStrip(
                        title = headerTitle,
                        theater = headerSubtitle,
                        cameraPreset = playback.cameraPreset,
                        showTrails = playback.showTrailHistory,
                        showFuture = playback.showFuturePath,
                        showDropLines = playback.showDropLines,
                        showGrid = playback.showGroundGrid,
                        hasGpuError = diagnostics.gpuErrors.isNotEmpty() || uiState.parsingErrors.isNotEmpty(),
                        onSelectCameraPreset = onSelectCameraPreset,
                        onToggleTrails = onToggleTrails,
                        onToggleFuturePath = onToggleFuturePath,
                        onToggleDropLines = onToggleDropLines,
                        onToggleGrid = onToggleGrid,
                        onOpenDiagnostics = { showDiagnosticsDialog = true },
                        onOpenLibrary = onOpenLibrary,
                        onAdjustFreeCameraAlt = onAdjustFreeCameraAlt
                    )
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .border(1.dp, RadarGridLine, RoundedCornerShape(16.dp))
                    ) {
                        FlightViewport3D(
                            recording = activeFlight,
                            gpxRecording = uiState.displayedGpx,
                            gpxCurrentPoint = uiState.currentGpxPoint,
                            selectedGpxTrackIndex = uiState.selectedGpxTrackIndex,
                            gpxOverlayAllowed = uiState.canOverlayGpxInScene,
                            playback = playback,
                            onOrbitDrag = onOrbitDrag,
                            onPanDrag = onPanDrag,
                            onPinchZoom = onPinchZoom,
                            onToggleGestureMode = onToggleGestureMode,
                            onResetCamera = onResetCamera,
                            onSelectAircraft = onSelectAircraft,
                            onRequestImportAcmi = onRequestImportAcmi,
                            onRequestImportGpx = onRequestImportGpx,
                            onDiagnosticsUpdated = {
                                diagnostics = it
                                onDiagnosticsUpdated(it)
                            },
                            mapLayer = uiState.selectedMapLayer,
                            isOfflineEffective = uiState.mapForceOfflineMode,
                            cacheManager = cacheManager,
                            onSelectMapLayer = onSelectMapLayer,
                            onCycleTerrainRelief = onCycleTerrainRelief,
                            onCycleAircraftScale = onCycleAircraftScale,
                            onCycleGroundCalibration = onCycleGroundCalibration,
                            onToggleFullscreen = { ViewportFullscreenState.active = true }
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (activeFlight != null) {
                        AircraftSelectorRow(
                            uiState = uiState,
                            onSelectAircraft = onSelectAircraft,
                            onOpenCustomizeAircraft = { showCustomizeAircraftDialog = true }
                        )
                        AircraftTelemetryPanel(
                            aircraft = uiState.selectedAircraft,
                            sample = uiState.currentTelemetry,
                            defaultExpanded = true,
                            currentTimeSeconds = playback.currentTimeSeconds,
                            onOpenCustomizeAircraft = { showCustomizeAircraftDialog = true }
                        )
                        if (linkedGpx == null && uiState.gpxRecordings.isNotEmpty()) {
                            com.example.ui.components.UnlinkedGpxCard(
                                gpxFiles = uiState.gpxRecordings,
                                onLink = { onAssociateGpx(activeFlight.id, it.id, true) }
                            )
                        }
                        if (linkedGpx != null) {
                            GpxTrackSelectorRow(
                                gpx = linkedGpx,
                                selectedTrackIndex = uiState.selectedGpxTrackIndex,
                                onSelectGpxTrack = onSelectGpxTrack,
                                onOpenCustomizeGpx = { showCustomizeGpxDialog = true },
                                isStandaloneGpx = false
                            )
                            GpxTelemetryPanel(
                                track = uiState.activeGpxTrack,
                                point = uiState.currentGpxPoint,
                                isOverlayMode = true,
                                compatibilityReport = uiState.compatibilityReport,
                                syncByTimestamp = uiState.activeAssociation?.syncByTimestamp ?: true,
                                onToggleSyncByTimestamp = { onToggleGpxTimestampSync(activeFlight.id) },
                                waypointCount = linkedGpx.waypoints.size,
                                onOpenCustomizeGpx = { showCustomizeGpxDialog = true }
                            )
                        }
                    } else if (activeGpx != null) {
                        GpxTrackSelectorRow(
                            gpx = activeGpx,
                            selectedTrackIndex = uiState.selectedGpxTrackIndex,
                            onSelectGpxTrack = onSelectGpxTrack,
                            onOpenCustomizeGpx = { showCustomizeGpxDialog = true },
                            isStandaloneGpx = true
                        )
                        GpxTelemetryPanel(
                            track = uiState.activeGpxTrack,
                            point = uiState.currentGpxPoint,
                            isOverlayMode = false,
                            compatibilityReport = null,
                            syncByTimestamp = false,
                            onToggleSyncByTimestamp = null,
                            waypointCount = activeGpx.waypoints.size,
                            onOpenCustomizeGpx = { showCustomizeGpxDialog = true }
                        )
                    }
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
            val needScroll = maxHeight < 500.dp || (activeFlight != null && linkedGpx != null)
            val columnModifier = if (needScroll) {
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            } else {
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            }

            Column(
                modifier = columnModifier,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                MissionControlTopStrip(
                    title = headerTitle,
                    theater = headerSubtitle,
                    cameraPreset = playback.cameraPreset,
                    showTrails = playback.showTrailHistory,
                    showFuture = playback.showFuturePath,
                    showDropLines = playback.showDropLines,
                    showGrid = playback.showGroundGrid,
                    hasGpuError = diagnostics.gpuErrors.isNotEmpty() || uiState.parsingErrors.isNotEmpty(),
                    onSelectCameraPreset = onSelectCameraPreset,
                    onToggleTrails = onToggleTrails,
                    onToggleFuturePath = onToggleFuturePath,
                    onToggleDropLines = onToggleDropLines,
                    onToggleGrid = onToggleGrid,
                    onOpenDiagnostics = { showDiagnosticsDialog = true },
                    onOpenLibrary = onOpenLibrary,
                    onAdjustFreeCameraAlt = onAdjustFreeCameraAlt
                )

                if (activeFlight != null) {
                    AircraftSelectorRow(
                        uiState = uiState,
                        onSelectAircraft = onSelectAircraft,
                        onOpenCustomizeAircraft = { showCustomizeAircraftDialog = true }
                    )
                }
                if (selectableGpx != null && selectableGpx.tracks.isNotEmpty() &&
                    (activeFlight == null || selectableGpx.tracks.size > 1)
                ) {
                    GpxTrackSelectorRow(
                        gpx = selectableGpx,
                        selectedTrackIndex = uiState.selectedGpxTrackIndex,
                        onSelectGpxTrack = onSelectGpxTrack,
                        onOpenCustomizeGpx = { showCustomizeGpxDialog = true },
                        isStandaloneGpx = activeFlight == null
                    )
                }

                val viewportModifier = if (needScroll) {
                    Modifier
                        .height(340.dp)
                        .fillMaxWidth()
                        .border(1.dp, RadarGridLine, RoundedCornerShape(14.dp))
                } else {
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .border(1.dp, RadarGridLine, RoundedCornerShape(14.dp))
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    modifier = viewportModifier
                ) {
                    FlightViewport3D(
                        recording = activeFlight,
                        gpxRecording = uiState.displayedGpx,
                        gpxCurrentPoint = uiState.currentGpxPoint,
                        selectedGpxTrackIndex = uiState.selectedGpxTrackIndex,
                        gpxOverlayAllowed = uiState.canOverlayGpxInScene,
                        playback = playback,
                        onOrbitDrag = onOrbitDrag,
                        onPanDrag = onPanDrag,
                        onPinchZoom = onPinchZoom,
                        onToggleGestureMode = onToggleGestureMode,
                        onResetCamera = onResetCamera,
                        onSelectAircraft = onSelectAircraft,
                        onRequestImportAcmi = onRequestImportAcmi,
                        onRequestImportGpx = onRequestImportGpx,
                        onDiagnosticsUpdated = {
                            diagnostics = it
                            onDiagnosticsUpdated(it)
                        },
                        mapLayer = uiState.selectedMapLayer,
                        isOfflineEffective = uiState.mapForceOfflineMode,
                        cacheManager = cacheManager,
                        onSelectMapLayer = onSelectMapLayer,
                        onCycleTerrainRelief = onCycleTerrainRelief,
                        onCycleAircraftScale = onCycleAircraftScale,
                        onCycleGroundCalibration = onCycleGroundCalibration,
                        onToggleFullscreen = { ViewportFullscreenState.active = true }
                    )
                }

                if (activeFlight != null) {
                    AircraftTelemetryPanel(
                        aircraft = uiState.selectedAircraft,
                        sample = uiState.currentTelemetry,
                        defaultExpanded = false,
                        currentTimeSeconds = playback.currentTimeSeconds,
                        onOpenCustomizeAircraft = { showCustomizeAircraftDialog = true }
                    )
                    if (linkedGpx == null && uiState.gpxRecordings.isNotEmpty()) {
                            com.example.ui.components.UnlinkedGpxCard(
                                gpxFiles = uiState.gpxRecordings,
                                onLink = { onAssociateGpx(activeFlight.id, it.id, true) }
                            )
                        }
                    if (linkedGpx != null) {
                        GpxTelemetryPanel(
                            track = uiState.activeGpxTrack,
                            point = uiState.currentGpxPoint,
                            isOverlayMode = true,
                            compatibilityReport = uiState.compatibilityReport,
                            syncByTimestamp = uiState.activeAssociation?.syncByTimestamp ?: true,
                            onToggleSyncByTimestamp = { onToggleGpxTimestampSync(activeFlight.id) },
                            waypointCount = linkedGpx.waypoints.size,
                            onOpenCustomizeGpx = { showCustomizeGpxDialog = true }
                        )
                    }
                } else if (activeGpx != null) {
                    GpxTelemetryPanel(
                        track = uiState.activeGpxTrack,
                        point = uiState.currentGpxPoint,
                        isOverlayMode = false,
                        compatibilityReport = null,
                        syncByTimestamp = false,
                        onToggleSyncByTimestamp = null,
                        waypointCount = activeGpx.waypoints.size,
                        onOpenCustomizeGpx = { showCustomizeGpxDialog = true }
                    )
                }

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

    if (showDiagnosticsDialog) {
        RendererDiagnosticsDialog(
            uiState = uiState,
            diagnostics = diagnostics,
            activeCameraPreset = playback.cameraPreset,
            parsingErrors = uiState.parsingErrors,
            onClearParsingErrors = onClearParsingErrors,
            onDismiss = { showDiagnosticsDialog = false }
        )
    }

    if (showCustomizeAircraftDialog && activeFlight != null) {
        val targetAircraft = uiState.selectedAircraft ?: activeFlight.tracks.firstOrNull()
        if (targetAircraft != null) {
            CustomizeAircraftDialog(
                tracks = activeFlight.tracks,
                initialTrack = targetAircraft,
                onSelectTrack = onSelectAircraft,
                onSave = { trackId, newCallsign, newShape, newType ->
                    onCustomizeAircraft(trackId, newCallsign, newShape, newType)
                    showCustomizeAircraftDialog = false
                },
                onReset = { trackId ->
                    onResetAircraftCustomization(trackId)
                    showCustomizeAircraftDialog = false
                },
                onDismiss = { showCustomizeAircraftDialog = false }
            )
        }
    }

    if (showCustomizeGpxDialog && selectableGpx != null && selectableGpx.tracks.isNotEmpty()) {
        CustomizeGpxAircraftDialog(
            gpx = selectableGpx,
            initialTrackIndex = uiState.selectedGpxTrackIndex,
            onSelectTrack = onSelectGpxTrack,
            onSave = { trackIndex, newName, newShape, newType ->
                onCustomizeGpxTrack(trackIndex, newName, newShape, newType)
                showCustomizeGpxDialog = false
            },
            onReset = { trackIndex ->
                onResetGpxTrackCustomization(trackIndex)
                showCustomizeGpxDialog = false
            },
            onDismiss = { showCustomizeGpxDialog = false }
        )
    }
}

@Composable
private fun MissionControlTopStrip(
    title: String,
    theater: String,
    cameraPreset: CameraPreset,
    showTrails: Boolean,
    showFuture: Boolean,
    showDropLines: Boolean,
    showGrid: Boolean,
    hasGpuError: Boolean,
    onSelectCameraPreset: (CameraPreset) -> Unit,
    onToggleTrails: () -> Unit,
    onToggleFuturePath: () -> Unit,
    onToggleDropLines: () -> Unit,
    onToggleGrid: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenLibrary: () -> Unit,
    onAdjustFreeCameraAlt: (Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Surface(
            color = HudPanelSurface,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, RadarGridLine, RoundedCornerShape(10.dp))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 4.dp, top = 3.dp, bottom = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = theater,
                        style = MaterialTheme.typography.labelSmall,
                        color = HudCyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    IconButton(
                        onClick = onOpenDiagnostics,
                        modifier = Modifier
                            .size(30.dp)
                            .testTag("renderer_diagnostics_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Memory,
                            contentDescription = "3D Renderer Diagnostics",
                            tint = if (hasGpuError) BanditCrimson else HudCyan,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    IconButton(
                        onClick = onOpenLibrary,
                        modifier = Modifier
                            .size(30.dp)
                            .testTag("switch_mission_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.FolderOpen,
                            contentDescription = "Open ACMI recordings library",
                            tint = AmberCaution,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CameraPreset.entries.forEach { preset ->
                val selected = cameraPreset == preset
                Surface(
                    onClick = { onSelectCameraPreset(preset) },
                    shape = RoundedCornerShape(7.dp),
                    color = if (selected) HudCyan.copy(alpha = 0.20f) else AvionicsSlate,
                    modifier = Modifier
                        .border(
                            width = 1.dp,
                            color = if (selected) HudCyan else RadarGridLine,
                            shape = RoundedCornerShape(7.dp)
                        )
                        .testTag("camera_preset_${preset.name.lowercase()}")
                ) {
                    Text(
                        text = preset.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) HudCyan else TextSecondary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            if (cameraPreset == CameraPreset.FREE) {
                Surface(
                    onClick = { onAdjustFreeCameraAlt(-0.5f) },
                    shape = RoundedCornerShape(7.dp),
                    color = AvionicsSlate,
                    modifier = Modifier
                        .border(1.dp, HudCyan.copy(alpha = 0.5f), RoundedCornerShape(7.dp))
                        .testTag("free_cam_alt_down")
                ) {
                    Text(
                        text = "ALT -",
                        style = MaterialTheme.typography.labelSmall,
                        color = HudCyan,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                    )
                }
                Surface(
                    onClick = { onAdjustFreeCameraAlt(+0.5f) },
                    shape = RoundedCornerShape(7.dp),
                    color = AvionicsSlate,
                    modifier = Modifier
                        .border(1.dp, HudCyan.copy(alpha = 0.5f), RoundedCornerShape(7.dp))
                        .testTag("free_cam_alt_up")
                ) {
                    Text(
                        text = "ALT +",
                        style = MaterialTheme.typography.labelSmall,
                        color = HudCyan,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                    )
                }
            }

            LayerToggleChip(
                label = "TRAIL",
                icon = Icons.Default.Route,
                active = showTrails,
                onClick = onToggleTrails,
                testTag = "toggle_trail_button"
            )
            LayerToggleChip(
                label = "FUTURE",
                icon = Icons.Default.Layers,
                active = showFuture,
                onClick = onToggleFuturePath,
                testTag = "toggle_future_button"
            )
            LayerToggleChip(
                label = "STALKS",
                icon = Icons.Default.VerticalAlignBottom,
                active = showDropLines,
                onClick = onToggleDropLines,
                testTag = "toggle_stalks_button"
            )
            LayerToggleChip(
                label = "GRID",
                icon = Icons.Default.GridOn,
                active = showGrid,
                onClick = onToggleGrid,
                testTag = "toggle_grid_button"
            )
        }
    }
}

@Composable
private fun LayerToggleChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    active: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(7.dp),
        color = if (active) AmberCaution.copy(alpha = 0.16f) else AvionicsSlate,
        modifier = Modifier
            .border(
                width = 1.dp,
                color = if (active) AmberCaution.copy(alpha = 0.7f) else RadarGridLine,
                shape = RoundedCornerShape(7.dp)
            )
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (active) AmberCaution else TextSecondary,
                modifier = Modifier.size(12.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (active) AmberCaution else TextSecondary
            )
        }
    }
}

@Composable
private fun AircraftSelectorRow(
    uiState: FlightScopeUiState,
    onSelectAircraft: (String) -> Unit,
    onOpenCustomizeAircraft: () -> Unit
) {
    val tracks = uiState.activeFlight?.tracks.orEmpty()
    if (tracks.isEmpty()) return

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        tracks.forEach { track ->
            val selected = track.id == uiState.selectedAircraft?.id
            val color = track.colorRole.color
            Surface(
                onClick = { onSelectAircraft(track.id) },
                shape = RoundedCornerShape(8.dp),
                color = if (selected) color.copy(alpha = 0.18f) else AvionicsSlate,
                modifier = Modifier
                    .border(
                        width = if (selected) 1.4.dp else 1.dp,
                        color = if (selected) color else RadarGridLine,
                        shape = RoundedCornerShape(8.dp)
                    )
                    .testTag("aircraft_chip_${track.callsign}")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(color)
                    )
                    Text(
                        text = track.callsign,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) TextPrimary else TextSecondary
                    )
                    Text(
                        text = "• ${track.shape.shortLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) color else TextSecondary.copy(alpha = 0.75f)
                    )
                }
            }
        }

        Surface(
            onClick = onOpenCustomizeAircraft,
            shape = RoundedCornerShape(8.dp),
            color = HudCyan.copy(alpha = 0.16f),
            modifier = Modifier
                .border(1.dp, HudCyan.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                .testTag("customize_aircraft_button")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = "Customize aircraft shape and name",
                    tint = HudCyan,
                    modifier = Modifier.size(12.dp)
                )
                Text(
                    text = "SHAPE & NAME",
                    style = MaterialTheme.typography.labelSmall,
                    color = HudCyan
                )
            }
        }
    }
}

@Composable
internal fun CustomizeAircraftDialog(
    tracks: List<AircraftTrack>,
    initialTrack: AircraftTrack,
    onSelectTrack: (String) -> Unit,
    onSave: (trackId: String, newCallsign: String, newShape: AircraftShape, newAircraftType: String) -> Unit,
    onReset: (trackId: String) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedTrackId by remember(initialTrack.id) { mutableStateOf(initialTrack.id) }
    val activeTrack = tracks.firstOrNull { it.id == selectedTrackId } ?: initialTrack

    var callsignInput by remember(activeTrack.id, activeTrack.callsign) {
        mutableStateOf(activeTrack.callsign)
    }
    var typeInput by remember(activeTrack.id, activeTrack.aircraftType) {
        mutableStateOf(activeTrack.aircraftType)
    }
    var selectedShape by remember(activeTrack.id, activeTrack.shape) {
        mutableStateOf(activeTrack.shape)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = HudPanelElevated,
        title = {
            Text(
                text = "Customize Aircraft (تعديل اسم ونوع وشكل الطائرة)",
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
                if (tracks.size > 1) {
                    Text(
                        text = "Select Aircraft Track:",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        tracks.forEach { trk ->
                            val isChosen = trk.id == activeTrack.id
                            val color = trk.colorRole.color
                            FilterChip(
                                selected = isChosen,
                                onClick = {
                                    selectedTrackId = trk.id
                                    onSelectTrack(trk.id)
                                },
                                label = {
                                    Text(
                                        text = trk.callsign,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = color.copy(alpha = 0.22f),
                                    selectedLabelColor = TextPrimary
                                )
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = callsignInput,
                    onValueChange = { callsignInput = it },
                    label = { Text("Aircraft Name / Callsign (اسم الطائرة)") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = HudCyan,
                        unfocusedBorderColor = RadarGridLine,
                        focusedLabelColor = HudCyan,
                        unfocusedLabelColor = TextSecondary,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("customize_aircraft_name_input")
                )

                OutlinedTextField(
                    value = typeInput,
                    onValueChange = { typeInput = it },
                    label = { Text("Aircraft Type / Model (نوع الطائرة)") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = HudCyan,
                        unfocusedBorderColor = RadarGridLine,
                        focusedLabelColor = HudCyan,
                        unfocusedLabelColor = TextSecondary,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("customize_aircraft_type_input")
                )

                Text(
                    text = "3D Aircraft Model Shape (شكل الطائرة 3D):",
                    style = MaterialTheme.typography.labelMedium,
                    color = HudCyan
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AircraftShape.entries.forEach { shapeOption ->
                        val isSelected = selectedShape == shapeOption
                        Surface(
                            onClick = {
                                selectedShape = shapeOption
                                if (typeInput.isBlank() || AircraftShape.entries.any { it.label == typeInput }) {
                                    typeInput = shapeOption.label
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) HudCyan.copy(alpha = 0.20f) else AvionicsSlate,
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) HudCyan else RadarGridLine,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .testTag("customize_shape_${shapeOption.id}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text(
                                        text = shapeOption.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (isSelected) HudCyan else TextPrimary
                                    )
                                    Text(
                                        text = shapeOption.shortLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary
                                    )
                                    com.example.engine.render3d.TexturedAircraftModel.forShape(shapeOption)?.let { texModelForCredit ->
                                        Text(
                                            text = texModelForCredit.creditLine,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextSecondary,
                                            modifier = Modifier.testTag("model_credit_${shapeOption.id}")
                                        )
                                    }
                                }
                                if (isSelected) {
                                    Text(
                                        text = "ACTIVE",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = AvionicsGreen
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        activeTrack.id,
                        callsignInput.trim().ifEmpty { activeTrack.callsign },
                        selectedShape,
                        typeInput.trim().ifEmpty { selectedShape.label }
                    )
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = HudCyan,
                    contentColor = ObsidianBg
                ),
                modifier = Modifier.testTag("customize_aircraft_save_button")
            ) {
                Text("Save / حفظ")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(
                    onClick = { onReset(activeTrack.id) },
                    modifier = Modifier.testTag("customize_aircraft_reset_button")
                ) {
                    Text("Reset", color = AmberCaution)
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        }
    )
}

@Composable
private fun CustomizeGpxAircraftDialog(
    gpx: GpxRecording,
    initialTrackIndex: Int,
    onSelectTrack: (Int) -> Unit,
    onSave: (trackIndex: Int, newName: String, newShape: AircraftShape, newAircraftType: String) -> Unit,
    onReset: (trackIndex: Int) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedIdx by remember(initialTrackIndex) {
        mutableStateOf(initialTrackIndex.coerceIn(0, (gpx.tracks.size - 1).coerceAtLeast(0)))
    }
    val activeTrack = gpx.tracks.getOrNull(selectedIdx) ?: gpx.tracks.first()

    var nameInput by remember(selectedIdx, activeTrack.name) {
        mutableStateOf(activeTrack.name)
    }
    var typeInput by remember(selectedIdx, activeTrack.aircraftType) {
        mutableStateOf(activeTrack.aircraftType)
    }
    var selectedShape by remember(selectedIdx, activeTrack.shape) {
        mutableStateOf(activeTrack.shape)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = HudPanelElevated,
        title = {
            Text(
                text = "Customize GPX Aircraft (تعديل اسم ونوع وشكل الطائرة)",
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
                if (gpx.tracks.size > 1) {
                    Text(
                        text = "Select GPX Track / Route:",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        gpx.tracks.forEachIndexed { idx, trk ->
                            val isChosen = idx == selectedIdx
                            FilterChip(
                                selected = isChosen,
                                onClick = {
                                    selectedIdx = idx
                                    onSelectTrack(idx)
                                },
                                label = {
                                    Text(
                                        text = trk.name,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = AvionicsGreen.copy(alpha = 0.22f),
                                    selectedLabelColor = TextPrimary
                                )
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text("Aircraft / Track Name (اسم الطائرة)") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = HudCyan,
                        unfocusedBorderColor = RadarGridLine,
                        focusedLabelColor = HudCyan,
                        unfocusedLabelColor = TextSecondary,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("customize_aircraft_name_input")
                )

                OutlinedTextField(
                    value = typeInput,
                    onValueChange = { typeInput = it },
                    label = { Text("Aircraft Type / Model (نوع الطائرة)") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = HudCyan,
                        unfocusedBorderColor = RadarGridLine,
                        focusedLabelColor = HudCyan,
                        unfocusedLabelColor = TextSecondary,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("customize_aircraft_type_input")
                )

                Text(
                    text = "3D Aircraft Model Shape (شكل الطائرة 3D):",
                    style = MaterialTheme.typography.labelMedium,
                    color = HudCyan
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AircraftShape.entries.forEach { shapeOption ->
                        val isSelected = selectedShape == shapeOption
                        Surface(
                            onClick = {
                                selectedShape = shapeOption
                                if (typeInput.isBlank() || AircraftShape.entries.any { it.label == typeInput }) {
                                    typeInput = shapeOption.label
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) HudCyan.copy(alpha = 0.20f) else AvionicsSlate,
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) HudCyan else RadarGridLine,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .testTag("customize_shape_${shapeOption.id}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text(
                                        text = shapeOption.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (isSelected) HudCyan else TextPrimary
                                    )
                                    Text(
                                        text = shapeOption.shortLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary
                                    )
                                    com.example.engine.render3d.TexturedAircraftModel.forShape(shapeOption)?.let { texModelForCredit ->
                                        Text(
                                            text = texModelForCredit.creditLine,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextSecondary,
                                            modifier = Modifier.testTag("model_credit_${shapeOption.id}")
                                        )
                                    }
                                }
                                if (isSelected) {
                                    Text(
                                        text = "ACTIVE",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = AvionicsGreen
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        selectedIdx,
                        nameInput.trim().ifEmpty { activeTrack.name },
                        selectedShape,
                        typeInput.trim().ifEmpty { selectedShape.label }
                    )
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = HudCyan,
                    contentColor = ObsidianBg
                ),
                modifier = Modifier.testTag("customize_aircraft_save_button")
            ) {
                Text("Save / حفظ")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(
                    onClick = { onReset(selectedIdx) },
                    modifier = Modifier.testTag("customize_aircraft_reset_button")
                ) {
                    Text("Reset", color = AmberCaution)
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        }
    )
}

@Composable
private fun GpxTrackSelectorRow(
    gpx: GpxRecording,
    selectedTrackIndex: Int,
    onSelectGpxTrack: (Int) -> Unit,
    onOpenCustomizeGpx: (() -> Unit)? = null,
    isStandaloneGpx: Boolean = false
) {
    if (gpx.tracks.isEmpty()) return

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .testTag("gpx_track_selector_row"),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        gpx.tracks.forEachIndexed { idx, track ->
            val selected = idx == selectedTrackIndex.coerceIn(0, gpx.tracks.lastIndex)
            val accent = if (track.kind == GpxTrackKind.ROUTE) HudCyan else AvionicsGreen
            Surface(
                onClick = { onSelectGpxTrack(idx) },
                shape = RoundedCornerShape(8.dp),
                color = if (selected) accent.copy(alpha = 0.18f) else AvionicsSlate,
                modifier = Modifier
                    .border(
                        width = if (selected) 1.4.dp else 1.dp,
                        color = if (selected) accent else RadarGridLine,
                        shape = RoundedCornerShape(8.dp)
                    )
                    .testTag("gpx_track_chip_$idx")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(accent)
                    )
                    Text(
                        text = String.format(
                            Locale.US,
                            "%s: %s",
                            if (track.kind == GpxTrackKind.ROUTE) "RTE" else "TRK",
                            track.name
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) TextPrimary else TextSecondary
                    )
                    Text(
                        text = "• ${track.shape.shortLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) accent else TextSecondary.copy(alpha = 0.75f)
                    )
                }
            }
        }

        if (onOpenCustomizeGpx != null) {
            Surface(
                onClick = onOpenCustomizeGpx,
                shape = RoundedCornerShape(8.dp),
                color = HudCyan.copy(alpha = 0.16f),
                modifier = Modifier
                    .border(1.dp, HudCyan.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                    .testTag(if (isStandaloneGpx) "customize_aircraft_button" else "customize_gpx_aircraft_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = "Customize GPX aircraft shape, type, and name",
                        tint = HudCyan,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = "SHAPE & NAME",
                        style = MaterialTheme.typography.labelSmall,
                        color = HudCyan
                    )
                }
            }
        }
    }
}
