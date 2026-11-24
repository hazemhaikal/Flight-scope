package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.analysis.AnalysisChartPoint
import com.example.domain.analysis.AnalysisChartSeries
import com.example.domain.analysis.DataProvenance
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

/**
 * Side-view Vertical Flight Profile plotting recorded MSL altitude against cumulative ground distance.
 * Strictly avoids fabricating terrain profiles (explicitly states when terrain elevation is not bundled).
 */
@Composable
fun VerticalProfileCard(
    profileSeries: List<AnalysisChartSeries>,
    currentTimeSeconds: Double,
    onSeekToTime: (Double) -> Unit,
    modifier: Modifier = Modifier
) {
    val primary = profileSeries.firstOrNull()
    val validSeries = profileSeries.filter { it.hasValidData }
    val hasValid = validSeries.isNotEmpty()
    var inspectedPoint by remember(primary?.trackId) { mutableStateOf<AnalysisChartPoint?>(null) }
    val textMeasurer = rememberTextMeasurer()

    val minDist = validSeries.minOfOrNull { it.minX } ?: 0.0
    val maxDist = validSeries.maxOfOrNull { it.maxX }?.coerceAtLeast(minDist + 0.01) ?: 1.0
    val spanDist = (maxDist - minDist).coerceAtLeast(0.01)

    val minAlt = validSeries.minOfOrNull { it.minY } ?: 0.0
    val maxAlt = validSeries.maxOfOrNull { it.maxY }?.coerceAtLeast(minAlt + 10.0) ?: 100.0
    val spanAlt = (maxAlt - minAlt).coerceAtLeast(1.0)

    Surface(
        color = HudPanelSurface,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, RadarGridLine, RoundedCornerShape(16.dp))
            .testTag("vertical_profile_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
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
                            text = "SIDE-VIEW VERTICAL PROFILE",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary
                        )
                        ProvenanceChip(if (hasValid) DataProvenance.MIXED else DataProvenance.UNAVAILABLE)
                    }
                    Text(
                        text = "Distance (km) vs Altitude (m MSL) • No terrain DEM bundled (recorded path only)",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }

            val activePoint = inspectedPoint ?: primary?.nearestValidPointAtTime(currentTimeSeconds)
            if (activePoint != null && activePoint.y != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(AvionicsSlate)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = String.format(
                            Locale.US,
                            "Dist: %.2f km (%.2f NM)",
                            activePoint.distanceKm,
                            activePoint.distanceKm * 0.539957
                        ),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = HudCyan
                    )
                    Text(
                        text = String.format(
                            Locale.US,
                            "Alt: %.0f m (%,d ft MSL)",
                            activePoint.y,
                            (activePoint.y * 3.28084).toInt()
                        ),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = AvionicsGreen
                    )
                }
            }

            if (!hasValid) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(130.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(AvionicsSlate),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = primary?.unavailableReason ?: "No recorded altitude/distance data for vertical profile.",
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
                        .height(175.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(AvionicsSlate)
                        .testTag("vertical_profile_canvas")
                        .pointerInput(minDist, maxDist, primary) {
                            detectTapGestures { offset ->
                                val frac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                val targetDist = minDist + frac * spanDist
                                val pt = primary?.nearestValidPointAtX(targetDist)
                                inspectedPoint = pt
                                pt?.timeSeconds?.let(onSeekToTime)
                            }
                        }
                        .pointerInput(minDist, maxDist, primary) {
                            detectHorizontalDragGestures { change, _ ->
                                change.consume()
                                val frac = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                                val targetDist = minDist + frac * spanDist
                                val pt = primary?.nearestValidPointAtX(targetDist)
                                inspectedPoint = pt
                                pt?.timeSeconds?.let(onSeekToTime)
                            }
                        }
                ) {
                    if (size.width <= 40f || size.height <= 40f) return@Canvas
                    val padLeft = 12f
                    val padRight = 12f
                    val padTop = 18f
                    val padBottom = 22f
                    val chartW = (size.width - padLeft - padRight).coerceAtLeast(1f)
                    val chartH = (size.height - padTop - padBottom).coerceAtLeast(1f)

                    // Altitude reference lines
                    for (step in 0..3) {
                        val frac = step / 3f
                        val y = padTop + chartH * frac
                        drawLine(
                            color = RadarGridLine.copy(alpha = 0.6f),
                            start = Offset(padLeft, y),
                            end = Offset(size.width - padRight, y),
                            strokeWidth = 1f
                        )
                        val altVal = maxAlt - frac * spanAlt
                        val measured = textMeasurer.measure(
                            text = String.format(Locale.US, "%.0f m", altVal),
                            style = TextStyle(
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 9.sp,
                                color = TextSecondary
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

                    // Plot vertical profiles (no fabricated terrain fill underneath, clean path breaks at gaps)
                    validSeries.forEachIndexed { idx, series ->
                        val baseColor = when (idx) {
                            0 -> AvionicsGreen
                            1 -> HudCyan
                            else -> AmberCaution
                        }
                        var segPath = Path()
                        var active = false
                        var prevSeg = Int.MIN_VALUE

                        for (pt in series.points) {
                            val alt = pt.y
                            if (alt == null || (prevSeg != Int.MIN_VALUE && pt.segmentId != prevSeg)) {
                                if (active) {
                                    drawPath(
                                        path = segPath,
                                        color = baseColor,
                                        style = Stroke(width = 2.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                    )
                                    segPath = Path()
                                    active = false
                                }
                                if (alt == null) {
                                    prevSeg = pt.segmentId
                                    continue
                                }
                            }
                            prevSeg = pt.segmentId
                            val xPx = padLeft + (((pt.x - minDist) / spanDist).toFloat().coerceIn(0f, 1f)) * chartW
                            val yPx = padTop + chartH * (1f - ((alt - minAlt) / spanAlt).toFloat().coerceIn(0f, 1f))
                            if (!active) {
                                segPath.moveTo(xPx, yPx)
                                active = true
                            } else {
                                segPath.lineTo(xPx, yPx)
                            }
                        }
                        if (active) {
                            drawPath(
                                path = segPath,
                                color = baseColor,
                                style = Stroke(width = 2.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                            )
                        }
                    }

                    // Active synchronized aircraft/GPS marker along the vertical profile
                    val playPt = primary?.nearestValidPointAtTime(currentTimeSeconds)
                    if (playPt != null && playPt.y != null) {
                        val px = padLeft + (((playPt.x - minDist) / spanDist).toFloat().coerceIn(0f, 1f)) * chartW
                        val py = padTop + chartH * (1f - ((playPt.y - minAlt) / spanAlt).toFloat().coerceIn(0f, 1f))
                        drawLine(
                            color = Color.White.copy(alpha = 0.7f),
                            start = Offset(px, padTop),
                            end = Offset(px, padTop + chartH),
                            strokeWidth = 1.5f
                        )
                        drawCircle(color = AvionicsGreen, radius = 6f, center = Offset(px, py))
                        drawCircle(color = Color.White, radius = 2.6f, center = Offset(px, py))
                    }

                    // Distance X-axis label
                    val distLabel = textMeasurer.measure(
                        text = String.format(Locale.US, "0.0 km  →  %.2f km", maxDist),
                        style = TextStyle(
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 9.sp,
                            color = TextSecondary
                        )
                    )
                    drawText(
                        textLayoutResult = distLabel,
                        topLeft = Offset(
                            (size.width - distLabel.size.width - padRight).coerceAtLeast(padLeft),
                            (size.height - distLabel.size.height - 2f).coerceAtLeast(2f)
                        )
                    )
                }
            }
        }
    }
}
