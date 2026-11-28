package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.domain.analysis.ChartChannel
import com.example.domain.analysis.ChartChannelCatalog
import com.example.domain.analysis.ChartXAxis
import com.example.domain.analysis.ChartSource
import com.example.ui.theme.AvionicsSlate
import com.example.ui.theme.HudCyan
import com.example.ui.theme.HudPanelSurface
import com.example.ui.theme.RadarGridLine
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale

/**
 * User-built charts: pick any properties this recording actually contains and plot each one
 * in its own panel over a shared X axis. Tap a panel to move the playback cursor.
 */
@Composable
fun CustomChartCard(
    source: ChartSource?,
    selected: List<ChartChannel>,
    xAxis: ChartXAxis,
    currentTimeSeconds: Double,
    onToggleChannel: (ChartChannel) -> Unit,
    onSelectXAxis: (ChartXAxis) -> Unit,
    onSeekToTime: (Double) -> Unit,
    modifier: Modifier = Modifier,
    onExportCsv: (() -> Unit)? = null
) {
    val available = source?.channels.orEmpty()
    val effectiveX = if (source != null && !source.hasTimeAxis) ChartXAxis.DISTANCE else xAxis
    val shown = selected.filter { it in available }
    Surface(
        color = HudPanelSurface,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, RadarGridLine, RoundedCornerShape(16.dp))
            .testTag("custom_chart_card")
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("CUSTOM CHARTS", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            if (source == null || available.isEmpty()) {
                Text("No chartable properties in this recording.", color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall)
                return@Column
            }
            Text(
                "${source.label}: ${available.size} properties recorded or derived. Properties this file does not contain are not offered." +
                    if (!source.hasTimeAxis) " This track has no timestamps, so only the distance axis is available and the playback cursor cannot follow it." else "",
                style = MaterialTheme.typography.bodySmall, color = TextSecondary
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ChartXAxis.entries.filter { it == ChartXAxis.DISTANCE || source.hasTimeAxis }.forEach { ax ->
                    FilterChip(
                        selected = ax == effectiveX,
                        onClick = { onSelectXAxis(ax) },
                        label = { Text("X: ${ax.label}", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.testTag("custom_chart_x_${ax.name}")
                    )
                }
            }
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                available.forEach { ch ->
                    FilterChip(
                        selected = ch in shown,
                        onClick = { onToggleChannel(ch) },
                        label = { Text(source.title(ch), style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = AvionicsSlate,
                            labelColor = TextSecondary,
                            selectedContainerColor = HudCyan.copy(alpha = 0.20f),
                            selectedLabelColor = HudCyan
                        ),
                        modifier = Modifier.testTag("custom_chart_chip_${ch.name}")
                    )
                }
            }
            if (shown.isEmpty()) {
                Text("Pick one or more properties above.", color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall)
            }
            shown.forEach { ch -> ChannelPanel(source, ch, effectiveX, currentTimeSeconds, onSeekToTime) }
            if (onExportCsv != null && shown.isNotEmpty()) {
                androidx.compose.material3.OutlinedButton(
                    onClick = onExportCsv,
                    modifier = Modifier.testTag("custom_chart_export_csv")
                ) { Text("Export selected as CSV", style = MaterialTheme.typography.labelSmall) }
            }
        }
    }
}

private fun fmtX(v: Double, xAxis: ChartXAxis): String =
    if (xAxis == ChartXAxis.TIME) {
        val t = v.toInt().coerceAtLeast(0)
        if (t >= 3600) String.format(Locale.US, "%d:%02d:%02d", t / 3600, (t / 60) % 60, t % 60)
        else String.format(Locale.US, "%d:%02d", t / 60, t % 60)
    } else String.format(Locale.US, "%.1f", v)

@Composable
private fun ChannelPanel(
    track: ChartSource,
    ch: ChartChannel,
    xAxis: ChartXAxis,
    currentTimeSeconds: Double,
    onSeekToTime: (Double) -> Unit
) {
    val sys = com.example.domain.geo.UnitDisplay.system
    val metricU = sys == com.example.domain.geo.UnitSystem.METRIC
    val yScale = when (ch) {
        ChartChannel.ALTITUDE, ChartChannel.RADAR_ALT -> if (metricU) 1.0 else 3.28084
        ChartChannel.GROUND_SPEED, ChartChannel.TAS, ChartChannel.IAS -> if (metricU) 1.852 else 1.0
        ChartChannel.VERTICAL_SPEED -> if (metricU) 0.00508 else 1.0
        else -> 1.0
    }
    val yUnit = when (ch) {
        ChartChannel.ALTITUDE, ChartChannel.RADAR_ALT -> if (metricU) "m" else "ft"
        ChartChannel.GROUND_SPEED, ChartChannel.TAS, ChartChannel.IAS -> if (metricU) "km/h" else "kt"
        ChartChannel.VERTICAL_SPEED -> if (metricU) "m/s" else "fpm"
        else -> ch.unit
    }
    val xScale = if (xAxis == ChartXAxis.TIME || metricU) 1.0 else 1.0 / 1.852
    val xUnit = if (metricU) " km" else " NM"
    val pts = remember(track, ch, xAxis, sys) { ChartChannelCatalog.buildSeries(track, ch, xAxis, decimate = true).map { it.copy(y = it.y?.times(yScale), x = it.x * xScale) } }
    val valid = pts.filter { it.y != null }
    val rawMin = valid.minOfOrNull { it.y!! } ?: 0.0
    val rawMax = valid.maxOfOrNull { it.y!! } ?: 1.0
    // A constant series would collapse the axis to one value; widen it so the line sits mid-panel.
    val flatPad = if (rawMax - rawMin < 1e-9) maxOf(kotlin.math.abs(rawMax) * 0.05, 1.0) else 0.0
    val minY = rawMin - flatPad
    val maxY = rawMax + flatPad
    val minX = pts.firstOrNull()?.x ?: 0.0
    val maxX = (pts.lastOrNull()?.x ?: 1.0).coerceAtLeast(minX + 0.01)
    val spanY = (maxY - minY).coerceAtLeast(1e-6)
    // Use enough decimals that the three Y tick labels differ; narrow ranges need more digits.
    val dec = run {
        var d = ch.decimals
        while (d < 4) {
            val labels = listOf(minY, (minY + maxY) / 2, maxY).map { String.format(Locale.US, "%.${d}f", it) }
            if (labels.toSet().size == 3) break
            d++
        }
        d
    }
    fun fmt(v: Double): String {
        val r = String.format(Locale.US, "%.${dec}f", v)
        return if (r.startsWith("-") && r.all { it == '-' || it == '0' || it == '.' }) r.substring(1) else r
    }
    val cursor = if (!track.hasTimeAxis) null else pts.minByOrNull { kotlin.math.abs((it.timeSeconds ?: 0.0) - currentTimeSeconds) }
    val cursorText = when {
        !track.hasTimeAxis -> "cursor unavailable: this track has no timestamps"
        cursor == null -> "cursor: no data"
        cursor.y == null -> "cursor ${fmtX(cursor.x, xAxis)}${if (xAxis == ChartXAxis.TIME) "" else xUnit}: no data at this moment"
        else -> "cursor ${fmtX(cursor.x, xAxis)}${if (xAxis == ChartXAxis.TIME) "" else xUnit}: ${fmt(cursor.y)} $yUnit"
    }
    val lbl = MaterialTheme.typography.labelSmall
    Column(Modifier.testTag("custom_chart_panel_${ch.name}")) {
        Text("${track.title(ch)} ($yUnit)  ${track.badge(ch)}", style = lbl, color = TextPrimary)
        track.note(ch)?.let { Text(it, style = lbl, color = TextSecondary) }
        Text(cursorText, style = lbl, color = HudCyan, modifier = Modifier.testTag("custom_chart_cursor_${ch.name}"))
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.width(48.dp).height(110.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Text(fmt(maxY), style = lbl, color = TextSecondary, maxLines = 1)
                Text(fmt((maxY + minY) / 2), style = lbl, color = TextSecondary, maxLines = 1)
                Text(fmt(minY), style = lbl, color = TextSecondary, maxLines = 1)
            }
            Canvas(
                Modifier.fillMaxWidth().height(110.dp)
                    .background(AvionicsSlate, RoundedCornerShape(8.dp))
                    .pointerInput(pts, xAxis) {
                        detectTapGestures { o ->
                            val x = minX + (o.x / size.width) * (maxX - minX)
                            val hit = pts.minByOrNull { kotlin.math.abs(it.x - x) }
                            hit?.timeSeconds?.let(onSeekToTime)
                        }
                    }
            ) {
                val w = size.width
                val h = size.height
                for (f in listOf(0f, 0.5f, 1f)) drawLine(RadarGridLine, Offset(0f, f * (h - 1f)), Offset(w, f * (h - 1f)), 1f)
                for (k in 0..4) { val gx = w * k / 4f; drawLine(RadarGridLine, Offset(gx, 0f), Offset(gx, h), 1f) }
                var path = Path()
                var open = false
                for (p in pts) {
                    val y = p.y
                    if (y == null) {
                        if (open) drawPath(path, HudCyan, style = Stroke(2f))
                        path = Path(); open = false
                        continue
                    }
                    val px = ((p.x - minX) / (maxX - minX) * w).toFloat()
                    val py = (h - ((y - minY) / spanY * (h - 8f) + 4f)).toFloat()
                    if (!open) { path.moveTo(px, py); open = true } else path.lineTo(px, py)
                }
                if (open) drawPath(path, HudCyan, style = Stroke(2f))
                if (cursor != null) {
                    val cx = ((cursor.x - minX) / (maxX - minX) * w).toFloat()
                    drawLine(TextPrimary, Offset(cx, 0f), Offset(cx, h), strokeWidth = 1.5f)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 48.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            for (k in 0..4) Text(fmtX(minX + (maxX - minX) * k / 4.0, xAxis), style = lbl, color = TextSecondary, maxLines = 1)
        }
        Text(
            "X: ${xAxis.label} (${if (xAxis == ChartXAxis.TIME) "m:ss" else xUnit.trim()})",
            style = lbl, color = TextSecondary, modifier = Modifier.padding(start = 48.dp)
        )
    }
}

private fun ChartXAxis.unitLabel() = if (this == ChartXAxis.TIME) "" else " km"
