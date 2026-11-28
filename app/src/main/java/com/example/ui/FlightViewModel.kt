package com.example.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.map.OfflineMapCacheManager
import com.example.data.repository.FlightRepository
import com.example.data.repository.LocalFlightRepository
import com.example.data.repository.ParsingErrorEntry
import com.example.domain.analysis.AnalysisSeriesType
import com.example.domain.analysis.ComparisonSourceRef
import com.example.domain.analysis.FlightAnalysisBundle
import com.example.domain.analysis.FlightAnalysisEngine
import com.example.domain.analysis.FlightComparisonReport
import com.example.domain.model.AcmiGpxAssociation
import com.example.domain.model.AircraftShape
import com.example.engine.convert.TrackExporter
import com.example.engine.render3d.RendererDiagnosticsSnapshot
import com.example.domain.model.AircraftTrack
import com.example.domain.model.CameraPreset
import com.example.domain.model.CompatibilityStatus
import com.example.domain.model.FlightRecording
import com.example.domain.model.GeoBounds
import com.example.domain.model.GpxCompatibilityAnalyzer
import com.example.domain.model.GpxCompatibilityReport
import com.example.domain.model.GpxInterpolator
import com.example.domain.model.GpxRecording
import com.example.domain.model.GpxTrack
import com.example.domain.model.GpxTrackPoint
import com.example.domain.model.GroundCalibrationMode
import com.example.domain.model.MapDownloadState
import com.example.domain.model.MapLayerType
import com.example.domain.model.MapViewportStatus
import com.example.domain.model.OfflineMapRegion
import com.example.domain.model.PlaybackUiState
import com.example.domain.model.SlippyTileMath
import com.example.domain.model.TelemetryInterpolator
import com.example.domain.model.TelemetrySample
import com.example.domain.model.ViewportGestureMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.sin

enum class ExportFormat(val label: String, val extension: String, val mimeType: String) {
    CSV("CSV (spreadsheet)", "csv", "text/csv"),
    GPX("GPX (GPS track)", "gpx", "application/gpx+xml")
}

/** A user request to save a library recording as a file. [isGpxSource] picks the library list. */
data class ExportRequest(
    val recordingId: String,
    val isGpxSource: Boolean,
    val format: ExportFormat
)

sealed interface LibraryStatusMessage {
    data class Success(val text: String) : LibraryStatusMessage
    data class Error(val text: String) : LibraryStatusMessage
}

data class FlightScopeUiState(
    val isLoading: Boolean = true,
    val flights: List<FlightRecording> = emptyList(),
    val activeFlight: FlightRecording? = null,
    val gpxRecordings: List<GpxRecording> = emptyList(),
    val activeStandaloneGpx: GpxRecording? = null,
    val selectedGpxTrackIndex: Int = 0,
    val associations: Map<String, AcmiGpxAssociation> = emptyMap(),
    val playback: PlaybackUiState = PlaybackUiState(),
    val statusMessage: LibraryStatusMessage? = null,
    val analysisAircraftFilterId: String? = null,
    val selectedMapLayer: MapLayerType = MapLayerType.STANDARD,
    val mapFollowCursor: Boolean = true,
    val mapForceOfflineMode: Boolean = false,
    val mapViewportStatus: MapViewportStatus = MapViewportStatus(),
    val offlineMapRegions: List<OfflineMapRegion> = emptyList(),
    val mapDownloadState: MapDownloadState = MapDownloadState.Idle,
    val analysisBundle: FlightAnalysisBundle? = null,
    val selectedAnalysisSeriesType: AnalysisSeriesType = AnalysisSeriesType.ALTITUDE_VS_TIME,
    val customChartChannels: List<com.example.domain.analysis.ChartChannel> = listOf(com.example.domain.analysis.ChartChannel.ALTITUDE),
    val measureIndexA: Int? = null,
    val measureIndexB: Int? = null,
    val customChartXAxis: com.example.domain.analysis.ChartXAxis = com.example.domain.analysis.ChartXAxis.TIME,
    val chartZoomFactor: Float = 1.0f,
    val chartPanFraction: Float = 0.0f,
    val comparisonRefA: ComparisonSourceRef? = null,
    val comparisonRefB: ComparisonSourceRef? = null,
    val comparisonReport: FlightComparisonReport? = null,
    val isComputingAnalysis: Boolean = false,
    val parsingErrors: List<ParsingErrorEntry> = emptyList(),
    val rendererDiagnostics: RendererDiagnosticsSnapshot = RendererDiagnosticsSnapshot()
) {
    val availableComparisonSources: List<ComparisonSourceRef>
        get() = buildList {
            flights.forEach { f ->
                add(
                    ComparisonSourceRef.AcmiRef(
                        recordingId = f.id,
                        displayTitle = "${f.title} (${f.fileName})",
                        trackCount = f.tracks.size
                    )
                )
            }
            gpxRecordings.forEach { g ->
                g.tracks.forEachIndexed { idx, trk ->
                    val label = if (g.tracks.size > 1) "${g.title} — ${trk.name}" else g.title
                    add(
                        ComparisonSourceRef.GpxRef(
                            gpxId = g.id,
                            trackIndex = idx,
                            displayTitle = "$label (${g.fileName})"
                        )
                    )
                }
            }
        }
    val selectedAircraft: AircraftTrack?
        get() = activeFlight?.tracks?.firstOrNull { it.id == playback.selectedAircraftId }
            ?: activeFlight?.tracks?.firstOrNull()

    val currentTelemetry: TelemetrySample?
        get() = selectedAircraft?.let {
            TelemetryInterpolator.sampleAt(it, playback.currentTimeSeconds)
        }

    val activeAssociation: AcmiGpxAssociation?
        get() = activeFlight?.let { associations[it.id] }

    val associatedGpx: GpxRecording?
        get() {
            val assoc = activeAssociation ?: return null
            return gpxRecordings.firstOrNull { it.id == assoc.gpxRecordingId }
        }

    val activeTargetGpx: GpxRecording?
        get() = if (activeFlight != null) associatedGpx else activeStandaloneGpx

    val activeGpxTrack: GpxTrack?
        get() = activeTargetGpx?.selectedTrack(selectedGpxTrackIndex)

    val compatibilityReport: GpxCompatibilityReport?
        get() {
            val flight = activeFlight ?: return null
            val gpx = associatedGpx ?: return null
            return GpxCompatibilityAnalyzer.evaluate(flight, gpx, selectedGpxTrackIndex)
        }

    val canOverlayGpxInScene: Boolean
        get() {
            if (activeFlight == null) return activeStandaloneGpx != null
            val report = compatibilityReport ?: return false
            return report.status != CompatibilityStatus.INCOMPATIBLE_COORDS
        }

    val displayedGpx: GpxRecording?
        get() = if (activeFlight != null) {
            if (canOverlayGpxInScene) associatedGpx else null
        } else {
            activeStandaloneGpx
        }

    val displayedGpxTrack: GpxTrack?
        get() = displayedGpx?.selectedTrack(selectedGpxTrackIndex)

    val currentGpxPoint: GpxTrackPoint?
        get() {
            val gpxTrack = displayedGpxTrack ?: return null
            if (activeFlight == null) {
                return GpxInterpolator.sampleAtRelativeTime(gpxTrack, playback.currentTimeSeconds)
            }
            val assoc = activeAssociation ?: return null
            val report = compatibilityReport ?: return null
            if (report.status == CompatibilityStatus.INCOMPATIBLE_COORDS) return null

            return if (assoc.syncByTimestamp) {
                if (report.status == CompatibilityStatus.SYNC_COMPATIBLE && activeFlight.referenceTimeEpochMs != null) {
                    val targetEpoch = activeFlight.referenceTimeEpochMs + (playback.currentTimeSeconds * 1000.0).toLong()
                    GpxInterpolator.sampleAtEpochMillis(gpxTrack, targetEpoch)
                } else {
                    null
                }
            } else {
                GpxInterpolator.sampleAtRelativeTime(gpxTrack, playback.currentTimeSeconds)
            }
        }

    val activeDurationSeconds: Double
        get() = activeFlight?.durationSeconds
            ?: activeStandaloneGpx?.selectedTrack(selectedGpxTrackIndex)?.durationSeconds
            ?: if (activeStandaloneGpx != null) 1.0 else 0.0

    val hasActiveRecording: Boolean
        get() = activeFlight != null || activeStandaloneGpx != null
}

class FlightViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: FlightRepository = LocalFlightRepository(application)
    val mapCacheManager: OfflineMapCacheManager = OfflineMapCacheManager(application)
    private val customizationPrefs = application.getSharedPreferences(
        "aircraft_customizations_prefs",
        Context.MODE_PRIVATE
    )

    private val _uiState = MutableStateFlow(FlightScopeUiState())
    val uiState: StateFlow<FlightScopeUiState> = _uiState.asStateFlow()

    private var refreshJob: Job? = null
    private var playbackJob: Job? = null
    private var tileAvailabilityJob: Job? = null
    private var downloadJob: Job? = null
    private var analysisJob: Job? = null
    private var comparisonJob: Job? = null
    private var lastReportedBounds: GeoBounds? = null

    init {
        refreshAll()
    }

    fun refreshAll(
        selectFlightId: String? = null,
        selectStandaloneGpxId: String? = null
    ) {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val flightsDeferred = async { repository.loadAllFlights() }
            val gpxDeferred = async { repository.loadAllGpx() }
            val assocDeferred = async { repository.loadAssociations() }
            val regionsDeferred = async { mapCacheManager.loadRegions() }

            val loadedFlights = flightsDeferred.await().map { applyAircraftCustomizations(it) }
            val loadedGpx = gpxDeferred.await().map { applyGpxCustomizations(it) }
            val loadedAssoc = assocDeferred.await()
            val loadedRegions = regionsDeferred.await()
            val drainedErrors = repository.drainRecentParsingErrors()
            val online = mapCacheManager.isDeviceOnline()

            _uiState.update { current ->
                val targetFlight = when {
                    selectStandaloneGpxId != null -> null
                    selectFlightId != null -> loadedFlights.firstOrNull { it.id == selectFlightId }
                    current.activeFlight != null -> loadedFlights.firstOrNull { it.id == current.activeFlight.id }
                    current.activeStandaloneGpx != null -> null
                    else -> loadedFlights.firstOrNull()
                }

                val targetStandaloneGpx = when {
                    targetFlight != null -> null
                    selectStandaloneGpxId != null -> loadedGpx.firstOrNull { it.id == selectStandaloneGpxId }
                    current.activeStandaloneGpx != null -> loadedGpx.firstOrNull { it.id == current.activeStandaloneGpx.id }
                    else -> loadedGpx.firstOrNull()
                }

                val sameTarget = (targetFlight != null && targetFlight.id == current.activeFlight?.id) ||
                    (targetFlight == null && targetStandaloneGpx != null && targetStandaloneGpx.id == current.activeStandaloneGpx?.id)

                val targetAssoc = targetFlight?.let { loadedAssoc[it.id] }
                val activeTargetGpx = if (targetFlight != null) {
                    targetAssoc?.let { a -> loadedGpx.firstOrNull { it.id == a.gpxRecordingId } }
                } else {
                    targetStandaloneGpx
                }
                val validTrackIdx = if (sameTarget && activeTargetGpx != null && activeTargetGpx.tracks.isNotEmpty()) {
                    current.selectedGpxTrackIndex.coerceIn(0, activeTargetGpx.tracks.lastIndex)
                } else {
                    0
                }

                val defaultAircraftId = targetFlight?.tracks?.firstOrNull()?.id.orEmpty()
                val keepAircraft = targetFlight?.tracks?.any { it.id == current.playback.selectedAircraftId } == true
                val newDuration = targetFlight?.durationSeconds
                    ?: targetStandaloneGpx?.selectedTrack(validTrackIdx)?.durationSeconds
                    ?: if (targetStandaloneGpx != null) 1.0 else 0.0

                val clampedTime = if (sameTarget) {
                    current.playback.currentTimeSeconds.coerceIn(0.0, newDuration.coerceAtLeast(0.0))
                } else {
                    0.0
                }

                val hasTarget = targetFlight != null || targetStandaloneGpx != null
                current.copy(
                    isLoading = false,
                    flights = loadedFlights,
                    activeFlight = targetFlight,
                    gpxRecordings = loadedGpx,
                    activeStandaloneGpx = targetStandaloneGpx,
                    selectedGpxTrackIndex = validTrackIdx,
                    associations = loadedAssoc,
                    playback = current.playback.copy(
                        isPlaying = if (!hasTarget) false else current.playback.isPlaying,
                        selectedAircraftId = if (keepAircraft) current.playback.selectedAircraftId else defaultAircraftId,
                        currentTimeSeconds = clampedTime
                    ),
                    analysisAircraftFilterId = defaultAircraftId.ifBlank { null },
                    offlineMapRegions = loadedRegions,
                    mapViewportStatus = current.mapViewportStatus.copy(
                        isNetworkOnline = online,
                        forceOfflineMode = current.mapForceOfflineMode
                    ),
                    parsingErrors = if (drainedErrors.isEmpty()) {
                        current.parsingErrors
                    } else {
                        (current.parsingErrors + drainedErrors).distinctBy {
                            "${it.fileName}|${it.sourceKind}|${it.message}"
                        }.takeLast(30)
                    }
                )
            }
            recomputeTileAvailability()
            recomputeAnalysisAsync()
            recomputeComparisonAsync()
        }
    }

    fun selectFlight(flightId: String) {
        pausePlayback()
        val flight = _uiState.value.flights.firstOrNull { it.id == flightId } ?: return
        val leadId = flight.tracks.firstOrNull()?.id.orEmpty()
        _uiState.update { state ->
            state.copy(
                activeFlight = flight,
                activeStandaloneGpx = null,
                selectedGpxTrackIndex = 0,
                analysisAircraftFilterId = leadId.ifBlank { null },
                playback = state.playback.copy(
                    isPlaying = false,
                    currentTimeSeconds = 0.0,
                    selectedAircraftId = leadId
                )
            )
        }
        recomputeAnalysisAsync()
    }

    fun selectStandaloneGpx(gpxId: String) {
        pausePlayback()
        val gpx = _uiState.value.gpxRecordings.firstOrNull { it.id == gpxId } ?: return
        _uiState.update { state ->
            state.copy(
                activeFlight = null,
                activeStandaloneGpx = gpx,
                selectedGpxTrackIndex = 0,
                analysisAircraftFilterId = null,
                playback = state.playback.copy(
                    isPlaying = false,
                    currentTimeSeconds = 0.0,
                    selectedAircraftId = ""
                )
            )
        }
        recomputeAnalysisAsync()
    }

    fun selectGpxTrack(index: Int) {
        _uiState.update { state ->
            val gpx = state.activeTargetGpx ?: return@update state
            if (gpx.tracks.isEmpty()) return@update state
            val clampedIdx = index.coerceIn(0, gpx.tracks.lastIndex)
            if (state.activeFlight == null) {
                val trackDur = gpx.tracks[clampedIdx].durationSeconds.coerceAtLeast(1.0)
                state.copy(
                    selectedGpxTrackIndex = clampedIdx,
                    playback = state.playback.copy(
                        currentTimeSeconds = state.playback.currentTimeSeconds.coerceIn(0.0, trackDur)
                    )
                )
            } else {
                state.copy(selectedGpxTrackIndex = clampedIdx)
            }
        }
        recomputeAnalysisAsync()
    }

    fun selectAircraft(aircraftId: String) {
        _uiState.update {
            it.copy(
                playback = it.playback.copy(selectedAircraftId = aircraftId),
                analysisAircraftFilterId = aircraftId
            )
        }
        recomputeAnalysisAsync()
    }

    fun setAnalysisFilter(aircraftId: String?) {
        _uiState.update { it.copy(analysisAircraftFilterId = aircraftId) }
        recomputeAnalysisAsync()
    }

    fun togglePlayPause() {
        val current = _uiState.value
        if (!current.hasActiveRecording) return
        if (current.playback.isPlaying) {
            pausePlayback()
        } else {
            startPlayback()
        }
    }

    private fun startPlayback() {
        val stateNow = _uiState.value
        if (!stateNow.hasActiveRecording) return
        val duration = stateNow.activeDurationSeconds.coerceAtLeast(1.0)
        playbackJob?.cancel()
        if (stateNow.playback.currentTimeSeconds >= duration - 0.1) {
            _uiState.update { it.copy(playback = it.playback.copy(currentTimeSeconds = 0.0)) }
        }
        _uiState.update { it.copy(playback = it.playback.copy(isPlaying = true)) }

        playbackJob = viewModelScope.launch {
            var lastTickNs = System.nanoTime()
            while (isActive) {
                delay(33L)
                val nowNs = System.nanoTime()
                val dtSec = ((nowNs - lastTickNs) / 1_000_000_000.0).coerceIn(0.005, 0.1)
                lastTickNs = nowNs

                var shouldStop = false
                _uiState.update { state ->
                    if (!state.hasActiveRecording) return@update state
                    val activeDur = state.activeDurationSeconds.coerceAtLeast(1.0)
                    val nextTime = state.playback.currentTimeSeconds + dtSec * state.playback.speedMultiplier
                    if (nextTime >= activeDur) {
                        shouldStop = true
                        state.copy(
                            playback = state.playback.copy(
                                isPlaying = false,
                                currentTimeSeconds = activeDur
                            )
                        )
                    } else {
                        state.copy(
                            playback = state.playback.copy(currentTimeSeconds = nextTime)
                        )
                    }
                }
                if (shouldStop) break
            }
        }
    }

    fun pausePlayback() {
        playbackJob?.cancel()
        playbackJob = null
        _uiState.update { it.copy(playback = it.playback.copy(isPlaying = false)) }
    }

    fun seekTo(timeSeconds: Double) {
        val duration = _uiState.value.activeDurationSeconds
        _uiState.update {
            it.copy(
                playback = it.playback.copy(
                    currentTimeSeconds = timeSeconds.coerceIn(0.0, duration)
                )
            )
        }
    }

    fun rewindBy(seconds: Double) {
        seekTo(_uiState.value.playback.currentTimeSeconds - seconds)
    }

    fun forwardBy(seconds: Double) {
        seekTo(_uiState.value.playback.currentTimeSeconds + seconds)
    }

    fun setPlaybackSpeed(multiplier: Float) {
        _uiState.update {
            it.copy(playback = it.playback.copy(speedMultiplier = multiplier))
        }
    }

    fun selectCameraPreset(preset: CameraPreset) {
        _uiState.update {
            it.copy(
                playback = it.playback.copy(
                    cameraPreset = preset,
                    cameraYawDeg = preset.defaultYaw,
                    cameraPitchDeg = preset.defaultPitch,
                    cameraZoom = when (preset) {
                        CameraPreset.CHASE -> 6.2f
                        CameraPreset.FOLLOW -> 4.5f
                        CameraPreset.FREE -> 3.0f
                        CameraPreset.TOP -> 3.2f
                        else -> 2.8f
                    },
                    cameraPanEastKm = 0f,
                    cameraPanNorthKm = 0f,
                    cameraFreeAltKm = 1.8f
                )
            )
        }
    }

    fun setGestureMode(mode: ViewportGestureMode) {
        _uiState.update {
            it.copy(playback = it.playback.copy(gestureMode = mode))
        }
    }

    fun adjustCameraOrbit(deltaYaw: Float, deltaPitch: Float) {
        _uiState.update { state ->
            val pb = state.playback
            val nextPreset = when (pb.cameraPreset) {
                CameraPreset.FOLLOW -> CameraPreset.FOLLOW
                CameraPreset.FREE -> CameraPreset.FREE
                else -> CameraPreset.ORBIT
            }
            state.copy(
                playback = pb.copy(
                    cameraPreset = nextPreset,
                    cameraYawDeg = (pb.cameraYawDeg + deltaYaw) % 360f,
                    cameraPitchDeg = (pb.cameraPitchDeg + deltaPitch).coerceIn(3f, 89f)
                )
            )
        }
    }

    fun adjustCameraPan(deltaScreenX: Float, deltaScreenY: Float) {
        _uiState.update { state ->
            val pb = state.playback
            val yawRad = Math.toRadians(pb.cameraYawDeg.toDouble())
            val scaleKmPerPx = 0.025f / pb.cameraZoom.coerceIn(0.25f, 600.0f)
            val cosY = cos(yawRad).toFloat()
            val sinY = sin(yawRad).toFloat()

            val dEast = (-deltaScreenX * cosY + deltaScreenY * sinY) * scaleKmPerPx
            val dNorth = (deltaScreenX * sinY + deltaScreenY * cosY) * scaleKmPerPx

            val nextPreset = when (pb.cameraPreset) {
                CameraPreset.FOLLOW, CameraPreset.CHASE -> CameraPreset.FREE
                else -> pb.cameraPreset
            }
            state.copy(
                playback = pb.copy(
                    cameraPreset = nextPreset,
                    cameraPanEastKm = (pb.cameraPanEastKm + dEast).coerceIn(-2500f, 2500f),
                    cameraPanNorthKm = (pb.cameraPanNorthKm + dNorth).coerceIn(-2500f, 2500f)
                )
            )
        }
    }

    fun adjustFreeCameraAltitude(deltaKm: Float) {
        _uiState.update { state ->
            val pb = state.playback
            state.copy(
                playback = pb.copy(
                    cameraPreset = CameraPreset.FREE,
                    cameraFreeAltKm = (pb.cameraFreeAltKm + deltaKm).coerceIn(0.2f, 22f)
                )
            )
        }
    }

    fun adjustCameraZoom(zoomFactor: Float) {
        _uiState.update { state ->
            val pb = state.playback
            state.copy(
                playback = pb.copy(
                    cameraZoom = (pb.cameraZoom * zoomFactor).coerceIn(0.25f, 600.0f)
                )
            )
        }
    }

    fun resetCamera() {
        selectCameraPreset(CameraPreset.ORBIT)
    }

    fun updateAircraftCustomization(
        trackId: String,
        newCallsign: String,
        newShape: AircraftShape,
        newAircraftType: String = ""
    ) {
        val activeFlightId = _uiState.value.activeFlight?.id ?: return
        val sanitizedCallsign = newCallsign.trim()
        val sanitizedType = newAircraftType.trim()
        customizationPrefs.edit().apply {
            if (sanitizedCallsign.isNotEmpty()) {
                putString("${activeFlightId}_${trackId}_name", sanitizedCallsign)
            }
            if (sanitizedType.isNotEmpty()) {
                putString("${activeFlightId}_${trackId}_type", sanitizedType)
            }
            putString("${activeFlightId}_${trackId}_shape", newShape.id)
            apply()
        }

        _uiState.update { current ->
            val updatedFlights = current.flights.map { flight ->
                if (flight.id != activeFlightId) flight
                else applyAircraftCustomizations(flight)
            }
            val updatedActive = updatedFlights.firstOrNull { it.id == activeFlightId }
                ?: current.activeFlight
            current.copy(
                flights = updatedFlights,
                activeFlight = updatedActive
            )
        }
        recomputeAnalysisAsync()
        recomputeComparisonAsync()
    }

    fun resetAircraftCustomization(trackId: String) {
        val activeFlightId = _uiState.value.activeFlight?.id ?: return
        customizationPrefs.edit()
            .remove("${activeFlightId}_${trackId}_name")
            .remove("${activeFlightId}_${trackId}_type")
            .remove("${activeFlightId}_${trackId}_shape")
            .apply()
        _uiState.update { current ->
            val updatedFlights = current.flights.map { flight ->
                if (flight.id != activeFlightId) flight
                else applyAircraftCustomizations(flight)
            }
            val updatedActive = updatedFlights.firstOrNull { it.id == activeFlightId }
                ?: current.activeFlight
            current.copy(
                flights = updatedFlights,
                activeFlight = updatedActive
            )
        }
        recomputeAnalysisAsync()
        recomputeComparisonAsync()
    }

    fun updateGpxTrackCustomization(
        trackIndex: Int,
        newName: String,
        newShape: AircraftShape,
        newAircraftType: String = ""
    ) {
        val targetGpxId = _uiState.value.activeTargetGpx?.id ?: return
        val sanitizedName = newName.trim()
        val sanitizedType = newAircraftType.trim().ifEmpty { newShape.label }
        customizationPrefs.edit().apply {
            if (sanitizedName.isNotEmpty()) {
                putString("gpx_${targetGpxId}_${trackIndex}_name", sanitizedName)
            }
            putString("gpx_${targetGpxId}_${trackIndex}_type", sanitizedType)
            putString("gpx_${targetGpxId}_${trackIndex}_shape", newShape.id)
            apply()
        }

        _uiState.update { current ->
            val updatedGpxList = current.gpxRecordings.map { gpx ->
                if (gpx.id != targetGpxId) gpx else applyGpxCustomizations(gpx)
            }
            val updatedStandalone = current.activeStandaloneGpx?.let { active ->
                updatedGpxList.firstOrNull { it.id == active.id } ?: active
            }
            current.copy(
                gpxRecordings = updatedGpxList,
                activeStandaloneGpx = updatedStandalone
            )
        }
        recomputeAnalysisAsync()
        recomputeComparisonAsync()
    }

    fun resetGpxTrackCustomization(trackIndex: Int) {
        val targetGpxId = _uiState.value.activeTargetGpx?.id ?: return
        customizationPrefs.edit()
            .remove("gpx_${targetGpxId}_${trackIndex}_name")
            .remove("gpx_${targetGpxId}_${trackIndex}_type")
            .remove("gpx_${targetGpxId}_${trackIndex}_shape")
            .apply()

        _uiState.update { current ->
            val updatedGpxList = current.gpxRecordings.map { gpx ->
                if (gpx.id != targetGpxId) gpx else applyGpxCustomizations(gpx)
            }
            val updatedStandalone = current.activeStandaloneGpx?.let { active ->
                updatedGpxList.firstOrNull { it.id == active.id } ?: active
            }
            current.copy(
                gpxRecordings = updatedGpxList,
                activeStandaloneGpx = updatedStandalone
            )
        }
        recomputeAnalysisAsync()
        recomputeComparisonAsync()
    }

    private fun applyGpxCustomizations(gpx: GpxRecording): GpxRecording {
        val updatedTracks = gpx.tracks.mapIndexed { idx, track ->
            val customName = customizationPrefs
                .getString("gpx_${gpx.id}_${idx}_name", null)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            val customShapeId = customizationPrefs
                .getString("gpx_${gpx.id}_${idx}_shape", null)
            val customType = customizationPrefs
                .getString("gpx_${gpx.id}_${idx}_type", null)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }

            val resolvedName = customName ?: track.originalName
            val resolvedShape = AircraftShape.fromId(customShapeId)
                ?: AircraftShape.inferFromTrack(resolvedName, customType ?: "")
            val resolvedType = customType ?: resolvedShape.label

            if (resolvedName == track.name && resolvedShape == track.shape && resolvedType == track.aircraftType) {
                track
            } else {
                track.copy(
                    name = resolvedName,
                    shape = resolvedShape,
                    aircraftType = resolvedType
                )
            }
        }
        return if (updatedTracks == gpx.tracks) {
            gpx
        } else {
            gpx.copy(tracks = updatedTracks)
        }
    }

    private fun applyAircraftCustomizations(flight: FlightRecording): FlightRecording {
        val callsignByTrackId = HashMap<String, Pair<String, String>>()
        val updatedTracks = flight.tracks.map { track ->
            val customName = customizationPrefs
                .getString("${flight.id}_${track.id}_name", null)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            val customType = customizationPrefs
                .getString("${flight.id}_${track.id}_type", null)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            val customShapeId = customizationPrefs
                .getString("${flight.id}_${track.id}_shape", null)
            val resolvedName = customName ?: track.originalCallsign
            val resolvedType = customType ?: track.originalAircraftType
            val resolvedShape = AircraftShape.fromId(customShapeId)
                ?: AircraftShape.inferFromTrack(resolvedName, resolvedType)
            callsignByTrackId[track.id] = track.originalCallsign to resolvedName
            if (resolvedName == track.callsign && resolvedShape == track.shape && resolvedType == track.aircraftType) {
                track
            } else {
                track.copy(
                    callsign = resolvedName,
                    aircraftType = resolvedType,
                    shape = resolvedShape
                )
            }
        }
        val updatedEvents = flight.events.map { event ->
            val pair = callsignByTrackId[event.aircraftId]
            if (pair != null) {
                val (origName, newName) = pair
                val prevCallsign = flight.tracks.firstOrNull { it.id == event.aircraftId }?.callsign
                val suffix = when {
                    event.title.startsWith("$origName ") -> event.title.removePrefix(origName)
                    prevCallsign != null && event.title.startsWith("$prevCallsign ") ->
                        event.title.removePrefix(prevCallsign)
                    else -> null
                }
                if (suffix != null && event.title != "$newName$suffix") {
                    event.copy(title = "$newName$suffix")
                } else {
                    event
                }
            } else {
                event
            }
        }
        return if (updatedTracks == flight.tracks && updatedEvents == flight.events) {
            flight
        } else {
            flight.copy(tracks = updatedTracks, events = updatedEvents)
        }
    }

    fun toggleTrailHistory() {
        _uiState.update {
            it.copy(playback = it.playback.copy(showTrailHistory = !it.playback.showTrailHistory))
        }
    }

    fun toggleFuturePath() {
        _uiState.update {
            it.copy(playback = it.playback.copy(showFuturePath = !it.playback.showFuturePath))
        }
    }

    fun toggleDropLines() {
        _uiState.update {
            it.copy(playback = it.playback.copy(showDropLines = !it.playback.showDropLines))
        }
    }

    fun toggleGroundGrid() {
        _uiState.update {
            it.copy(playback = it.playback.copy(showGroundGrid = !it.playback.showGroundGrid))
        }
    }

    fun cycleTerrainReliefScale() {
        _uiState.update { state ->
            val cur = state.playback.terrainReliefScale
            val next = when {
                cur < 0.1f -> 1.0f
                cur < 1.5f -> 2.2f
                else -> 0.0f
            }
            state.copy(playback = state.playback.copy(terrainReliefScale = next))
        }
    }

    fun cycleAircraftScaleMultiplier() {
        _uiState.update { state ->
            val cur = state.playback.aircraftScaleMultiplier
            val next = com.example.engine.render3d.AircraftScale.nextMode(cur)
            state.copy(playback = state.playback.copy(aircraftScaleMultiplier = next))
        }
    }

    fun cycleGroundCalibrationMode() {
        _uiState.update { state ->
            val cur = state.playback.groundCalibrationMode
            val next = when (cur) {
                GroundCalibrationMode.AUTO_AGL -> GroundCalibrationMode.ON_GROUND
                GroundCalibrationMode.ON_GROUND -> GroundCalibrationMode.RAW_MSL
                GroundCalibrationMode.RAW_MSL -> GroundCalibrationMode.AUTO_AGL
            }
            val currentAltM = state.currentTelemetry?.altitudeMeters
                ?: state.currentGpxPoint?.elevationMeters
            state.copy(
                playback = state.playback.copy(
                    groundCalibrationMode = next,
                    customGroundDatumMeters = if (next == GroundCalibrationMode.ON_GROUND) currentAltM else null
                )
            )
        }
    }

    fun importAcmiUri(uri: Uri, onImported: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, statusMessage = null) }
            val result = repository.importFromUri(uri)
            result.onSuccess { recording ->
                refreshAll(selectFlightId = recording.id)
                _uiState.update {
                    it.copy(
                        statusMessage = LibraryStatusMessage.Success(
                            "Imported ${recording.fileName} (${recording.tracks.size} aircraft)"
                        )
                    )
                }
                onImported()
            }.onFailure { err ->
                val msg = err.message ?: "Unsupported or invalid ACMI file."
                val entry = ParsingErrorEntry(
                    fileName = uri.lastPathSegment?.substringAfterLast('/') ?: "selected_acmi",
                    sourceKind = "ACMI",
                    message = msg
                )
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        statusMessage = LibraryStatusMessage.Error(msg),
                        parsingErrors = (it.parsingErrors + entry).takeLast(30)
                    )
                }
            }
        }
    }

    fun importGpxUri(uri: Uri, onOpenInViewport: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, statusMessage = null) }
            val hasActiveAcmi = _uiState.value.activeFlight != null
            val result = repository.importGpxFromUri(uri)
            result.onSuccess { gpx ->
                if (!hasActiveAcmi) {
                    refreshAll(selectStandaloneGpxId = gpx.id)
                    onOpenInViewport()
                } else {
                    refreshAll()
                }
                _uiState.update {
                    it.copy(
                        statusMessage = LibraryStatusMessage.Success(
                            "Imported GPX ${gpx.fileName} (${gpx.tracks.size} trk/rte, ${gpx.totalRawPointAllTracks} pts, ${gpx.waypoints.size} wpt)"
                        )
                    )
                }
            }.onFailure { err ->
                val msg = err.message ?: "Unsupported or invalid GPX file."
                val entry = ParsingErrorEntry(
                    fileName = uri.lastPathSegment?.substringAfterLast('/') ?: "selected_gpx",
                    sourceKind = "GPX",
                    message = msg
                )
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        statusMessage = LibraryStatusMessage.Error(msg),
                        parsingErrors = (it.parsingErrors + entry).takeLast(30)
                    )
                }
            }
        }
    }

    fun deleteLocalFlight(recordingId: String) {
        viewModelScope.launch {
            pausePlayback()
            val deleted = repository.deleteLocalFlight(recordingId)
            if (deleted) {
                val keysToRemove = customizationPrefs.all.keys.filter { it.startsWith("${recordingId}_") }
                if (keysToRemove.isNotEmpty()) {
                    customizationPrefs.edit().apply {
                        keysToRemove.forEach { remove(it) }
                    }.apply()
                }
                refreshAll()
                _uiState.update {
                    it.copy(statusMessage = LibraryStatusMessage.Success("Removed ACMI recording."))
                }
            }
        }
    }

    fun deleteLocalGpx(gpxId: String) {
        viewModelScope.launch {
            pausePlayback()
            val deleted = repository.deleteLocalGpx(gpxId)
            if (deleted) {
                val keysToRemove = customizationPrefs.all.keys.filter { it.startsWith("gpx_${gpxId}_") }
                if (keysToRemove.isNotEmpty()) {
                    customizationPrefs.edit().apply {
                        keysToRemove.forEach { remove(it) }
                    }.apply()
                }
                refreshAll()
                _uiState.update {
                    it.copy(statusMessage = LibraryStatusMessage.Success("Removed GPX recording."))
                }
            }
        }
    }

    fun associateGpxWithAcmi(acmiId: String, gpxId: String, syncByTimestamp: Boolean) {
        viewModelScope.launch {
            val assoc = AcmiGpxAssociation(
                acmiRecordingId = acmiId,
                gpxRecordingId = gpxId,
                syncByTimestamp = syncByTimestamp
            )
            repository.saveAssociation(assoc)
            val loadedAssoc = repository.loadAssociations()
            _uiState.update {
                it.copy(
                    selectedGpxTrackIndex = 0,
                    associations = loadedAssoc,
                    statusMessage = LibraryStatusMessage.Success(
                        "Linked GPX track to ACMI flight."
                    )
                )
            }
        }
    }

    fun removeAssociation(acmiId: String) {
        viewModelScope.launch {
            repository.removeAssociation(acmiId)
            val loadedAssoc = repository.loadAssociations()
            _uiState.update {
                it.copy(
                    selectedGpxTrackIndex = 0,
                    associations = loadedAssoc,
                    statusMessage = LibraryStatusMessage.Success("Unlinked GPX track from ACMI flight.")
                )
            }
        }
    }

    fun toggleAssociationTimestampSync(acmiId: String) {
        val current = _uiState.value.associations[acmiId] ?: return
        viewModelScope.launch {
            val updated = current.copy(syncByTimestamp = !current.syncByTimestamp)
            repository.saveAssociation(updated)
            val loadedAssoc = repository.loadAssociations()
            _uiState.update { it.copy(associations = loadedAssoc) }
        }
    }

    /** Suggested file name for the system "save as" dialog. */
    fun suggestedExportName(request: ExportRequest): String {
        val state = _uiState.value
        val base = if (request.isGpxSource) {
            state.gpxRecordings.firstOrNull { it.id == request.recordingId }?.title
        } else {
            state.flights.firstOrNull { it.id == request.recordingId }?.title
        } ?: "flightscope_export"
        val clean = base.replace(Regex("[^A-Za-z0-9._-]+"), "_").trim('_').take(60).ifBlank { "flightscope_export" }
        return "$clean.${request.format.extension}"
    }

    /** Streams the chosen recording as CSV or GPX into the file the user picked (Storage Access Framework). */
    fun exportRecording(request: ExportRequest, destination: Uri) {
        viewModelScope.launch {
            val state = _uiState.value
            val gpx = if (request.isGpxSource) state.gpxRecordings.firstOrNull { it.id == request.recordingId } else null
            val flight = if (!request.isGpxSource) state.flights.firstOrNull { it.id == request.recordingId } else null
            if (gpx == null && flight == null) {
                _uiState.update { it.copy(statusMessage = LibraryStatusMessage.Error("Export failed: recording is no longer in the library.")) }
                return@launch
            }
            if (flight != null && request.format == ExportFormat.GPX) {
                _uiState.update { it.copy(statusMessage = LibraryStatusMessage.Error("ACMI flights can be exported as CSV only for now.")) }
                return@launch
            }
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val out = getApplication<Application>().contentResolver.openOutputStream(destination, "wt")
                        ?: error("Cannot open the chosen file for writing.")
                    out.bufferedWriter(Charsets.UTF_8).use { w ->
                        when {
                            gpx != null && request.format == ExportFormat.GPX -> TrackExporter.gpxToGpx(gpx, w)
                            gpx != null -> TrackExporter.gpxToCsv(gpx, w)
                            else -> TrackExporter.flightToCsv(flight!!, w)
                        }
                    }
                }
            }
            val name = gpx?.title ?: flight?.title.orEmpty()
            _uiState.update {
                it.copy(
                    statusMessage = result.fold(
                        onSuccess = { LibraryStatusMessage.Success("Exported \"$name\" as ${request.format.extension.uppercase()}.") },
                        onFailure = { e -> LibraryStatusMessage.Error("Export failed: ${e.message ?: "unknown error"}") }
                    )
                )
            }
        }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun clearParsingErrors() {
        _uiState.update { it.copy(parsingErrors = emptyList()) }
    }

    fun updateRendererDiagnostics(snapshot: RendererDiagnosticsSnapshot) {
        _uiState.update { it.copy(rendererDiagnostics = snapshot) }
    }

    fun selectMapLayer(layer: MapLayerType) {
        _uiState.update { it.copy(selectedMapLayer = layer) }
        recomputeTileAvailability()
    }

    fun toggleMapFollowCursor() {
        _uiState.update { it.copy(mapFollowCursor = !it.mapFollowCursor) }
    }

    fun toggleMapForceOfflineMode() {
        _uiState.update { state ->
            val next = !state.mapForceOfflineMode
            state.copy(
                mapForceOfflineMode = next,
                mapViewportStatus = state.mapViewportStatus.copy(
                    isNetworkOnline = mapCacheManager.isDeviceOnline(),
                    forceOfflineMode = next
                )
            )
        }
        recomputeTileAvailability()
    }

    fun updateMapViewportTelemetry(
        centerLat: Double,
        centerLon: Double,
        zoomLevel: Double,
        bearingDeg: Float,
        metersPerPixel: Double,
        visibleBounds: GeoBounds?
    ) {
        if (visibleBounds != null) {
            lastReportedBounds = visibleBounds
        }
        val online = mapCacheManager.isDeviceOnline()
        _uiState.update { state ->
            state.copy(
                mapViewportStatus = state.mapViewportStatus.copy(
                    centerLat = centerLat,
                    centerLon = centerLon,
                    zoomLevel = zoomLevel,
                    bearingDeg = bearingDeg,
                    metersPerPixel = metersPerPixel,
                    isNetworkOnline = online,
                    forceOfflineMode = state.mapForceOfflineMode
                )
            )
        }
        recomputeTileAvailability()
    }

    fun refreshMapConnectivityAndCache() {
        viewModelScope.launch {
            val regions = mapCacheManager.loadRegions()
            val online = mapCacheManager.isDeviceOnline()
            _uiState.update { state ->
                state.copy(
                    offlineMapRegions = regions,
                    mapViewportStatus = state.mapViewportStatus.copy(
                        isNetworkOnline = online,
                        forceOfflineMode = state.mapForceOfflineMode
                    )
                )
            }
            recomputeTileAvailability()
        }
    }

    private fun recomputeTileAvailability() {
        val stateNow = _uiState.value
        val bounds = lastReportedBounds
            ?: SlippyTileMath.computeBoundsForTracks(stateNow.activeFlight, stateNow.displayedGpx)?.padded(0.05)
            ?: return
        val zoom = stateNow.mapViewportStatus.zoomLevel.toInt().coerceIn(2, 19)
        val layer = stateNow.selectedMapLayer

        tileAvailabilityJob?.cancel()
        tileAvailabilityJob = viewModelScope.launch {
            val availability = mapCacheManager.countViewportTileAvailability(
                layer = layer,
                bounds = bounds,
                zoom = zoom
            )
            _uiState.update { current ->
                current.copy(
                    mapViewportStatus = current.mapViewportStatus.copy(
                        cachedTilesInViewport = availability.cachedCount,
                        expectedTilesInViewport = availability.expectedCount,
                        isNetworkOnline = mapCacheManager.isDeviceOnline(),
                        forceOfflineMode = current.mapForceOfflineMode
                    )
                )
            }
        }
    }

    fun downloadOfflineCorridorForActiveTracks(zoomRange: IntRange = 9..12) {
        val stateNow = _uiState.value
        val layer = stateNow.selectedMapLayer
        if (!layer.offlineDownloadAllowed) {
            _uiState.update {
                it.copy(
                    mapDownloadState = MapDownloadState.Failed(
                        "${layer.label} (${layer.licenseName}) prohibits bulk offline caching. " +
                            "Switch to Satellite or Elevation (USGS Public Domain) to download offline tiles."
                    )
                )
            }
            return
        }

        val bounds = SlippyTileMath.computeBoundsForTracks(stateNow.activeFlight, stateNow.displayedGpx)
        if (bounds == null) {
            _uiState.update {
                it.copy(
                    mapDownloadState = MapDownloadState.Failed(
                        "Import an ACMI or GPX recording first to define a geographic corridor."
                    )
                )
            }
            return
        }

        val regionTitle = stateNow.activeFlight?.title
            ?: stateNow.activeStandaloneGpx?.title
            ?: "Flight Corridor"

        downloadJob?.cancel()
        downloadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    mapDownloadState = MapDownloadState.Downloading(
                        regionName = regionTitle,
                        layer = layer,
                        completedTiles = 0,
                        totalTiles = 0
                    )
                )
            }

            val result = mapCacheManager.downloadCorridor(
                regionName = regionTitle,
                layer = layer,
                bounds = bounds,
                zoomRange = zoomRange
            ) { done, total ->
                _uiState.update { cur ->
                    cur.copy(
                        mapDownloadState = MapDownloadState.Downloading(
                            regionName = regionTitle,
                            layer = layer,
                            completedTiles = done,
                            totalTiles = total
                        )
                    )
                }
            }

            result.onSuccess { region ->
                val updatedRegions = mapCacheManager.loadRegions()
                _uiState.update { cur ->
                    cur.copy(
                        offlineMapRegions = updatedRegions,
                        mapDownloadState = MapDownloadState.Completed(region)
                    )
                }
                recomputeTileAvailability()
            }.onFailure { err ->
                _uiState.update { cur ->
                    cur.copy(
                        mapDownloadState = MapDownloadState.Failed(
                            err.message ?: "Offline corridor download failed."
                        )
                    )
                }
            }
        }
    }

    fun deleteOfflineMapRegion(regionId: String) {
        viewModelScope.launch {
            mapCacheManager.deleteRegion(regionId)
            val updatedRegions = mapCacheManager.loadRegions()
            _uiState.update { it.copy(offlineMapRegions = updatedRegions) }
            recomputeTileAvailability()
        }
    }

    fun clearMapDownloadState() {
        _uiState.update { it.copy(mapDownloadState = MapDownloadState.Idle) }
    }

    fun selectAnalysisSeriesType(type: AnalysisSeriesType) {
        _uiState.update { it.copy(selectedAnalysisSeriesType = type) }
    }

    fun toggleCustomChartChannel(ch: com.example.domain.analysis.ChartChannel) {
        _uiState.update { st ->
            val cur = st.customChartChannels
            val next = if (ch in cur) cur - ch else (cur + ch).takeLast(6)
            st.copy(customChartChannels = next)
        }
    }

    /** The track the custom charts currently describe: the selected ACMI aircraft or the selected GPX track. */
    fun currentChartSource(): com.example.domain.analysis.ChartSource? = chartSourceFor(_uiState.value)

    /** Writes the selected chart properties as CSV into the file the user picked. */
    fun exportChartCsv(destination: Uri) {
        viewModelScope.launch {
            val st = _uiState.value
            val src = chartSourceFor(st)
            if (src == null) {
                _uiState.update { it.copy(statusMessage = LibraryStatusMessage.Error("Chart export failed: no chartable track is loaded.")) }
                return@launch
            }
            val chans = st.customChartChannels.filter { it in src.channels }
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val out = getApplication<Application>().contentResolver.openOutputStream(destination, "wt")
                        ?: error("Cannot open the chosen file for writing.")
                    out.bufferedWriter(Charsets.UTF_8).use { w -> com.example.domain.analysis.ChartCsvExporter.toCsv(src, chans, w) }
                }
            }
            _uiState.update {
                it.copy(
                    statusMessage = result.fold(
                        onSuccess = { LibraryStatusMessage.Success("Exported ${chans.size} chart properties for \"${src.label}\" as CSV.") },
                        onFailure = { e -> LibraryStatusMessage.Error("Chart export failed: ${e.message ?: "unknown error"}") }
                    )
                )
            }
        }
    }

    fun suggestedChartExportName(): String {
        val label = currentChartSource()?.label ?: "chart"
        val clean = label.replace(Regex("[^A-Za-z0-9._-]+"), "_").trim('_').take(50).ifBlank { "chart" }
        return "${clean}_chart_data.csv"
    }

    fun setMeasurePointA(index: Int) { _uiState.update { it.copy(measureIndexA = index) } }
    fun setMeasurePointB(index: Int) { _uiState.update { it.copy(measureIndexB = index) } }

    fun selectCustomChartXAxis(ax: com.example.domain.analysis.ChartXAxis) {
        _uiState.update { it.copy(customChartXAxis = ax) }
    }

    fun adjustChartZoom(multiplier: Float) {
        _uiState.update { state ->
            val nextZoom = (state.chartZoomFactor * multiplier).coerceIn(1.0f, 8.0f)
            val maxPan = (1.0f - 1.0f / nextZoom).coerceAtLeast(0f)
            state.copy(
                chartZoomFactor = nextZoom,
                chartPanFraction = state.chartPanFraction.coerceIn(0f, maxPan)
            )
        }
    }

    fun resetChartZoom() {
        _uiState.update { it.copy(chartZoomFactor = 1.0f, chartPanFraction = 0.0f) }
    }

    fun panChartWindow(deltaFraction: Float) {
        _uiState.update { state ->
            val maxPan = (1.0f - 1.0f / state.chartZoomFactor.coerceAtLeast(1.0f)).coerceAtLeast(0f)
            state.copy(
                chartPanFraction = (state.chartPanFraction + deltaFraction).coerceIn(0f, maxPan)
            )
        }
    }

    fun selectComparisonRefA(ref: ComparisonSourceRef?) {
        _uiState.update { it.copy(comparisonRefA = ref) }
        recomputeComparisonAsync()
    }

    fun selectComparisonRefB(ref: ComparisonSourceRef?) {
        _uiState.update { it.copy(comparisonRefB = ref) }
        recomputeComparisonAsync()
    }

    private fun recomputeAnalysisAsync() {
        val snapshot = _uiState.value
        val activeFlight = snapshot.activeFlight
        val activeGpx = snapshot.activeStandaloneGpx
        val filterId = snapshot.analysisAircraftFilterId
        val gpxTrackIdx = snapshot.selectedGpxTrackIndex

        analysisJob?.cancel()
        if (activeFlight == null && activeGpx == null) {
            _uiState.update { it.copy(analysisBundle = null, isComputingAnalysis = false) }
            return
        }

        analysisJob = viewModelScope.launch {
            _uiState.update { it.copy(isComputingAnalysis = true) }
            val computed = withContext(Dispatchers.Default) {
                when {
                    activeFlight != null -> FlightAnalysisEngine.analyzeAcmiFlight(activeFlight, filterId)
                    activeGpx != null -> FlightAnalysisEngine.analyzeGpxTrack(activeGpx, gpxTrackIdx)
                    else -> null
                }
            }
            _uiState.update { it.copy(analysisBundle = computed, isComputingAnalysis = false) }
        }
    }

    private fun recomputeComparisonAsync() {
        val snapshot = _uiState.value
        val available = snapshot.availableComparisonSources
        val validKeys = available.map { it.key }.toSet()

        val resolvedA = snapshot.comparisonRefA?.takeIf { it.key in validKeys }
            ?: available.getOrNull(0)
        val resolvedB = snapshot.comparisonRefB?.takeIf { it.key in validKeys }
            ?: available.firstOrNull { it.key != resolvedA?.key }

        if (resolvedA != snapshot.comparisonRefA || resolvedB != snapshot.comparisonRefB) {
            _uiState.update { it.copy(comparisonRefA = resolvedA, comparisonRefB = resolvedB) }
        }

        comparisonJob?.cancel()
        if (resolvedA == null || resolvedB == null) {
            _uiState.update { it.copy(comparisonReport = null) }
            return
        }

        val flightsSnapshot = snapshot.flights
        val gpxSnapshot = snapshot.gpxRecordings
        comparisonJob = viewModelScope.launch {
            val report = withContext(Dispatchers.Default) {
                FlightAnalysisEngine.buildComparisonReport(
                    refA = resolvedA,
                    refB = resolvedB,
                    flights = flightsSnapshot,
                    gpxRecordings = gpxSnapshot
                )
            }
            _uiState.update { it.copy(comparisonReport = report) }
        }
    }

    override fun onCleared() {
        refreshJob?.cancel()
        playbackJob?.cancel()
        tileAvailabilityJob?.cancel()
        downloadJob?.cancel()
        analysisJob?.cancel()
        comparisonJob?.cancel()
        super.onCleared()
    }
}


/** Shared by the Analysis screen and chart export so both describe the same track. */
fun chartSourceFor(st: FlightScopeUiState): com.example.domain.analysis.ChartSource? {
    val flight = st.activeFlight
    if (flight != null) {
        val t = flight.tracks.firstOrNull { it.id == st.analysisAircraftFilterId } ?: flight.tracks.firstOrNull()
        return t?.let { com.example.domain.analysis.ChartChannelCatalog.sourceFor(it) }
    }
    val gpx = st.activeStandaloneGpx ?: return null
    return gpx.selectedTrack(st.selectedGpxTrackIndex)?.let { com.example.domain.analysis.ChartChannelCatalog.sourceFor(it) }
}
