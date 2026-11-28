package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.analysis.AnalysisSeriesType
import com.example.domain.analysis.ComparisonSourceRef
import com.example.domain.model.AircraftTrack
import com.example.domain.model.FlightEvent
import com.example.domain.model.FlightRecording
import com.example.domain.model.GpxRecording
import com.example.domain.model.GpxTrack
import com.example.domain.model.GpxTrackKind
import com.example.domain.model.GpxTrackPoint
import com.example.domain.model.GpxWaypoint
import com.example.domain.model.TelemetryInterpolator
import com.example.domain.model.TelemetrySample
import com.example.ui.FlightScopeUiState
import com.example.ui.components.FlightComparisonSection
import com.example.ui.components.Phase6FlightStatisticsGrid
import com.example.ui.components.SynchronizedMultiChartCard
import com.example.ui.components.VerticalProfileCard
import com.example.ui.components.formatLatLonCompact
import com.example.ui.components.formatTimeClock
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.AvionicsGreen
import com.example.ui.theme.AvionicsSlate
import com.example.ui.theme.BanditCrimson
import com.example.ui.theme.HudCyan
import com.example.ui.theme.HudPanelSurface
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.RadarGridBright
import com.example.ui.theme.RadarGridLine
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

@Composable
fun AnalysisDashboardScreen(
    uiState: FlightScopeUiState,
    onSelectFilterAircraft: (String?) -> Unit,
    onSelectGpxTrack: (Int) -> Unit,
    onSeekToTime: (Double) -> Unit,
    onJumpToEventIn3D: (Double, String) -> Unit,
    onSelectAnalysisSeriesType: (AnalysisSeriesType) -> Unit = {},
    onToggleCustomChannel: (com.example.domain.analysis.ChartChannel) -> Unit = {},
    onExportChartCsv: () -> Unit = {},
    onSetMeasureA: (Int) -> Unit = {},
    onSetMeasureB: (Int) -> Unit = {},
    onSelectCustomXAxis: (com.example.domain.analysis.ChartXAxis) -> Unit = {},
    onZoomChart: (Float) -> Unit = {},
    onPanChartWindow: (Float) -> Unit = {},
    onResetChartZoom: () -> Unit = {},
    onSelectComparisonRefA: (ComparisonSourceRef) -> Unit = {},
    onSelectComparisonRefB: (ComparisonSourceRef) -> Unit = {},
    onRequestImportAcmi: () -> Unit,
    onRequestImportGpx: () -> Unit,
    modifier: Modifier = Modifier
) {
    val flight = uiState.activeFlight
    val standaloneGpx = uiState.activeStandaloneGpx

    if (flight == null && standaloneGpx == null) {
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
                    .testTag("analysis_empty_state")
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Analytics,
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
                        text = "Import an ACMI or GPX file from device storage to inspect elevation profiles, geographic tracks, and telemetry.",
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
                            .testTag("analysis_import_acmi_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.FileOpen,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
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
                            .testTag("analysis_import_gpx_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.FileOpen,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Import GPX")
                    }
                }
            }
        }
        return
    }

    if (flight == null && standaloneGpx != null) {
        GpxAnalysisDashboard(
            uiState = uiState,
            gpx = standaloneGpx,
            selectedTrackIndex = uiState.selectedGpxTrackIndex,
            onSelectGpxTrack = onSelectGpxTrack,
            currentPoint = uiState.currentGpxPoint,
            currentTimeSeconds = uiState.playback.currentTimeSeconds,
            onSeekToTime = onSeekToTime,
            onSelectAnalysisSeriesType = onSelectAnalysisSeriesType,
            onToggleCustomChannel = onToggleCustomChannel,
            onSelectCustomXAxis = onSelectCustomXAxis,
            onExportChartCsv = onExportChartCsv,
            onSetMeasureA = onSetMeasureA,
            onSetMeasureB = onSetMeasureB,
            onZoomChart = onZoomChart,
            onPanChartWindow = onPanChartWindow,
            onResetChartZoom = onResetChartZoom,
            onSelectComparisonRefA = onSelectComparisonRefA,
            onSelectComparisonRefB = onSelectComparisonRefB,
            modifier = modifier
        )
        return
    }

    val activeFlight = flight!!

    val filteredTracks = if (uiState.analysisAircraftFilterId == null) {
        flight.tracks
    } else {
        flight.tracks.filter { it.id == uiState.analysisAircraftFilterId }
            .ifEmpty { flight.tracks }
    }

    val primaryTrack = filteredTracks.firstOrNull() ?: flight.tracks.first()
    val currentTime = uiState.playback.currentTimeSeconds

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 920.dp)
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .testTag("analysis_lazy_column"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Flight Analysis Dashboard",
                        style = MaterialTheme.typography.headlineSmall,
                        color = TextPrimary
                    )
                    Text(
                        text = "${flight.title}  •  ${flight.theater}  •  T+ ${formatTimeClock(currentTime)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = HudCyan
                    )
                    // Aircraft Filter Chips (ALL vs single aircraft)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = uiState.analysisAircraftFilterId == null,
                            onClick = { onSelectFilterAircraft(null) },
                            label = {
                                Text("ALL TRACKS (${flight.tracks.size})", style = MaterialTheme.typography.labelSmall)
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = AvionicsSlate,
                                labelColor = TextSecondary,
                                selectedContainerColor = HudCyan.copy(alpha = 0.20f),
                                selectedLabelColor = HudCyan
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = uiState.analysisAircraftFilterId == null,
                                borderColor = RadarGridLine,
                                selectedBorderColor = HudCyan
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("analysis_filter_all")
                        )
                        flight.tracks.forEach { track ->
                            val selected = uiState.analysisAircraftFilterId == track.id
                            val accent = track.colorRole.color
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectFilterAircraft(track.id) },
                                label = {
                                    Text(track.callsign, style = MaterialTheme.typography.labelSmall)
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = AvionicsSlate,
                                    labelColor = TextSecondary,
                                    selectedContainerColor = accent.copy(alpha = 0.20f),
                                    selectedLabelColor = accent
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = RadarGridLine,
                                    selectedBorderColor = accent
                                ),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("analysis_filter_${track.callsign}")
                            )
                        }
                    }
                }
            }

            // Phase 6 Off-UI-Thread Flight Statistics Grid (Measured vs Calculated Provenance)
            uiState.analysisBundle?.let { bundle ->
                item {
                    Phase6FlightStatisticsGrid(stats = bundle.statistics)
                }

                item {
                    SynchronizedMultiChartCard(
                        bundle = bundle,
                        selectedSeriesType = uiState.selectedAnalysisSeriesType,
                        chartZoomFactor = uiState.chartZoomFactor,
                        chartPanFraction = uiState.chartPanFraction,
                        currentTimeSeconds = currentTime,
                        onSelectSeriesType = onSelectAnalysisSeriesType,
                        onZoomIn = { onZoomChart(1.5f) },
                        onZoomOut = { onZoomChart(1f / 1.5f) },
                        onPanWindow = onPanChartWindow,
                        onResetZoom = onResetChartZoom,
                        onSeekToTime = onSeekToTime
                    )
                }

                item {
                    com.example.ui.components.CustomChartCard(
                        source = com.example.ui.chartSourceFor(uiState),
                        selected = uiState.customChartChannels,
                        xAxis = uiState.customChartXAxis,
                        currentTimeSeconds = currentTime,
                        onToggleChannel = onToggleCustomChannel,
                        onSelectXAxis = onSelectCustomXAxis,
                        onSeekToTime = onSeekToTime,
                        onExportCsv = onExportChartCsv
                    )
                }
                item {
                    com.example.ui.components.MeasureCard(
                        source = com.example.ui.chartSourceFor(uiState),
                        indexA = uiState.measureIndexA,
                        indexB = uiState.measureIndexB,
                        currentTimeSeconds = currentTime,
                        onSetA = onSetMeasureA,
                        onSetB = onSetMeasureB,
                        onSeekToTime = onSeekToTime
                    )
                }

                item {
                    VerticalProfileCard(
                        profileSeries = bundle.verticalProfileSeries,
                        currentTimeSeconds = currentTime,
                        onSeekToTime = onSeekToTime
                    )
                }
            }

            // KPI Telemetry Summary Strip
            item {
                val maxAlt = filteredTracks.maxOfOrNull { it.maxAltitudeFeet } ?: 0.0
                val anyRecTas = filteredTracks.any { it.hasRecordedTas }
                val maxSpeed = filteredTracks.maxOfOrNull { it.maxSpeedKnots } ?: 0.0
                val maxRecMach = filteredTracks.mapNotNull { it.maxRecordedMach }.maxOrNull()
                val maxG = filteredTracks.maxOfOrNull { it.maxGLoad } ?: 1.0
                val totalNm = computeTrackDistanceNm(primaryTrack)

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        KpiStatCard(
                            label = "MAX ALTITUDE",
                            value = com.example.domain.geo.UnitDisplay.altitudeFt(maxAlt),
                            detail = String.format(Locale.US, "FL%03d", (maxAlt / 100).toInt()),
                            accent = HudCyan,
                            modifier = Modifier.weight(1f)
                        )
                        KpiStatCard(
                            label = if (anyRecTas) "PEAK RECORDED TAS" else "MAX GROUND SPEED",
                            value = com.example.domain.geo.UnitDisplay.speedKt(maxSpeed),
                            detail = if (maxRecMach != null) {
                                String.format(Locale.US, "Mach %.2f (MEAS)", maxRecMach)
                            } else {
                                "CALCULATED GS"
                            },
                            accent = AvionicsGreen,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        KpiStatCard(
                            label = "PEAK LOAD FACTOR",
                            value = String.format(Locale.US, "%.1f G", maxG),
                            detail = if (maxG >= 5.5) "High-G Envelope" else "Nominal G",
                            accent = if (maxG >= 5.5) BanditCrimson else AmberCaution,
                            modifier = Modifier.weight(1f)
                        )
                        KpiStatCard(
                            label = "SORTIE DISTANCE",
                            value = com.example.domain.geo.UnitDisplay.distanceNm(totalNm, 1),
                            detail = "${primaryTrack.callsign} Path",
                            accent = TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Altitude Profile Chart (Interactive Scrub)
            item {
                TelemetryLineChartCard(
                    title = "ALTITUDE PROFILE (FT MSL)",
                    subtitle = "Drag chart to scrub timeline",
                    tracks = filteredTracks,
                    durationSeconds = flight.durationSeconds,
                    currentTimeSeconds = currentTime,
                    valueExtractor = { it.altitudeFeet },
                    valueFormatter = { com.example.domain.geo.UnitDisplay.altitudeFt(it) },
                    referenceThreshold = null,
                    referenceLabel = null,
                    onScrubTime = onSeekToTime,
                    modifier = Modifier.testTag("altitude_chart_card")
                )
            }

            // Speed Profile Chart (Interactive Scrub - Recorded TAS when present, otherwise Calculated Ground Speed)
            item {
                val anyRecTas = filteredTracks.any { it.hasRecordedTas }
                TelemetryLineChartCard(
                    title = if (anyRecTas) {
                        "TRUE AIRSPEED PROFILE (KTAS - MEASURED)"
                    } else {
                        "GROUND SPEED PROFILE (KTS GS - CALCULATED)"
                    },
                    subtitle = if (anyRecTas) {
                        "Recorded ACMI True Airspeed — drag chart to scrub"
                    } else {
                        "Derived from WGS84 position & time deltas (CALCULATED GS)"
                    },
                    tracks = filteredTracks,
                    durationSeconds = flight.durationSeconds,
                    currentTimeSeconds = currentTime,
                    valueExtractor = { it.recordedTasKnots ?: it.groundSpeedKnots },
                    valueFormatter = { com.example.domain.geo.UnitDisplay.speedKt(it) },
                    referenceThreshold = null,
                    referenceLabel = null,
                    onScrubTime = onSeekToTime,
                    modifier = Modifier.testTag("speed_chart_card")
                )
            }

            // 2D Top-Down Tactical Track Map (with compatible GPX track overlay if linked)
            item {
                TopDownTrackMapCard(
                    flight = activeFlight,
                    tracksToHighlight = filteredTracks,
                    currentTimeSeconds = currentTime,
                    overlayGpx = uiState.displayedGpx,
                    selectedGpxTrackIndex = uiState.selectedGpxTrackIndex,
                    overlayGpxPoint = uiState.currentGpxPoint
                )
            }

            // Associated GPX Elevation Profile (when a compatible GPX recording is linked)
            uiState.displayedGpx?.let { linkedGpx ->
                val linkedTrack = linkedGpx.selectedTrack(uiState.selectedGpxTrackIndex)
                if (linkedTrack != null) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (linkedGpx.tracks.size > 1) {
                                AnalysisGpxTrackSelectorRow(
                                    gpx = linkedGpx,
                                    selectedTrackIndex = uiState.selectedGpxTrackIndex,
                                    onSelectGpxTrack = onSelectGpxTrack
                                )
                            }
                            GpxElevationProfileCard(
                                track = linkedTrack,
                                currentPoint = uiState.currentGpxPoint,
                                currentTimeSeconds = uiState.currentGpxPoint?.relativeSeconds ?: 0.0,
                                onScrubTime = null,
                                modifier = Modifier.testTag("associated_gpx_elevation_chart_card")
                            )
                        }
                    }
                }
                if (linkedGpx.waypoints.isNotEmpty()) {
                    item {
                        GpxWaypointsSummaryCard(waypoints = linkedGpx.waypoints)
                    }
                }
            }

            // Phase 6 Manual Flight Comparison
            item {
                FlightComparisonSection(
                    availableSources = uiState.availableComparisonSources,
                    selectedRefA = uiState.comparisonRefA,
                    selectedRefB = uiState.comparisonRefB,
                    report = uiState.comparisonReport,
                    onSelectRefA = onSelectComparisonRefA,
                    onSelectRefB = onSelectComparisonRefB
                )
            }

            // Mission Flight Events Log
            item {
                Text(
                    text = "MISSION EVENT LOG (TAP TO JUMP TO 3D)",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextSecondary,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            items(activeFlight.events, key = { it.id }) { event ->
                EventLogRow(
                    event = event,
                    onClick = { onJumpToEventIn3D(event.timestampSeconds, event.aircraftId) }
                )
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun KpiStatCard(
    label: String,
    value: String,
    detail: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = HudPanelSurface,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.border(1.dp, RadarGridLine, RoundedCornerShape(14.dp))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 1
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall.copy(fontFamily = JetBrainsMonoFamily),
                color = accent,
                maxLines = 1
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun TelemetryLineChartCard(
    title: String,
    subtitle: String,
    tracks: List<AircraftTrack>,
    durationSeconds: Double,
    currentTimeSeconds: Double,
    valueExtractor: (TelemetrySample) -> Double,
    valueFormatter: (Double) -> String,
    referenceThreshold: Double?,
    referenceLabel: String?,
    onScrubTime: (Double) -> Unit,
    modifier: Modifier = Modifier
) {
    val textMeasurer = rememberTextMeasurer()
    val (rawMin, rawMax) = remember(tracks, valueExtractor) {
        var lo = Double.POSITIVE_INFINITY
        var hi = Double.NEGATIVE_INFINITY
        var found = false
        for (track in tracks) {
            for (sample in track.samples) {
                val v = valueExtractor(sample)
                if (v.isFinite()) {
                    if (v < lo) lo = v
                    if (v > hi) hi = v
                    found = true
                }
            }
        }
        if (found) lo to hi else 0.0 to 100.0
    }
    val paddingRange = max(100.0, (rawMax - rawMin) * 0.14)
    val minVal = (rawMin - paddingRange * 0.4).coerceAtLeast(0.0)
    val maxVal = rawMax + paddingRange
    val safeSpan = (maxVal - minVal).coerceAtLeast(1.0)
    val safeDuration = durationSeconds.coerceAtLeast(1.0)

    val primaryTrack = tracks.firstOrNull()
    val currentVal = primaryTrack?.let {
        TelemetryInterpolator.sampleAt(it, currentTimeSeconds)?.let(valueExtractor)
    }

    Surface(
        color = HudPanelSurface,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, RadarGridLine, RoundedCornerShape(16.dp))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                if (currentVal != null) {
                    Surface(
                        color = (primaryTrack.colorRole.color).copy(alpha = 0.18f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "${primaryTrack.callsign}: ${valueFormatter(currentVal)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = primaryTrack.colorRole.color,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(175.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AvionicsSlate)
                    .pointerInput(safeDuration) {
                        detectTapGestures { offset ->
                            val frac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                            onScrubTime(frac * safeDuration)
                        }
                    }
                    .pointerInput(safeDuration) {
                        detectHorizontalDragGestures { change, _ ->
                            change.consume()
                            val frac = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                            onScrubTime(frac * safeDuration)
                        }
                    }
            ) {
                if (size.width <= 40f || size.height <= 40f) return@Canvas
                val padLeft = 10f
                val padRight = 10f
                val padTop = 16f
                val padBottom = 18f
                val chartW = (size.width - padLeft - padRight).coerceAtLeast(1f)
                val chartH = (size.height - padTop - padBottom).coerceAtLeast(1f)

                // Horizontal grid lines (4 steps)
                for (step in 0..3) {
                    val frac = step / 3f
                    val y = padTop + chartH * frac
                    drawLine(
                        color = RadarGridLine.copy(alpha = 0.6f),
                        start = Offset(padLeft, y),
                        end = Offset(size.width - padRight, y),
                        strokeWidth = 1f
                    )
                    val gridVal = maxVal - frac * safeSpan
                    val measured = textMeasurer.measure(
                        text = valueFormatter(gridVal),
                        style = TextStyle(
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 9.sp,
                            color = TextSecondary.copy(alpha = 0.8f)
                        )
                    )
                    drawText(
                        textLayoutResult = measured,
                        topLeft = Offset(
                            padLeft + 4f,
                            (y - measured.size.height - 2f).coerceIn(2f, (size.height - measured.size.height).coerceAtLeast(2f))
                        )
                    )
                }

                // Optional reference threshold line
                if (referenceThreshold != null && referenceThreshold in minVal..maxVal) {
                    val refY = padTop + chartH * (1f - ((referenceThreshold - minVal) / safeSpan).toFloat())
                    drawLine(
                        color = AmberCaution.copy(alpha = 0.7f),
                        start = Offset(padLeft, refY),
                        end = Offset(size.width - padRight, refY),
                        strokeWidth = 1.4f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))
                    )
                    if (referenceLabel != null) {
                        val measuredRef = textMeasurer.measure(
                            text = referenceLabel,
                            style = TextStyle(
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = AmberCaution
                            )
                        )
                        drawText(
                            textLayoutResult = measuredRef,
                            topLeft = Offset(
                                (size.width - padRight - measuredRef.size.width - 4f).coerceAtLeast(padLeft),
                                (refY - measuredRef.size.height - 2f).coerceIn(2f, (size.height - measuredRef.size.height).coerceAtLeast(2f))
                            )
                        )
                    }
                }

                // Draw curve for each track (strided cleanly for large files)
                tracks.forEachIndexed { idx, track ->
                    val samples = track.samples
                    if (samples.size < 2) return@forEachIndexed
                    val color = track.colorRole.color
                    val step = ((samples.size - 1) / 600 + 1).coerceAtLeast(1)

                    val linePath = Path()
                    val fillPath = Path()
                    var started = false
                    var lastX = padLeft

                    for (i in samples.indices) {
                        if (step > 1 && i != 0 && i != samples.lastIndex && i % step != 0) continue
                        val sample = samples[i]
                        val x = padLeft + ((sample.timestampSeconds / safeDuration).toFloat().coerceIn(0f, 1f)) * chartW
                        val normY = ((valueExtractor(sample) - minVal) / safeSpan).toFloat().coerceIn(0f, 1f)
                        val y = padTop + chartH * (1f - normY)
                        lastX = x

                        if (!started) {
                            linePath.moveTo(x, y)
                            fillPath.moveTo(x, padTop + chartH)
                            fillPath.lineTo(x, y)
                            started = true
                        } else {
                            linePath.lineTo(x, y)
                            fillPath.lineTo(x, y)
                        }
                    }
                    if (started) {
                        fillPath.lineTo(lastX, padTop + chartH)
                        fillPath.close()
                    }

                    if (idx == 0) {
                        drawPath(
                            path = fillPath,
                            brush = Brush.verticalGradient(
                                colors = listOf(color.copy(alpha = 0.26f), Color.Transparent),
                                startY = padTop,
                                endY = padTop + chartH
                            )
                        )
                    }

                    drawPath(
                        path = linePath,
                        color = color,
                        style = Stroke(width = if (idx == 0) 2.8f else 2.0f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }

                // Live Playhead Cursor
                val playX = padLeft + ((currentTimeSeconds / safeDuration).toFloat().coerceIn(0f, 1f)) * chartW
                drawLine(
                    color = Color.White.copy(alpha = 0.9f),
                    start = Offset(playX, padTop - 4f),
                    end = Offset(playX, padTop + chartH),
                    strokeWidth = 2f
                )

                // Playhead sample dots
                tracks.forEach { track ->
                    val s = TelemetryInterpolator.sampleAt(track, currentTimeSeconds) ?: return@forEach
                    val normY = ((valueExtractor(s) - minVal) / safeSpan).toFloat().coerceIn(0f, 1f)
                    val dotY = padTop + chartH * (1f - normY)
                    drawCircle(
                        color = track.colorRole.color,
                        radius = 5.5f,
                        center = Offset(playX, dotY)
                    )
                    drawCircle(
                        color = Color.White,
                        radius = 2.5f,
                        center = Offset(playX, dotY)
                    )
                }
            }
        }
    }
}

@Composable
private fun TopDownTrackMapCard(
    flight: FlightRecording,
    tracksToHighlight: List<AircraftTrack>,
    currentTimeSeconds: Double,
    overlayGpx: GpxRecording? = null,
    selectedGpxTrackIndex: Int = 0,
    overlayGpxPoint: GpxTrackPoint? = null
) {
    val highlightIds = remember(tracksToHighlight) { tracksToHighlight.map { it.id }.toSet() }
    val gpxWpts = overlayGpx?.waypoints.orEmpty()
    val boundsTuple = remember(flight.id, overlayGpx?.id) {
        var loLat = Double.POSITIVE_INFINITY
        var hiLat = Double.NEGATIVE_INFINITY
        var loLon = Double.POSITIVE_INFINITY
        var hiLon = Double.NEGATIVE_INFINITY
        var found = false
        for (track in flight.tracks) {
            for (s in track.samples) {
                if (s.latitude < loLat) loLat = s.latitude
                if (s.latitude > hiLat) hiLat = s.latitude
                if (s.longitude < loLon) loLon = s.longitude
                if (s.longitude > hiLon) hiLon = s.longitude
                found = true
            }
        }
        overlayGpx?.tracks?.forEach { t ->
            for (p in t.points) {
                if (p.latitude < loLat) loLat = p.latitude
                if (p.latitude > hiLat) hiLat = p.latitude
                if (p.longitude < loLon) loLon = p.longitude
                if (p.longitude > hiLon) hiLon = p.longitude
                found = true
            }
        }
        overlayGpx?.waypoints?.forEach { w ->
            if (w.latitude < loLat) loLat = w.latitude
            if (w.latitude > hiLat) hiLat = w.latitude
            if (w.longitude < loLon) loLon = w.longitude
            if (w.longitude > hiLon) hiLon = w.longitude
            found = true
        }
        if (found) {
            listOf(loLat, hiLat, loLon, hiLon)
        } else {
            listOf(flight.referenceLat, flight.referenceLat, flight.referenceLon, flight.referenceLon)
        }
    }
    val minLat = boundsTuple[0]
    val maxLat = boundsTuple[1]
    val minLon = boundsTuple[2]
    val maxLon = boundsTuple[3]
    val spanLat = (maxLat - minLat).coerceAtLeast(0.02)
    val spanLon = (maxLon - minLon).coerceAtLeast(0.02)
    val textMeasurer = rememberTextMeasurer()

    Surface(
        color = HudPanelSurface,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, RadarGridLine, RoundedCornerShape(16.dp))
            .testTag("top_down_track_map")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "2D TACTICAL TRACK PLANVIEW",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary
                    )
                    Text(
                        text = "Top-down ground track projection & heading vectors",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                Text(
                    text = "N ↑",
                    style = MaterialTheme.typography.labelMedium,
                    color = HudCyan
                )
            }

            Spacer(Modifier.height(10.dp))

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(AvionicsSlate)
                    .border(1.dp, RadarGridLine.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
            ) {
                if (size.width <= 40f || size.height <= 40f) return@Canvas
                val pad = 26f
                val w = (size.width - pad * 2f).coerceAtLeast(1f)
                val h = (size.height - pad * 2f).coerceAtLeast(1f)

                // Tactical radar grid
                for (i in 1..4) {
                    val x = pad + w * (i / 5f)
                    val y = pad + h * (i / 5f)
                    drawLine(RadarGridLine.copy(alpha = 0.45f), Offset(x, pad), Offset(x, size.height - pad), 1f)
                    drawLine(RadarGridLine.copy(alpha = 0.45f), Offset(pad, y), Offset(size.width - pad, y), 1f)
                }
                drawCircle(
                    color = RadarGridBright.copy(alpha = 0.35f),
                    radius = minOf(w, h) * 0.42f,
                    center = Offset(size.width / 2f, size.height / 2f),
                    style = Stroke(width = 1.2f)
                )

                fun mapCoord(lat: Double, lon: Double): Offset {
                    val nx = ((lon - minLon) / spanLon).toFloat().coerceIn(0f, 1f)
                    val ny = ((lat - minLat) / spanLat).toFloat().coerceIn(0f, 1f)
                    return Offset(pad + nx * w, pad + (1f - ny) * h)
                }

                for (track in flight.tracks) {
                    val highlighted = track.id in highlightIds
                    val color = track.colorRole.color
                    val alpha = if (highlighted) 0.92f else 0.3f
                    val step = ((track.samples.size - 1) / 600 + 1).coerceAtLeast(1)

                    val path = Path()
                    var pathStarted = false
                    for (idx in track.samples.indices) {
                        if (step > 1 && idx != 0 && idx != track.samples.lastIndex && idx % step != 0) continue
                        val s = track.samples[idx]
                        val p = mapCoord(s.latitude, s.longitude)
                        if (!pathStarted) {
                            path.moveTo(p.x, p.y)
                            pathStarted = true
                        } else {
                            path.lineTo(p.x, p.y)
                        }
                    }
                    drawPath(
                        path = path,
                        color = color.copy(alpha = alpha * 0.45f),
                        style = Stroke(
                            width = 1.5f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                        )
                    )

                    // History solid trail up to active window (never before object spawn)
                    val cur = TelemetryInterpolator.sampleAt(track, currentTimeSeconds)
                    if (cur != null) {
                        val pastPath = Path()
                        var hasPast = false
                        for (idx in track.samples.indices) {
                            val s = track.samples[idx]
                            if (s.timestampSeconds > currentTimeSeconds) break
                            if (step > 1 && idx != 0 && idx % step != 0) continue
                            val p = mapCoord(s.latitude, s.longitude)
                            if (!hasPast) {
                                pastPath.moveTo(p.x, p.y)
                                hasPast = true
                            } else {
                                pastPath.lineTo(p.x, p.y)
                            }
                        }
                        if (hasPast) {
                            drawPath(
                                path = pastPath,
                                color = color.copy(alpha = alpha),
                                style = Stroke(width = if (highlighted) 3.2f else 1.8f, cap = StrokeCap.Round)
                            )
                        }

                        // Current aircraft marker + heading vector
                        val pos = mapCoord(cur.latitude, cur.longitude)
                        val hdgRad = Math.toRadians(cur.headingDeg)
                        val vecEnd = Offset(
                            pos.x + sin(hdgRad).toFloat() * 20f,
                            pos.y - cos(hdgRad).toFloat() * 20f
                        )
                        drawLine(
                            color = color,
                            start = pos,
                            end = vecEnd,
                            strokeWidth = 2.4f,
                            cap = StrokeCap.Round
                        )
                        drawCircle(
                            color = color,
                            radius = if (highlighted) 6.5f else 4.5f,
                            center = pos
                        )
                        drawCircle(
                            color = ObsidianBg,
                            radius = 2.2f,
                            center = pos
                        )
                        val measuredCallsign = textMeasurer.measure(
                            text = track.callsign,
                            style = TextStyle(
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = color
                            )
                        )
                        val maxLabelX = (size.width - measuredCallsign.size.width - 6f).coerceAtLeast(6f)
                        val maxLabelY = (size.height - measuredCallsign.size.height - 6f).coerceAtLeast(6f)
                        drawText(
                            textLayoutResult = measuredCallsign,
                            topLeft = Offset(
                                (pos.x + 10f).coerceIn(6f, maxLabelX),
                                (pos.y - 10f).coerceIn(6f, maxLabelY)
                            )
                        )
                    }
                }

                // Compatible GPX Overlay across ALL tracks/routes + waypoints (segment-aware)
                if (overlayGpx != null) {
                    val activeGpxIdx = selectedGpxTrackIndex.coerceIn(0, (overlayGpx.tracks.size - 1).coerceAtLeast(0))
                    overlayGpx.tracks.forEachIndexed { trkIdx, gpxTrk ->
                        val isSelectedTrk = trkIdx == activeGpxIdx
                        val trkColor = if (gpxTrk.kind == GpxTrackKind.ROUTE) HudCyan else AvionicsGreen
                        val trkAlpha = if (isSelectedTrk) 0.85f else 0.34f
                        val trkWidth = if (isSelectedTrk) 2.5f else 1.5f
                        val pts = gpxTrk.points
                        val stride = ((pts.size - 1) / 800 + 1).coerceAtLeast(1)
                        var currentSeg = -1
                        var segPath = Path()
                        for (idx in pts.indices) {
                            val pt = pts[idx]
                            val segChange = pt.segmentIndex != currentSeg
                            val nextSegChange = idx == pts.lastIndex || pts[idx + 1].segmentIndex != pt.segmentIndex
                            if (stride > 1 && !segChange && !nextSegChange && idx % stride != 0) continue
                            val p = mapCoord(pt.latitude, pt.longitude)
                            if (segChange) {
                                if (currentSeg >= 0) {
                                    drawPath(
                                        path = segPath,
                                        color = trkColor.copy(alpha = trkAlpha),
                                        style = Stroke(width = trkWidth, cap = StrokeCap.Round)
                                    )
                                }
                                segPath = Path()
                                segPath.moveTo(p.x, p.y)
                                currentSeg = pt.segmentIndex
                            } else {
                                segPath.lineTo(p.x, p.y)
                            }
                        }
                        if (currentSeg >= 0) {
                            drawPath(
                                path = segPath,
                                color = trkColor.copy(alpha = trkAlpha),
                                style = Stroke(width = trkWidth, cap = StrokeCap.Round)
                            )
                        }
                    }
                    gpxWpts.forEach { wpt ->
                        val wp = mapCoord(wpt.latitude, wpt.longitude)
                        drawCircle(color = AmberCaution, radius = 4.2f, center = wp)
                    }
                    overlayGpxPoint?.let { gp ->
                        val pos = mapCoord(gp.latitude, gp.longitude)
                        val diamond = Path().apply {
                            moveTo(pos.x, pos.y - 8f)
                            lineTo(pos.x + 7f, pos.y)
                            lineTo(pos.x, pos.y + 8f)
                            lineTo(pos.x - 7f, pos.y)
                            close()
                        }
                        drawPath(path = diamond, color = AvionicsGreen)
                    }
                }
            }
        }
    }
}

@Composable
private fun EventLogRow(
    event: FlightEvent,
    onClick: () -> Unit
) {
    Surface(
        color = HudPanelSurface,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, RadarGridLine, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag("event_row_${event.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                color = AmberCaution.copy(alpha = 0.16f),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(
                    text = formatTimeClock(event.timestampSeconds),
                    style = MaterialTheme.typography.labelMedium,
                    color = AmberCaution,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = event.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = event.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Default.PlayCircleOutline,
                contentDescription = "Jump to event in 3D Scope",
                tint = HudCyan
            )
        }
    }
}

private fun computeTrackDistanceNm(track: AircraftTrack): Double {
    val s = track.samples
    if (s.size < 2) return 0.0
    var meters = 0.0
    for (i in 1 until s.size) {
        val dNorth = (s[i].latitude - s[i - 1].latitude) * 111_320.0
        val dEast = (s[i].longitude - s[i - 1].longitude) * 111_320.0 * cos(Math.toRadians(s[i].latitude))
        meters += sqrt(dNorth * dNorth + dEast * dEast)
    }
    return meters / 1852.0
}

@Composable
private fun AnalysisGpxTrackSelectorRow(
    gpx: GpxRecording,
    selectedTrackIndex: Int,
    onSelectGpxTrack: (Int) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        gpx.tracks.forEachIndexed { idx, track ->
            val selected = idx == selectedTrackIndex.coerceIn(0, gpx.tracks.lastIndex)
            val accent = if (track.kind == GpxTrackKind.ROUTE) HudCyan else AvionicsGreen
            FilterChip(
                selected = selected,
                onClick = { onSelectGpxTrack(idx) },
                label = {
                    Text(
                        text = String.format(
                            Locale.US,
                            "%s: %s (%d pts • %.1f km)",
                            track.kind.label,
                            track.name,
                            track.totalRawPointCount,
                            track.totalDistanceKm
                        ),
                        style = MaterialTheme.typography.labelSmall
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = AvionicsSlate,
                    labelColor = TextSecondary,
                    selectedContainerColor = accent.copy(alpha = 0.20f),
                    selectedLabelColor = accent
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = selected,
                    borderColor = RadarGridLine,
                    selectedBorderColor = accent
                ),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("analysis_gpx_track_chip_$idx")
            )
        }
    }
}

@Composable
private fun GpxAnalysisDashboard(
    uiState: FlightScopeUiState,
    gpx: GpxRecording,
    selectedTrackIndex: Int,
    onSelectGpxTrack: (Int) -> Unit,
    currentPoint: GpxTrackPoint?,
    currentTimeSeconds: Double,
    onSeekToTime: (Double) -> Unit,
    onSelectAnalysisSeriesType: (AnalysisSeriesType) -> Unit,
    onToggleCustomChannel: (com.example.domain.analysis.ChartChannel) -> Unit,
    onSelectCustomXAxis: (com.example.domain.analysis.ChartXAxis) -> Unit,
    onExportChartCsv: () -> Unit,
    onSetMeasureA: (Int) -> Unit,
    onSetMeasureB: (Int) -> Unit,
    onZoomChart: (Float) -> Unit,
    onPanChartWindow: (Float) -> Unit,
    onResetChartZoom: () -> Unit,
    onSelectComparisonRefA: (ComparisonSourceRef) -> Unit,
    onSelectComparisonRefB: (ComparisonSourceRef) -> Unit,
    modifier: Modifier = Modifier
) {
    val track = gpx.selectedTrack(selectedTrackIndex)
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 920.dp)
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .testTag("analysis_lazy_column"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "GPX Track Analysis",
                        style = MaterialTheme.typography.headlineSmall,
                        color = TextPrimary
                    )
                    Text(
                        text = "${gpx.title}  •  ${formatLatLonCompact(gpx.referenceLat, gpx.referenceLon)}  •  GPX ${gpx.gpxVersion} (${gpx.trackCount} trk, ${gpx.routeCount} rte, ${gpx.waypoints.size} wpt)",
                        style = MaterialTheme.typography.labelMedium,
                        color = AvionicsGreen
                    )
                    if (gpx.tracks.size > 1) {
                        AnalysisGpxTrackSelectorRow(
                            gpx = gpx,
                            selectedTrackIndex = selectedTrackIndex,
                            onSelectGpxTrack = onSelectGpxTrack
                        )
                    }
                }
            }

            uiState.analysisBundle?.let { bundle ->
                item {
                    Phase6FlightStatisticsGrid(stats = bundle.statistics)
                }
                item {
                    SynchronizedMultiChartCard(
                        bundle = bundle,
                        selectedSeriesType = uiState.selectedAnalysisSeriesType,
                        chartZoomFactor = uiState.chartZoomFactor,
                        chartPanFraction = uiState.chartPanFraction,
                        currentTimeSeconds = currentTimeSeconds,
                        onSelectSeriesType = onSelectAnalysisSeriesType,
                        onZoomIn = { onZoomChart(1.5f) },
                        onZoomOut = { onZoomChart(1f / 1.5f) },
                        onPanWindow = onPanChartWindow,
                        onResetZoom = onResetChartZoom,
                        onSeekToTime = onSeekToTime
                    )
                }
                item {
                    com.example.ui.components.CustomChartCard(
                        source = com.example.ui.chartSourceFor(uiState),
                        selected = uiState.customChartChannels,
                        xAxis = uiState.customChartXAxis,
                        currentTimeSeconds = currentTimeSeconds,
                        onToggleChannel = onToggleCustomChannel,
                        onSelectXAxis = onSelectCustomXAxis,
                        onSeekToTime = onSeekToTime,
                        onExportCsv = onExportChartCsv
                    )
                }
                item {
                    com.example.ui.components.MeasureCard(
                        source = com.example.ui.chartSourceFor(uiState),
                        indexA = uiState.measureIndexA,
                        indexB = uiState.measureIndexB,
                        currentTimeSeconds = currentTimeSeconds,
                        onSetA = onSetMeasureA,
                        onSetB = onSetMeasureB,
                        onSeekToTime = onSeekToTime
                    )
                }
                item {
                    VerticalProfileCard(
                        profileSeries = bundle.verticalProfileSeries,
                        currentTimeSeconds = currentTimeSeconds,
                        onSeekToTime = onSeekToTime
                    )
                }
            }

            if (track != null) {
                item {
                    val maxEleText = track.maxElevationMeters?.let {
                        if (com.example.domain.geo.UnitDisplay.metric) String.format(Locale.US, "%.0f m", it) else String.format(Locale.US, "%,d ft", (it * 3.28084).toInt())
                    } ?: "N/A"
                    val maxEleDetail = track.maxElevationMeters?.let {
                        if (com.example.domain.geo.UnitDisplay.metric) String.format(Locale.US, "%,d ft MSL (Measured)", (it * 3.28084).toInt()) else String.format(Locale.US, "%.0f m MSL (Measured)", it)
                    } ?: "No <ele> recorded"

                    val peakSpeedText = track.maxCalculatedSpeedKnots?.let {
                        com.example.domain.geo.UnitDisplay.speedKt(it)
                    } ?: "--"
                    val peakSpeedDetail = if (track.maxCalculatedSpeedKnots != null) {
                        "Derived from GPS timestamps"
                    } else {
                        "Insufficient timestamps"
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            KpiStatCard(
                                label = "MAX ELEVATION (MEAS)",
                                value = maxEleText,
                                detail = maxEleDetail,
                                accent = AvionicsGreen,
                                modifier = Modifier.weight(1f)
                            )
                            KpiStatCard(
                                label = "PEAK GND SPEED (CALC)",
                                value = peakSpeedText,
                                detail = peakSpeedDetail,
                                accent = AmberCaution,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            KpiStatCard(
                                label = "${track.kind.label} DISTANCE (CALC)",
                                value = com.example.domain.geo.UnitDisplay.distanceKm(track.totalDistanceKm),
                                detail = "File total " + com.example.domain.geo.UnitDisplay.distanceKm(gpx.totalDistanceAllTracksKm),
                                accent = HudCyan,
                                modifier = Modifier.weight(1f)
                            )
                            KpiStatCard(
                                label = "GPX POINTS / SEGS",
                                value = "${track.totalRawPointCount}",
                                detail = "${track.segmentCount} seg • ${gpx.totalRawPointAllTracks} file pts",
                                accent = TextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                item {
                    GpxElevationProfileCard(
                        track = track,
                        currentPoint = currentPoint,
                        currentTimeSeconds = currentTimeSeconds,
                        onScrubTime = onSeekToTime,
                        modifier = Modifier.testTag("gpx_elevation_chart_card")
                    )
                }
            }

            item {
                GpxGeographicTrackMapCard(
                    gpx = gpx,
                    selectedTrackIndex = selectedTrackIndex,
                    currentPoint = currentPoint,
                    modifier = Modifier.testTag("gpx_track_map_card")
                )
            }

            item {
                FlightComparisonSection(
                    availableSources = uiState.availableComparisonSources,
                    selectedRefA = uiState.comparisonRefA,
                    selectedRefB = uiState.comparisonRefB,
                    report = uiState.comparisonReport,
                    onSelectRefA = onSelectComparisonRefA,
                    onSelectRefB = onSelectComparisonRefB
                )
            }

            if (gpx.waypoints.isNotEmpty()) {
                item {
                    GpxWaypointsSummaryCard(waypoints = gpx.waypoints)
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun GpxWaypointsSummaryCard(
    waypoints: List<GpxWaypoint>
) {
    Surface(
        color = HudPanelSurface,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, AmberCaution.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
            .testTag("gpx_waypoints_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "STANDALONE GPX WAYPOINTS (${waypoints.size})",
                style = MaterialTheme.typography.titleSmall,
                color = AmberCaution
            )
            waypoints.take(25).forEach { wpt ->
                val eleText = wpt.elevationMeters?.let { String.format(Locale.US, " • %.0fm", it) } ?: ""
                val coordsText = formatLatLonCompact(wpt.latitude, wpt.longitude)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(AvionicsSlate, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = wpt.name,
                            style = MaterialTheme.typography.labelMedium,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        wpt.description?.let { desc ->
                            Text(
                                text = desc,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Text(
                        text = "$coordsText$eleText",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = AmberCaution
                    )
                }
            }
        }
    }
}

@Composable
private fun GpxElevationProfileCard(
    track: GpxTrack,
    currentPoint: GpxTrackPoint?,
    currentTimeSeconds: Double,
    onScrubTime: ((Double) -> Unit)?,
    modifier: Modifier = Modifier
) {
    val textMeasurer = rememberTextMeasurer()
    val safeDuration = track.durationSeconds.coerceAtLeast(1.0)

    Surface(
        color = HudPanelSurface,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, RadarGridLine, RoundedCornerShape(16.dp))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "ELEVATION PROFILE (MEASURED)",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary
                    )
                    Text(
                        text = if (onScrubTime != null) "Drag chart to scrub ${track.name}" else "Linked GPX elevation curve",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                currentPoint?.elevationMeters?.let { eleM ->
                    Surface(
                        color = AvionicsGreen.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = com.example.domain.geo.UnitDisplay.altitudeM(eleM),
                            style = MaterialTheme.typography.labelMedium,
                            color = AvionicsGreen,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            if (!track.hasElevation) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(110.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(AvionicsSlate),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No elevation (<ele>) data recorded in this GPX file.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else {
                val rawMin = track.minElevationMeters ?: 0.0
                val rawMax = track.maxElevationMeters ?: 100.0
                val spanPad = max(25.0, (rawMax - rawMin) * 0.14)
                val minVal = (rawMin - spanPad * 0.35)
                val maxVal = rawMax + spanPad
                val safeSpan = (maxVal - minVal).coerceAtLeast(1.0)

                val scrubModifier = if (onScrubTime != null) {
                    Modifier
                        .pointerInput(safeDuration) {
                            detectTapGestures { offset ->
                                val frac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                onScrubTime(frac * safeDuration)
                            }
                        }
                        .pointerInput(safeDuration) {
                            detectHorizontalDragGestures { change, _ ->
                                change.consume()
                                val frac = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                                onScrubTime(frac * safeDuration)
                            }
                        }
                } else {
                    Modifier
                }

                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(AvionicsSlate)
                        .then(scrubModifier)
                ) {
                    if (size.width <= 40f || size.height <= 40f) return@Canvas
                    val padLeft = 10f
                    val padRight = 10f
                    val padTop = 16f
                    val padBottom = 18f
                    val chartW = (size.width - padLeft - padRight).coerceAtLeast(1f)
                    val chartH = (size.height - padTop - padBottom).coerceAtLeast(1f)

                    for (step in 0..3) {
                        val frac = step / 3f
                        val y = padTop + chartH * frac
                        drawLine(
                            color = RadarGridLine.copy(alpha = 0.6f),
                            start = Offset(padLeft, y),
                            end = Offset(size.width - padRight, y),
                            strokeWidth = 1f
                        )
                        val gridVal = maxVal - frac * safeSpan
                        val measured = textMeasurer.measure(
                            text = String.format(Locale.US, "%.0f m", gridVal),
                            style = TextStyle(
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 9.sp,
                                color = TextSecondary.copy(alpha = 0.85f)
                            )
                        )
                        drawText(
                            textLayoutResult = measured,
                            topLeft = Offset(
                                padLeft + 4f,
                                (y - measured.size.height - 2f).coerceIn(2f, (size.height - measured.size.height).coerceAtLeast(2f))
                            )
                        )
                    }

                    // Draw elevation segments without bridging across <trkseg> gaps or missing ele
                    val pts = track.points
                    val stride = ((pts.size - 1) / 800 + 1).coerceAtLeast(1)
                    var curSeg = -1
                    var segPath = Path()
                    var segHasPoint = false
                    for (idx in pts.indices) {
                        val pt = pts[idx]
                        val segChange = pt.segmentIndex != curSeg
                        val nextSegChange = idx == pts.lastIndex || pts[idx + 1].segmentIndex != pt.segmentIndex
                        if (stride > 1 && !segChange && !nextSegChange && idx % stride != 0) continue
                        val ele = pt.elevationMeters
                        if (ele == null || segChange) {
                            if (segHasPoint) {
                                drawPath(
                                    path = segPath,
                                    color = AvionicsGreen,
                                    style = Stroke(width = 2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                )
                            }
                            segPath = Path()
                            segHasPoint = false
                            curSeg = pt.segmentIndex
                        }
                        if (ele != null) {
                            val x = padLeft + ((pt.relativeSeconds / safeDuration).toFloat().coerceIn(0f, 1f)) * chartW
                            val normY = ((ele - minVal) / safeSpan).toFloat().coerceIn(0f, 1f)
                            val y = padTop + chartH * (1f - normY)
                            if (!segHasPoint) {
                                segPath.moveTo(x, y)
                                segHasPoint = true
                            } else {
                                segPath.lineTo(x, y)
                            }
                        }
                    }
                    if (segHasPoint) {
                        drawPath(
                            path = segPath,
                            color = AvionicsGreen,
                            style = Stroke(width = 2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }

                    val playX = padLeft + ((currentTimeSeconds / safeDuration).toFloat().coerceIn(0f, 1f)) * chartW
                    drawLine(
                        color = Color.White.copy(alpha = 0.88f),
                        start = Offset(playX, padTop - 4f),
                        end = Offset(playX, padTop + chartH),
                        strokeWidth = 2f
                    )
                    currentPoint?.elevationMeters?.let { curEle ->
                        val normY = ((curEle - minVal) / safeSpan).toFloat().coerceIn(0f, 1f)
                        val dotY = padTop + chartH * (1f - normY)
                        drawCircle(color = AvionicsGreen, radius = 5.5f, center = Offset(playX, dotY))
                        drawCircle(color = Color.White, radius = 2.5f, center = Offset(playX, dotY))
                    }
                }
            }
        }
    }
}

@Composable
private fun GpxGeographicTrackMapCard(
    gpx: GpxRecording,
    selectedTrackIndex: Int,
    currentPoint: GpxTrackPoint?,
    modifier: Modifier = Modifier
) {
    val boundsTuple = remember(gpx.id) {
        var loLat = Double.POSITIVE_INFINITY
        var hiLat = Double.NEGATIVE_INFINITY
        var loLon = Double.POSITIVE_INFINITY
        var hiLon = Double.NEGATIVE_INFINITY
        var found = false
        for (trk in gpx.tracks) {
            for (pt in trk.points) {
                if (pt.latitude < loLat) loLat = pt.latitude
                if (pt.latitude > hiLat) hiLat = pt.latitude
                if (pt.longitude < loLon) loLon = pt.longitude
                if (pt.longitude > hiLon) hiLon = pt.longitude
                found = true
            }
        }
        for (w in gpx.waypoints) {
            if (w.latitude < loLat) loLat = w.latitude
            if (w.latitude > hiLat) hiLat = w.latitude
            if (w.longitude < loLon) loLon = w.longitude
            if (w.longitude > hiLon) hiLon = w.longitude
            found = true
        }
        if (found) {
            listOf(loLat, hiLat, loLon, hiLon)
        } else {
            listOf(gpx.referenceLat, gpx.referenceLat, gpx.referenceLon, gpx.referenceLon)
        }
    }
    val minLat = boundsTuple[0]
    val maxLat = boundsTuple[1]
    val minLon = boundsTuple[2]
    val maxLon = boundsTuple[3]
    val spanLat = (maxLat - minLat).coerceAtLeast(0.005)
    val spanLon = (maxLon - minLon).coerceAtLeast(0.005)
    val textMeasurer = rememberTextMeasurer()
    val validIdx = selectedTrackIndex.coerceIn(0, (gpx.tracks.size - 1).coerceAtLeast(0))

    Surface(
        color = HudPanelSurface,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, RadarGridLine, RoundedCornerShape(16.dp))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "GEOGRAPHIC GPS TRACK MAP",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary
                    )
                    Text(
                        text = "All tracks, routes (<rte>), waypoints (<wpt>) & <trkseg> breaks",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                Text(
                    text = "N ↑",
                    style = MaterialTheme.typography.labelMedium,
                    color = AvionicsGreen
                )
            }

            Spacer(Modifier.height(10.dp))

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(AvionicsSlate)
                    .border(1.dp, RadarGridLine.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
            ) {
                if (size.width <= 40f || size.height <= 40f) return@Canvas
                val pad = 26f
                val w = (size.width - pad * 2f).coerceAtLeast(1f)
                val h = (size.height - pad * 2f).coerceAtLeast(1f)

                for (i in 1..4) {
                    val x = pad + w * (i / 5f)
                    val y = pad + h * (i / 5f)
                    drawLine(RadarGridLine.copy(alpha = 0.45f), Offset(x, pad), Offset(x, size.height - pad), 1f)
                    drawLine(RadarGridLine.copy(alpha = 0.45f), Offset(pad, y), Offset(size.width - pad, y), 1f)
                }

                fun mapCoord(lat: Double, lon: Double): Offset {
                    val nx = ((lon - minLon) / spanLon).toFloat().coerceIn(0f, 1f)
                    val ny = ((lat - minLat) / spanLat).toFloat().coerceIn(0f, 1f)
                    return Offset(pad + nx * w, pad + (1f - ny) * h)
                }

                // Draw all tracks & routes (dimmed for unselected, bright for selected, strided for 100k+)
                gpx.tracks.forEachIndexed { idx, track ->
                    val isSelected = idx == validIdx
                    val baseColor = if (track.kind == GpxTrackKind.ROUTE) HudCyan else AvionicsGreen
                    val alpha = if (isSelected) 0.88f else 0.34f
                    val width = if (isSelected) 2.8f else 1.6f
                    val pts = track.points
                    val stride = ((pts.size - 1) / 800 + 1).coerceAtLeast(1)
                    var currentSeg = -1
                    var segPath = Path()
                    for (pIdx in pts.indices) {
                        val pt = pts[pIdx]
                        val segChange = pt.segmentIndex != currentSeg
                        val nextSegChange = pIdx == pts.lastIndex || pts[pIdx + 1].segmentIndex != pt.segmentIndex
                        if (stride > 1 && !segChange && !nextSegChange && pIdx % stride != 0) continue
                        val p = mapCoord(pt.latitude, pt.longitude)
                        if (segChange) {
                            if (currentSeg >= 0) {
                                drawPath(
                                    path = segPath,
                                    color = baseColor.copy(alpha = alpha),
                                    style = Stroke(width = width, cap = StrokeCap.Round)
                                )
                            }
                            segPath = Path()
                            segPath.moveTo(p.x, p.y)
                            currentSeg = pt.segmentIndex
                        } else {
                            segPath.lineTo(p.x, p.y)
                        }
                    }
                    if (currentSeg >= 0) {
                        drawPath(
                            path = segPath,
                            color = baseColor.copy(alpha = alpha),
                            style = Stroke(width = width, cap = StrokeCap.Round)
                        )
                    }
                }

                // Standalone <wpt> waypoint markers
                gpx.waypoints.forEach { wpt ->
                    val wp = mapCoord(wpt.latitude, wpt.longitude)
                    drawCircle(color = AmberCaution, radius = 4.5f, center = wp)
                    val measuredWpt = textMeasurer.measure(
                        text = wpt.name,
                        style = TextStyle(
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            color = AmberCaution
                        )
                    )
                    val maxX = (size.width - measuredWpt.size.width - 6f).coerceAtLeast(6f)
                    val maxY = (size.height - measuredWpt.size.height - 6f).coerceAtLeast(6f)
                    drawText(
                        textLayoutResult = measuredWpt,
                        topLeft = Offset((wp.x + 6f).coerceIn(6f, maxX), (wp.y - 10f).coerceIn(6f, maxY))
                    )
                }

                currentPoint?.let { gp ->
                    val pos = mapCoord(gp.latitude, gp.longitude)
                    gp.calculatedTrackDeg?.let { cog ->
                        val rad = Math.toRadians(cog)
                        drawLine(
                            color = AmberCaution,
                            start = pos,
                            end = Offset(
                                pos.x + sin(rad).toFloat() * 18f,
                                pos.y - cos(rad).toFloat() * 18f
                            ),
                            strokeWidth = 2.2f,
                            cap = StrokeCap.Round
                        )
                    }
                    drawCircle(color = AvionicsGreen, radius = 6.5f, center = pos)
                    drawCircle(color = ObsidianBg, radius = 2.5f, center = pos)

                    val measuredLabel = textMeasurer.measure(
                        text = formatLatLonCompact(gp.latitude, gp.longitude),
                        style = TextStyle(
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = AvionicsGreen
                        )
                    )
                    val maxX = (size.width - measuredLabel.size.width - 6f).coerceAtLeast(6f)
                    val maxY = (size.height - measuredLabel.size.height - 6f).coerceAtLeast(6f)
                    drawText(
                        textLayoutResult = measuredLabel,
                        topLeft = Offset((pos.x + 10f).coerceIn(6f, maxX), (pos.y - 10f).coerceIn(6f, maxY))
                    )
                }
            }
        }
    }
}
