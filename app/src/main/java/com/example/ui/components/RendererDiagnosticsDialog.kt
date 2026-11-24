package com.example.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.repository.ParsingErrorEntry
import com.example.domain.model.CameraPreset
import com.example.engine.render3d.RendererDiagnosticsSnapshot
import com.example.ui.FlightScopeUiState
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.AvionicsGreen
import com.example.ui.theme.BanditCrimson
import com.example.ui.theme.HudCyan
import com.example.ui.theme.HudPanelElevated
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.RadarGridLine
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale

@Composable
fun RendererDiagnosticsDialog(
    uiState: FlightScopeUiState,
    diagnostics: RendererDiagnosticsSnapshot,
    activeCameraPreset: CameraPreset,
    parsingErrors: List<ParsingErrorEntry>,
    onClearParsingErrors: () -> Unit,
    onDismiss: () -> Unit
) {
    val memorySummary = remember(
        uiState.flights,
        uiState.gpxRecordings,
        uiState.offlineMapRegions
    ) {
        val runtime = Runtime.getRuntime()
        val usedMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024.0 * 1024.0)
        val totalMb = runtime.totalMemory() / (1024.0 * 1024.0)
        val maxMb = runtime.maxMemory() / (1024.0 * 1024.0)
        val acmiSamples = uiState.flights.sumOf { f -> f.tracks.sumOf { it.samples.size } }
        val gpxPoints = uiState.gpxRecordings.sumOf { it.totalRawPointAllTracks + it.waypoints.size }
        String.format(
            Locale.US,
            "Heap %.1f / %.0f MB (Allocated %.1f MB)  •  %d ACMI pts  •  %d GPX pts  •  %d Map Regions",
            usedMb,
            maxMb,
            totalMb,
            acmiSamples,
            gpxPoints,
            uiState.offlineMapRegions.size
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = HudPanelElevated,
        modifier = Modifier.testTag("renderer_diagnostics_dialog"),
        title = {
            Text(
                text = "FlightScope System & OpenGL ES Diagnostics",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DiagnosticRow(
                    label = "App Version",
                    value = "FlightScope v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})  •  ${BuildConfig.APPLICATION_ID} [${BuildConfig.BUILD_TYPE}]",
                    valueColor = HudCyan
                )
                DiagnosticRow(
                    label = "Memory Usage",
                    value = memorySummary,
                    valueColor = TextPrimary
                )
                DiagnosticRow(
                    label = "Renderer Status",
                    value = if (diagnostics.isInitialized) "INITIALIZED (ACTIVE GL)" else "HEADLESS / AWAITING GL SURFACE",
                    valueColor = if (diagnostics.isInitialized) AvionicsGreen else AmberCaution
                )
                DiagnosticRow(
                    label = "OpenGL ES Version",
                    value = diagnostics.glVersion,
                    valueColor = HudCyan
                )
                DiagnosticRow(
                    label = "GPU Renderer",
                    value = diagnostics.glRenderer,
                    valueColor = TextPrimary
                )
                DiagnosticRow(
                    label = "Shaders (Sky / Unlit / Lit)",
                    value = if (!diagnostics.isInitialized && diagnostics.gpuErrors.isEmpty()) {
                        "Pending GL compile"
                    } else {
                        "Sky:${okFail(diagnostics.skyShaderCompiled)}  Unlit:${okFail(diagnostics.unlitShaderCompiled)}  Lit:${okFail(diagnostics.litShaderCompiled)}  Link:${okFail(diagnostics.programsLinked)}"
                    },
                    valueColor = if (diagnostics.skyShaderCompiled && diagnostics.unlitShaderCompiled && diagnostics.litShaderCompiled && diagnostics.programsLinked) {
                        AvionicsGreen
                    } else if (!diagnostics.isInitialized) {
                        AmberCaution
                    } else {
                        BanditCrimson
                    }
                )
                DiagnosticRow(
                    label = "Loaded Track Vertices",
                    value = "ACMI ${diagnostics.acmiVertexCount}  •  GPX ${diagnostics.gpxVertexCount}  •  WPT ${diagnostics.waypointVertexCount}  (Total ${diagnostics.totalSceneVertexCount})",
                    valueColor = HudCyan
                )
                DiagnosticRow(
                    label = "Current Camera Mode",
                    value = activeCameraPreset.label,
                    valueColor = AmberCaution
                )
                DiagnosticRow(
                    label = "Rendering Frame Rate",
                    value = if (diagnostics.frameCount > 0L) {
                        String.format(
                            Locale.US,
                            "%.1f FPS  •  %.2f ms/frame  (%d frames)",
                            diagnostics.fps,
                            diagnostics.lastFrameTimeMs,
                            diagnostics.frameCount
                        )
                    } else {
                        "-- FPS (Awaiting GL frames)"
                    },
                    valueColor = if (diagnostics.frameCount > 0L) AvionicsGreen else TextSecondary
                )
                DiagnosticRow(
                    label = "GPU Errors",
                    value = when {
                        diagnostics.gpuErrors.isNotEmpty() -> diagnostics.gpuErrors.joinToString("\n")
                        diagnostics.isInitialized -> "None detected (GL_NO_ERROR)"
                        else -> "None reported (GL context inactive)"
                    },
                    valueColor = if (diagnostics.gpuErrors.isNotEmpty()) BanditCrimson else AvionicsGreen
                )

                Surface(
                    color = ObsidianBg,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            1.dp,
                            if (parsingErrors.isNotEmpty()) BanditCrimson.copy(alpha = 0.6f) else RadarGridLine,
                            RoundedCornerShape(8.dp)
                        )
                        .testTag("diagnostics_parsing_errors_panel")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Parsing Errors (${parsingErrors.size})",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (parsingErrors.isNotEmpty()) BanditCrimson else TextSecondary
                            )
                            if (parsingErrors.isNotEmpty()) {
                                TextButton(
                                    onClick = onClearParsingErrors,
                                    modifier = Modifier.testTag("clear_parsing_errors_button")
                                ) {
                                    Text("CLEAR", color = HudCyan, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                        if (parsingErrors.isEmpty()) {
                            Text(
                                text = "None recorded",
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                                color = AvionicsGreen
                            )
                        } else {
                            parsingErrors.forEach { entry ->
                                Text(
                                    text = "[${entry.sourceKind}] ${entry.fileName}: ${entry.message}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                    color = BanditCrimson
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("renderer_diagnostics_close")
            ) {
                Text("CLOSE", color = HudCyan)
            }
        }
    )
}

@Composable
private fun DiagnosticRow(
    label: String,
    value: String,
    valueColor: Color
) {
    Surface(
        color = ObsidianBg,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, RadarGridLine, RoundedCornerShape(8.dp))
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                color = valueColor
            )
        }
    }
}

private fun okFail(flag: Boolean): String = if (flag) "OK" else "FAIL"
