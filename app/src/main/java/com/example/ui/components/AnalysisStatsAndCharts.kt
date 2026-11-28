package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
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
import com.example.domain.analysis.AnalysisChartPoint
import com.example.domain.analysis.AnalysisChartSeries
import com.example.domain.analysis.AnalysisSeriesType
import com.example.domain.analysis.DataProvenance
import com.example.domain.analysis.FlightAnalysisBundle
import com.example.domain.analysis.FlightStatisticsSummary
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.AvionicsGreen
import com.example.ui.theme.AvionicsSlate
import com.example.ui.theme.BanditCrimson
import com.example.ui.theme.HudCyan
import com.example.ui.theme.HudPanelSurface
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.RadarGridLine
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WingmanViolet
import java.util.Locale
import kotlin.math.abs

private val SeriesPalette = listOf(
    HudCyan,
    AmberCaution,
    AvionicsGreen,
    BanditCrimson,
    WingmanViolet
)

@Composable
fun Phase6FlightStatisticsGrid(
    stats: FlightStatisticsSummary,
    modifier: Modifier = Modifier
) {
    val durationValue = stats.durationSeconds?.let { formatTimeClock(it) } ?: "Unavailable"
    val durationDetail = if (stats.durationSeconds != null) {
        "${stats.recordedPointCount} pts • ${stats.durationProvenance.badge}"
    } else {
        "No timestamps recorded"
    }

    val distanceValue = if (com.example.domain.geo.UnitDisplay.metric) String.format(Locale.US, "%.2f km", stats.trackDistanceKm) else String.format(Locale.US, "%.2f NM", stats.trackDistanceNm)
    val distanceDetail = (if (com.example.domain.geo.UnitDisplay.metric) String.format(Locale.US, "%.2f NM", stats.trackDistanceNm) else String.format(Locale.US, "%.2f km", stats.trackDistanceKm)) + " • CALCULATED"

    val altValue = if (stats.minAltitudeMeters != null && stats.maxAltitudeMeters != null) {
        if (com.example.domain.geo.UnitDisplay.metric) String.format(Locale.US, "%.0f – %.0f m", stats.minAltitudeMeters, stats.maxAltitudeMeters) else String.format(Locale.US, "%,d – %,d ft", (stats.minAltitudeMeters * 3.28084).toInt(), (stats.maxAltitudeMeters * 3.28084).toInt())
    } else {
        "Unavailable"
    }
    val altDetail = if (stats.minAltitudeMeters != null && stats.maxAltitudeMeters != null) {
        if (com.example.domain.geo.UnitDisplay.metric) String.format(
            Locale.US,
            "%,d – %,d ft • MEASURED",
            (stats.minAltitudeMeters * 3.28084).toInt(),
            (stats.maxAltitudeMeters * 3.28084).toInt()
        ) else String.format(Locale.US, "%.0f – %.0f m • MEASURED", stats.minAltitudeMeters, stats.maxAltitudeMeters)
    } else {
        "No altitude recorded"
    }

    val maxSpeedValue = stats.maxSpeedKnots?.let {
        if (com.example.domain.geo.UnitDisplay.metric) String.format(Locale.US, "%.0f km/h", it * 1.852) else String.format(Locale.US, "%.0f kts", it)
    } ?: "Unavailable"
    val maxSpeedDetail = if (stats.maxSpeedKnots != null) {
        (if (com.example.domain.geo.UnitDisplay.metric) String.format(Locale.US, "%.0f kts", stats.maxSpeedKnots) else String.format(Locale.US, "%.0f km/h", stats.maxSpeedKnots * 1.852)) + " • " + stats.speedProvenance.badge
    } else {
        "Insufficient timestamps"
    }

    val avgSpeedValue = stats.averageGroundSpeedKnots?.let {
        if (com.example.domain.geo.UnitDisplay.metric) String.format(Locale.US, "%.1f km/h", it * 1.852) else String.format(Locale.US, "%.1f kts", it)
    } ?: "Unavailable"
    val avgSpeedDetail = if (stats.averageGroundSpeedKnots != null) {
        (if (com.example.domain.geo.UnitDisplay.metric) String.format(Locale.US, "%.1f kts", stats.averageGroundSpeedKnots) else String.format(Locale.US, "%.1f km/h", stats.averageGroundSpeedKnots * 1.852)) + " • " + stats.avgGroundSpeedProvenance.badge
    } else {
        "Requires valid coords + time"
    }

    val vsValue = when {
        stats.maxClimbRateFpm != null && stats.maxDescentRateFpm != null ->
            if (com.example.domain.geo.UnitDisplay.metric) String.format(Locale.US, "+%.1f / -%.1f", stats.maxClimbRateFpm * 0.00508, stats.maxDescentRateFpm * 0.00508) else String.format(Locale.US, "+%.0f / -%.0f", stats.maxClimbRateFpm, stats.maxDescentRateFpm)
        stats.maxClimbRateFpm != null ->
            com.example.domain.geo.UnitDisplay.verticalSpeedFpm(stats.maxClimbRateFpm)
        stats.maxDescentRateFpm != null ->
            com.example.domain.geo.UnitDisplay.verticalSpeedFpm(-stats.maxDescentRateFpm)
        else -> "Unavailable"
    }
    val vsDetail = if (stats.maxClimbRateMps != null || stats.maxDescentRateMps != null) {
        val cMps = stats.maxClimbRateMps?.let { String.format(Locale.US, "+%.1f", it) } ?: "--"
        val dMps = stats.maxDescentRateMps?.let { String.format(Locale.US, "-%.1f", it) } ?: "--"
        (if (com.example.domain.geo.UnitDisplay.metric) "m/s (fpm ${stats.maxClimbRateFpm?.let { String.format(Locale.US, "+%.0f", it) } ?: "--"} / ${stats.maxDescentRateFpm?.let { String.format(Locale.US, "-%.0f", it) } ?: "--"})" else "fpm ($cMps / $dMps m/s)") + " • ${stats.verticalRateProvenance.badge}"
    } else {
        "Requires valid altitude + time"
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("phase6_flight_stats_grid"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatMetricTile(
                label = "TOTAL DURATION",
                value = durationValue,
                detail = durationDetail,
                provenance = stats.durationProvenance,
                accent = HudCyan,
                modifier = Modifier
                    .weight(1f)
                    .testTag("stat_duration_card")
            )
            StatMetricTile(
                label = "TRACK DISTANCE",
                value = distanceValue,
                detail = distanceDetail,
                provenance = DataProvenance.CALCULATED,
                accent = AvionicsGreen,
                modifier = Modifier
                    .weight(1f)
                    .testTag("stat_distance_card")
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatMetricTile(
                label = "ALTITUDE MIN / MAX",
                value = altValue,
                detail = altDetail,
                provenance = if (stats.minAltitudeMeters != null) DataProvenance.MEASURED else DataProvenance.UNAVAILABLE,
                accent = HudCyan,
                modifier = Modifier
                    .weight(1f)
                    .testTag("stat_altitude_card")
            )
            val maxSpeedTitle = if (stats.speedProvenance == DataProvenance.MEASURED) {
                "MAX RECORDED TAS"
            } else {
                "MAX GROUND SPEED"
            }
            StatMetricTile(
                label = maxSpeedTitle,
                value = maxSpeedValue,
                detail = maxSpeedDetail,
                provenance = stats.speedProvenance,
                accent = AmberCaution,
                modifier = Modifier
                    .weight(1f)
                    .testTag("stat_max_speed_card")
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatMetricTile(
                label = "AVG GROUND SPEED",
                value = avgSpeedValue,
                detail = avgSpeedDetail,
                provenance = stats.avgGroundSpeedProvenance,
                accent = AvionicsGreen,
                modifier = Modifier
                    .weight(1f)
                    .testTag("stat_avg_speed_card")
            )
            StatMetricTile(
                label = "MAX CLIMB / DESCENT",
                value = vsValue,
                detail = vsDetail,
                provenance = stats.verticalRateProvenance,
                accent = BanditCrimson,
                modifier = Modifier
                    .weight(1f)
                    .testTag("stat_vertical_rate_card")
            )
        }
    }
}

@Composable
private fun StatMetricTile(
    label: String,
    value: String,
    detail: String,
    provenance: DataProvenance,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = HudPanelSurface,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.border(1.dp, RadarGridLine, RoundedCornerShape(14.dp))
    ) {
        Column(modifier = Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                ProvenanceChip(provenance = provenance)
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFamily),
                color = if (provenance == DataProvenance.UNAVAILABLE) TextSecondary else accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun ProvenanceChip(provenance: DataProvenance) {
    val (bg, fg) = when (provenance) {
        DataProvenance.MEASURED -> AvionicsGreen.copy(alpha = 0.16f) to AvionicsGreen
        DataProvenance.CALCULATED -> AmberCaution.copy(alpha = 0.16f) to AmberCaution
        DataProvenance.MIXED -> HudCyan.copy(alpha = 0.16f) to HudCyan
        DataProvenance.UNAVAILABLE -> RadarGridLine to TextSecondary
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(bg)
            .padding(horizontal = 5.dp, vertical = 1.dp)
    ) {
        Text(
            text = provenance.badge,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 9.sp,
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Bold
            ),
            color = fg,
            maxLines = 1
        )
    }
}

@Composable
fun SynchronizedMultiChartCard(
    bundle: FlightAnalysisBundle,
    selectedSeriesType: AnalysisSeriesType,
    chartZoomFactor: Float,
    chartPanFraction: Float,
    currentTimeSeconds: Double,
    onSelectSeriesType: (AnalysisSeriesType) -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onPanWindow: (Float) -> Unit,
    onResetZoom: () -> Unit,
    onSeekToTime: (Double) -> Unit,
    modifier: Modifier = Modifier
) {
    val seriesList = bundle.seriesByType[selectedSeriesType].orEmpty()
    val primarySeries = seriesList.firstOrNull()
    var inspectedPoint by remember(bundle.sourceKey, selectedSeriesType) {
        mutableStateOf<AnalysisChartPoint?>(null)
    }
    val textMeasurer = rememberTextMeasurer()

    val validMinX = seriesList.filter { it.hasValidData }.minOfOrNull { it.minX } ?: 0.0
    val validMaxX = seriesList.filter { it.hasValidData }.maxOfOrNull { it.maxX }
        ?.coerceAtLeast(validMinX + 0.01) ?: 1.0
    val fullSpanX = (validMaxX - validMinX).coerceAtLeast(0.01)
    val visibleSpanX = (fullSpanX / chartZoomFactor.coerceIn(1f, 8f)).coerceAtLeast(0.005)
    val maxPan = (1.0f - 1.0f / chartZoomFactor.coerceAtLeast(1.0f)).coerceAtLeast(0f)
    val clampedPan = chartPanFraction.coerceIn(0f, maxPan)
    val windowStartX = validMinX + clampedPan * fullSpanX
    val windowEndX = (windowStartX + visibleSpanX).coerceAtMost(validMaxX)

    val minY = seriesList.filter { it.hasValidData }.minOfOrNull { it.minY } ?: 0.0
    val maxY = seriesList.filter { it.hasValidData }.maxOfOrNull { it.maxY }
        ?.coerceAtLeast(minY + 1.0) ?: 100.0
    val safeSpanY = (maxY - minY).coerceAtLeast(1.0)
    val anyHasData = seriesList.any { it.hasValidData }
    val anyHasGaps = seriesList.any { it.hasGaps }

    Surface(
        color = HudPanelSurface,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, RadarGridLine, RoundedCornerShape(16.dp))
            .testTag("synchronized_analysis_charts_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header + Provenance badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = selectedSeriesType.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary
                        )
                        if (primarySeries != null) {
                            ProvenanceChip(primarySeries.provenance)
                        }
                    }
                    Text(
                        text = if (selectedSeriesType == AnalysisSeriesType.ALTITUDE_VS_DISTANCE) {
                            "Distance (km) vs Altitude (${com.example.domain.geo.UnitDisplay.altitudeUnit().let { u -> if (u == "ft") "ft MSL" else "m MSL" }}) • Tap/drag to sync 3D & Map"
                        } else {
                            "Elapsed (${selectedSeriesType.xAxisUnit}) vs ${when (selectedSeriesType) { AnalysisSeriesType.ALTITUDE_VS_TIME -> if (com.example.domain.geo.UnitDisplay.metric) "m MSL" else "ft MSL"; AnalysisSeriesType.SPEED_VS_TIME -> com.example.domain.geo.UnitDisplay.speedUnit(); AnalysisSeriesType.VERTICAL_SPEED_VS_TIME -> com.example.domain.geo.UnitDisplay.verticalSpeedUnit(); else -> selectedSeriesType.yAxisUnit }} • Synchronized cursor"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }

            // 5 Synchronized Chart Selector Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AnalysisSeriesType.entries.forEach { type ->
                    val selected = type == selectedSeriesType
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectSeriesType(type) },
                        label = {
                            Text(type.shortLabel, style = MaterialTheme.typography.labelSmall)
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = AvionicsSlate,
                            labelColor = TextSecondary,
                            selectedContainerColor = HudCyan.copy(alpha = 0.20f),
                            selectedLabelColor = HudCyan
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = RadarGridLine,
                            selectedBorderColor = HudCyan
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("chart_series_chip_${type.name}")
                    )
                }
            }

            // Zoom & Window Pan Controls + Live / Inspected Readout
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    IconButton(
                        onClick = onZoomOut,
                        enabled = chartZoomFactor > 1.01f,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("chart_zoom_out")
                    ) {
                        Icon(
                            imageVector = Icons.Default.ZoomOut,
                            contentDescription = "Zoom out chart",
                            tint = if (chartZoomFactor > 1.01f) HudCyan else TextSecondary.copy(alpha = 0.4f)
                        )
                    }
                    Text(
                        text = String.format(Locale.US, "%.1fx", chartZoomFactor),
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                        color = HudCyan,
                        modifier = Modifier.testTag("chart_zoom_label")
                    )
                    IconButton(
                        onClick = onZoomIn,
                        enabled = chartZoomFactor < 7.9f,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("chart_zoom_in")
                    ) {
                        Icon(
                            imageVector = Icons.Default.ZoomIn,
                            contentDescription = "Zoom in chart",
                            tint = if (chartZoomFactor < 7.9f) HudCyan else TextSecondary.copy(alpha = 0.4f)
                        )
                    }
                    if (chartZoomFactor > 1.01f) {
                        IconButton(
                            onClick = { onPanWindow(-0.15f / chartZoomFactor) },
                            enabled = clampedPan > 0.001f,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("chart_pan_left")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                contentDescription = "Pan chart left",
                                tint = if (clampedPan > 0.001f) TextPrimary else TextSecondary.copy(alpha = 0.35f)
                            )
                        }
                        IconButton(
                            onClick = { onPanWindow(0.15f / chartZoomFactor) },
                            enabled = clampedPan < maxPan - 0.001f,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("chart_pan_right")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = "Pan chart right",
                                tint = if (clampedPan < maxPan - 0.001f) TextPrimary else TextSecondary.copy(alpha = 0.35f)
                            )
                        }
                        IconButton(
                            onClick = onResetZoom,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("chart_zoom_reset")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Reset chart zoom",
                                tint = AmberCaution
                            )
                        }
                    }
                }

                // Active / Selected point readout badge
                val activePoint = inspectedPoint ?: primarySeries?.nearestValidPointAtTime(currentTimeSeconds)
                val badgeText = if (activePoint != null && activePoint.y != null) {
                    val tStr = activePoint.timeSeconds?.let { "T+${formatTimeClock(it)}" }
                        ?: String.format(Locale.US, "%.2f km", activePoint.distanceKm)
                    "$tStr • ${formatSeriesValue(selectedSeriesType, activePoint.y)}"
                } else {
                    "T+${formatTimeClock(currentTimeSeconds)} • --"
                }
                Surface(
                    color = AvionicsSlate,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .border(1.dp, HudCyan.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                        .testTag("chart_selected_readout")
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = HudCyan,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                    )
                }
            }

            if (!anyHasData) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(AvionicsSlate)
                        .testTag("chart_unavailable_box"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = primarySeries?.unavailableReason ?: "No recorded data available for this metric.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(195.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(AvionicsSlate)
                        .testTag("synchronized_chart_canvas")
                        .pointerInput(windowStartX, windowEndX, primarySeries) {
                            detectTapGestures { offset ->
                                val frac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                val targetX = windowStartX + frac * (windowEndX - windowStartX)
                                val nearest = primarySeries?.nearestValidPointAtX(targetX)
                                inspectedPoint = nearest
                                val seekT = nearest?.timeSeconds
                                    ?: if (selectedSeriesType != AnalysisSeriesType.ALTITUDE_VS_DISTANCE) targetX else null
                                if (seekT != null) {
                                    onSeekToTime(seekT)
                                }
                            }
                        }
                        .pointerInput(windowStartX, windowEndX, primarySeries) {
                            detectHorizontalDragGestures { change, _ ->
                                change.consume()
                                val frac = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                                val targetX = windowStartX + frac * (windowEndX - windowStartX)
                                val nearest = primarySeries?.nearestValidPointAtX(targetX)
                                inspectedPoint = nearest
                                val seekT = nearest?.timeSeconds
                                    ?: if (selectedSeriesType != AnalysisSeriesType.ALTITUDE_VS_DISTANCE) targetX else null
                                if (seekT != null) {
                                    onSeekToTime(seekT)
                                }
                            }
                        }
                ) {
                    if (size.width <= 40f || size.height <= 40f) return@Canvas
                    val padLeft = 10f
                    val padRight = 10f
                    val padTop = 18f
                    val padBottom = 20f
                    val chartW = (size.width - padLeft - padRight).coerceAtLeast(1f)
                    val chartH = (size.height - padTop - padBottom).coerceAtLeast(1f)

                    // Horizontal grid & labels
                    for (step in 0..3) {
                        val frac = step / 3f
                        val y = padTop + chartH * frac
                        drawLine(
                            color = RadarGridLine.copy(alpha = 0.6f),
                            start = Offset(padLeft, y),
                            end = Offset(size.width - padRight, y),
                            strokeWidth = 1f
                        )
                        val gridVal = maxY - frac * safeSpanY
                        val measured = textMeasurer.measure(
                            text = formatSeriesValue(selectedSeriesType, gridVal),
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

                    // Zero reference line for Vertical Speed
                    if (selectedSeriesType == AnalysisSeriesType.VERTICAL_SPEED_VS_TIME && 0.0 in minY..maxY) {
                        val zeroY = padTop + chartH * (1f - ((0.0 - minY) / safeSpanY).toFloat())
                        drawLine(
                            color = TextSecondary.copy(alpha = 0.55f),
                            start = Offset(padLeft, zeroY),
                            end = Offset(size.width - padRight, zeroY),
                            strokeWidth = 1.2f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                        )
                    }

                    val winSpan = (windowEndX - windowStartX).coerceAtLeast(1e-4)

                    // Plot each track breaking cleanly across missing-data gaps (y == null) & segment breaks
                    seriesList.forEachIndexed { idx, series ->
                        if (!series.hasValidData) return@forEachIndexed
                        val color = SeriesPalette[idx % SeriesPalette.size]
                        var curPath = Path()
                        var active = false
                        var prevSeg = Int.MIN_VALUE

                        for (pt in series.points) {
                            val yVal = pt.y
                            if (yVal == null || (prevSeg != Int.MIN_VALUE && pt.segmentId != prevSeg)) {
                                if (active) {
                                    drawPath(
                                        path = curPath,
                                        color = color,
                                        style = Stroke(width = 2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                    )
                                    curPath = Path()
                                    active = false
                                }
                                if (yVal == null) {
                                    prevSeg = pt.segmentId
                                    continue
                                }
                            }
                            prevSeg = pt.segmentId
                            if (pt.x < windowStartX - winSpan * 0.05 || pt.x > windowEndX + winSpan * 0.05) {
                                if (active) {
                                    drawPath(
                                        path = curPath,
                                        color = color,
                                        style = Stroke(width = 2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                    )
                                    curPath = Path()
                                    active = false
                                }
                                continue
                            }

                            val xPx = padLeft + (((pt.x - windowStartX) / winSpan).toFloat().coerceIn(0f, 1f)) * chartW
                            val yPx = padTop + chartH * (1f - ((yVal - minY) / safeSpanY).toFloat().coerceIn(0f, 1f))
                            if (!active) {
                                curPath.moveTo(xPx, yPx)
                                active = true
                            } else {
                                curPath.lineTo(xPx, yPx)
                            }
                        }
                        if (active) {
                            drawPath(
                                path = curPath,
                                color = color,
                                style = Stroke(width = 2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                            )
                        }
                    }

                    // Synchronized Playhead Cursor
                    val playPoint = primarySeries?.nearestValidPointAtTime(currentTimeSeconds)
                    val playXVal = if (selectedSeriesType == AnalysisSeriesType.ALTITUDE_VS_DISTANCE) {
                        playPoint?.distanceKm
                    } else {
                        currentTimeSeconds
                    }
                    if (playXVal != null && playXVal in windowStartX..windowEndX) {
                        val playX = padLeft + (((playXVal - windowStartX) / winSpan).toFloat().coerceIn(0f, 1f)) * chartW
                        drawLine(
                            color = Color.White.copy(alpha = 0.9f),
                            start = Offset(playX, padTop - 4f),
                            end = Offset(playX, padTop + chartH),
                            strokeWidth = 2f
                        )
                        playPoint?.y?.let { py ->
                            val dotY = padTop + chartH * (1f - ((py - minY) / safeSpanY).toFloat().coerceIn(0f, 1f))
                            drawCircle(color = SeriesPalette[0], radius = 5.5f, center = Offset(playX, dotY))
                            drawCircle(color = Color.White, radius = 2.5f, center = Offset(playX, dotY))
                        }
                    }

                    // Bottom axis range label
                    val xAxisSummary = if (selectedSeriesType == AnalysisSeriesType.ALTITUDE_VS_DISTANCE) {
                        String.format(Locale.US, "%.1f km .. %.1f km", windowStartX, windowEndX)
                    } else {
                        "${formatTimeClock(windowStartX)} .. ${formatTimeClock(windowEndX)}"
                    }
                    val xAxisMeasured = textMeasurer.measure(
                        text = xAxisSummary,
                        style = TextStyle(
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 9.sp,
                            color = TextSecondary
                        )
                    )
                    drawText(
                        textLayoutResult = xAxisMeasured,
                        topLeft = Offset(
                            (size.width - xAxisMeasured.size.width - padRight).coerceAtLeast(padLeft),
                            (size.height - xAxisMeasured.size.height - 2f).coerceAtLeast(2f)
                        )
                    )
                }
            }

            if (anyHasGaps) {
                Text(
                    text = "Gaps indicate missing measurements or distinct track segments (never interpolated).",
                    style = MaterialTheme.typography.labelSmall,
                    color = AmberCaution
                )
            }
        }
    }
}

fun formatSeriesValue(type: AnalysisSeriesType, value: Double): String {
    return when (type) {
        AnalysisSeriesType.ALTITUDE_VS_TIME,
        AnalysisSeriesType.ALTITUDE_VS_DISTANCE -> com.example.domain.geo.UnitDisplay.altitudeM(value)
        AnalysisSeriesType.SPEED_VS_TIME -> com.example.domain.geo.UnitDisplay.speedKt(value)
        AnalysisSeriesType.VERTICAL_SPEED_VS_TIME -> com.example.domain.geo.UnitDisplay.verticalSpeedFpm(value)
        AnalysisSeriesType.HEADING_VS_TIME -> String.format(Locale.US, "%03.0f°", ((value % 360.0) + 360.0) % 360.0)
    }
}
