package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.AircraftTrack
import com.example.domain.model.CompatibilityStatus
import com.example.domain.model.FlightEvent
import com.example.domain.model.GpxCompatibilityReport
import com.example.domain.model.GpxTrack
import com.example.domain.model.GpxTrackPoint
import com.example.domain.model.TelemetrySample
import com.example.engine.common.IsoTimestampParser
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.AvionicsGreen
import com.example.ui.theme.AvionicsSlate
import com.example.ui.theme.BanditCrimson
import com.example.ui.theme.HudCyan
import com.example.ui.theme.HudPanelElevated
import com.example.ui.theme.HudPanelSurface
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.RadarGridLine
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale
import kotlin.math.abs

@Composable
fun AircraftTelemetryPanel(
    aircraft: AircraftTrack?,
    sample: TelemetrySample?,
    modifier: Modifier = Modifier,
    defaultExpanded: Boolean = false,
    currentTimeSeconds: Double = 0.0,
    onOpenCustomizeAircraft: (() -> Unit)? = null
) {
    var expanded by remember { mutableStateOf(defaultExpanded) }

    if (aircraft == null) return
    if (sample == null) {
        val accent = aircraft.colorRole.color
        val reason = when {
            currentTimeSeconds < aircraft.createdAtSeconds - 1e-6 ->
                "Not yet created (spawns at T+${formatTimeClock(aircraft.createdAtSeconds)})"
            aircraft.removedAtSeconds != null && currentTimeSeconds > aircraft.removedAtSeconds + 1e-6 ->
                "Removed at T+${formatTimeClock(aircraft.removedAtSeconds)}"
            else ->
                "Outside recorded telemetry window (T+${formatTimeClock(aircraft.createdAtSeconds)} – T+${formatTimeClock(aircraft.lastSampleTimestampSeconds)})"
        }
        Surface(
            color = HudPanelSurface.copy(alpha = 0.90f),
            shape = RoundedCornerShape(14.dp),
            modifier = modifier
                .fillMaxWidth()
                .border(1.dp, RadarGridLine, RoundedCornerShape(14.dp))
                .testTag("aircraft_inactive_panel")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.45f))
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${aircraft.callsign} • ${aircraft.shape.shortLabel} • INACTIVE AT T+${formatTimeClock(currentTimeSeconds)}",
                        style = MaterialTheme.typography.labelLarge,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = reason,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (onOpenCustomizeAircraft != null) {
                    Surface(
                        onClick = onOpenCustomizeAircraft,
                        color = HudCyan.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .border(1.dp, HudCyan.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                            .testTag("edit_aircraft_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "Customize aircraft name and shape",
                                tint = HudCyan,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = "EDIT",
                                style = MaterialTheme.typography.labelSmall,
                                color = HudCyan
                            )
                        }
                    }
                }
            }
        }
        return
    }

    val accent = aircraft.colorRole.color

    Surface(
        color = HudPanelSurface.copy(alpha = 0.94f),
        shape = RoundedCornerShape(10.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, RadarGridLine, RoundedCornerShape(10.dp))
            .testTag("aircraft_info_panel")
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)) {
            // Header row + toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(accent)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = aircraft.callsign,
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "${aircraft.aircraftType} (${aircraft.shape.shortLabel})",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (onOpenCustomizeAircraft != null) {
                        Surface(
                            onClick = onOpenCustomizeAircraft,
                            color = HudCyan.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(5.dp),
                            modifier = Modifier
                                .border(1.dp, HudCyan.copy(alpha = 0.55f), RoundedCornerShape(5.dp))
                                .testTag("edit_aircraft_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = "Customize aircraft name and 3D shape",
                                    tint = HudCyan,
                                    modifier = Modifier.size(11.dp)
                                )
                                Text(
                                    text = "EDIT",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = HudCyan
                                )
                            }
                        }
                        Spacer(Modifier.width(4.dp))
                    }
                    Surface(
                        color = accent.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(5.dp)
                    ) {
                        Text(
                            text = aircraft.coalition.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = accent,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (expanded) "Collapse extended telemetry" else "Expand extended telemetry",
                        tint = TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Spacer(Modifier.height(4.dp))
            UnitCoordToggles()
            Spacer(Modifier.height(4.dp))

            // Primary 4-column HUD strip (Altitude, Speed, Heading/Track, Coordinates) - always visible
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                CompactHudMetric(
                    label = "ALT MSL",
                    value = com.example.domain.geo.UnitDisplay.altitudeFt(sample.altitudeFeet),
                    valueColor = HudCyan,
                    modifier = Modifier.weight(1f)
                )
                val hasRecTas = sample.recordedTasKnots != null
                val primarySpeedKt = sample.recordedTasKnots ?: sample.groundSpeedKnots
                val isSupersonic = (sample.recordedMach ?: 0.0) >= 1.0
                CompactHudMetric(
                    label = if (hasRecTas) "TAS (MEAS)" else "GS (CALC)",
                    value = com.example.domain.geo.UnitDisplay.speedKt(primarySpeedKt),
                    valueColor = if (isSupersonic) AmberCaution else AvionicsGreen,
                    modifier = Modifier.weight(0.9f)
                )
                val hasRecHdg = sample.recordedHeadingDeg != null
                val hdgOrTrackAngle = sample.recordedHeadingDeg ?: sample.calculatedTrackDeg
                val hdgDisplay = if (hdgOrTrackAngle != null) {
                    String.format(Locale.US, "%03.0f° %s", hdgOrTrackAngle, cardinalDirection(hdgOrTrackAngle))
                } else {
                    "N/A"
                }
                CompactHudMetric(
                    label = if (hasRecHdg) "HDG" else "TRK (CALC)",
                    value = hdgDisplay,
                    valueColor = TextPrimary,
                    modifier = Modifier.weight(0.85f)
                )
                CompactHudMetric(
                    label = "POS",
                    value = formatLatLonCompact(sample.latitude, sample.longitude),
                    valueColor = TextPrimary,
                    modifier = Modifier.weight(1.25f)
                )
            }

            // Extended Avionics Details (Mach, IAS, TAS, GS, AGL, VS, G-Load, Fuel, Pilot)
            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.padding(top = 6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val aglText = sample.radarAltFeet?.let {
                            "AGL ${com.example.domain.geo.UnitDisplay.altitudeFt(it)}"
                        } ?: "AGL N/A"
                        val machText = sample.recordedMach?.let {
                            String.format(Locale.US, "M %.2f", it)
                        } ?: "Mach N/A"
                        val iasText = sample.recordedIasKnots?.let {
                            if (com.example.domain.geo.UnitDisplay.metric) (com.example.domain.geo.UnitDisplay.speedKt(it) + " IAS") else String.format(Locale.US, "%.0f KIAS", it)
                        } ?: "IAS N/A"
                        val tasSubText = sample.recordedTasKnots?.let {
                            "TAS ${com.example.domain.geo.UnitDisplay.speedKt(it)}"
                        } ?: "TAS N/A"
                        TelemetryCell(
                            label = "MACH / IAS / TAS",
                            value = "$machText  •  $iasText",
                            subValue = String.format(
                                Locale.US,
                                "%s  •  GS %s (CALC)  •  FL%03d  •  %s",
                                tasSubText,
                                com.example.domain.geo.UnitDisplay.speedKt(sample.groundSpeedKnots),
                                sample.flightLevel,
                                aglText
                            ),
                            valueColor = if ((sample.recordedMach ?: 0.0) >= 1.0) AmberCaution else AvionicsGreen,
                            modifier = Modifier.weight(1f)
                        )
                        val fuelText = sample.fuelPercent?.let {
                            String.format(Locale.US, "Fuel %.0f%%", it)
                        } ?: "Fuel N/A"
                        TelemetryCell(
                            label = "DYNAMICS & PILOT",
                            value = String.format(Locale.US, "%.1fG  •  VS %s", sample.gLoad, com.example.domain.geo.UnitDisplay.verticalSpeedFpm(sample.verticalSpeedFpm)),
                            subValue = "$fuelText  •  ${aircraft.pilotName}",
                            valueColor = if (sample.gLoad >= 5.5) BanditCrimson else TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactHudMetric(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = AvionicsSlate,
        shape = RoundedCornerShape(6.dp),
        modifier = modifier.border(1.dp, RadarGridLine.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
    ) {
        Column(modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 1
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelSmall,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TelemetryCell(
    label: String,
    value: String,
    subValue: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = AvionicsSlate,
        shape = RoundedCornerShape(8.dp),
        modifier = modifier.border(1.dp, RadarGridLine.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 1
            )
            Spacer(Modifier.height(1.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.labelSmall,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subValue,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun FlightTimelineDeck(
    currentTimeSeconds: Double,
    durationSeconds: Double,
    isPlaying: Boolean,
    speedMultiplier: Float,
    events: List<FlightEvent>,
    onTogglePlayPause: () -> Unit,
    onSeek: (Double) -> Unit,
    onRewind10s: () -> Unit,
    onForward10s: () -> Unit,
    onJumpToStart: () -> Unit,
    onSelectSpeed: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val safeDuration = durationSeconds.coerceAtLeast(1.0)
    val speedOptions = listOf(0.25f, 0.5f, 1f, 2f, 4f)

    Surface(
        color = HudPanelSurface.copy(alpha = 0.96f),
        shape = RoundedCornerShape(10.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, RadarGridLine, RoundedCornerShape(10.dp))
            .testTag("flight_timeline_deck")
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "T+ ${formatTimeClock(currentTimeSeconds)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = HudCyan,
                    modifier = Modifier.testTag("timeline_elapsed_text")
                )

                val nearestEvent = events.minByOrNull { abs(it.timestampSeconds - currentTimeSeconds) }
                    ?.takeIf { abs(it.timestampSeconds - currentTimeSeconds) < 6.0 }
                if (nearestEvent != null) {
                    Surface(
                        color = AmberCaution.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(5.dp)
                    ) {
                        Text(
                            text = nearestEvent.title,
                            style = MaterialTheme.typography.labelSmall,
                            color = AmberCaution,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                    }
                }

                Text(
                    text = formatTimeClock(durationSeconds),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }

            Slider(
                value = currentTimeSeconds.toFloat().coerceIn(0f, safeDuration.toFloat()),
                onValueChange = { onSeek(it.toDouble()) },
                valueRange = 0f..safeDuration.toFloat(),
                colors = SliderDefaults.colors(
                    thumbColor = HudCyan,
                    activeTrackColor = HudCyan,
                    inactiveTrackColor = RadarGridLine
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(22.dp)
                    .testTag("timeline_scrubber")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(
                        onClick = onJumpToStart,
                        modifier = Modifier
                            .size(32.dp)
                            .testTag("timeline_jump_start_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipPrevious,
                            contentDescription = "Jump to start of flight",
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onRewind10s,
                        modifier = Modifier
                            .size(32.dp)
                            .testTag("timeline_rewind_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.FastRewind,
                            contentDescription = stringResource(R.string.action_rewind),
                            tint = TextPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Surface(
                        onClick = onTogglePlayPause,
                        shape = CircleShape,
                        color = HudCyan,
                        modifier = Modifier
                            .size(34.dp)
                            .testTag("timeline_play_pause_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = stringResource(
                                    if (isPlaying) R.string.action_pause else R.string.action_play
                                ),
                                tint = ObsidianBg,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = onForward10s,
                        modifier = Modifier
                            .size(32.dp)
                            .testTag("timeline_forward_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.FastForward,
                            contentDescription = stringResource(R.string.action_forward),
                            tint = TextPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                var speedMenuExpanded by remember { mutableStateOf(false) }
                val currentSpeedLabel = formatSpeedMultiplier(speedMultiplier)
                Box {
                    Surface(
                        onClick = { speedMenuExpanded = true },
                        shape = RoundedCornerShape(8.dp),
                        color = HudCyan.copy(alpha = 0.16f),
                        modifier = Modifier
                            .border(1.dp, HudCyan.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                            .testTag("speed_selector_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "SPD",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                            Text(
                                text = currentSpeedLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = HudCyan
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = speedMenuExpanded,
                        onDismissRequest = { speedMenuExpanded = false },
                        containerColor = HudPanelElevated
                    ) {
                        speedOptions.forEach { spd ->
                            val label = formatSpeedMultiplier(spd)
                            val selected = abs(spd - speedMultiplier) < 0.01f
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "$label Playback",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) HudCyan else TextPrimary
                                    )
                                },
                                onClick = {
                                    onSelectSpeed(spd)
                                    speedMenuExpanded = false
                                },
                                modifier = Modifier.testTag("speed_${label}_option")
                            )
                        }
                    }
                }
            }
        }
    }
}

fun formatSpeedMultiplier(speed: Float): String {
    return when {
        abs(speed - 0.25f) < 0.01f -> "0.25x"
        abs(speed - 0.5f) < 0.01f -> "0.5x"
        abs(speed - speed.toInt()) < 0.01f -> "${speed.toInt()}x"
        else -> String.format(Locale.US, "%.2fx", speed)
    }
}

fun formatTimeClock(seconds: Double): String {
    val clamped = seconds.coerceAtLeast(0.0)
    val mins = (clamped / 60.0).toInt()
    val secs = clamped % 60.0
    return String.format(Locale.US, "%02d:%04.1f", mins, secs)
}

fun cardinalDirection(deg: Double): String {
    val dirs = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
    val idx = (((deg % 360.0) + 360.0) % 360.0 / 45.0 + 0.5).toInt() % 8
    return dirs[idx]
}

fun formatLatLonCompact(lat: Double, lon: Double): String =
    com.example.domain.geo.CoordinateDisplay.format(lat, lon)

@Composable
fun GpxTelemetryPanel(
    track: GpxTrack?,
    point: GpxTrackPoint?,
    isOverlayMode: Boolean,
    compatibilityReport: GpxCompatibilityReport?,
    syncByTimestamp: Boolean,
    onToggleSyncByTimestamp: (() -> Unit)?,
    modifier: Modifier = Modifier,
    waypointCount: Int = 0,
    onOpenCustomizeGpx: (() -> Unit)? = null
) {
    if (track == null) {
        Surface(
            color = HudPanelSurface.copy(alpha = 0.94f),
            shape = RoundedCornerShape(14.dp),
            modifier = modifier
                .fillMaxWidth()
                .border(1.dp, AmberCaution.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                .testTag("gpx_telemetry_panel")
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "GPX STANDALONE WAYPOINTS ($waypointCount)",
                    style = MaterialTheme.typography.titleSmall,
                    color = AmberCaution
                )
                Text(
                    text = "This GPX file contains standalone <wpt> markers without track or route segments.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }
        return
    }

    Surface(
        color = HudPanelSurface.copy(alpha = 0.94f),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, AvionicsGreen.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            .testTag("gpx_telemetry_panel")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(AvionicsGreen)
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = track.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "${track.aircraftType} (${track.shape.shortLabel})",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (onOpenCustomizeGpx != null) {
                        Surface(
                            onClick = onOpenCustomizeGpx,
                            color = HudCyan.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(5.dp),
                            modifier = Modifier
                                .border(1.dp, HudCyan.copy(alpha = 0.55f), RoundedCornerShape(5.dp))
                                .testTag("edit_gpx_aircraft_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = "Customize GPX aircraft name, type, and 3D shape",
                                    tint = HudCyan,
                                    modifier = Modifier.size(11.dp)
                                )
                                Text(
                                    text = "EDIT",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = HudCyan
                                )
                            }
                        }
                    }

                    Surface(
                        color = AvionicsGreen.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        val badgeLabel = if (isOverlayMode) "GPS LINKED" else "GPS ${track.kind.label}"
                        Text(
                            text = badgeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = AvionicsGreen,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }

                    if (isOverlayMode && onToggleSyncByTimestamp != null) {
                        val syncCompatible = compatibilityReport?.status == CompatibilityStatus.SYNC_COMPATIBLE
                        Surface(
                            onClick = onToggleSyncByTimestamp,
                            color = if (syncByTimestamp && syncCompatible) HudCyan.copy(alpha = 0.18f) else AvionicsSlate,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .border(
                                    1.dp,
                                    if (syncByTimestamp && syncCompatible) HudCyan else RadarGridLine,
                                    RoundedCornerShape(8.dp)
                                )
                                .testTag("gpx_sync_toggle_button")
                        ) {
                            Text(
                                text = if (syncByTimestamp) "UTC SYNC" else "REL SYNC",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (syncByTimestamp && syncCompatible) HudCyan else TextSecondary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            if (isOverlayMode && compatibilityReport != null &&
                compatibilityReport.status != CompatibilityStatus.SYNC_COMPATIBLE
            ) {
                val warnColor = if (compatibilityReport.status == CompatibilityStatus.INCOMPATIBLE_COORDS) {
                    BanditCrimson
                } else {
                    AmberCaution
                }
                Text(
                    text = compatibilityReport.status.label +
                        if (compatibilityReport.status != CompatibilityStatus.INCOMPATIBLE_COORDS && syncByTimestamp) {
                            " — Toggle REL SYNC to scrub manually"
                        } else {
                            ""
                        },
                    style = MaterialTheme.typography.labelSmall,
                    color = warnColor,
                    maxLines = 2
                )
            }

            if (point == null) {
                Text(
                    text = if (isOverlayMode && syncByTimestamp) {
                        "No GPX sample falls at the current ACMI UTC timestamp."
                    } else {
                        "Scrub timeline to inspect GPX coordinates and elevation."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            } else {
                // MEASURED GPS VALUES
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CompactHudMetric(
                        label = "POS (MEASURED)",
                        value = formatLatLonCompact(point.latitude, point.longitude),
                        valueColor = TextPrimary,
                        modifier = Modifier.weight(1.15f)
                    )
                    CompactHudMetric(
                        label = "ELEV (MEASURED)",
                        value = point.elevationMeters?.let {
                            com.example.domain.geo.UnitDisplay.altitudeM(it)
                        } ?: "N/A",
                        valueColor = if (point.elevationMeters != null) AvionicsGreen else TextSecondary,
                        modifier = Modifier.weight(1.05f)
                    )
                    CompactHudMetric(
                        label = "TIME (MEASURED)",
                        value = point.epochMillis?.let {
                            IsoTimestampParser.formatUtc(it).substringAfter(' ').removeSuffix(" UTC") + "Z"
                        } ?: if (track.hasTimestamps) {
                            "T+${formatTimeClock(point.relativeSeconds)}"
                        } else {
                            "No Time"
                        },
                        valueColor = HudCyan,
                        modifier = Modifier.weight(0.9f)
                    )
                }

                // CALCULATED VALUES (explicitly marked; null -> "--")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CompactHudMetric(
                        label = "GND SPD (CALC)",
                        value = point.calculatedGroundSpeedKnots?.let {
                            com.example.domain.geo.UnitDisplay.speedKt(it)
                        } ?: "--",
                        valueColor = if (point.calculatedGroundSpeedKnots != null) AmberCaution else TextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    CompactHudMetric(
                        label = "TRACK COG (CALC)",
                        value = point.calculatedTrackDeg?.let {
                            String.format(Locale.US, "%03.0f° %s", it, cardinalDirection(it))
                        } ?: "--",
                        valueColor = if (point.calculatedTrackDeg != null) TextPrimary else TextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    CompactHudMetric(
                        label = "SEG / DIST",
                        value = String.format(
                            Locale.US,
                            "S%d/%d • %.1fkm",
                            point.segmentIndex + 1,
                            track.segmentCount,
                            track.totalDistanceKm
                        ),
                        valueColor = TextSecondary,
                        modifier = Modifier.weight(1.1f)
                    )
                }
            }
        }
    }
}
