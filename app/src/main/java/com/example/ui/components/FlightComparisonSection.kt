package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.analysis.AnalysisChartSeries
import com.example.domain.analysis.ComparisonRecordingMetrics
import com.example.domain.analysis.ComparisonSourceRef
import com.example.domain.analysis.FlightComparisonReport
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.AvionicsGreen
import com.example.ui.theme.AvionicsSlate
import com.example.ui.theme.HudCyan
import com.example.ui.theme.HudPanelSurface
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.RadarGridLine
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale

@Composable
fun FlightComparisonSection(
    availableSources: List<ComparisonSourceRef>,
    selectedRefA: ComparisonSourceRef?,
    selectedRefB: ComparisonSourceRef?,
    report: FlightComparisonReport?,
    onSelectRefA: (ComparisonSourceRef) -> Unit,
    onSelectRefB: (ComparisonSourceRef) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = HudPanelSurface,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, RadarGridLine, RoundedCornerShape(16.dp))
            .testTag("flight_comparison_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column {
                Text(
                    text = "FLIGHT COMPARISON",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary
                )
                Text(
                    text = "Manually select two imported ACMI or GPX recordings to compare tracks & profiles",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }

            if (availableSources.size < 2) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(AvionicsSlate)
                        .padding(16.dp)
                        .testTag("comparison_need_two_box"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Import at least two ACMI or GPX recordings to enable side-by-side track and profile comparison (${availableSources.size} loaded).",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            } else {
                // Recording A selector
                ComparisonSelectorRow(
                    label = "RECORDING A",
                    accentColor = HudCyan,
                    sources = availableSources,
                    selectedKey = selectedRefA?.key,
                    tagPrefix = "comparison_select_a",
                    onSelect = onSelectRefA
                )

                // Recording B selector
                ComparisonSelectorRow(
                    label = "RECORDING B",
                    accentColor = AmberCaution,
                    sources = availableSources,
                    selectedKey = selectedRefB?.key,
                    tagPrefix = "comparison_select_b",
                    onSelect = onSelectRefB
                )

                if (report != null) {
                    ComparisonMetricsTable(report = report)
                    ComparisonGeographicCanvasCard(report = report)
                    ComparisonDualProfileCanvas(
                        title = "ALTITUDE PROFILE OVERLAY (M MSL)",
                        seriesA = report.entryA.altitudeProfile,
                        seriesB = report.entryB.altitudeProfile,
                        labelA = report.entryA.ref.displayTitle,
                        labelB = report.entryB.ref.displayTitle,
                        unitSuffix = "m",
                        canvasTag = "comparison_altitude_canvas"
                    )
                    ComparisonDualProfileCanvas(
                        title = "SPEED PROFILE OVERLAY (KTS)",
                        seriesA = report.entryA.speedProfile,
                        seriesB = report.entryB.speedProfile,
                        labelA = report.entryA.ref.displayTitle,
                        labelB = report.entryB.ref.displayTitle,
                        unitSuffix = "kt",
                        canvasTag = "comparison_speed_canvas"
                    )
                }
            }
        }
    }
}

@Composable
private fun ComparisonSelectorRow(
    label: String,
    accentColor: Color,
    sources: List<ComparisonSourceRef>,
    selectedKey: String?,
    tagPrefix: String,
    onSelect: (ComparisonSourceRef) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(accentColor)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = accentColor
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            sources.forEachIndexed { idx, src ->
                val selected = src.key == selectedKey
                FilterChip(
                    selected = selected,
                    onClick = { onSelect(src) },
                    label = {
                        Text(
                            text = "[${src.sourceTag}] ${src.displayTitle}",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = AvionicsSlate,
                        labelColor = TextSecondary,
                        selectedContainerColor = accentColor.copy(alpha = 0.20f),
                        selectedLabelColor = accentColor
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = selected,
                        borderColor = RadarGridLine,
                        selectedBorderColor = accentColor
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("${tagPrefix}_$idx")
                )
            }
        }
    }
}

@Composable
private fun ComparisonMetricsTable(report: FlightComparisonReport) {
    val a = report.entryA.statistics
    val b = report.entryB.statistics

    Surface(
        color = AvionicsSlate,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, RadarGridLine.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
            .testTag("comparison_metrics_table")
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ComparisonMetricRow(
                metric = "Distance",
                valA = com.example.domain.geo.UnitDisplay.distanceKm(a.trackDistanceKm),
                valB = com.example.domain.geo.UnitDisplay.distanceKm(b.trackDistanceKm)
            )
            ComparisonMetricRow(
                metric = "Duration",
                valA = a.durationSeconds?.let { formatTimeClock(it) } ?: "N/A",
                valB = b.durationSeconds?.let { formatTimeClock(it) } ?: "N/A"
            )
            ComparisonMetricRow(
                metric = "Max Alt",
                valA = a.maxAltitudeMeters?.let { com.example.domain.geo.UnitDisplay.altitudeM(it) } ?: "N/A",
                valB = b.maxAltitudeMeters?.let { com.example.domain.geo.UnitDisplay.altitudeM(it) } ?: "N/A"
            )
            ComparisonMetricRow(
                metric = "Max Speed",
                valA = a.maxSpeedKnots?.let { com.example.domain.geo.UnitDisplay.speedKt(it) } ?: "N/A",
                valB = b.maxSpeedKnots?.let { com.example.domain.geo.UnitDisplay.speedKt(it) } ?: "N/A"
            )
            ComparisonMetricRow(
                metric = "Avg Gnd Spd",
                valA = a.averageGroundSpeedKnots?.let { com.example.domain.geo.UnitDisplay.speedKt(it, 1) } ?: "N/A",
                valB = b.averageGroundSpeedKnots?.let { com.example.domain.geo.UnitDisplay.speedKt(it, 1) } ?: "N/A"
            )
        }
    }
}

@Composable
private fun ComparisonMetricRow(
    metric: String,
    valA: String,
    valB: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = metric,
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = valA,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
            color = HudCyan,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = valB,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
            color = AmberCaution,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ComparisonGeographicCanvasCard(report: FlightComparisonReport) {
    val allPts = report.entryA.geoPoints + report.entryB.geoPoints
    val minLat = allPts.minOfOrNull { it.latitude } ?: 0.0
    val maxLat = allPts.maxOfOrNull { it.latitude } ?: 0.0
    val minLon = allPts.minOfOrNull { it.longitude } ?: 0.0
    val maxLon = allPts.maxOfOrNull { it.longitude } ?: 0.0
    val spanLat = (maxLat - minLat).coerceAtLeast(0.01)
    val spanLon = (maxLon - minLon).coerceAtLeast(0.01)

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "GEOGRAPHIC TRACKS COMPARISON",
                style = MaterialTheme.typography.labelMedium,
                color = TextPrimary
            )
            Text(
                text = String.format(Locale.US, "Δ Centers: %.1f km", report.centerSeparationKm),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                color = TextSecondary
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(170.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(AvionicsSlate)
                .border(1.dp, RadarGridLine.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                .testTag("comparison_geo_canvas")
        ) {
            if (size.width <= 30f || size.height <= 30f) return@Canvas
            val pad = 18f
            val w = (size.width - pad * 2f).coerceAtLeast(1f)
            val h = (size.height - pad * 2f).coerceAtLeast(1f)

            fun mapPt(lat: Double, lon: Double): Offset {
                val nx = ((lon - minLon) / spanLon).toFloat().coerceIn(0f, 1f)
                val ny = ((lat - minLat) / spanLat).toFloat().coerceIn(0f, 1f)
                return Offset(pad + nx * w, pad + (1f - ny) * h)
            }

            fun drawEntryGeo(entry: ComparisonRecordingMetrics, color: Color) {
                var path = Path()
                var started = false
                var curSeg = Int.MIN_VALUE
                for (pt in entry.geoPoints) {
                    val p = mapPt(pt.latitude, pt.longitude)
                    if (curSeg != Int.MIN_VALUE && pt.segmentId != curSeg) {
                        if (started) {
                            drawPath(path, color = color, style = Stroke(width = 2.6f, cap = StrokeCap.Round))
                        }
                        path = Path()
                        path.moveTo(p.x, p.y)
                        started = true
                        curSeg = pt.segmentId
                    } else {
                        if (!started) {
                            path.moveTo(p.x, p.y)
                            started = true
                        } else {
                            path.lineTo(p.x, p.y)
                        }
                        curSeg = pt.segmentId
                    }
                }
                if (started) {
                    drawPath(path, color = color, style = Stroke(width = 2.6f, cap = StrokeCap.Round))
                }
                entry.geoPoints.firstOrNull()?.let { start ->
                    drawCircle(color = AvionicsGreen, radius = 4.5f, center = mapPt(start.latitude, start.longitude))
                }
                entry.geoPoints.lastOrNull()?.let { end ->
                    drawCircle(color = color, radius = 4.5f, center = mapPt(end.latitude, end.longitude))
                }
            }

            drawEntryGeo(report.entryA, HudCyan)
            drawEntryGeo(report.entryB, AmberCaution)
        }
    }
}

@Composable
private fun ComparisonDualProfileCanvas(
    title: String,
    seriesA: AnalysisChartSeries,
    seriesB: AnalysisChartSeries,
    labelA: String,
    labelB: String,
    unitSuffix: String,
    canvasTag: String
) {
    val validA = seriesA.hasValidData
    val validB = seriesB.hasValidData
    val validList = listOfNotNull(seriesA.takeIf { validA }, seriesB.takeIf { validB })

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = TextPrimary
            )
            if (validList.isNotEmpty()) {
                val minV = validList.minOf { it.minY }
                val maxV = validList.maxOf { it.maxY }
                Text(
                    text = String.format(Locale.US, "%.0f..%.0f %s", minV, maxV, unitSuffix),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = TextSecondary
                )
            }
        }

        if (validList.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(90.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AvionicsSlate),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Insufficient recorded data in both tracks to overlay this profile.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        } else {
            val maxSpanX = validList.maxOf { (it.maxX - it.minX).coerceAtLeast(1.0) }
            val minY = validList.minOf { it.minY }
            val maxY = validList.maxOf { it.maxY }.coerceAtLeast(minY + 1.0)
            val spanY = (maxY - minY).coerceAtLeast(1.0)

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(145.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AvionicsSlate)
                    .border(1.dp, RadarGridLine.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                    .testTag(canvasTag)
            ) {
                if (size.width <= 30f || size.height <= 30f) return@Canvas
                val pad = 14f
                val w = (size.width - pad * 2f).coerceAtLeast(1f)
                val h = (size.height - pad * 2f).coerceAtLeast(1f)

                for (i in 0..2) {
                    val y = pad + h * (i / 2f)
                    drawLine(RadarGridLine.copy(alpha = 0.45f), Offset(pad, y), Offset(size.width - pad, y), 1f)
                }

                fun plotNormalized(series: AnalysisChartSeries, color: Color) {
                    if (!series.hasValidData) return
                    var path = Path()
                    var active = false
                    var prevSeg = Int.MIN_VALUE
                    for (pt in series.points) {
                        val yVal = pt.y
                        if (yVal == null || (prevSeg != Int.MIN_VALUE && pt.segmentId != prevSeg)) {
                            if (active) {
                                drawPath(path, color, style = Stroke(2.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                                path = Path()
                                active = false
                            }
                            if (yVal == null) {
                                prevSeg = pt.segmentId
                                continue
                            }
                        }
                        prevSeg = pt.segmentId
                        val relX = ((pt.x - series.minX) / maxSpanX).toFloat().coerceIn(0f, 1f)
                        val normY = ((yVal - minY) / spanY).toFloat().coerceIn(0f, 1f)
                        val px = pad + relX * w
                        val py = pad + h * (1f - normY)
                        if (!active) {
                            path.moveTo(px, py)
                            active = true
                        } else {
                            path.lineTo(px, py)
                        }
                    }
                    if (active) {
                        drawPath(path, color, style = Stroke(2.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                }

                plotNormalized(seriesA, HudCyan)
                plotNormalized(seriesB, AmberCaution)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "■ A: $labelA",
                    style = MaterialTheme.typography.labelSmall,
                    color = HudCyan,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "■ B: $labelB",
                    style = MaterialTheme.typography.labelSmall,
                    color = AmberCaution,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
