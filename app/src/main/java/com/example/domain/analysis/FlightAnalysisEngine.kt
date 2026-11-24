package com.example.domain.analysis

import com.example.domain.model.AircraftTrack
import com.example.domain.model.FlightRecording
import com.example.domain.model.GpxCompatibilityAnalyzer
import com.example.domain.model.GpxRecording
import com.example.domain.model.GpxTrack
import com.example.domain.model.TelemetrySample
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

enum class DataProvenance(val badge: String) {
    MEASURED("MEASURED"),
    CALCULATED("CALCULATED"),
    MIXED("MEAS ALT • CALC DIST"),
    UNAVAILABLE("UNAVAILABLE")
}

enum class AnalysisSeriesType(
    val title: String,
    val shortLabel: String,
    val yAxisUnit: String,
    val xAxisUnit: String
) {
    ALTITUDE_VS_TIME("ALTITUDE VS TIME", "ALT / T", "m MSL", "s"),
    SPEED_VS_TIME("SPEED VS TIME", "SPD / T", "kts", "s"),
    VERTICAL_SPEED_VS_TIME("VERTICAL SPEED VS TIME", "V/S / T", "fpm", "s"),
    HEADING_VS_TIME("HEADING / TRACK VS TIME", "HDG / T", "deg", "s"),
    ALTITUDE_VS_DISTANCE("ALTITUDE VS DISTANCE", "ALT / DIST", "m MSL", "km")
}

/**
 * Single point in an analysis chart or vertical profile.
 * [y] is null when data is missing at that sample (renders a gap instead of bridging).
 * [segmentId] preserves GPX <trkseg> boundaries and ACMI removal breaks.
 */
data class AnalysisChartPoint(
    val x: Double,
    val y: Double?,
    val timeSeconds: Double?,
    val distanceKm: Double,
    val segmentId: Int = 0
)

data class AnalysisChartSeries(
    val type: AnalysisSeriesType,
    val trackId: String,
    val trackLabel: String,
    val provenance: DataProvenance,
    val points: List<AnalysisChartPoint>,
    val minX: Double,
    val maxX: Double,
    val minY: Double,
    val maxY: Double,
    val hasValidData: Boolean,
    val hasGaps: Boolean,
    val unavailableReason: String? = null
) {
    fun nearestValidPointAtX(targetX: Double): AnalysisChartPoint? {
        if (points.isEmpty() || !hasValidData) return null
        var best: AnalysisChartPoint? = null
        var bestDist = Double.POSITIVE_INFINITY
        for (pt in points) {
            if (pt.y == null) continue
            val d = abs(pt.x - targetX)
            if (d < bestDist) {
                bestDist = d
                best = pt
            }
        }
        return best
    }

    fun nearestValidPointAtTime(targetTimeSeconds: Double): AnalysisChartPoint? {
        if (points.isEmpty() || !hasValidData) return null
        var best: AnalysisChartPoint? = null
        var bestDist = Double.POSITIVE_INFINITY
        for (pt in points) {
            val t = pt.timeSeconds ?: continue
            if (pt.y == null) continue
            val d = abs(t - targetTimeSeconds)
            if (d < bestDist) {
                bestDist = d
                best = pt
            }
        }
        return best
    }
}

/**
 * Flight statistics computed strictly from recorded data.
 * Fields remain null when required source measurements (timestamps, coordinates, altitude) are absent.
 */
data class FlightStatisticsSummary(
    val sourceLabel: String,
    val durationSeconds: Double?,
    val durationProvenance: DataProvenance,
    val trackDistanceKm: Double,
    val trackDistanceNm: Double,
    val minAltitudeMeters: Double?,
    val maxAltitudeMeters: Double?,
    val maxSpeedKnots: Double?,
    val speedProvenance: DataProvenance,
    val averageGroundSpeedKnots: Double?,
    val avgGroundSpeedProvenance: DataProvenance,
    val maxClimbRateFpm: Double?,
    val maxClimbRateMps: Double?,
    val maxDescentRateFpm: Double?,
    val maxDescentRateMps: Double?,
    val verticalRateProvenance: DataProvenance,
    val recordedPointCount: Int
)

data class FlightAnalysisBundle(
    val sourceKey: String,
    val statistics: FlightStatisticsSummary,
    val seriesByType: Map<AnalysisSeriesType, List<AnalysisChartSeries>>,
    val verticalProfileSeries: List<AnalysisChartSeries>,
    val maxTimeSeconds: Double,
    val maxDistanceKm: Double
)

sealed interface ComparisonSourceRef {
    val key: String
    val displayTitle: String
    val sourceTag: String

    data class AcmiRef(
        val recordingId: String,
        override val displayTitle: String,
        val trackCount: Int
    ) : ComparisonSourceRef {
        override val key: String = "acmi:$recordingId"
        override val sourceTag: String = "ACMI"
    }

    data class GpxRef(
        val gpxId: String,
        val trackIndex: Int,
        override val displayTitle: String
    ) : ComparisonSourceRef {
        override val key: String = "gpx:$gpxId:$trackIndex"
        override val sourceTag: String = "GPX"
    }
}

data class ComparisonGeoPoint(
    val latitude: Double,
    val longitude: Double,
    val segmentId: Int
)

data class ComparisonRecordingMetrics(
    val ref: ComparisonSourceRef,
    val statistics: FlightStatisticsSummary,
    val geoPoints: List<ComparisonGeoPoint>,
    val altitudeProfile: AnalysisChartSeries,
    val speedProfile: AnalysisChartSeries,
    val centerLat: Double,
    val centerLon: Double
)

data class FlightComparisonReport(
    val entryA: ComparisonRecordingMetrics,
    val entryB: ComparisonRecordingMetrics,
    val centerSeparationKm: Double
)

/**
 * Off-UI-thread, memory-bounded flight statistics, synchronized chart decimation,
 * side-view vertical profile, and flight comparison computation engine.
 *
 * Strictly distinguishes MEASURED from CALCULATED values, preserves missing data gaps,
 * and never invents telemetry or terrain elevations.
 */
object FlightAnalysisEngine {

    private const val MAX_CHART_RENDER_POINTS = 480
    private const val MAX_COMPARISON_GEO_POINTS = 400
    private const val MIN_VERTICAL_DT_SEC = 0.5
    private const val MIN_SPEED_DT_SEC = 0.25

    fun analyzeAcmiFlight(
        flight: FlightRecording,
        filterTrackId: String?
    ): FlightAnalysisBundle {
        val targetTracks = if (filterTrackId != null) {
            flight.tracks.filter { it.id == filterTrackId }.ifEmpty { flight.tracks }
        } else {
            flight.tracks
        }
        val primaryTrack = targetTracks.firstOrNull()
        val isSingleFilter = filterTrackId != null && targetTracks.size == 1 && targetTracks.first().id == filterTrackId
        val stats = primaryTrack?.let { computeAcmiTrackStatistics(it, flight, isSingleTrackFilter = isSingleFilter) }
            ?: emptyStatistics("No Aircraft")

        val seriesMap = AnalysisSeriesType.entries.associateWith { type ->
            targetTracks.map { track -> buildAcmiChartSeries(track, type) }
        }
        val verticalProfile = seriesMap[AnalysisSeriesType.ALTITUDE_VS_DISTANCE].orEmpty()
        val maxTime = targetTracks.maxOfOrNull { it.activeEndSeconds }
            ?.coerceAtLeast(flight.durationSeconds)
            ?: flight.durationSeconds
        val maxDist = verticalProfile.maxOfOrNull { it.maxX } ?: 0.0

        return FlightAnalysisBundle(
            sourceKey = "acmi:${flight.id}:${filterTrackId.orEmpty()}",
            statistics = stats,
            seriesByType = seriesMap,
            verticalProfileSeries = verticalProfile,
            maxTimeSeconds = maxTime.coerceAtLeast(1.0),
            maxDistanceKm = maxDist.coerceAtLeast(0.01)
        )
    }

    fun analyzeGpxTrack(
        gpx: GpxRecording,
        trackIndex: Int
    ): FlightAnalysisBundle {
        val track = gpx.selectedTrack(trackIndex)
            ?: return FlightAnalysisBundle(
                sourceKey = "gpx:${gpx.id}:$trackIndex",
                statistics = emptyStatistics(gpx.title),
                seriesByType = emptyMap(),
                verticalProfileSeries = emptyList(),
                maxTimeSeconds = 1.0,
                maxDistanceKm = 0.01
            )

        val stats = computeGpxTrackStatistics(track)
        val seriesMap = AnalysisSeriesType.entries.associateWith { type ->
            listOf(buildGpxChartSeries(track, type))
        }
        val verticalProfile = seriesMap[AnalysisSeriesType.ALTITUDE_VS_DISTANCE].orEmpty()
        val maxTime = if (track.hasTimestamps) {
            track.durationSeconds.coerceAtLeast(1.0)
        } else {
            (track.points.size - 1).coerceAtLeast(1).toDouble()
        }

        return FlightAnalysisBundle(
            sourceKey = "gpx:${gpx.id}:$trackIndex",
            statistics = stats,
            seriesByType = seriesMap,
            verticalProfileSeries = verticalProfile,
            maxTimeSeconds = maxTime,
            maxDistanceKm = track.totalDistanceKm.coerceAtLeast(0.01)
        )
    }

    fun buildComparisonReport(
        refA: ComparisonSourceRef,
        refB: ComparisonSourceRef,
        flights: List<FlightRecording>,
        gpxRecordings: List<GpxRecording>
    ): FlightComparisonReport? {
        val metricsA = buildComparisonMetrics(refA, flights, gpxRecordings) ?: return null
        val metricsB = buildComparisonMetrics(refB, flights, gpxRecordings) ?: return null
        val sepKm = GpxCompatibilityAnalyzer.haversineKm(
            metricsA.centerLat,
            metricsA.centerLon,
            metricsB.centerLat,
            metricsB.centerLon
        )
        return FlightComparisonReport(
            entryA = metricsA,
            entryB = metricsB,
            centerSeparationKm = sepKm
        )
    }

    private fun buildComparisonMetrics(
        ref: ComparisonSourceRef,
        flights: List<FlightRecording>,
        gpxRecordings: List<GpxRecording>
    ): ComparisonRecordingMetrics? {
        return when (ref) {
            is ComparisonSourceRef.AcmiRef -> {
                val flight = flights.firstOrNull { it.id == ref.recordingId } ?: return null
                val track = flight.tracks.firstOrNull() ?: return null
                val stats = computeAcmiTrackStatistics(track, flight, isSingleTrackFilter = false)
                val geo = downsampleAcmiGeo(track.samples)
                val altSeries = buildAcmiChartSeries(track, AnalysisSeriesType.ALTITUDE_VS_TIME)
                val spdSeries = buildAcmiChartSeries(track, AnalysisSeriesType.SPEED_VS_TIME)
                ComparisonRecordingMetrics(
                    ref = ref,
                    statistics = stats,
                    geoPoints = geo,
                    altitudeProfile = altSeries,
                    speedProfile = spdSeries,
                    centerLat = flight.referenceLat,
                    centerLon = flight.referenceLon
                )
            }
            is ComparisonSourceRef.GpxRef -> {
                val gpx = gpxRecordings.firstOrNull { it.id == ref.gpxId } ?: return null
                val track = gpx.selectedTrack(ref.trackIndex) ?: return null
                val stats = computeGpxTrackStatistics(track)
                val geo = downsampleGpxGeo(track)
                val altSeries = buildGpxChartSeries(track, AnalysisSeriesType.ALTITUDE_VS_TIME)
                val spdSeries = buildGpxChartSeries(track, AnalysisSeriesType.SPEED_VS_TIME)
                ComparisonRecordingMetrics(
                    ref = ref,
                    statistics = stats,
                    geoPoints = geo,
                    altitudeProfile = altSeries,
                    speedProfile = spdSeries,
                    centerLat = gpx.referenceLat,
                    centerLon = gpx.referenceLon
                )
            }
        }
    }

    fun computeAcmiTrackStatistics(
        track: AircraftTrack,
        flight: FlightRecording? = null,
        isSingleTrackFilter: Boolean = false
    ): FlightStatisticsSummary {
        val samples = track.samples
        if (samples.isEmpty()) return emptyStatistics(track.callsign)

        var distKm = 0.0
        var minAlt = Double.POSITIVE_INFINITY
        var maxAlt = Double.NEGATIVE_INFINITY
        var maxRecTas = 0.0
        var hasRecordedTas = false
        var maxCalcGs = 0.0
        var hasValidCalcGs = false
        var weightedTimeSec = 0.0
        var weightedDistMeters = 0.0
        var maxClimbMps: Double? = null
        var maxDescentMps: Double? = null

        for (i in samples.indices) {
            val s = samples[i]
            if (s.altitudeMeters < minAlt) minAlt = s.altitudeMeters
            if (s.altitudeMeters > maxAlt) maxAlt = s.altitudeMeters
            val recTas = s.recordedTasKnots
            if (recTas != null && recTas.isFinite() && recTas >= 0.0) {
                hasRecordedTas = true
                if (recTas > maxRecTas) maxRecTas = recTas
            }
            if (s.groundSpeedKnots.isFinite() && s.groundSpeedKnots >= 0.0) {
                hasValidCalcGs = true
                if (s.groundSpeedKnots > maxCalcGs) maxCalcGs = s.groundSpeedKnots
            }
            if (i > 0) {
                val prev = samples[i - 1]
                val segKm = GpxCompatibilityAnalyzer.haversineKm(
                    prev.latitude,
                    prev.longitude,
                    s.latitude,
                    s.longitude
                )
                distKm += segKm
                val dt = s.timestampSeconds - prev.timestampSeconds
                if (dt > MIN_SPEED_DT_SEC) {
                    weightedTimeSec += dt
                    weightedDistMeters += segKm * 1000.0
                }
                if (dt >= MIN_VERTICAL_DT_SEC) {
                    val vMps = (s.altitudeMeters - prev.altitudeMeters) / dt
                    if (vMps > 0.0 && (maxClimbMps == null || vMps > maxClimbMps)) {
                        maxClimbMps = vMps
                    }
                    if (vMps < 0.0) {
                        val descentMag = -vMps
                        if (maxDescentMps == null || descentMag > maxDescentMps) {
                            maxDescentMps = descentMag
                        }
                    }
                }
            }
        }

        val trackDur = (track.activeEndSeconds - track.createdAtSeconds).coerceAtLeast(0.0)
        val totalDuration = if (!isSingleTrackFilter && flight != null && flight.tracks.size > 1) {
            flight.durationSeconds
        } else {
            max(trackDur, (samples.last().timestampSeconds - samples.first().timestampSeconds).coerceAtLeast(0.0))
        }

        val avgGndKnots = if (weightedTimeSec > 0.25) {
            (weightedDistMeters / weightedTimeSec) * (3600.0 / 1852.0)
        } else {
            null
        }

        val maxSpeedValue = when {
            hasRecordedTas -> maxRecTas
            hasValidCalcGs -> maxCalcGs
            else -> null
        }
        val speedProv = when {
            hasRecordedTas -> DataProvenance.MEASURED
            hasValidCalcGs -> DataProvenance.CALCULATED
            else -> DataProvenance.UNAVAILABLE
        }

        return FlightStatisticsSummary(
            sourceLabel = track.callsign,
            durationSeconds = totalDuration,
            durationProvenance = DataProvenance.MEASURED,
            trackDistanceKm = distKm,
            trackDistanceNm = distKm * 0.5399568,
            minAltitudeMeters = if (minAlt.isFinite()) minAlt else null,
            maxAltitudeMeters = if (maxAlt.isFinite()) maxAlt else null,
            maxSpeedKnots = maxSpeedValue,
            speedProvenance = speedProv,
            averageGroundSpeedKnots = avgGndKnots,
            avgGroundSpeedProvenance = if (avgGndKnots != null) DataProvenance.CALCULATED else DataProvenance.UNAVAILABLE,
            maxClimbRateFpm = maxClimbMps?.times(196.8503937),
            maxClimbRateMps = maxClimbMps,
            maxDescentRateFpm = maxDescentMps?.times(196.8503937),
            maxDescentRateMps = maxDescentMps,
            verticalRateProvenance = if (maxClimbMps != null || maxDescentMps != null) {
                DataProvenance.CALCULATED
            } else {
                DataProvenance.UNAVAILABLE
            },
            recordedPointCount = samples.size
        )
    }

    fun computeGpxTrackStatistics(track: GpxTrack): FlightStatisticsSummary {
        val pts = track.points
        if (pts.isEmpty()) return emptyStatistics(track.name)

        var maxSpd: Double? = null
        var timedDistanceMeters = 0.0
        var timedElapsedSec = 0.0
        var maxClimbMps: Double? = null
        var maxDescentMps: Double? = null

        for (i in pts.indices) {
            val cur = pts[i]
            val spd = cur.calculatedGroundSpeedKnots
            if (spd != null && spd.isFinite() && (maxSpd == null || spd > maxSpd)) {
                maxSpd = spd
            }
            if (i > 0) {
                val prev = pts[i - 1]
                if (cur.segmentIndex != prev.segmentIndex) continue

                val prevMs = prev.epochMillis
                val curMs = cur.epochMillis
                if (prevMs != null && curMs != null && curMs > prevMs) {
                    val dtSec = (curMs - prevMs) / 1000.0
                    if (dtSec >= MIN_SPEED_DT_SEC) {
                        val segKm = GpxCompatibilityAnalyzer.haversineKm(
                            prev.latitude,
                            prev.longitude,
                            cur.latitude,
                            cur.longitude
                        )
                        timedDistanceMeters += segKm * 1000.0
                        timedElapsedSec += dtSec
                    }
                    if (dtSec >= MIN_VERTICAL_DT_SEC &&
                        prev.elevationMeters != null &&
                        cur.elevationMeters != null
                    ) {
                        val vMps = (cur.elevationMeters - prev.elevationMeters) / dtSec
                        if (vMps > 0.0 && (maxClimbMps == null || vMps > maxClimbMps)) {
                            maxClimbMps = vMps
                        }
                        if (vMps < 0.0) {
                            val descentMag = -vMps
                            if (maxDescentMps == null || descentMag > maxDescentMps) {
                                maxDescentMps = descentMag
                            }
                        }
                    }
                }
            }
        }

        val durationSec = if (track.hasTimestamps &&
            track.startEpochMillis != null &&
            track.endEpochMillis != null &&
            track.endEpochMillis >= track.startEpochMillis
        ) {
            (track.endEpochMillis - track.startEpochMillis) / 1000.0
        } else {
            null
        }

        val avgGndKnots = if (timedElapsedSec > 0.25) {
            (timedDistanceMeters / timedElapsedSec) * (3600.0 / 1852.0)
        } else {
            null
        }

        val hasVertical = maxClimbMps != null || maxDescentMps != null

        return FlightStatisticsSummary(
            sourceLabel = track.name,
            durationSeconds = durationSec,
            durationProvenance = if (durationSec != null) DataProvenance.MEASURED else DataProvenance.UNAVAILABLE,
            trackDistanceKm = track.totalDistanceKm,
            trackDistanceNm = track.totalDistanceKm * 0.5399568,
            minAltitudeMeters = track.minElevationMeters,
            maxAltitudeMeters = track.maxElevationMeters,
            maxSpeedKnots = maxSpd,
            speedProvenance = if (maxSpd != null) DataProvenance.CALCULATED else DataProvenance.UNAVAILABLE,
            averageGroundSpeedKnots = avgGndKnots,
            avgGroundSpeedProvenance = if (avgGndKnots != null) DataProvenance.CALCULATED else DataProvenance.UNAVAILABLE,
            maxClimbRateFpm = maxClimbMps?.times(196.8503937),
            maxClimbRateMps = maxClimbMps,
            maxDescentRateFpm = maxDescentMps?.times(196.8503937),
            maxDescentRateMps = maxDescentMps,
            verticalRateProvenance = if (hasVertical) DataProvenance.CALCULATED else DataProvenance.UNAVAILABLE,
            recordedPointCount = track.totalRawPointCount
        )
    }

    private fun buildAcmiChartSeries(
        track: AircraftTrack,
        type: AnalysisSeriesType
    ): AnalysisChartSeries {
        val samples = track.samples
        if (samples.isEmpty()) {
            return AnalysisChartSeries(
                type = type,
                trackId = track.id,
                trackLabel = track.callsign,
                provenance = DataProvenance.UNAVAILABLE,
                points = emptyList(),
                minX = 0.0,
                maxX = 1.0,
                minY = 0.0,
                maxY = 100.0,
                hasValidData = false,
                hasGaps = false,
                unavailableReason = "No samples recorded"
            )
        }

        val hasRecTas = track.hasRecordedTas
        val hasRecHdg = track.hasRecordedHeading
        val rawPoints = ArrayList<AnalysisChartPoint>(samples.size)
        var cumDistKm = 0.0
        for (i in samples.indices) {
            val s = samples[i]
            if (i > 0) {
                val prev = samples[i - 1]
                cumDistKm += GpxCompatibilityAnalyzer.haversineKm(
                    prev.latitude,
                    prev.longitude,
                    s.latitude,
                    s.longitude
                )
            }
            val yVal: Double? = when (type) {
                AnalysisSeriesType.ALTITUDE_VS_TIME -> s.altitudeMeters
                AnalysisSeriesType.SPEED_VS_TIME -> if (hasRecTas) s.recordedTasKnots else s.groundSpeedKnots
                AnalysisSeriesType.VERTICAL_SPEED_VS_TIME -> s.verticalSpeedFpm
                AnalysisSeriesType.HEADING_VS_TIME -> if (hasRecHdg) s.recordedHeadingDeg else s.calculatedTrackDeg
                AnalysisSeriesType.ALTITUDE_VS_DISTANCE -> s.altitudeMeters
            }
            val xVal = if (type == AnalysisSeriesType.ALTITUDE_VS_DISTANCE) {
                cumDistKm
            } else {
                s.timestampSeconds
            }
            rawPoints.add(
                AnalysisChartPoint(
                    x = xVal,
                    y = yVal,
                    timeSeconds = s.timestampSeconds,
                    distanceKm = cumDistKm,
                    segmentId = 0
                )
            )
        }

        val provenance = when (type) {
            AnalysisSeriesType.ALTITUDE_VS_TIME -> DataProvenance.MEASURED
            AnalysisSeriesType.SPEED_VS_TIME -> if (hasRecTas) DataProvenance.MEASURED else DataProvenance.CALCULATED
            AnalysisSeriesType.VERTICAL_SPEED_VS_TIME -> DataProvenance.CALCULATED
            AnalysisSeriesType.HEADING_VS_TIME -> if (hasRecHdg) DataProvenance.MEASURED else DataProvenance.CALCULATED
            AnalysisSeriesType.ALTITUDE_VS_DISTANCE -> DataProvenance.MIXED
        }

        return decimateAndFinalizeSeries(
            type = type,
            trackId = track.id,
            trackLabel = track.callsign,
            provenance = provenance,
            rawPoints = rawPoints,
            allowNegativeY = (type == AnalysisSeriesType.VERTICAL_SPEED_VS_TIME),
            fixedBoundsY = if (type == AnalysisSeriesType.HEADING_VS_TIME) 0.0 to 360.0 else null
        )
    }

    private fun buildGpxChartSeries(
        track: GpxTrack,
        type: AnalysisSeriesType
    ): AnalysisChartSeries {
        val pts = track.points
        if (pts.isEmpty()) {
            return AnalysisChartSeries(
                type = type,
                trackId = track.name,
                trackLabel = track.name,
                provenance = DataProvenance.UNAVAILABLE,
                points = emptyList(),
                minX = 0.0,
                maxX = 1.0,
                minY = 0.0,
                maxY = 100.0,
                hasValidData = false,
                hasGaps = false,
                unavailableReason = "No GPX points recorded"
            )
        }

        val usePointIndexAsX = !track.hasTimestamps && type != AnalysisSeriesType.ALTITUDE_VS_DISTANCE
        val rawPoints = ArrayList<AnalysisChartPoint>(pts.size)
        var cumDistKm = 0.0

        for (i in pts.indices) {
            val cur = pts[i]
            val prev = if (i > 0) pts[i - 1] else null
            var verticalSpeedFpm: Double? = null
            if (prev != null && cur.segmentIndex == prev.segmentIndex) {
                cumDistKm += GpxCompatibilityAnalyzer.haversineKm(
                    prev.latitude,
                    prev.longitude,
                    cur.latitude,
                    cur.longitude
                )
                val pMs = prev.epochMillis
                val cMs = cur.epochMillis
                if (pMs != null && cMs != null && cMs > pMs &&
                    prev.elevationMeters != null && cur.elevationMeters != null
                ) {
                    val dtSec = (cMs - pMs) / 1000.0
                    if (dtSec >= MIN_VERTICAL_DT_SEC) {
                        verticalSpeedFpm = ((cur.elevationMeters - prev.elevationMeters) / dtSec) * 196.85
                    }
                }
            }

            val yVal: Double? = when (type) {
                AnalysisSeriesType.ALTITUDE_VS_TIME -> cur.elevationMeters
                AnalysisSeriesType.SPEED_VS_TIME -> cur.calculatedGroundSpeedKnots
                AnalysisSeriesType.VERTICAL_SPEED_VS_TIME -> verticalSpeedFpm
                AnalysisSeriesType.HEADING_VS_TIME -> cur.calculatedTrackDeg
                AnalysisSeriesType.ALTITUDE_VS_DISTANCE -> cur.elevationMeters
            }
            val xVal = when {
                type == AnalysisSeriesType.ALTITUDE_VS_DISTANCE -> cumDistKm
                usePointIndexAsX -> i.toDouble()
                else -> cur.relativeSeconds
            }

            rawPoints.add(
                AnalysisChartPoint(
                    x = xVal,
                    y = yVal,
                    timeSeconds = if (track.hasTimestamps) cur.relativeSeconds else null,
                    distanceKm = cumDistKm,
                    segmentId = cur.segmentIndex
                )
            )
        }

        val provenance = when (type) {
            AnalysisSeriesType.ALTITUDE_VS_TIME -> DataProvenance.MEASURED
            AnalysisSeriesType.SPEED_VS_TIME -> DataProvenance.CALCULATED
            AnalysisSeriesType.VERTICAL_SPEED_VS_TIME -> DataProvenance.CALCULATED
            AnalysisSeriesType.HEADING_VS_TIME -> DataProvenance.CALCULATED
            AnalysisSeriesType.ALTITUDE_VS_DISTANCE -> DataProvenance.MIXED
        }

        val reasonIfUnavailable = when {
            (type == AnalysisSeriesType.ALTITUDE_VS_TIME || type == AnalysisSeriesType.ALTITUDE_VS_DISTANCE) &&
                !track.hasElevation -> "No <ele> elevation data recorded in GPX."
            (type == AnalysisSeriesType.SPEED_VS_TIME || type == AnalysisSeriesType.VERTICAL_SPEED_VS_TIME) &&
                !track.hasTimestamps -> "No <time> timestamps recorded in GPX to derive speed/vertical rate."
            type == AnalysisSeriesType.VERTICAL_SPEED_VS_TIME && !track.hasElevation ->
                "No <ele> elevation data recorded to compute vertical speed."
            else -> null
        }

        val series = decimateAndFinalizeSeries(
            type = type,
            trackId = track.name,
            trackLabel = track.name,
            provenance = provenance,
            rawPoints = rawPoints,
            allowNegativeY = (type == AnalysisSeriesType.VERTICAL_SPEED_VS_TIME),
            fixedBoundsY = if (type == AnalysisSeriesType.HEADING_VS_TIME) 0.0 to 360.0 else null,
            overrideUnavailableReason = reasonIfUnavailable
        )
        return series
    }

    /**
     * Memory-efficient min-max bucket decimation preserving segment boundaries and missing-data gaps.
     */
    private fun decimateAndFinalizeSeries(
        type: AnalysisSeriesType,
        trackId: String,
        trackLabel: String,
        provenance: DataProvenance,
        rawPoints: List<AnalysisChartPoint>,
        allowNegativeY: Boolean,
        fixedBoundsY: Pair<Double, Double>?,
        overrideUnavailableReason: String? = null
    ): AnalysisChartSeries {
        val validValues = rawPoints.mapNotNull { it.y }
        if (validValues.isEmpty()) {
            val minX = rawPoints.firstOrNull()?.x ?: 0.0
            val maxX = rawPoints.lastOrNull()?.x?.coerceAtLeast(minX + 1.0) ?: 1.0
            return AnalysisChartSeries(
                type = type,
                trackId = trackId,
                trackLabel = trackLabel,
                provenance = DataProvenance.UNAVAILABLE,
                points = emptyList(),
                minX = minX,
                maxX = maxX,
                minY = 0.0,
                maxY = 100.0,
                hasValidData = false,
                hasGaps = rawPoints.isNotEmpty(),
                unavailableReason = overrideUnavailableReason ?: "Insufficient recorded data for ${type.title}."
            )
        }

        val hasGaps = rawPoints.any { it.y == null } ||
            rawPoints.zipWithNext().any { (a, b) -> a.segmentId != b.segmentId }

        val decimated = downsamplePreservingGaps(rawPoints, MAX_CHART_RENDER_POINTS)
        val minX = rawPoints.first().x
        val maxX = rawPoints.last().x.coerceAtLeast(minX + 0.01)

        val (minY, maxY) = if (fixedBoundsY != null) {
            fixedBoundsY
        } else {
            val rMin = validValues.min()
            val rMax = validValues.max()
            val span = (rMax - rMin).coerceAtLeast(10.0)
            val pad = span * 0.12
            val low = if (allowNegativeY) {
                rMin - pad
            } else {
                (rMin - pad * 0.4).coerceAtLeast(0.0)
            }
            low to (rMax + pad)
        }

        return AnalysisChartSeries(
            type = type,
            trackId = trackId,
            trackLabel = trackLabel,
            provenance = provenance,
            points = decimated,
            minX = minX,
            maxX = maxX,
            minY = minY,
            maxY = maxY.coerceAtLeast(minY + 1.0),
            hasValidData = true,
            hasGaps = hasGaps
        )
    }

    private fun downsamplePreservingGaps(
        raw: List<AnalysisChartPoint>,
        maxPoints: Int
    ): List<AnalysisChartPoint> {
        if (raw.size <= maxPoints) return raw

        val out = ArrayList<AnalysisChartPoint>(maxPoints)
        val targetBuckets = (maxPoints / 2).coerceAtLeast(32)
        val bucketSize = raw.size.toDouble() / targetBuckets

        var b = 0
        while (b < targetBuckets) {
            val start = (b * bucketSize).toInt().coerceIn(0, raw.lastIndex)
            val end = (((b + 1) * bucketSize).toInt()).coerceIn(start + 1, raw.size)

            var hasGap = false
            var minPt: AnalysisChartPoint? = null
            var maxPt: AnalysisChartPoint? = null
            var firstSeg = raw[start].segmentId
            var segChanged = false

            for (i in start until end) {
                val p = raw[i]
                if (p.segmentId != firstSeg) {
                    segChanged = true
                }
                val y = p.y
                if (y == null) {
                    hasGap = true
                } else {
                    if (minPt == null || y < minPt.y!!) minPt = p
                    if (maxPt == null || y > maxPt.y!!) maxPt = p
                }
            }

            if (hasGap && minPt == null) {
                out.add(raw[start])
            } else {
                if (minPt != null && maxPt != null) {
                    if (minPt.x <= maxPt.x) {
                        out.add(minPt)
                        if (maxPt !== minPt) out.add(maxPt)
                    } else {
                        out.add(maxPt)
                        if (minPt !== maxPt) out.add(minPt)
                    }
                }
                if (hasGap || segChanged) {
                    // Insert an explicit null-Y marker at bucket end so renderers break the polyline
                    out.add(raw[end - 1].copy(y = null))
                }
            }
            b++
        }
        return out
    }

    private fun downsampleAcmiGeo(samples: List<TelemetrySample>): List<ComparisonGeoPoint> {
        if (samples.isEmpty()) return emptyList()
        val step = ((samples.size - 1) / MAX_COMPARISON_GEO_POINTS + 1).coerceAtLeast(1)
        val out = ArrayList<ComparisonGeoPoint>(min(samples.size, MAX_COMPARISON_GEO_POINTS + 2))
        for (i in samples.indices) {
            if (step > 1 && i != 0 && i != samples.lastIndex && i % step != 0) continue
            val s = samples[i]
            out.add(ComparisonGeoPoint(s.latitude, s.longitude, 0))
        }
        return out
    }

    private fun downsampleGpxGeo(track: GpxTrack): List<ComparisonGeoPoint> {
        val pts = track.points
        if (pts.isEmpty()) return emptyList()
        val step = ((pts.size - 1) / MAX_COMPARISON_GEO_POINTS + 1).coerceAtLeast(1)
        val out = ArrayList<ComparisonGeoPoint>(min(pts.size, MAX_COMPARISON_GEO_POINTS + 2))
        for (i in pts.indices) {
            val pt = pts[i]
            val segBoundary = i > 0 && pts[i - 1].segmentIndex != pt.segmentIndex
            if (step > 1 && i != 0 && i != pts.lastIndex && !segBoundary && i % step != 0) continue
            out.add(ComparisonGeoPoint(pt.latitude, pt.longitude, pt.segmentIndex))
        }
        return out
    }

    private fun emptyStatistics(label: String): FlightStatisticsSummary = FlightStatisticsSummary(
        sourceLabel = label,
        durationSeconds = null,
        durationProvenance = DataProvenance.UNAVAILABLE,
        trackDistanceKm = 0.0,
        trackDistanceNm = 0.0,
        minAltitudeMeters = null,
        maxAltitudeMeters = null,
        maxSpeedKnots = null,
        speedProvenance = DataProvenance.UNAVAILABLE,
        averageGroundSpeedKnots = null,
        avgGroundSpeedProvenance = DataProvenance.UNAVAILABLE,
        maxClimbRateFpm = null,
        maxClimbRateMps = null,
        maxDescentRateFpm = null,
        maxDescentRateMps = null,
        verticalRateProvenance = DataProvenance.UNAVAILABLE,
        recordedPointCount = 0
    )
}
