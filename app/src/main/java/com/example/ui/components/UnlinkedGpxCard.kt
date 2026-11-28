package com.example.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.GpxRecording
import com.example.ui.theme.HudCyan
import com.example.ui.theme.HudPanelSurface
import com.example.ui.theme.RadarGridLine
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Shown while an ACMI flight is open and no GPX is linked to it. A GPX can only be edited (aircraft name, type,
 * 3D model) once it is linked, so this lists the imported GPX files with an explicit LINK button. Nothing is
 * linked automatically. Linking uses the same default as the library dialog (match by timestamp).
 */
@Composable
fun UnlinkedGpxCard(gpxFiles: List<GpxRecording>, onLink: (GpxRecording) -> Unit, modifier: Modifier = Modifier) {
    Surface(
        color = HudPanelSurface.copy(alpha = 0.94f),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.fillMaxWidth().border(1.dp, RadarGridLine, RoundedCornerShape(14.dp)).testTag("unlinked_gpx_card")
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("GPX FILES NOT LINKED TO THIS ACMI", style = MaterialTheme.typography.titleSmall, color = HudCyan)
            Text(
                "Link a GPX to show it with this flight. Once linked you can edit its aircraft name, type and 3D model.",
                style = MaterialTheme.typography.bodySmall, color = TextSecondary
            )
            for (gpx in gpxFiles.take(6)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        gpx.title, style = MaterialTheme.typography.labelMedium, color = TextPrimary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                    )
                    Surface(
                        onClick = { onLink(gpx) },
                        color = HudCyan.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(6.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, HudCyan.copy(alpha = 0.55f)),
                        modifier = Modifier.testTag("link_gpx_${gpx.id}")
                    ) { Text("LINK", style = MaterialTheme.typography.labelSmall, color = HudCyan, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) }
                }
            }
        }
    }
}
