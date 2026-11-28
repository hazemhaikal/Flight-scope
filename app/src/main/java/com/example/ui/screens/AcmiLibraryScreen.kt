package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.CompatibilityStatus
import com.example.domain.model.FlightRecording
import com.example.domain.model.GpxCompatibilityAnalyzer
import com.example.domain.model.GpxRecording
import com.example.ui.FlightScopeUiState
import com.example.ui.LibraryStatusMessage
import com.example.ui.components.RendererDiagnosticsDialog
import com.example.ui.components.formatLatLonCompact
import com.example.ui.components.formatTimeClock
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
import com.example.ui.ExportFormat
import com.example.ui.ExportRequest
import java.util.Locale

@Composable
fun AcmiLibraryScreen(
    uiState: FlightScopeUiState,
    onSelectAndOpenFlight: (String) -> Unit,
    onSelectAndOpenGpx: (String) -> Unit,
    onRequestImportAcmi: () -> Unit,
    onRequestImportGpx: () -> Unit,
    onDeleteLocalFlight: (String) -> Unit,
    onDeleteLocalGpx: (String) -> Unit,
    onAssociateGpx: (acmiId: String, gpxId: String, syncByTimestamp: Boolean) -> Unit,
    onRemoveAssociation: (acmiId: String) -> Unit,
    onDismissStatus: () -> Unit,
    onClearParsingErrors: () -> Unit = {},
    onRequestExport: (ExportRequest) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var exportTarget by remember { mutableStateOf<Triple<String, Boolean, String>?>(null) }
    var inspectedFlight by remember { mutableStateOf<FlightRecording?>(null) }
    var inspectedGpx by remember { mutableStateOf<GpxRecording?>(null) }
    var gpxToAssociate by remember { mutableStateOf<GpxRecording?>(null) }
    var showDiagnosticsDialog by remember { mutableStateOf(false) }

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
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "ACMI & GPX File Library",
                            style = MaterialTheme.typography.headlineSmall,
                            color = TextPrimary
                        )
                        Text(
                            text = "Import Tacview ACMI 2.x (.acmi, .txt.acmi, .zip) and GPX (.gpx), KML (.kml) or CSV (.csv) tracks offline from Android storage.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    IconButton(
                        onClick = { showDiagnosticsDialog = true },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("library_diagnostics_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Memory,
                            contentDescription = "System & Parsing Diagnostics",
                            tint = if (uiState.parsingErrors.isNotEmpty() || uiState.rendererDiagnostics.gpuErrors.isNotEmpty()) {
                                BanditCrimson
                            } else {
                                HudCyan
                            }
                        )
                    }
                }
            }

            uiState.statusMessage?.let { status ->
                item {
                    val isError = status is LibraryStatusMessage.Error
                    val accent = if (isError) BanditCrimson else AvionicsGreen
                    val text = when (status) {
                        is LibraryStatusMessage.Error -> status.text
                        is LibraryStatusMessage.Success -> status.text
                    }
                    Surface(
                        color = accent.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, accent.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                            .testTag("library_status_banner")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = accent,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onDismissStatus) {
                                Text("DISMISS", color = accent)
                            }
                        }
                    }
                }
            }

            // Combined Local File Import Card (ACMI + GPX)
            item {
                Surface(
                    color = HudPanelSurface,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, HudCyan.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                color = HudCyan.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.size(42.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.Storage,
                                        contentDescription = null,
                                        tint = HudCyan
                                    )
                                }
                            }
                            Column {
                                Text(
                                    text = "Offline Telemetry & GPS Storage",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary
                                )
                                Text(
                                    text = "Preserves original files locally • Zero network calls",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = onRequestImportAcmi,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = HudCyan,
                                    contentColor = ObsidianBg
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("browse_acmi_file_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FileOpen,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Import ACMI", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }

                            Button(
                                onClick = onRequestImportGpx,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AvionicsGreen,
                                    contentColor = ObsidianBg
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("browse_gpx_file_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Route,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Import GPS", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            // Section 1: ACMI Recordings
            item {
                Text(
                    text = "ACMI RECORDINGS (${uiState.flights.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextSecondary
                )
            }

            if (uiState.flights.isEmpty() && !uiState.isLoading) {
                item {
                    Surface(
                        color = HudPanelSurface,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, RadarGridLine, RoundedCornerShape(16.dp))
                            .testTag("library_empty_state")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.FolderOpen,
                                contentDescription = null,
                                tint = TextSecondary,
                                modifier = Modifier.size(32.dp)
                            )
                            Text(
                                text = "No flight recordings imported yet.",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "Select a .acmi, .txt.acmi, or .zip flight recording from your Android device to load real telemetry.",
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
                                    .testTag("empty_import_acmi_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FileOpen,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Import ACMI File")
                            }
                        }
                    }
                }
            } else {
                items(uiState.flights, key = { it.id }) { recording ->
                    val isActive = recording.id == uiState.activeFlight?.id
                    val assoc = uiState.associations[recording.id]
                    val linkedGpx = assoc?.let { a ->
                        uiState.gpxRecordings.firstOrNull { it.id == a.gpxRecordingId }
                    }
                    FlightRecordingCard(
                        recording = recording,
                        isActive = isActive,
                        linkedGpx = linkedGpx,
                        onLoadInViewport = { onSelectAndOpenFlight(recording.id) },
                        onInspectHeader = { inspectedFlight = recording },
                        onUnlinkGpx = { onRemoveAssociation(recording.id) },
                        onExport = { exportTarget = Triple(recording.id, false, recording.title) },
                        onDeleteLocal = { onDeleteLocalFlight(recording.id) }
                    )
                }
            }

            // Section 2: Dedicated GPX Recordings Section
            item {
                Text(
                    text = "GPX RECORDINGS (${uiState.gpxRecordings.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = AvionicsGreen,
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .testTag("gpx_recordings_section")
                )
            }

            if (uiState.gpxRecordings.isEmpty() && !uiState.isLoading) {
                item {
                    Surface(
                        color = HudPanelSurface,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, RadarGridLine, RoundedCornerShape(16.dp))
                            .testTag("gpx_empty_state")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Route,
                                contentDescription = null,
                                tint = AvionicsGreen,
                                modifier = Modifier.size(30.dp)
                            )
                            Text(
                                text = "No GPX tracks imported yet.",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "Import a .gpx, .kml or .csv track to inspect GPS coordinates, elevation profile, and optionally link it with an ACMI flight.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(4.dp))
                            Button(
                                onClick = onRequestImportGpx,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AvionicsGreen,
                                    contentColor = ObsidianBg
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("empty_import_gpx_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Route,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Import Track")
                            }
                        }
                    }
                }
            } else {
                items(uiState.gpxRecordings, key = { it.id }) { gpx ->
                    val isStandaloneActive = gpx.id == uiState.activeStandaloneGpx?.id && uiState.activeFlight == null
                    val linkedFlightsCount = uiState.associations.values.count { it.gpxRecordingId == gpx.id }
                    GpxRecordingCard(
                        gpx = gpx,
                        isActiveStandalone = isStandaloneActive,
                        linkedFlightsCount = linkedFlightsCount,
                        canAssociate = uiState.flights.isNotEmpty(),
                        onOpenStandalone = { onSelectAndOpenGpx(gpx.id) },
                        onAssociateWithAcmi = { gpxToAssociate = gpx },
                        onInspectMetadata = { inspectedGpx = gpx },
                        onExport = { exportTarget = Triple(gpx.id, true, gpx.title) },
                        onDeleteLocal = { onDeleteLocalGpx(gpx.id) }
                    )
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    exportTarget?.let { (recId, isGpx, title) ->
        val formats = if (isGpx) listOf(ExportFormat.CSV, ExportFormat.GPX) else listOf(ExportFormat.CSV)
        AlertDialog(
            onDismissRequest = { exportTarget = null },
            containerColor = HudPanelElevated,
            title = {
                Text(
                    text = "Export / share",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelMedium,
                        color = HudCyan,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Choose a format, then pick where to save it (device storage, Drive, or another app that offers a save location). Missing values are left empty, not filled in.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    formats.forEach { format ->
                        Button(
                            onClick = {
                                exportTarget = null
                                onRequestExport(ExportRequest(recId, isGpx, format))
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = AvionicsSlate, contentColor = HudCyan),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("export_format_${format.extension}")
                        ) {
                            Text(format.label)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { exportTarget = null }) {
                    Text("CANCEL", color = HudCyan)
                }
            }
        )
    }

    inspectedFlight?.let { flight ->
        AlertDialog(
            onDismissRequest = { inspectedFlight = null },
            containerColor = HudPanelElevated,
            title = {
                Text(
                    text = "ACMI Header & Metadata",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "${flight.fileName} (${formatBytes(flight.fileSizeBytes)})",
                        style = MaterialTheme.typography.labelMedium,
                        color = HudCyan
                    )
                    Text(
                        text = "Tracks: ${flight.tracks.joinToString { "${it.callsign} (${it.aircraftType})" }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Surface(
                        color = ObsidianBg,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, RadarGridLine, RoundedCornerShape(10.dp))
                    ) {
                        Text(
                            text = flight.rawHeaderPreview.ifBlank { "No ACMI header lines found." },
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = AvionicsGreen,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { inspectedFlight = null }) {
                    Text("CLOSE", color = HudCyan)
                }
            }
        )
    }

    inspectedGpx?.let { gpx ->
        AlertDialog(
            onDismissRequest = { inspectedGpx = null },
            containerColor = HudPanelElevated,
            title = {
                Text(
                    text = "GPX Metadata & Statistics",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "${gpx.fileName} (${formatBytes(gpx.fileSizeBytes)})",
                        style = MaterialTheme.typography.labelMedium,
                        color = AvionicsGreen
                    )
                    Surface(
                        color = ObsidianBg,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, RadarGridLine, RoundedCornerShape(10.dp))
                    ) {
                        Text(
                            text = gpx.rawHeaderPreview.ifBlank { "GPX ${gpx.gpxVersion}" },
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = AvionicsGreen,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { inspectedGpx = null }) {
                    Text("CLOSE", color = AvionicsGreen)
                }
            }
        )
    }

    gpxToAssociate?.let { gpx ->
        AssociateGpxDialog(
            gpx = gpx,
            flights = uiState.flights,
            onConfirm = { acmiId, syncByTimestamp ->
                onAssociateGpx(acmiId, gpx.id, syncByTimestamp)
                gpxToAssociate = null
            },
            onDismiss = { gpxToAssociate = null }
        )
    }

    if (showDiagnosticsDialog) {
        RendererDiagnosticsDialog(
            uiState = uiState,
            diagnostics = uiState.rendererDiagnostics,
            activeCameraPreset = uiState.playback.cameraPreset,
            parsingErrors = uiState.parsingErrors,
            onClearParsingErrors = onClearParsingErrors,
            onDismiss = { showDiagnosticsDialog = false }
        )
    }
}

@Composable
private fun AssociateGpxDialog(
    gpx: GpxRecording,
    flights: List<FlightRecording>,
    onConfirm: (acmiId: String, syncByTimestamp: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedFlightId by remember(gpx.id, flights) {
        mutableStateOf(flights.firstOrNull()?.id.orEmpty())
    }
    var syncByTimestamp by remember { mutableStateOf(true) }
    val selectedFlight = flights.firstOrNull { it.id == selectedFlightId }
    val report = selectedFlight?.let { GpxCompatibilityAnalyzer.evaluate(it, gpx) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = HudPanelElevated,
        title = {
            Text(
                text = "Link GPX to ACMI Flight",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "GPX: ${gpx.title} (${gpx.fileName})",
                    style = MaterialTheme.typography.labelMedium,
                    color = AvionicsGreen
                )
                Text(
                    text = "Select an ACMI recording to associate manually. Associations are never inferred automatically.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )

                flights.forEach { flight ->
                    val selected = flight.id == selectedFlightId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                if (selected) HudCyan.copy(alpha = 0.12f) else ObsidianBg,
                                RoundedCornerShape(10.dp)
                            )
                            .border(
                                1.dp,
                                if (selected) HudCyan else RadarGridLine,
                                RoundedCornerShape(10.dp)
                            )
                            .clickable { selectedFlightId = flight.id }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selected,
                            onClick = { selectedFlightId = flight.id },
                            colors = RadioButtonDefaults.colors(selectedColor = HudCyan)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = flight.title,
                                style = MaterialTheme.typography.labelLarge,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${flight.theater} • ${flight.recordedDate}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                    }
                }

                report?.let { rep ->
                    val statusColor = when (rep.status) {
                        CompatibilityStatus.SYNC_COMPATIBLE -> AvionicsGreen
                        CompatibilityStatus.SPATIAL_ONLY,
                        CompatibilityStatus.MISSING_TIMESTAMPS -> AmberCaution
                        CompatibilityStatus.INCOMPATIBLE_COORDS -> BanditCrimson
                    }
                    Surface(
                        color = statusColor.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, statusColor.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = rep.status.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = statusColor
                            )
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "Center separation: %.1f km",
                                    rep.distanceBetweenCentersKm
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                            rep.timeOverlapSeconds?.let { overlap ->
                                Text(
                                    text = String.format(Locale.US, "UTC overlap: %.0f s", overlap),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AvionicsGreen
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Synchronize by UTC Timestamp",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextPrimary
                        )
                        Text(
                            text = "Aligns GPX marker to ACMI UTC time when overlapping",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = syncByTimestamp,
                        onCheckedChange = { syncByTimestamp = it },
                        colors = SwitchDefaults.colors(checkedThumbColor = HudCyan)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (selectedFlightId.isNotBlank()) {
                        onConfirm(selectedFlightId, syncByTimestamp)
                    }
                },
                enabled = selectedFlightId.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = HudCyan,
                    contentColor = ObsidianBg
                )
            ) {
                Text("Link Recording")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("CANCEL", color = TextSecondary)
            }
        }
    )
}

@Composable
private fun FlightRecordingCard(
    recording: FlightRecording,
    isActive: Boolean,
    linkedGpx: GpxRecording?,
    onLoadInViewport: () -> Unit,
    onInspectHeader: () -> Unit,
    onUnlinkGpx: () -> Unit,
    onExport: () -> Unit,
    onDeleteLocal: () -> Unit
) {
    Surface(
        color = HudPanelSurface,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (isActive) 1.5.dp else 1.dp,
                color = if (isActive) HudCyan else RadarGridLine,
                shape = RoundedCornerShape(16.dp)
            )
            .testTag("flight_card_${recording.id}")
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
                Surface(
                    color = HudCyan.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = recording.sourceType.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = HudCyan,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                if (isActive) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = "Currently active flight",
                            tint = HudCyan,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "LOADED",
                            style = MaterialTheme.typography.labelSmall,
                            color = HudCyan
                        )
                    }
                }
            }

            Text(
                text = recording.title,
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = "${recording.theater}  •  ${recording.recordedDate}  •  ${formatTimeClock(recording.durationSeconds)}  •  ${recording.tracks.size} Aircraft",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )

            Text(
                text = "${recording.fileName}  (${formatBytes(recording.fileSizeBytes)})",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (linkedGpx != null) {
                Surface(
                    color = AvionicsGreen.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, AvionicsGreen.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Link,
                                contentDescription = null,
                                tint = AvionicsGreen,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Linked GPX: ${linkedGpx.title}",
                                style = MaterialTheme.typography.labelSmall,
                                color = AvionicsGreen,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = onUnlinkGpx,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.LinkOff,
                                contentDescription = "Unlink GPX track",
                                tint = TextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onLoadInViewport,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isActive) AvionicsSlate else HudCyan,
                        contentColor = if (isActive) HudCyan else ObsidianBg
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("load_flight_${recording.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (isActive) "Open 3D Scope" else "Load in 3D Scope")
                }

                Row {
                    IconButton(
                        onClick = onInspectHeader,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Description,
                            contentDescription = "Inspect ACMI header",
                            tint = TextSecondary
                        )
                    }
                    IconButton(
                        onClick = onExport,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("export_${recording.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = "Export recording",
                            tint = TextSecondary
                        )
                    }
                    IconButton(
                        onClick = onDeleteLocal,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("delete_local_${recording.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = "Delete local ACMI file",
                            tint = BanditCrimson
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GpxRecordingCard(
    gpx: GpxRecording,
    isActiveStandalone: Boolean,
    linkedFlightsCount: Int,
    canAssociate: Boolean,
    onOpenStandalone: () -> Unit,
    onAssociateWithAcmi: () -> Unit,
    onInspectMetadata: () -> Unit,
    onExport: () -> Unit,
    onDeleteLocal: () -> Unit
) {
    Surface(
        color = HudPanelSurface,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (isActiveStandalone) 1.5.dp else 1.dp,
                color = if (isActiveStandalone) AvionicsGreen else RadarGridLine,
                shape = RoundedCornerShape(16.dp)
            )
            .testTag("gpx_card_${gpx.id}")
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
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(
                        color = AvionicsGreen.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = "OFFLINE GPX ${gpx.gpxVersion}",
                            style = MaterialTheme.typography.labelSmall,
                            color = AvionicsGreen,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    if (linkedFlightsCount > 0) {
                        Surface(
                            color = HudCyan.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = "LINKED ($linkedFlightsCount)",
                                style = MaterialTheme.typography.labelSmall,
                                color = HudCyan,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
                if (isActiveStandalone) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = "Active GPX track",
                            tint = AvionicsGreen,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "LOADED",
                            style = MaterialTheme.typography.labelSmall,
                            color = AvionicsGreen
                        )
                    }
                }
            }

            Text(
                text = gpx.title,
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = String.format(
                    Locale.US,
                    "%s  •  %.2f km  •  %d trk/%d rte/%d wpt  •  %d pts",
                    formatLatLonCompact(gpx.referenceLat, gpx.referenceLon),
                    gpx.totalDistanceAllTracksKm,
                    gpx.trackCount,
                    gpx.routeCount,
                    gpx.waypoints.size,
                    gpx.totalRawPointAllTracks
                ),
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )

            Text(
                text = "${gpx.fileName} (${formatBytes(gpx.fileSizeBytes)})  •  " +
                    "${if (gpx.hasAnyElevation) "Ele ✓" else "No Ele"}  •  " +
                    if (gpx.hasAnyTimestamps) "UTC Time ✓" else "No Time",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onOpenStandalone,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isActiveStandalone) AvionicsSlate else AvionicsGreen,
                            contentColor = if (isActiveStandalone) AvionicsGreen else ObsidianBg
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("load_gpx_${gpx.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("3D Scope")
                    }

                    if (canAssociate) {
                        Button(
                            onClick = onAssociateWithAcmi,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AvionicsSlate,
                                contentColor = HudCyan
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .border(1.dp, HudCyan.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                                .testTag("associate_gpx_${gpx.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Link,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Link ACMI")
                        }
                    }
                }

                Row {
                    IconButton(
                        onClick = onInspectMetadata,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Description,
                            contentDescription = "Inspect GPX metadata",
                            tint = TextSecondary
                        )
                    }
                    IconButton(
                        onClick = onExport,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("export_gpx_${gpx.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = "Export recording",
                            tint = TextSecondary
                        )
                    }
                    IconButton(
                        onClick = onDeleteLocal,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("delete_gpx_${gpx.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = "Delete local GPX file",
                            tint = BanditCrimson
                        )
                    }
                }
            }
        }
    }
}

private fun formatBytes(bytes: Long): String {
    return when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
    }
}
