package com.example.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.domain.analysis.ChartSource
import com.example.domain.analysis.Measurement
import com.example.domain.analysis.MeasurementEngine
import com.example.ui.theme.HudCyan
import com.example.ui.theme.HudPanelSurface
import com.example.ui.theme.RadarGridLine
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale
import kotlin.math.abs

private fun fmtClock(t: Double): String {
    val s = abs(t).toInt()
    val sign = if (t < 0) "-" else ""
    return if (s >= 3600) String.format(Locale.US, "%s%d:%02d:%02d", sign, s / 3600, (s / 60) % 60, s % 60)
    else String.format(Locale.US, "%s%d:%02d", sign, s / 60, s % 60)
}

/** Formats a measurement as label/value rows. Kept separate so tests can check the exact text. */
fun measurementRows(m: Measurement, hasAltitude: Boolean): List<Pair<String, String>> = buildList {
    add("Distance (ground, great-circle)" to String.format(Locale.US, "%.2f km / %.2f nm", m.distanceKm, m.distanceNm))
    add("Bearing A to B" to (m.bearingDeg?.let { String.format(Locale.US, "%03.0f deg", it) } ?: "undefined (points within 1 m)"))
    add("Altitude difference (B minus A)" to when {
        m.altitudeDiffM != null -> String.format(Locale.US, "%+.0f m / %+.0f ft", m.altitudeDiffM, m.altitudeDiffFt)
        hasAltitude -> "unavailable (a point has no altitude)"
        else -> "unavailable (track has no altitude)"
    })
    m.slantKm?.let { add("3D straight-line (chord, spherical earth)" to String.format(Locale.US, "%.2f km", it)) }
    if (m.indexA != m.indexB) add("Path length along track" to (String.format(Locale.US, "%.2f km / %.2f nm", m.pathKm, m.pathKm / 1.852) + if (m.pathGapsSkipped > 0) " (${m.pathGapsSkipped} segment break(s) skipped)" else ""))
    add("Elapsed (B minus A)" to (m.elapsedSeconds?.let { fmtClock(it) + " (${String.format(Locale.US, "%.1f", it)} s)" } ?: "unavailable (no timestamps)"))
    m.averageGroundSpeedKnots?.let { add("Avg ground speed (path / elapsed)" to String.format(Locale.US, "%.0f kt", it)) }
    m.netSpeedKnots?.let { add("Net speed (A to B displacement / elapsed)" to String.format(Locale.US, "%.0f kt", it)) }
    m.averageVerticalSpeedFpm?.let { add("Avg vertical speed (alt diff / elapsed)" to String.format(Locale.US, "%+.0f fpm", it)) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MeasureCard(
    source: ChartSource?,
    indexA: Int?,
    indexB: Int?,
    currentTimeSeconds: Double,
    onSetA: (Int) -> Unit,
    onSetB: (Int) -> Unit,
    onSeekToTime: (Double) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = HudPanelSurface,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth().border(1.dp, RadarGridLine, RoundedCornerShape(16.dp)).testTag("measure_card")
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("MEASURE", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            if (source == null || source.sampleCount < 2) {
                Text("Need a track with at least two points.", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                return@Column
            }
            val last = source.sampleCount - 1
            val a = (indexA ?: 0).coerceIn(0, last)
            val b = (indexB ?: last).coerceIn(0, last)
            Text(
                "${source.label}: pick point A and point B on this track. Values are computed from the recorded coordinates, altitudes and timestamps, on a spherical earth. Distance and bearing are straight between A and B; path length follows the recorded samples.",
                style = MaterialTheme.typography.bodySmall, color = TextSecondary
            )
            PointPicker("A", a, last, source, onSetA, "measure_slider_a")
            PointPicker("B", b, last, source, onSetB, "measure_slider_b")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (source.hasTimeAxis) {
                    OutlinedButton(onClick = {
                        MeasurementEngine.nearestIndexAtTime(source, currentTimeSeconds)?.let(onSetA)
                    }, modifier = Modifier.testTag("measure_a_from_cursor")) { Text("A = playback cursor", style = MaterialTheme.typography.labelSmall) }
                    OutlinedButton(onClick = {
                        MeasurementEngine.nearestIndexAtTime(source, currentTimeSeconds)?.let(onSetB)
                    }, modifier = Modifier.testTag("measure_b_from_cursor")) { Text("B = playback cursor", style = MaterialTheme.typography.labelSmall) }
                    source.timeAt(a)?.let { t -> OutlinedButton(onClick = { onSeekToTime(t) }, modifier = Modifier.testTag("measure_go_a")) { Text("Go to A", style = MaterialTheme.typography.labelSmall) } }
                    source.timeAt(b)?.let { t -> OutlinedButton(onClick = { onSeekToTime(t) }, modifier = Modifier.testTag("measure_go_b")) { Text("Go to B", style = MaterialTheme.typography.labelSmall) } }
                }
            }
            val m = remember(source, a, b) { MeasurementEngine.measure(source, a, b) }
            val hasAlt = remember(source) { source.channels.any { it == com.example.domain.analysis.ChartChannel.ALTITUDE } }
            if (m != null) {
                measurementRows(m, hasAlt).forEach { (k, v) ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(k, style = MaterialTheme.typography.labelSmall, color = TextSecondary, modifier = Modifier.weight(1f))
                        Text(v, style = MaterialTheme.typography.labelSmall, color = HudCyan, modifier = Modifier.weight(1f).padding(start = 8.dp).testTag("measure_value_" + k.take(8)))
                    }
                }
                if (a == b) Text("A and B are the same point.", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            }
        }
    }
}

@Composable
private fun PointPicker(name: String, index: Int, last: Int, source: ChartSource, onSet: (Int) -> Unit, tag: String) {
    val t = source.timeAt(index)
    val desc = buildString {
        append("Point $name: sample ${index + 1} of ${last + 1}")
        if (t != null) append(", at ${fmtClock(t)}")
        append(String.format(Locale.US, ", %.5f, %.5f", source.latAt(index), source.lonAt(index)))
        source.valueAt(com.example.domain.analysis.ChartChannel.ALTITUDE, index)?.let { append(String.format(Locale.US, ", %.0f m", it)) }
    }
    Text(desc, style = MaterialTheme.typography.labelSmall, color = TextPrimary, modifier = Modifier.testTag(tag + "_label"))
    Slider(
        value = index.toFloat(),
        onValueChange = { onSet(it.toInt().coerceIn(0, last)) },
        valueRange = 0f..last.toFloat(),
        colors = androidx.compose.material3.SliderDefaults.colors(
            thumbColor = HudCyan, activeTrackColor = HudCyan,
            inactiveTrackColor = com.example.ui.theme.RadarGridBright,
            activeTickColor = HudCyan, inactiveTickColor = com.example.ui.theme.RadarGridBright
        ),
        modifier = Modifier.testTag(tag)
    )
}
