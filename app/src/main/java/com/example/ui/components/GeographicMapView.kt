package com.example.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.map.OfflineMapCacheManager
import com.example.domain.model.FlightRecording
import com.example.domain.model.GeoBounds
import com.example.domain.model.GpxRecording
import com.example.domain.model.GpxTrackKind
import com.example.domain.model.GpxTrackPoint
import com.example.domain.model.MapLayerType
import com.example.domain.model.SlippyTileMath
import com.example.domain.model.TelemetryInterpolator
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.AvionicsGreen
import com.example.ui.theme.HudCyan
import com.example.ui.theme.ObsidianBg
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.IRegisterReceiver
import org.osmdroid.tileprovider.MapTileProviderArray
import org.osmdroid.tileprovider.modules.MapTileModuleProviderBase
import org.osmdroid.tileprovider.tilesource.ITileSource
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.util.SimpleRegisterReceiver
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.ScaleBarOverlay
import org.osmdroid.views.overlay.gestures.RotationGestureOverlay
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.cos

@Composable
fun GeographicMapView(
    recording: FlightRecording?,
    gpxRecording: GpxRecording?,
    gpxCurrentPoint: GpxTrackPoint?,
    selectedGpxTrackIndex: Int,
    selectedAircraftId: String,
    currentTimeSeconds: Double,
    layer: MapLayerType,
    isOfflineEffective: Boolean,
    followCursor: Boolean,
    cacheManager: OfflineMapCacheManager,
    fitBoundsNonce: Int,
    zoomInNonce: Int,
    zoomOutNonce: Int,
    resetNorthNonce: Int,
    onViewportChanged: (
        centerLat: Double,
        centerLon: Double,
        zoomLevel: Double,
        bearingDeg: Float,
        metersPerPixel: Double,
        visibleBounds: GeoBounds?
    ) -> Unit,
    onUserPanMap: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnViewportChanged by rememberUpdatedState(onViewportChanged)
    val latestOnUserPanMap by rememberUpdatedState(onUserPanMap)
    val latestFollowCursor by rememberUpdatedState(followCursor)

    val isRobolectric = remember {
        Build.FINGERPRINT.contains("robolectric", ignoreCase = true)
    }

    remember(context) {
        initOsmdroidConfig(context)
    }

    val tileSourceRef = remember(layer) { createTileSource(layer) }
    var lastAppliedLayer by remember { mutableStateOf<MapLayerType?>(null) }
    var lastTrackBoundsKey by remember { mutableStateOf<String?>(null) }

    val localCorridorProvider = remember(context) {
        OfflineCorridorTileModuleProvider(
            context = context,
            cacheManager = cacheManager,
            initialLayer = layer,
            initialOfflineMode = isOfflineEffective
        )
    }

    val mapView = remember(context) {
        val registerReceiver: IRegisterReceiver = SimpleRegisterReceiver(context)
        val initialSource = createTileSource(layer)

        val providerArray = object : MapTileProviderArray(
            initialSource,
            registerReceiver,
            arrayOf(localCorridorProvider)
        ) {
            override fun setTileSource(aTileSource: ITileSource) {
                super.setTileSource(aTileSource)
                val mapped = MapLayerType.entries.firstOrNull {
                    it.tileSourceName == aTileSource.name()
                } ?: MapLayerType.STANDARD
                localCorridorProvider.updateLayer(mapped)
            }
        }

        MapView(context, providerArray).apply {
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isHorizontalMapRepetitionEnabled = true
            isVerticalMapRepetitionEnabled = false
            minZoomLevel = 2.0
            maxZoomLevel = 20.0
            isTilesScaledToDpi = true
            resetScrollableAreaLimitLatitude()
            resetScrollableAreaLimitLongitude()
            setUseDataConnection(!isOfflineEffective)
            controller.setZoom(11.0)

            var touchDownX = 0f
            var touchDownY = 0f
            var disengagingPan = false
            setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        touchDownX = event.x
                        touchDownY = event.y
                        disengagingPan = false
                    }
                    android.view.MotionEvent.ACTION_MOVE -> {
                        val dx = event.x - touchDownX
                        val dy = event.y - touchDownY
                        if (!disengagingPan && (dx * dx + dy * dy) > 576f) {
                            disengagingPan = true
                            if (latestFollowCursor) {
                                latestOnUserPanMap()
                            }
                        }
                    }
                }
                false
            }

            // Two-finger rotation gesture overlay
            val rotationOverlay = RotationGestureOverlay(this).apply {
                isEnabled = true
            }
            overlays.add(rotationOverlay)

            // Native dynamic geographic scale bar
            val scaleBar = ScaleBarOverlay(this).apply {
                setCentred(false)
                setAlignBottom(true)
                setScaleBarOffset(24, 24)
                setTextSize(28f)
                barPaint.color = android.graphics.Color.parseColor("#00E5FF")
                textPaint.color = android.graphics.Color.parseColor("#EEF4FA")
            }
            overlays.add(scaleBar)

            addMapListener(object : MapListener {
                override fun onScroll(event: ScrollEvent?): Boolean {
                    emitViewport(this@apply, latestOnViewportChanged)
                    return false
                }

                override fun onZoom(event: ZoomEvent?): Boolean {
                    emitViewport(this@apply, latestOnViewportChanged)
                    return false
                }
            })
        }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_DESTROY -> mapView.onDetach()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onDetach()
        }
    }

    val elevationBounds = remember(recording?.id, gpxRecording?.id) {
        var minEle = Double.POSITIVE_INFINITY
        var maxEle = Double.NEGATIVE_INFINITY
        var found = false
        recording?.tracks?.forEach { t ->
            t.samples.forEach { s ->
                val alt = s.altitudeMeters
                if (alt.isFinite()) {
                    if (alt < minEle) minEle = alt
                    if (alt > maxEle) maxEle = alt
                    found = true
                }
            }
        }
        gpxRecording?.tracks?.forEach { t ->
            t.points.forEach { p ->
                val ele = p.elevationMeters
                if (ele != null && ele.isFinite()) {
                    if (ele < minEle) minEle = ele
                    if (ele > maxEle) maxEle = ele
                    found = true
                }
            }
        }
        if (found) minEle to maxEle.coerceAtLeast(minEle + 10.0) else 0.0 to 100.0
    }

    val cachedIcons = remember(context) { mutableMapOf<String, Drawable>() }

    val staticGeometry = remember(recording?.id, gpxRecording?.id, selectedGpxTrackIndex, layer, elevationBounds) {
        buildStaticMapGeometry(
            recording = recording,
            gpxRecording = gpxRecording,
            selectedGpxTrackIndex = selectedGpxTrackIndex,
            useElevationPalette = (layer == MapLayerType.ELEVATION),
            minEle = elevationBounds.first,
            maxEle = elevationBounds.second
        )
    }

    var lastFollowViewportEmitNs by remember { mutableStateOf(0L) }
    var lastFollowedTimeSec by remember { mutableStateOf(Double.NaN) }
    var lastFollowedAircraftId by remember { mutableStateOf("") }
    var lastFollowedGpxLatLon by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var wasFollowCursorActive by remember { mutableStateOf(false) }

    // Update tile source and offline data connection mode reactively
    LaunchedEffect(layer, isOfflineEffective) {
        localCorridorProvider.updateState(layer, isOfflineEffective)
        mapView.setUseDataConnection(!isOfflineEffective)
        if (lastAppliedLayer != layer) {
            lastAppliedLayer = layer
            mapView.setTileSource(tileSourceRef)
            mapView.tileProvider.clearTileCache()
            mapView.invalidate()
        } else {
            mapView.invalidate()
        }
        emitViewport(mapView, latestOnViewportChanged)
    }

    // Center / Fit bounds when a new recording is loaded or explicit fit button pressed
    val activeTrackKey = remember(recording?.id, gpxRecording?.id) {
        "${recording?.id.orEmpty()}|${gpxRecording?.id.orEmpty()}"
    }

    LaunchedEffect(activeTrackKey, fitBoundsNonce) {
        val bounds = SlippyTileMath.computeBoundsForTracks(recording, gpxRecording)
        if (bounds != null && (lastTrackBoundsKey != activeTrackKey || fitBoundsNonce > 0)) {
            lastTrackBoundsKey = activeTrackKey
            mapView.resetScrollableAreaLimitLatitude()
            mapView.resetScrollableAreaLimitLongitude()
            val pad = bounds.padded(0.015)
            val bbox = BoundingBox(pad.maxLat, pad.maxLon, pad.minLat, pad.minLon)
            if (mapView.width > 0 && mapView.height > 0 && !isRobolectric) {
                mapView.zoomToBoundingBox(bbox, false, 64)
            } else {
                mapView.controller.setCenter(GeoPoint(bounds.centerLat, bounds.centerLon))
                mapView.controller.setZoom(11.5)
            }
            emitViewport(mapView, latestOnViewportChanged)
        }
    }

    LaunchedEffect(zoomInNonce) {
        if (zoomInNonce > 0) {
            mapView.controller.zoomIn()
            emitViewport(mapView, latestOnViewportChanged)
        }
    }

    LaunchedEffect(zoomOutNonce) {
        if (zoomOutNonce > 0) {
            mapView.controller.zoomOut()
            emitViewport(mapView, latestOnViewportChanged)
        }
    }

    LaunchedEffect(resetNorthNonce) {
        if (resetNorthNonce > 0) {
            mapView.mapOrientation = 0f
            mapView.invalidate()
            emitViewport(mapView, latestOnViewportChanged)
        }
    }

    // Update vector overlays (GPX tracks, routes, waypoints, ACMI paths, playback cursors)
    LaunchedEffect(
        staticGeometry,
        gpxCurrentPoint,
        selectedGpxTrackIndex,
        selectedAircraftId,
        currentTimeSeconds,
        layer,
        followCursor
    ) {
        rebuildMapOverlays(
            context = context,
            mapView = mapView,
            staticGeometry = staticGeometry,
            elevationBounds = elevationBounds,
            cachedIcons = cachedIcons,
            recording = recording,
            gpxRecording = gpxRecording,
            gpxCurrentPoint = gpxCurrentPoint,
            selectedAircraftId = selectedAircraftId,
            currentTimeSeconds = currentTimeSeconds,
            useElevationPalette = (layer == MapLayerType.ELEVATION)
        )

        var recentered = false
        if (followCursor) {
            val gpxLatLon = gpxCurrentPoint?.let { it.latitude to it.longitude }
            val shouldRecenter = !wasFollowCursorActive ||
                currentTimeSeconds != lastFollowedTimeSec ||
                selectedAircraftId != lastFollowedAircraftId ||
                gpxLatLon != lastFollowedGpxLatLon

            if (shouldRecenter) {
                val activeAircraft = recording?.tracks?.firstOrNull { it.id == selectedAircraftId }
                    ?: recording?.tracks?.firstOrNull()
                val acmiSample = activeAircraft?.let {
                    TelemetryInterpolator.sampleAt(it, currentTimeSeconds)
                }
                val focusLatLon = when {
                    acmiSample != null -> acmiSample.latitude to acmiSample.longitude
                    gpxLatLon != null -> gpxLatLon
                    else -> null
                }
                if (focusLatLon != null) {
                    mapView.controller.setCenter(GeoPoint(focusLatLon.first, focusLatLon.second))
                    recentered = true
                    lastFollowedTimeSec = currentTimeSeconds
                    lastFollowedAircraftId = selectedAircraftId
                    lastFollowedGpxLatLon = gpxLatLon
                }
            }
        }
        wasFollowCursorActive = followCursor
        mapView.invalidate()
        val nowNs = System.nanoTime()
        if (recentered && nowNs - lastFollowViewportEmitNs >= 500_000_000L) {
            lastFollowViewportEmitNs = nowNs
            emitViewport(mapView, latestOnViewportChanged)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .testTag("geographic_map_view")
    ) {
        AndroidView(
            factory = { mapView },
            modifier = Modifier.fillMaxSize()
        )
    }
}

private fun initOsmdroidConfig(context: Context) {
    val cfg = Configuration.getInstance()
    cfg.userAgentValue = OfflineMapCacheManager.USER_AGENT
    cfg.tileDownloadThreads = 8
    cfg.tileDownloadMaxQueueSize = 256
    cfg.cacheMapTileCount = 320
    cfg.cacheMapTileOvershoot = 96
    val baseDir = File(context.filesDir, "osmdroid").apply { if (!exists()) mkdirs() }
    val tileCacheDir = File(baseDir, "tiles").apply { if (!exists()) mkdirs() }
    cfg.osmdroidBasePath = baseDir
    cfg.osmdroidTileCache = tileCacheDir
}

private fun createTileSource(layer: MapLayerType): OnlineTileSourceBase {
    return object : OnlineTileSourceBase(
        layer.tileSourceName,
        layer.minZoom,
        maxOf(layer.maxZoom, 20),
        layer.tileSizePx,
        ".png",
        arrayOf("")
    ) {
        override fun getTileURLString(pMapTileIndex: Long): String {
            val z = MapTileIndex.getZoom(pMapTileIndex)
            val x = MapTileIndex.getX(pMapTileIndex)
            val y = MapTileIndex.getY(pMapTileIndex)
            return layer.tileUrl(z, x, y)
        }
    }
}

private fun emitViewport(
    mapView: MapView,
    onViewportChanged: (Double, Double, Double, Float, Double, GeoBounds?) -> Unit
) {
    val center = mapView.mapCenter
    val zoom = mapView.zoomLevelDouble
    val bearing = mapView.mapOrientation
    val box = mapView.boundingBox
    val bounds = if (
        box != null &&
        (box.latNorth != box.latSouth || box.lonEast != box.lonWest)
    ) {
        GeoBounds(
            minLat = box.latSouth.coerceAtLeast(-85.0),
            maxLat = box.latNorth.coerceAtMost(85.0),
            minLon = box.lonWest.coerceAtLeast(-180.0),
            maxLon = box.lonEast.coerceAtMost(180.0)
        )
    } else {
        null
    }
    val metersPerPixel =
        156543.03392 * cos(Math.toRadians(center.latitude)) / Math.pow(2.0, zoom)

    onViewportChanged(
        center.latitude,
        center.longitude,
        zoom,
        bearing,
        metersPerPixel,
        bounds
    )
}

private data class CachedPolylineSpec(
    val points: List<GeoPoint>,
    val colorArgb: Int,
    val strokeWidth: Float,
    val dashPattern: FloatArray?
)

private data class StaticMapGeometry(
    val gpxPolylines: List<CachedPolylineSpec>,
    val acmiFuturePolylines: Map<String, List<GeoPoint>>
)

private fun buildStaticMapGeometry(
    recording: FlightRecording?,
    gpxRecording: GpxRecording?,
    selectedGpxTrackIndex: Int,
    useElevationPalette: Boolean,
    minEle: Double,
    maxEle: Double
): StaticMapGeometry {
    val gpxPolys = ArrayList<CachedPolylineSpec>()
    if (gpxRecording != null && gpxRecording.tracks.isNotEmpty()) {
        val validGpxIdx = selectedGpxTrackIndex.coerceIn(0, gpxRecording.tracks.lastIndex)
        gpxRecording.tracks.forEachIndexed { idx, track ->
            val isSelected = idx == validGpxIdx
            val isRoute = track.kind == GpxTrackKind.ROUTE
            val baseColor = when {
                isRoute -> HudCyan.toArgb()
                isSelected -> AvionicsGreen.toArgb()
                else -> android.graphics.Color.argb(180, 128, 224, 176)
            }
            val dash = when {
                isRoute -> floatArrayOf(22f, 12f)
                !isSelected -> floatArrayOf(12f, 10f)
                else -> null
            }
            val strokeW = if (isSelected) 9f else 5f

            val segments = track.points.groupBy { it.segmentIndex }.values
            for (segmentPoints in segments) {
                if (segmentPoints.size < 2) continue

                if (useElevationPalette && track.hasElevation) {
                    val step = ((segmentPoints.size - 1) / 140 + 1).coerceAtLeast(1)
                    var i = 0
                    while (i < segmentPoints.lastIndex) {
                        val nextIdx = (i + step).coerceAtMost(segmentPoints.lastIndex)
                        val p0 = segmentPoints[i]
                        val p1 = segmentPoints[nextIdx]
                        val ele0 = p0.elevationMeters
                        val ele1 = p1.elevationMeters
                        val segColor = if (ele0 != null && ele1 != null) {
                            SlippyTileMath.elevationToColorArgb((ele0 + ele1) * 0.5, minEle, maxEle)
                        } else {
                            baseColor
                        }
                        gpxPolys.add(
                            CachedPolylineSpec(
                                points = listOf(
                                    GeoPoint(p0.latitude, p0.longitude),
                                    GeoPoint(p1.latitude, p1.longitude)
                                ),
                                colorArgb = segColor,
                                strokeWidth = strokeW,
                                dashPattern = if (isRoute) floatArrayOf(22f, 12f) else null
                            )
                        )
                        i = nextIdx
                    }
                } else {
                    val stride = ((segmentPoints.size - 1) / 450 + 1).coerceAtLeast(1)
                    val pts = ArrayList<GeoPoint>((segmentPoints.size / stride) + 2)
                    for (i in segmentPoints.indices) {
                        if (stride == 1 || i == 0 || i == segmentPoints.lastIndex || i % stride == 0) {
                            val pt = segmentPoints[i]
                            pts.add(GeoPoint(pt.latitude, pt.longitude))
                        }
                    }
                    gpxPolys.add(
                        CachedPolylineSpec(
                            points = pts,
                            colorArgb = baseColor,
                            strokeWidth = strokeW,
                            dashPattern = dash
                        )
                    )
                }
            }
        }
    }

    val acmiFuture = HashMap<String, List<GeoPoint>>()
    recording?.tracks?.forEach { track ->
        val samples = track.samples
        if (samples.size >= 2) {
            val stride = ((samples.size - 1) / 300 + 1).coerceAtLeast(1)
            val pts = ArrayList<GeoPoint>((samples.size / stride) + 2)
            for (i in samples.indices) {
                if (stride == 1 || i == 0 || i == samples.lastIndex || i % stride == 0) {
                    val s = samples[i]
                    pts.add(GeoPoint(s.latitude, s.longitude))
                }
            }
            acmiFuture[track.id] = pts
        }
    }

    return StaticMapGeometry(
        gpxPolylines = gpxPolys,
        acmiFuturePolylines = acmiFuture
    )
}

private fun findLastIndexAtOrBefore(
    samples: List<com.example.domain.model.TelemetrySample>,
    timeSeconds: Double
): Int {
    var lo = 0
    var hi = samples.lastIndex
    var ans = -1
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        if (samples[mid].timestampSeconds <= timeSeconds) {
            ans = mid
            lo = mid + 1
        } else {
            hi = mid - 1
        }
    }
    return ans
}

private fun rebuildMapOverlays(
    context: Context,
    mapView: MapView,
    staticGeometry: StaticMapGeometry,
    elevationBounds: Pair<Double, Double>,
    cachedIcons: MutableMap<String, Drawable>,
    recording: FlightRecording?,
    gpxRecording: GpxRecording?,
    gpxCurrentPoint: GpxTrackPoint?,
    selectedAircraftId: String,
    currentTimeSeconds: Double,
    useElevationPalette: Boolean
) {
    // Preserve static system overlays (RotationGestureOverlay & ScaleBarOverlay)
    val retained = mapView.overlays.filter {
        it is RotationGestureOverlay || it is ScaleBarOverlay
    }
    mapView.overlays.clear()
    mapView.overlays.addAll(retained)

    val minEle = elevationBounds.first
    val maxEle = elevationBounds.second

    // 1. Render cached GPX Tracks & Routes
    for (spec in staticGeometry.gpxPolylines) {
        val poly = Polyline(mapView).apply {
            setPoints(spec.points)
            outlinePaint.color = spec.colorArgb
            outlinePaint.strokeWidth = spec.strokeWidth
            if (spec.dashPattern != null) {
                outlinePaint.pathEffect = DashPathEffect(spec.dashPattern, 0f)
            }
        }
        mapView.overlays.add(poly)
    }

    // 2. Render Standalone GPX Waypoints (<wpt>)
    if (gpxRecording != null && gpxRecording.waypoints.isNotEmpty()) {
        val wptIcon = cachedIcons.getOrPut("diamond_${AmberCaution.toArgb()}_26") {
            createDiamondDrawable(context, AmberCaution.toArgb(), 26)
        }
        gpxRecording.waypoints.forEach { wpt ->
            val eleDesc = wpt.elevationMeters?.let {
                String.format(Locale.US, " • %.0f m", it)
            } ?: " • No elevation"
            val marker = Marker(mapView).apply {
                position = GeoPoint(wpt.latitude, wpt.longitude)
                title = wpt.name
                snippet = "${formatLatLonCompact(wpt.latitude, wpt.longitude)}$eleDesc"
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                icon = wptIcon
            }
            mapView.overlays.add(marker)
        }
    }

    // 3. Render ACMI Multi-Aircraft Paths & Synchronized Cursors (respecting creation/removal bounds)
    recording?.tracks?.forEach { track ->
        val isSelectedAircraft = track.id == selectedAircraftId
        val coalitionArgb = track.colorRole.color.toArgb()

        // Future / full reference path (pre-decimated & dashed)
        val futurePts = staticGeometry.acmiFuturePolylines[track.id]
        if (futurePts != null && futurePts.size >= 2) {
            val futurePoly = Polyline(mapView).apply {
                setPoints(futurePts)
                outlinePaint.color = android.graphics.Color.argb(
                    if (isSelectedAircraft) 115 else 75,
                    android.graphics.Color.red(coalitionArgb),
                    android.graphics.Color.green(coalitionArgb),
                    android.graphics.Color.blue(coalitionArgb)
                )
                outlinePaint.strokeWidth = if (isSelectedAircraft) 4.5f else 3f
                outlinePaint.pathEffect = DashPathEffect(floatArrayOf(14f, 12f), 0f)
            }
            mapView.overlays.add(futurePoly)
        }

        // Solid flown trail up to currentTimeSeconds (binary-searched & strided in O(log N + 300))
        val liveSample = TelemetryInterpolator.sampleAt(track, currentTimeSeconds)
        if (liveSample != null) {
            val cutoffIdx = findLastIndexAtOrBefore(track.samples, currentTimeSeconds)
            if (cutoffIdx >= 0) {
                if (useElevationPalette) {
                    val step = (cutoffIdx.coerceAtLeast(1) / 140 + 1).coerceAtLeast(1)
                    var i = 0
                    while (i < cutoffIdx) {
                        val nextIdx = (i + step).coerceAtMost(cutoffIdx)
                        val s0 = track.samples[i]
                        val s1 = track.samples[nextIdx]
                        val avgAlt = (s0.altitudeMeters + s1.altitudeMeters) * 0.5
                        val poly = Polyline(mapView).apply {
                            setPoints(
                                listOf(
                                    GeoPoint(s0.latitude, s0.longitude),
                                    GeoPoint(s1.latitude, s1.longitude)
                                )
                            )
                            outlinePaint.color = SlippyTileMath.elevationToColorArgb(avgAlt, minEle, maxEle)
                            outlinePaint.strokeWidth = if (isSelectedAircraft) 9f else 5.5f
                        }
                        mapView.overlays.add(poly)
                        i = nextIdx
                    }
                    val lastRecorded = track.samples[cutoffIdx]
                    if (lastRecorded.timestampSeconds != liveSample.timestampSeconds) {
                        val avgAlt = (lastRecorded.altitudeMeters + liveSample.altitudeMeters) * 0.5
                        val tipPoly = Polyline(mapView).apply {
                            setPoints(
                                listOf(
                                    GeoPoint(lastRecorded.latitude, lastRecorded.longitude),
                                    GeoPoint(liveSample.latitude, liveSample.longitude)
                                )
                            )
                            outlinePaint.color = SlippyTileMath.elevationToColorArgb(avgAlt, minEle, maxEle)
                            outlinePaint.strokeWidth = if (isSelectedAircraft) 9f else 5.5f
                        }
                        mapView.overlays.add(tipPoly)
                    }
                } else {
                    val stride = (cutoffIdx / 300 + 1).coerceAtLeast(1)
                    val pts = ArrayList<GeoPoint>((cutoffIdx / stride) + 3)
                    for (i in 0..cutoffIdx) {
                        if (stride == 1 || i == 0 || i == cutoffIdx || i % stride == 0) {
                            val s = track.samples[i]
                            pts.add(GeoPoint(s.latitude, s.longitude))
                        }
                    }
                    if (track.samples[cutoffIdx].timestampSeconds != liveSample.timestampSeconds) {
                        pts.add(GeoPoint(liveSample.latitude, liveSample.longitude))
                    }
                    if (pts.size >= 2) {
                        val pastPoly = Polyline(mapView).apply {
                            setPoints(pts)
                            outlinePaint.color = coalitionArgb
                            outlinePaint.strokeWidth = if (isSelectedAircraft) 9f else 5.5f
                        }
                        mapView.overlays.add(pastPoly)
                    }
                }
            }

            val iconSize = if (isSelectedAircraft) 42 else 32
            val aircraftIcon = cachedIcons.getOrPut("ac_${coalitionArgb}_$iconSize") {
                createAircraftArrowDrawable(
                    context = context,
                    colorArgb = coalitionArgb,
                    sizePx = iconSize
                )
            }
            val aircraftMarker = Marker(mapView).apply {
                position = GeoPoint(liveSample.latitude, liveSample.longitude)
                title = track.callsign
                snippet = String.format(
                    Locale.US,
                    "%s MSL • %s • HDG %03d°",
                    com.example.domain.geo.UnitDisplay.altitudeFt(liveSample.altitudeFeet),
                    com.example.domain.geo.UnitDisplay.speedKt(liveSample.tasKnots),
                    ((liveSample.headingDeg.toInt() % 360) + 360) % 360
                )
                rotation = -liveSample.headingDeg.toFloat()
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                icon = aircraftIcon
            }
            mapView.overlays.add(aircraftMarker)
        }
    }

    // 4. GPX Synchronized Moving Cursor
    gpxCurrentPoint?.let { gp ->
        val eleText = gp.elevationMeters?.let {
            com.example.domain.geo.UnitDisplay.altitudeM(it)
        } ?: "No recorded elevation"
        val cursorIcon = cachedIcons.getOrPut("diamond_${AvionicsGreen.toArgb()}_34") {
            createDiamondDrawable(context, AvionicsGreen.toArgb(), 34)
        }
        val cursorMarker = Marker(mapView).apply {
            position = GeoPoint(gp.latitude, gp.longitude)
            title = "GPS Position"
            snippet = "${formatLatLonCompact(gp.latitude, gp.longitude)} • $eleText"
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            icon = cursorIcon
        }
        mapView.overlays.add(cursorMarker)
    }
}

private fun createDiamondDrawable(
    context: Context,
    colorArgb: Int,
    sizePx: Int
): Drawable {
    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val half = sizePx / 2f
    val r = half - 3f
    val path = Path().apply {
        moveTo(half, half - r)
        lineTo(half + r, half)
        lineTo(half, half + r)
        lineTo(half - r, half)
        close()
    }
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = colorArgb
    }
    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = android.graphics.Color.parseColor("#080D14")
    }
    canvas.drawPath(path, fill)
    canvas.drawPath(path, stroke)
    return BitmapDrawable(context.resources, bmp)
}

private fun createAircraftArrowDrawable(
    context: Context,
    colorArgb: Int,
    sizePx: Int
): Drawable {
    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val cx = sizePx / 2f
    val pad = 4f
    val path = Path().apply {
        moveTo(cx, pad)
        lineTo(sizePx - pad, sizePx - pad)
        lineTo(cx, sizePx * 0.72f)
        lineTo(pad, sizePx - pad)
        close()
    }
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = colorArgb
    }
    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = android.graphics.Color.parseColor("#080D14")
    }
    canvas.drawPath(path, fill)
    canvas.drawPath(path, stroke)
    return BitmapDrawable(context.resources, bmp)
}

/**
 * Custom osmdroid tile loader module that serves cached PNG/JPEG tiles stored by
 * [OfflineMapCacheManager] directly from private internal storage, and downloads + caches
 * online tiles over HTTPS with fallback providers when online mode is active.
 */
private class OfflineCorridorTileModuleProvider(
    private val context: Context,
    private val cacheManager: OfflineMapCacheManager,
    initialLayer: MapLayerType,
    initialOfflineMode: Boolean
) : MapTileModuleProviderBase(8, 256) {

    private val activeLayerRef = AtomicReference(initialLayer)
    private val offlineModeRef = AtomicBoolean(initialOfflineMode)
    private val isRobolectricHost = Build.FINGERPRINT.contains("robolectric", ignoreCase = true)

    fun updateLayer(layer: MapLayerType) {
        activeLayerRef.set(layer)
    }

    fun updateState(layer: MapLayerType, isOfflineEffective: Boolean) {
        activeLayerRef.set(layer)
        offlineModeRef.set(isOfflineEffective)
    }

    override fun getUsesDataConnection(): Boolean = false

    override fun getName(): String = "FlightScopeOfflineCorridorProvider"

    override fun getThreadGroupName(): String = "flightscope_offline_tiles"

    override fun getMinimumZoomLevel(): Int = 0

    override fun getMaximumZoomLevel(): Int = 20

    override fun setTileSource(tileSource: ITileSource?) {
        if (tileSource == null) return
        val mapped = MapLayerType.entries.firstOrNull { it.tileSourceName == tileSource.name() }
        if (mapped != null) {
            activeLayerRef.set(mapped)
        }
    }

    override fun getTileLoader(): TileLoader = object : TileLoader() {
        override fun loadTile(pMapTileIndex: Long): Drawable? {
            val z = MapTileIndex.getZoom(pMapTileIndex)
            val x = MapTileIndex.getX(pMapTileIndex)
            val y = MapTileIndex.getY(pMapTileIndex)
            val allowNet = !offlineModeRef.get() && !isRobolectricHost
            val bytes = cacheManager.getOrFetchTileBytes(
                layer = activeLayerRef.get(),
                z = z,
                x = x,
                y = y,
                allowNetwork = allowNet
            ) ?: return null
            val bmp = runCatching {
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }.getOrNull() ?: return null
            return BitmapDrawable(context.resources, bmp)
        }
    }
}
