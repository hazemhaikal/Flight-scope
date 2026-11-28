package com.example.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.domain.geo.CoordinateDisplay
import com.example.domain.geo.UnitDisplay
import com.example.ui.theme.AvionicsGreen
import com.example.ui.theme.HudCyan
import com.example.ui.theme.HudPanelSurface
import com.example.ui.theme.RadarGridLine
import com.example.ui.theme.TextSecondary

/** Two display toggles: units (ft/kt/NM versus m/km/h/km) and coordinates (DD MM SS versus UTM). Display only. */
@Composable
fun UnitCoordToggles(modifier: Modifier = Modifier) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ToggleChip(text = "UNITS " + UnitDisplay.label, color = HudCyan, tag = "toggle_units") { UnitDisplay.toggle() }
        ToggleChip(text = "COORD " + CoordinateDisplay.label, color = AvionicsGreen, tag = "toggle_coords") { CoordinateDisplay.toggle() }
    }
}

@Composable
private fun ToggleChip(text: String, color: androidx.compose.ui.graphics.Color, tag: String, onClick: () -> Unit) {
    Surface(
        color = HudPanelSurface.copy(alpha = 0.84f),
        shape = RoundedCornerShape(6.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .border(1.dp, color.copy(alpha = 0.8f), RoundedCornerShape(6.dp))
            .clickable { onClick() }
            .testTag(tag)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
        )
    }
}
