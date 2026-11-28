package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.data.map.OfflineMapCacheManager
import com.example.domain.model.CameraPreset
import com.example.domain.model.FlightRecording
import com.example.domain.model.GpxRecording
import com.example.domain.model.GpxTrackPoint
import com.example.domain.model.MapLayerType
import com.example.domain.model.PlaybackUiState
import com.example.domain.model.SlippyTileMath
import com.example.domain.model.TelemetryInterpolator
import com.example.domain.model.ViewportGestureMode
import com.example.engine.render3d.FlightGLSurfaceView
import com.example.engine.render3d.GroundTileSpec
import com.example.engine.render3d.HudProjectionSnapshot
import com.example.engine.render3d.Projection3D
import com.example.engine.render3d.RendererDiagnosticsSnapshot
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.AvionicsGreen
import com.example.ui.theme.HudCyan
import com.example.ui.theme.HudPanelSurface
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.RadarGridLine
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

@Composable
fun FlightViewport3D(
    recording: FlightRecording?,
    gpxRecording: GpxRecording?,
    gpxCurrentPoint: GpxTrackPoint?,
    selectedGpxTrackIndex: Int,
    gpxOverlayAllowed: Boolean,
    playback: PlaybackUiState,
    onOrbitDrag: (deltaYaw: Float, deltaPitch: Float) -> Unit,
    onPanDrag: (deltaX: Float, deltaY: Float) -> Unit,
    onPinchZoom: (zoomFactor: Float) -> Unit,
    onToggleGestureMode: (ViewportGestureMode) -> Unit,
    onResetCamera: () -> Unit,
    onSelectAircraft: (String) -> Unit,
    onRequestImportAcmi: () -> Unit,
    onRequestImportGpx: () -> Unit,
    onDiagnosticsUpdated: (RendererDiagnosticsSnapshot) -> Unit = {},
    mapLayer: MapLayerType = MapLayerType.SATELLITE,
    isOfflineEffective: Boolean = false,
    cacheManager: OfflineMapCacheManager? = null,
    onSelectMapLayer: ((MapLayerType) -> Unit)? = null,
    onCycleTerrainRelief: (() -> Unit)? = null,
    onCycleAircraftScale: (() -> Unit)? = null,
    onCycleGroundCalibration: (() -> Unit)? = null,
    isFullscreen: Boolean = false,
    onToggleFullscreen: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val textMeasurer = rememberTextMeasurer()
    val isRobolectric = remember { Build.FINGERPRINT.contains("robolectric", ignoreCase = true) }

    var hudSnapshot by remember { mutableStateOf(HudProjectionSnapshot()) }
    val decodedTileCache = remember { LinkedHashMap<String, GroundTileSpec>(220, 0.75f, true) }

    val glSurfaceView = remember(context) {
        FlightGLSurfaceView(
            context = context,
            onHudProjectionUpdated = { projected -> hudSnapshot = projected },
            onDiagnosticsUpdated = onDiagnosticsUpdated
        )
    }

    DisposableEffect(lifecycleOwner, glSurfaceView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> glSurfaceView.onResume()
                Lifecycle.Event.ON_PAUSE -> glSurfaceView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            glSurfaceView.onPause()
        }
    }

    val effectiveGpxForScene = if (gpxOverlayAllowed) gpxRecording else null
    val sceneRefLat = recording?.referenceLat ?: effectiveGpxForScene?.referenceLat
    val sceneRefLon = recording?.referenceLon ?: effectiveGpxForScene?.referenceLon

    val selectedTrack = recording?.tracks?.firstOrNull { it.id == playback.selectedAircraftId }
        ?: recording?.tracks?.firstOrNull()
    val selectedSample = selectedTrack?.let {
        TelemetryInterpolator.sampleAt(it, playback.currentTimeSeconds)
    }
    val fallbackSample = selectedSample
        ?: recording?.tracks?.firstNotNullOfOrNull {
            TelemetryInterpolator.sampleAt(it, playback.currentTimeSeconds)
        }
        ?: selectedTrack?.let { trk ->
            if (playback.currentTimeSeconds <= trk.createdAtSeconds) {
                trk.samples.firstOrNull()
            } else {
                trk.samples.lastOrNull()
            }
        }
    val fallbackGpxPoint = gpxCurrentPoint ?: effectiveGpxForScene?.tracks?.firstOrNull()?.points?.firstOrNull()

    val anchorLat = fallbackSample?.latitude ?: fallbackGpxPoint?.latitude ?: sceneRefLat
    val anchorLon = fallbackSample?.longitude ?: fallbackGpxPoint?.longitude ?: sceneRefLon

    val panEnabledPreset = playback.cameraPreset != CameraPreset.FOLLOW &&
        playback.cameraPreset != CameraPreset.CHASE
    val effectivePanEastKm = if (panEnabledPreset) playback.cameraPanEastKm else 0f
    val effectivePanNorthKm = if (panEnabledPreset) playback.cameraPanNorthKm else 0f

    val cameraFocusLatLon = if (
        sceneRefLat != null &&
        sceneRefLon != null &&
        anchorLat != null &&
        anchorLon != null &&
        (kotlin.math.abs(effectivePanEastKm) > 0.01f || kotlin.math.abs(effectivePanNorthKm) > 0.01f)
    ) {
        val anchorEnu = Projection3D.geoToEnuKm(
            lat = anchorLat,
            lon = anchorLon,
            altMeters = 0.0,
            refLat = sceneRefLat,
            refLon = sceneRefLon
        )
        val focusEastKm = anchorEnu.x + effectivePanEastKm
        val focusNorthKm = -anchorEnu.z + effectivePanNorthKm
        Projection3D.enuKmToGeo(
            eastKm = focusEastKm,
            northKm = focusNorthKm,
            refLat = sceneRefLat,
            refLon = sceneRefLon
        )
    } else if (anchorLat != null && anchorLon != null) {
        anchorLat to anchorLon
    } else {
        null
    }

    val focusLat = cameraFocusLatLon?.first ?: anchorLat
    val focusLon = cameraFocusLatLon?.second ?: anchorLon

    val dynamicHighZoomTier = when {
        playback.cameraZoom >= 7.0f -> 18
        playback.cameraZoom >= 4.2f -> 17
        else -> 16
    }
    val sectorGranularity = when {
        dynamicHighZoomTier >= 18 -> 240.0
        dynamicHighZoomTier >= 17 -> 120.0
        else -> 45.0
    }
    val sectorLatKey = focusLat?.let { kotlin.math.round(it * sectorGranularity).toInt() } ?: 0
    val sectorLonKey = focusLon?.let { kotlin.math.round(it * sectorGranularity).toInt() } ?: 0

    var lastAppliedTileContextKey by remember { mutableStateOf("") }

    LaunchedEffect(
        recording?.id,
        effectiveGpxForScene?.id,
        selectedTrack?.id,
        sectorLatKey,
        sectorLonKey,
        dynamicHighZoomTier,
        sceneRefLat,
        sceneRefLon,
        mapLayer,
        isOfflineEffective,
        cacheManager
    ) {
        val tileContextKey = "${recording?.id.orEmpty()}|${effectiveGpxForScene?.id.orEmpty()}|${mapLayer.id}"
        if (sceneRefLat == null || sceneRefLon == null || focusLat == null || focusLon == null || cacheManager == null) {
            lastAppliedTileContextKey = tileContextKey
            glSurfaceView.updateGroundTiles(emptyList())
            return@LaunchedEffect
        }
        val allowNet = !isOfflineEffective && !isRobolectric

        val loadedSpecs = withContext(Dispatchers.IO) {
            val specsAcc = ArrayList<GroundTileSpec>(72)
            val seenKeys = HashSet<String>(96)
            // Dynamic multi-tier horizon-to-runway slippy tile pyramid centered on the active camera focus
            // (plus aircraft anchor when panned away) supporting unrestricted scrolling and high zoom:
            // - z = 7  (~900 km × 900 km horizon-filling regional base map)
            // - z = 9  (~225 km × 225 km broad regional terrain coverage)
            // - z = 11 (~56 km × 56 km theatre background)
            // - z = 13 (~14 km × 14 km regional airport/terrain context)
            // - z = 15 (~3.5 km × 3.5 km high-resolution runway/road imagery at 4.7 m/px)
            // - z = 16 (~1.8 km × 1.8 km ultra-sharp ground detail at 2.4 m/px)
            // - z = 17..18 (dynamic close-up zoom tiers at 1.2 m/px .. 0.6 m/px when cameraZoom is high)
            val baseTiers = mutableListOf(7, 9, 11, 13, 15, 16)
            if (dynamicHighZoomTier >= 17) baseTiers.add(17)
            if (dynamicHighZoomTier >= 18) baseTiers.add(18)
            val zoomTiers = baseTiers
                .map { it.coerceAtMost(mapLayer.maxZoom) }
                .distinct()

            for (z in zoomTiers) {
                coroutineContext.ensureActive()
                val maxIdx = (1 shl z) - 1
                val focusTile = SlippyTileMath.latLonToTile(focusLat, focusLon, z)
                val coords = ArrayList<Pair<Int, Int>>(18)
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        val tx = (focusTile.x + dx).coerceIn(0, maxIdx)
                        val ty = (focusTile.y + dy).coerceIn(0, maxIdx)
                        val pair = tx to ty
                        if (!coords.contains(pair)) {
                            coords.add(pair)
                        }
                    }
                }
                // When the camera is panned away from the aircraft, also keep medium-resolution tiles
                // around the aircraft's current position so its ground drop-line and shadow stay textured.
                if (anchorLat != null && anchorLon != null && z in 11..15) {
                    val acTile = SlippyTileMath.latLonToTile(anchorLat, anchorLon, z)
                    if (kotlin.math.abs(acTile.x - focusTile.x) > 1 || kotlin.math.abs(acTile.y - focusTile.y) > 1) {
                        for (dy in -1..1) {
                            for (dx in -1..1) {
                                val tx = (acTile.x + dx).coerceIn(0, maxIdx)
                                val ty = (acTile.y + dy).coerceIn(0, maxIdx)
                                val pair = tx to ty
                                if (!coords.contains(pair)) {
                                    coords.add(pair)
                                }
                            }
                        }
                    }
                }

                val tierSpecs = coroutineScope {
                    coords.map { (tx, ty) ->
                        async {
                            val tileKey = "${mapLayer.id}_${z}_${tx}_${ty}_${sceneRefLat}_${sceneRefLon}"
                            synchronized(decodedTileCache) {
                                decodedTileCache[tileKey]?.takeIf { !it.bitmap.isRecycled }
                            }?.let { return@async it }

                            val bytes = cacheManager.getOrFetchTileBytes(
                                layer = mapLayer,
                                z = z,
                                x = tx,
                                y = ty,
                                allowNetwork = allowNet
                            ) ?: return@async null

                            val decoded = runCatching {
                                val opts = BitmapFactory.Options().apply {
                                    inPreferredConfig = Bitmap.Config.ARGB_8888
                                }
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                            }.getOrNull() ?: return@async null

                            val bmp = if (decoded.config == Bitmap.Config.ARGB_8888) {
                                decoded
                            } else {
                                decoded.copy(Bitmap.Config.ARGB_8888, false) ?: decoded
                            }

                            val bounds = SlippyTileMath.tileToBounds(z = z, x = tx, y = ty)
                            val nw = Projection3D.geoToEnuKm(
                                lat = bounds.maxLat,
                                lon = bounds.minLon,
                                altMeters = 0.0,
                                refLat = sceneRefLat,
                                refLon = sceneRefLon
                            )
                            val se = Projection3D.geoToEnuKm(
                                lat = bounds.minLat,
                                lon = bounds.maxLon,
                                altMeters = 0.0,
                                refLat = sceneRefLat,
                                refLon = sceneRefLon
                            )
                            val spec = GroundTileSpec(
                                key = tileKey,
                                westXKm = nw.x,
                                eastXKm = se.x,
                                northZKm = nw.z,
                                southZKm = se.z,
                                bitmap = bmp
                            )
                            synchronized(decodedTileCache) {
                                decodedTileCache[tileKey] = spec
                                while (decodedTileCache.size > 220) {
                                    val eldest = decodedTileCache.entries.firstOrNull()?.key ?: break
                                    decodedTileCache.remove(eldest)
                                }
                            }
                            spec
                        }
                    }.awaitAll().filterNotNull()
                }

                val newSpecs = tierSpecs.filter { seenKeys.add(it.key) }
                if (newSpecs.isNotEmpty()) {
                    specsAcc.addAll(newSpecs)
                    val snapshotList = specsAcc.toList()
                    withContext(Dispatchers.Main) {
                        lastAppliedTileContextKey = tileContextKey
                        glSurfaceView.updateGroundTiles(snapshotList)
                    }
                }
            }
            specsAcc
        }
        if (loadedSpecs.isNotEmpty()) {
            lastAppliedTileContextKey = tileContextKey
        } else if (lastAppliedTileContextKey != tileContextKey) {
            lastAppliedTileContextKey = tileContextKey
            glSurfaceView.updateGroundTiles(emptyList())
        }
    }

    var isRecordingUi by remember { mutableStateOf(false) }
    var recSeconds by remember { mutableStateOf(0) }
    LaunchedEffect(isRecordingUi) {
        while (isRecordingUi) {
            recSeconds = glSurfaceView.recordingSeconds()
            kotlinx.coroutines.delay(500)
        }
        recSeconds = 0
    }
    fun toast(msg: String) = android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_LONG).show()

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .testTag("flight_viewport_3d")
    ) {
        val hasGpxInScene = gpxRecording != null && gpxOverlayAllowed
        val hasAnySceneData = recording != null || hasGpxInScene

        // Real ground elevation for the loaded track(s): fetched once per file, then used for AGL.
        androidx.compose.runtime.LaunchedEffect(recording?.id, gpxRecording?.id) {
            val lats = ArrayList<Double>(); val lons = ArrayList<Double>()
            gpxRecording?.tracks?.forEach { t -> t.points.forEach { lats.add(it.latitude); lons.add(it.longitude) } }
            recording?.tracks?.forEach { t -> t.samples.forEach { lats.add(it.latitude); lons.add(it.longitude) } }
            if (lats.isNotEmpty()) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                        com.example.data.map.TerrainTileLoader.ensure(context.applicationContext, lats.min(), lats.max(), lons.min(), lons.max())
                    }
                }
                // Tell the HUD that terrain data changed so a paused view refreshes AGL (it is not Compose state).
                demTickState.intValue = com.example.domain.geo.TerrainElevation.version
            }
        }

        val sunNow = sunForScene(
            recording, selectedTrack, gpxCurrentPoint, playback.currentTimeSeconds
        )
        val lightAutoNow = com.example.domain.model.LightPrefs.mode == com.example.domain.model.LightMode.AUTO && sunNow != null

        // Real-time OpenGL ES 2.0 3D World Surface (renders empty world when no ACMI or GPX is loaded)
        AndroidView(
            factory = { glSurfaceView },
            update = { view ->
                view.overlayLines = buildRecordingOverlay(
                    recording, selectedTrack, gpxCurrentPoint,
                    if (gpxOverlayAllowed) gpxRecording?.selectedTrack(selectedGpxTrackIndex) else null,
                    playback.currentTimeSeconds
                )
                view.updateScene(
                    recording = recording,
                    gpxRecording = gpxRecording,
                    gpxCurrentPoint = gpxCurrentPoint,
                    selectedGpxTrackIndex = selectedGpxTrackIndex,
                    gpxOverlayAllowed = gpxOverlayAllowed,
                    playback = playback.copy(
                        trailColorMode = com.example.domain.model.TrailColorPrefs.mode,
                        radarMode = com.example.domain.model.OverlayPrefs.radarMode,
                        lightAuto = lightAutoNow,
                        sunAzimuthDeg = (sunNow?.azimuthDeg ?: 40.0).toFloat(),
                        sunElevationDeg = (sunNow?.elevationDeg ?: 60.0).toFloat(),
                        radarRangeKm = com.example.domain.model.RadarRanges.km(
                            com.example.domain.model.OverlayPrefs.radarRangeIndex, com.example.domain.geo.UnitDisplay.metric
                        ),
                        compareAircraftId = com.example.domain.model.OverlayPrefs.compareAircraftId
                    )
                )
            },
            modifier = Modifier.fillMaxSize()
        )

        // Transparent Touch & Projected HUD Overlay
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(playback.gestureMode) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        if (zoom != 1f) {
                            onPinchZoom(zoom)
                        }
                        if (pan != Offset.Zero) {
                            if (playback.gestureMode == ViewportGestureMode.PAN) {
                                onPanDrag(pan.x, pan.y)
                            } else {
                                onOrbitDrag(-pan.x * 0.28f, pan.y * 0.22f)
                            }
                        }
                    }
                }
                .pointerInput(recording?.id) {
                    detectTapGestures { tapOffset ->
                        if (recording == null) return@detectTapGestures
                        val hit = hudSnapshot.aircraftLabels
                            .filter { !it.id.startsWith("gpx_") }
                            .minByOrNull {
                                hypot(it.screenPos.x - tapOffset.x, it.screenPos.y - tapOffset.y)
                            }
                        if (hit != null &&
                            hypot(hit.screenPos.x - tapOffset.x, hit.screenPos.y - tapOffset.y) < 88f
                        ) {
                            onSelectAircraft(hit.id)
                        }
                    }
                }
        ) {
            if (!hasAnySceneData || size.width <= 4f || size.height <= 4f) return@Canvas

            for (geo in hudSnapshot.geoTickLabels) {
                val measured = textMeasurer.measure(
                    text = geo.text,
                    style = TextStyle(
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = geo.color
                    )
                )
                val lx = geo.screenPos.x - measured.size.width * 0.5f
                val ly = geo.screenPos.y - measured.size.height * 0.5f
                if (lx >= 6f &&
                    ly >= 6f &&
                    lx + measured.size.width <= size.width - 6f &&
                    ly + measured.size.height <= size.height - 6f
                ) {
                    drawText(
                        textLayoutResult = measured,
                        topLeft = Offset(lx, ly)
                    )
                }
            }

            for (tag in hudSnapshot.aircraftLabels) {
                if (tag.isSelected) {
                    drawCircle(
                        color = HudCyan.copy(alpha = 0.78f),
                        radius = 20f,
                        center = tag.screenPos,
                        style = Stroke(width = 1.6f)
                    )
                }

                val labelText = "${tag.title}\n${tag.subtitle}"
                val measured = textMeasurer.measure(
                    text = labelText,
                    style = TextStyle(
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = if (tag.isSelected) 10.sp else 9.sp,
                        fontWeight = if (tag.isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (tag.isSelected) TextPrimary else tag.color
                    )
                )

                val maxX = (size.width - measured.size.width - 14f).coerceAtLeast(8f)
                val maxY = (size.height - measured.size.height - 10f).coerceAtLeast(8f)
                val boxX = (tag.screenPos.x + 18f).coerceIn(8f, maxX)
                val boxY = (tag.screenPos.y - measured.size.height - 10f).coerceIn(8f, maxY)

                drawLine(
                    color = tag.color.copy(alpha = 0.65f),
                    start = tag.screenPos,
                    end = Offset(boxX, boxY + measured.size.height * 0.5f),
                    strokeWidth = 1.1f
                )
                drawRoundRect(
                    color = ObsidianBg.copy(alpha = 0.84f),
                    topLeft = Offset(boxX - 5f, boxY - 3f),
                    size = Size(measured.size.width + 10f, measured.size.height + 6f),
                    cornerRadius = CornerRadius(6f, 6f)
                )
                drawRoundRect(
                    color = tag.color.copy(alpha = if (tag.isSelected) 0.9f else 0.45f),
                    topLeft = Offset(boxX - 5f, boxY - 3f),
                    size = Size(measured.size.width + 10f, measured.size.height + 6f),
                    cornerRadius = CornerRadius(6f, 6f),
                    style = Stroke(width = if (tag.isSelected) 1.4f else 0.9f)
                )
                drawText(
                    textLayoutResult = measured,
                    topLeft = Offset(boxX, boxY)
                )
            }
        }

        if (recording == null && gpxRecording == null) {
            // Empty 3D Scope state: no fake aircraft, clear prompt + Import ACMI & GPX buttons
            Surface(
                color = HudPanelSurface.copy(alpha = 0.92f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 24.dp)
                    .border(1.dp, RadarGridLine, RoundedCornerShape(16.dp))
                    .testTag("viewport_empty_state")
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "No flight recordings imported yet.",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "Import a Tacview ACMI (.acmi, .txt.acmi, .zip) or GPX (.gpx) track from device storage to visualize real 3D paths.",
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
                            .testTag("viewport_import_acmi_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.FileOpen,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Import ACMI File")
                    }
                    Button(
                        onClick = onRequestImportGpx,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AvionicsGreen.copy(alpha = 0.18f),
                            contentColor = AvionicsGreen
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .border(1.dp, AvionicsGreen.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                            .testTag("viewport_import_gpx_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.FileOpen,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Import GPX")
                    }
                }
            }
        } else {
            // Top-Left Compass / Attitude Mini-HUD (ACMI) OR GPS Track Mini-HUD (Standalone GPX)
            if (selectedSample != null) {
                MiniAttitudeOverlay(
                    headingDeg = selectedSample.recordedHeadingDeg ?: selectedSample.calculatedTrackDeg ?: selectedSample.headingDeg,
                    hasRecordedHeading = selectedSample.recordedHeadingDeg != null,
                    pitchDeg = selectedSample.pitchDeg,
                    rollDeg = selectedSample.rollDeg,
                    altitudeFeet = selectedSample.altitudeFeet,
                    speedKnots = selectedSample.recordedTasKnots ?: selectedSample.groundSpeedKnots,
                    hasRecordedTas = selectedSample.recordedTasKnots != null,
                    verticalSpeedFpm = selectedSample.verticalSpeedFpm,
                    cameraPreset = playback.cameraPreset,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                )
            } else if (gpxCurrentPoint != null) {
                MiniGpxOverlay(
                    point = gpxCurrentPoint,
                    cameraPreset = playback.cameraPreset,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                )
            }

            // Bottom-Left Compact Active Gesture & 3D Terrain / Aircraft Scale Quick Controls
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth(0.64f)
                    .padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                CompareReadout(recording = recording, playback = playback, selectedTrack = selectedTrack)
                TrailLegend(
                    mode = com.example.domain.model.TrailColorPrefs.mode,
                    track = selectedTrack,
                    gpxTrack = if (selectedTrack == null) effectiveGpxForScene?.selectedTrack(selectedGpxTrackIndex) else null
                )
                Surface(
                    color = HudPanelSurface.copy(alpha = 0.80f),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .border(1.dp, RadarGridLine.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                ) {
                    val dragAction = if (playback.gestureMode == ViewportGestureMode.PAN) "PAN" else "ORBIT"
                    val hint = if (recording != null) {
                        "GL3D • $dragAction"
                    } else {
                        "GL3D GPX • ATT EST • $dragAction"
                    }
                    Text(
                        text = hint,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                    )
                }

                Row(
                    modifier = Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                if (onCycleGroundCalibration != null) {
                    val calLabel = playback.groundCalibrationMode.shortLabel
                    val calActive = playback.groundCalibrationMode != com.example.domain.model.GroundCalibrationMode.RAW_MSL
                    Surface(
                        color = if (calActive) HudCyan.copy(alpha = 0.20f) else HudPanelSurface.copy(alpha = 0.84f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .border(
                                width = 1.dp,
                                color = if (calActive) HudCyan else RadarGridLine.copy(alpha = 0.8f),
                                shape = RoundedCornerShape(6.dp)
                            )
                            .clickable { onCycleGroundCalibration() }
                            .testTag("viewport_ground_calibration_button")
                    ) {
                        Text(
                            text = calLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (calActive) HudCyan else TextSecondary,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 3.dp)
                        )
                    }
                }

                if (onCycleTerrainRelief != null) {
                    val reliefLabel = when {
                        playback.terrainReliefScale < 0.1f -> "TERR FLAT"
                        playback.terrainReliefScale < 1.5f -> "TERR SIM 1x"
                        else -> "TERR SIM 2x"
                    }
                    val reliefActive = playback.terrainReliefScale >= 0.1f
                    Surface(
                        color = if (reliefActive) AvionicsGreen.copy(alpha = 0.20f) else HudPanelSurface.copy(alpha = 0.84f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .border(
                                width = 1.dp,
                                color = if (reliefActive) AvionicsGreen else RadarGridLine.copy(alpha = 0.8f),
                                shape = RoundedCornerShape(6.dp)
                            )
                            .clickable { onCycleTerrainRelief() }
                            .testTag("viewport_terrain_relief_button")
                    ) {
                        Text(
                            text = reliefLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (reliefActive) AvionicsGreen else TextSecondary,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 3.dp)
                        )
                    }
                }

                if (onCycleAircraftScale != null && (recording != null || hasGpxInScene)) {
                    val scaleLabel = com.example.engine.render3d.AircraftScale.label(playback.aircraftScaleMultiplier)
                    val boosted = playback.aircraftScaleMultiplier >= 1.3f
                    Surface(
                        color = if (boosted) HudCyan.copy(alpha = 0.20f) else HudPanelSurface.copy(alpha = 0.84f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .border(
                                width = 1.dp,
                                color = if (boosted) HudCyan else RadarGridLine.copy(alpha = 0.8f),
                                shape = RoundedCornerShape(6.dp)
                            )
                            .clickable { onCycleAircraftScale() }
                            .testTag("viewport_aircraft_scale_button")
                    ) {
                        Text(
                            text = scaleLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (boosted) HudCyan else TextSecondary,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 3.dp)
                        )
                    }
                }

                if (recording != null || hasGpxInScene) {
                    val trailMode = com.example.domain.model.TrailColorPrefs.mode
                    val trailOn = trailMode != com.example.domain.model.TrailColorMode.TRACK
                    Surface(
                        color = if (trailOn) AmberCaution.copy(alpha = 0.20f) else HudPanelSurface.copy(alpha = 0.84f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .border(1.dp, if (trailOn) AmberCaution else RadarGridLine.copy(alpha = 0.8f), RoundedCornerShape(6.dp))
                            .clickable { com.example.domain.model.TrailColorPrefs.cycle() }
                            .testTag("viewport_trail_color_button")
                    ) {
                        Text(
                            text = trailMode.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (trailOn) AmberCaution else TextSecondary,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 3.dp)
                        )
                    }

                }

                if (recording != null || hasGpxInScene) {
                    val lightMode = com.example.domain.model.LightPrefs.mode
                    val lightText = when {
                        lightMode == com.example.domain.model.LightMode.DAY -> lightMode.label
                        sunNow == null -> "LIGHT: AUTO (NO TIME)"
                        else -> "LIGHT: AUTO " + com.example.domain.model.SceneLighting.phaseName(sunNow.elevationDeg)
                    }
                    Surface(
                        color = if (lightAutoNow) AvionicsGreen.copy(alpha = 0.20f) else HudPanelSurface.copy(alpha = 0.84f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .border(1.dp, if (lightAutoNow) AvionicsGreen else RadarGridLine.copy(alpha = 0.8f), RoundedCornerShape(6.dp))
                            .clickable { com.example.domain.model.LightPrefs.mode = lightMode.next() }
                            .testTag("viewport_light_button")
                    ) {
                        Text(
                            text = lightText,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (lightAutoNow) AvionicsGreen else TextSecondary,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 3.dp)
                        )
                    }
                }

                if (recording != null || hasGpxInScene) {
                    val radarMode = com.example.domain.model.OverlayPrefs.radarMode
                    val radarOn = radarMode != com.example.domain.model.RadarMode.OFF
                    Surface(
                        color = if (radarOn) AvionicsGreen.copy(alpha = 0.20f) else HudPanelSurface.copy(alpha = 0.84f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .border(1.dp, if (radarOn) AvionicsGreen else RadarGridLine.copy(alpha = 0.8f), RoundedCornerShape(6.dp))
                            .clickable { com.example.domain.model.OverlayPrefs.radarMode = radarMode.next() }
                            .testTag("viewport_radar_button")
                    ) {
                        Text(
                            text = radarMode.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (radarOn) AvionicsGreen else TextSecondary,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 3.dp)
                        )
                    }
                    if (radarOn) {
                        Surface(
                            color = AvionicsGreen.copy(alpha = 0.12f),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .border(1.dp, AvionicsGreen, RoundedCornerShape(6.dp))
                                .clickable { com.example.domain.model.OverlayPrefs.cycleRange() }
                                .testTag("viewport_radar_range_button")
                        ) {
                            Text(
                                text = "RNG " + com.example.domain.model.RadarRanges.label(
                                    com.example.domain.model.OverlayPrefs.radarRangeIndex, com.example.domain.geo.UnitDisplay.metric
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = AvionicsGreen,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 3.dp)
                            )
                        }
                    }
                }

                if (recording != null && recording.tracks.size >= 2) {
                    val selId = selectedTrack?.id
                    val others = recording.tracks.filter { it.id != selId }
                    val cmpTrack = others.firstOrNull { it.id == com.example.domain.model.OverlayPrefs.compareAircraftId }
                    Surface(
                        color = if (cmpTrack != null) AmberCaution.copy(alpha = 0.20f) else HudPanelSurface.copy(alpha = 0.84f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .border(1.dp, if (cmpTrack != null) AmberCaution else RadarGridLine.copy(alpha = 0.8f), RoundedCornerShape(6.dp))
                            .clickable {
                                // cycle: off -> each other aircraft -> off
                                val idx = others.indexOfFirst { it.id == com.example.domain.model.OverlayPrefs.compareAircraftId }
                                com.example.domain.model.OverlayPrefs.compareAircraftId =
                                    if (idx < 0) others.firstOrNull()?.id ?: ""
                                    else others.getOrNull(idx + 1)?.id ?: ""
                            }
                            .testTag("viewport_compare_button")
                    ) {
                        Text(
                            text = if (cmpTrack != null) "CMP: ${cmpTrack.callsign}" else "CMP: OFF",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (cmpTrack != null) AmberCaution else TextSecondary,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 3.dp)
                        )
                    }
                }

                if (recording != null || hasGpxInScene) {
                    Surface(
                        color = HudPanelSurface.copy(alpha = 0.84f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .border(1.dp, RadarGridLine.copy(alpha = 0.8f), RoundedCornerShape(6.dp))
                            .clickable {
                                glSurfaceView.takeSnapshot { loc, err ->
                                    toast(if (loc != null) "Saved snapshot: $loc" else "Snapshot failed: ${err ?: "unknown"}")
                                }
                            }
                            .testTag("viewport_snapshot_button")
                    ) {
                        Text(
                            text = "SNAP",
                            style = MaterialTheme.typography.labelSmall,
                            color = HudCyan,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 3.dp)
                        )
                    }

                    Surface(
                        color = if (isRecordingUi) androidx.compose.ui.graphics.Color(0xFFB71C1C).copy(alpha = 0.55f) else HudPanelSurface.copy(alpha = 0.84f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .border(
                                1.dp,
                                if (isRecordingUi) androidx.compose.ui.graphics.Color(0xFFFF5252) else RadarGridLine.copy(alpha = 0.8f),
                                RoundedCornerShape(6.dp)
                            )
                            .clickable {
                                if (!isRecordingUi) {
                                    glSurfaceView.startRecording { err ->
                                        if (err == null) { isRecordingUi = true; toast("Recording the 3D view. Tap again to stop.") }
                                        else toast("Cannot record: $err")
                                    }
                                } else {
                                    isRecordingUi = false
                                    glSurfaceView.stopRecording { loc, err ->
                                        if (loc != null) toast("Saved video: $loc") else if (err != null) toast(err)
                                    }
                                }
                            }
                            .testTag("viewport_record_button")
                    ) {
                        Text(
                            text = if (isRecordingUi) "STOP %d:%02d".format(recSeconds / 60, recSeconds % 60) else "REC",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isRecordingUi) androidx.compose.ui.graphics.Color.White else HudCyan,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 3.dp)
                        )
                    }
                }
                }
            }

            // Bottom-Right Compact 3D Ground Map Layer Toggle (STD / SAT / TOPO)
            if (onSelectMapLayer != null) {
                Surface(
                    color = HudPanelSurface.copy(alpha = 0.88f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .border(1.dp, RadarGridLine, RoundedCornerShape(8.dp))
                        .testTag("viewport_3d_map_layer_bar")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 3.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        val layers = listOf(
                            MapLayerType.STANDARD to "STD",
                            MapLayerType.SATELLITE to "SAT",
                            MapLayerType.TOPOGRAPHICAL to "TOPO"
                        )
                        layers.forEach { (layerOption, shortCode) ->
                            val selected = mapLayer == layerOption
                            val accent = if (layerOption == MapLayerType.SATELLITE) AvionicsGreen else HudCyan
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (selected) accent.copy(alpha = 0.22f) else androidx.compose.ui.graphics.Color.Transparent)
                                    .border(
                                        width = if (selected) 1.dp else 0.dp,
                                        color = if (selected) accent else androidx.compose.ui.graphics.Color.Transparent,
                                        shape = RoundedCornerShape(6.dp)
                                    )
                                    .clickable { onSelectMapLayer(layerOption) }
                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                                    .testTag("viewport_map_layer_${layerOption.id}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = shortCode,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) accent else TextSecondary
                                )
                            }
                        }
                    }
                }
            }
        }

        // Top-Right Compact 3D Camera Controls (Orbit/Pan mode, Zoom +, Zoom -, Reset)
        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(6.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(HudPanelSurface.copy(alpha = 0.88f))
                .border(1.dp, RadarGridLine, RoundedCornerShape(10.dp)),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val isPanMode = playback.gestureMode == ViewportGestureMode.PAN
            if (onToggleFullscreen != null) {
                Box(
                    modifier = Modifier
                        .size(width = 30.dp, height = 30.dp)
                        .clickable { onToggleFullscreen() }
                        .testTag("viewport_fullscreen_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isFullscreen) "EXIT" else "FULL",
                        style = MaterialTheme.typography.labelSmall,
                        color = AmberCaution
                    )
                }
            }
            IconButton(
                onClick = {
                    onToggleGestureMode(
                        if (isPanMode) ViewportGestureMode.ORBIT else ViewportGestureMode.PAN
                    )
                },
                modifier = Modifier
                    .size(30.dp)
                    .testTag("camera_gesture_mode_button")
            ) {
                Icon(
                    imageVector = if (isPanMode) Icons.Default.OpenWith else Icons.AutoMirrored.Filled.RotateRight,
                    contentDescription = if (isPanMode) "Switch to Orbit gesture mode" else "Switch to Pan gesture mode",
                    tint = if (isPanMode) AmberCaution else HudCyan,
                    modifier = Modifier.size(15.dp)
                )
            }
            IconButton(
                onClick = { onPinchZoom(1.22f) },
                modifier = Modifier
                    .size(30.dp)
                    .testTag("camera_zoom_in_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "Zoom in 3D view",
                    tint = TextPrimary,
                    modifier = Modifier.size(15.dp)
                )
            }
            IconButton(
                onClick = { onPinchZoom(0.82f) },
                modifier = Modifier
                    .size(30.dp)
                    .testTag("camera_zoom_out_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Remove,
                    contentDescription = "Zoom out 3D view",
                    tint = TextPrimary,
                    modifier = Modifier.size(15.dp)
                )
            }
            IconButton(
                onClick = onResetCamera,
                modifier = Modifier
                    .size(30.dp)
                    .testTag("camera_reset_button")
            ) {
                Icon(
                    imageVector = Icons.Default.CenterFocusStrong,
                    contentDescription = stringResource(R.string.action_reset_view),
                    tint = HudCyan,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}

@Composable
private fun MiniAttitudeOverlay(
    headingDeg: Double,
    hasRecordedHeading: Boolean,
    pitchDeg: Double,
    rollDeg: Double,
    altitudeFeet: Double,
    speedKnots: Double,
    hasRecordedTas: Boolean,
    verticalSpeedFpm: Double,
    cameraPreset: CameraPreset,
    modifier: Modifier = Modifier
) {
    Surface(
        color = HudPanelSurface.copy(alpha = 0.86f),
        shape = RoundedCornerShape(9.dp),
        modifier = modifier
            .border(1.dp, RadarGridLine, RoundedCornerShape(9.dp))
            .testTag("viewport_3d_telemetry_hud")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Canvas(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(ObsidianBg)
                    .border(1.dp, HudCyan.copy(alpha = 0.7f), CircleShape)
            ) {
                val r = size.minDimension / 2f
                val cx = size.width / 2f
                val cy = size.height / 2f
                val rollRad = Math.toRadians(-rollDeg).toFloat()
                val pitchShift = (pitchDeg / 45.0).toFloat().coerceIn(-0.7f, 0.7f) * r

                val dx = cos(rollRad) * r * 0.85f
                val dy = sin(rollRad) * r * 0.85f
                val hx = cx - sin(rollRad) * pitchShift
                val hy = cy + cos(rollRad) * pitchShift

                // Artificial horizon line
                drawLine(
                    color = HudCyan,
                    start = Offset(hx - dx, hy - dy),
                    end = Offset(hx + dx, hy + dy),
                    strokeWidth = 1.6f
                )
                // Pitch ladder reference ticks (+15 / -15 deg)
                val tickHalf = r * 0.35f
                val tdx = cos(rollRad) * tickHalf
                val tdy = sin(rollRad) * tickHalf
                val pOffset = r * 0.32f
                val upX = hx + sin(rollRad) * pOffset
                val upY = hy - cos(rollRad) * pOffset
                val dnX = hx - sin(rollRad) * pOffset
                val dnY = hy + cos(rollRad) * pOffset
                drawLine(
                    color = HudCyan.copy(alpha = 0.45f),
                    start = Offset(upX - tdx, upY - tdy),
                    end = Offset(upX + tdx, upY + tdy),
                    strokeWidth = 1.0f
                )
                drawLine(
                    color = HudCyan.copy(alpha = 0.45f),
                    start = Offset(dnX - tdx, dnY - tdy),
                    end = Offset(dnX + tdx, dnY + tdy),
                    strokeWidth = 1.0f
                )
                drawCircle(
                    color = AmberCaution,
                    radius = 2.0f,
                    center = Offset(cx, cy)
                )
            }
            Column {
                val hdgTag = if (hasRecordedHeading) "HDG" else "TRK"
                val spdTag = if (hasRecordedTas) (if (com.example.domain.geo.UnitDisplay.metric) "KMH TAS" else "KT TAS") else (if (com.example.domain.geo.UnitDisplay.metric) "KMH GS" else "KT GS")
                Text(
                    text = String.format(Locale.US, "%s %03.0f° • %.0f %s • %s", hdgTag, headingDeg, com.example.domain.geo.UnitDisplay.speedValue(speedKnots), spdTag, cameraPreset.label),
                    style = MaterialTheme.typography.labelSmall,
                    color = HudCyan
                )
                Text(
                    text = String.format(
                        Locale.US,
                        "P%+.0f° R%+.0f° • %s (%s)",
                        pitchDeg,
                        rollDeg,
                        com.example.domain.geo.UnitDisplay.altitudeFt(altitudeFeet),
                        com.example.domain.geo.UnitDisplay.verticalSpeedFpm(verticalSpeedFpm)
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
        }
    }
}

@Composable
private fun MiniGpxOverlay(
    point: GpxTrackPoint,
    cameraPreset: CameraPreset,
    modifier: Modifier = Modifier
) {
    Surface(
        color = HudPanelSurface.copy(alpha = 0.86f),
        shape = RoundedCornerShape(9.dp),
        modifier = modifier
            .border(1.dp, AvionicsGreen.copy(alpha = 0.6f), RoundedCornerShape(9.dp))
            .testTag("viewport_3d_telemetry_hud")
    ) {
        Column(modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)) {
            val cogText = point.calculatedTrackDeg?.let {
                String.format(Locale.US, "COG %03.0f° (CALC)", it)
            } ?: "COG -- (CALC)"
            val spdPart = point.calculatedGroundSpeedKnots?.let {
                " • " + com.example.domain.geo.UnitDisplay.speedKt(it).uppercase()
            } ?: ""
            val demTick = demTickState.intValue
            val eleText = point.elevationMeters?.let {
                val agl = com.example.domain.geo.TerrainElevation.aglMeters(point.latitude, point.longitude, it)
                "MSL ${com.example.domain.geo.UnitDisplay.altitudeM(it)}" + (agl?.let { a -> " • AGL ${com.example.domain.geo.UnitDisplay.altitudeM(a)}" } ?: (if (demTick >= 0) " • AGL N/A" else "")) + spdPart
            } ?: "ELE N/A (MEAS)$spdPart"
            Text(
                text = "$cogText • ${cameraPreset.label}",
                style = MaterialTheme.typography.labelSmall,
                color = AvionicsGreen
            )
            Text(
                text = eleText,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
        }
    }
}


/** Color-scale legend for speed/altitude trails (hidden in TRACK mode). Uses the app's unit setting. */
@Composable
private fun TrailLegend(
    mode: com.example.domain.model.TrailColorMode,
    track: com.example.domain.model.AircraftTrack?,
    gpxTrack: com.example.domain.model.GpxTrack?
) {
    if (mode == com.example.domain.model.TrailColorMode.TRACK) return
    val range = remember(mode, track?.id, track?.samples?.size, gpxTrack) {
        when {
            track != null -> com.example.domain.model.TrailColoring.rangeOf(track, mode)
            gpxTrack != null -> com.example.domain.model.TrailColoring.rangeOf(gpxTrack, mode)
            else -> null
        }
    } ?: return
    val speed = mode == com.example.domain.model.TrailColorMode.SPEED
    fun fmt(v: Float): String =
        if (speed) com.example.domain.geo.UnitDisplay.speedKt(v.toDouble()) else com.example.domain.geo.UnitDisplay.altitudeM(v.toDouble())
    val stops = remember {
        (0..8).map { i ->
            val c = FloatArray(3)
            com.example.domain.model.TrailColoring.ramp(i / 8f, c, 0)
            androidx.compose.ui.graphics.Color(c[0], c[1], c[2])
        }
    }
    Surface(
        color = HudPanelSurface.copy(alpha = 0.82f),
        shape = RoundedCornerShape(6.dp),
        modifier = Modifier
            .border(1.dp, RadarGridLine.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
            .testTag("trail_color_legend")
    ) {
        Column(modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)) {
            Text(
                text = if (speed) "GROUND SPEED" else "ALTITUDE (MSL)",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
            Box(
                modifier = Modifier
                    .size(width = 120.dp, height = 7.dp)
                    .background(androidx.compose.ui.graphics.Brush.horizontalGradient(stops))
            )
            Row(modifier = Modifier.width(120.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(fmt(range.first), style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                Spacer(Modifier.width(8.dp))
                Text(fmt(range.second), style = MaterialTheme.typography.labelSmall, color = TextPrimary)
            }
        }
    }
}


/** Two-aircraft comparison readout: range, bearing, altitude difference, relative speed, closure and closest approach. */
@Composable
private fun CompareReadout(
    recording: com.example.domain.model.FlightRecording?,
    playback: com.example.domain.model.PlaybackUiState,
    selectedTrack: com.example.domain.model.AircraftTrack?
) {
    val targetId = com.example.domain.model.OverlayPrefs.compareAircraftId
    if (recording == null || selectedTrack == null || targetId.isEmpty() || targetId == selectedTrack.id) return
    val target = recording.tracks.firstOrNull { it.id == targetId } ?: return
    val r = com.example.domain.analysis.PairGeometry.at(selectedTrack, target, playback.currentTimeSeconds)
    val U = com.example.domain.geo.UnitDisplay
    Surface(
        color = HudPanelSurface.copy(alpha = 0.86f),
        shape = RoundedCornerShape(6.dp),
        modifier = Modifier
            .border(1.dp, AmberCaution.copy(alpha = 0.8f), RoundedCornerShape(6.dp))
            .testTag("compare_readout")
    ) {
        Column(modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)) {
            Text(
                text = "${selectedTrack.callsign} \u2192 ${target.callsign}",
                style = MaterialTheme.typography.labelSmall,
                color = AmberCaution
            )
            if (r == null) {
                Text("not both active at this time", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            } else {
                val rel = r.bearingRelativeDeg
                val relTxt = (if (rel >= 0) "R " else "L ") + "%03d".format(Math.round(Math.abs(rel)).toInt())
                val dAlt = r.deltaAltMeters
                val closing = r.closureKnots >= 0
                val lines = listOf(
                    "RNG ${U.distanceKm(r.slantKm, 2)}  (GND ${U.distanceKm(r.groundKm, 2)})",
                    "BRG %03d\u00b0  REL %s".format(Math.round(r.bearingTrueDeg).toInt() % 360, relTxt),
                    "ALT DIFF " + (if (dAlt >= 0) "+" else "-") + U.altitudeM(Math.abs(dAlt)),
                    "REL SPD ${U.speedKt(r.relativeSpeedKnots)}",
                    (if (closing) "CLOSING " else "OPENING ") + U.speedKt(Math.abs(r.closureKnots)) +
                        (if (r.timeToCpaSeconds != null && r.cpaKm != null) "  CPA ${Math.round(r.timeToCpaSeconds).toInt()}s ${U.distanceKm(r.cpaKm, 2)}" else "")
                )
                lines.forEach {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                }
            }
        }
    }
}


/** Lines for the recorded-video data panel, for the selected ACMI aircraft or else the loaded GPX aircraft. */
private fun buildRecordingOverlay(
    recording: com.example.domain.model.FlightRecording?,
    selectedTrack: com.example.domain.model.AircraftTrack?,
    gpxPoint: com.example.domain.model.GpxTrackPoint?,
    gpxTrack: com.example.domain.model.GpxTrack?,
    timeSeconds: Double
): List<String> {
    val track = selectedTrack ?: recording?.tracks?.firstOrNull()
    if (recording != null && track != null) {
        val s = com.example.domain.model.TelemetryInterpolator.sampleAt(track, timeSeconds)
            ?: if (timeSeconds <= track.createdAtSeconds) track.samples.firstOrNull() else track.samples.lastOrNull()
        if (s != null) {
            val tas = s.recordedTasKnots
            return com.example.domain.analysis.RecordingOverlayText.build(
                callsign = track.callsign, type = track.aircraftType,
                altitudeMeters = s.altitudeMeters,
                speedKnots = tas ?: s.groundSpeedKnots,
                speedLabel = if (tas != null) "TAS" else "GS",
                headingDeg = s.recordedHeadingDeg ?: s.calculatedTrackDeg ?: s.headingDeg,
                verticalSpeedFpm = s.verticalSpeedFpm,
                lat = s.latitude, lon = s.longitude, timeSeconds = timeSeconds
            )
        }
    }
    if (gpxPoint != null && gpxTrack != null) {
        return com.example.domain.analysis.RecordingOverlayText.build(
            callsign = gpxTrack.name, type = gpxTrack.aircraftType,
            altitudeMeters = gpxPoint.elevationMeters,
            speedKnots = gpxPoint.calculatedGroundSpeedKnots, speedLabel = "GS",
            headingDeg = gpxPoint.calculatedTrackDeg, verticalSpeedFpm = null,
            lat = gpxPoint.latitude, lon = gpxPoint.longitude, timeSeconds = timeSeconds
        )
    }
    return emptyList()
}

/** Sun position at the scene's current time and place, or null when the recording has no absolute time. */
private fun sunForScene(
    recording: com.example.domain.model.FlightRecording?,
    selectedTrack: com.example.domain.model.AircraftTrack?,
    gpxPoint: com.example.domain.model.GpxTrackPoint?,
    timeSeconds: Double
): com.example.domain.analysis.SunPosition? {
    val ref = recording?.referenceTimeEpochMs
    if (recording != null && ref != null) {
        val track = selectedTrack ?: recording.tracks.firstOrNull()
        val s = track?.let { com.example.domain.model.TelemetryInterpolator.sampleAt(it, timeSeconds) }
        val lat = s?.latitude ?: recording.referenceLat
        val lon = s?.longitude ?: recording.referenceLon
        return com.example.domain.analysis.SolarPosition.compute(lat, lon, ref + (timeSeconds * 1000.0).toLong())
    }
    val ms = gpxPoint?.epochMillis
    if (gpxPoint != null && ms != null) {
        return com.example.domain.analysis.SolarPosition.compute(gpxPoint.latitude, gpxPoint.longitude, ms)
    }
    return null
}

/** Bumped when terrain tiles finish loading so HUD text that reads [com.example.domain.geo.TerrainElevation] recomposes. */
internal val demTickState = androidx.compose.runtime.mutableIntStateOf(0)
