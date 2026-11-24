package com.example.domain.model

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure GPX GPS track point.
 * Distinguishes strictly between MEASURED GPS fields (lat, lon, elevation, timestamp)
 * and CALCULATED kinematics (ground speed, track direction over ground).
 * Does NOT invent aircraft pitch, roll, true heading, IAS, Mach, or airframe data.
 */
data class GpxTrackPoint(
    val latitude: Double,
    val longitude: Double,
    val elevationMeters: Double?,
    val epochMillis: Long?,
    val relativeSeconds: Double,
    val segmentIndex: Int,
    val calculatedGroundSpeedKnots: Double?,
    val calculatedTrackDeg: Double?
) {
    val elevationFeet: Double? get() = elevationMeters?.let { it * 3.28084 }
}

enum class GpxTrackKind(val label: String) {
    TRACK("TRACK"),
    ROUTE("ROUTE")
}

data class GpxWaypoint(
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val elevationMeters: Double?,
    val epochMillis: Long?,
    val description: String? = null
) {
    val elevationFeet: Double? get() = elevationMeters?.let { it * 3.28084 }
}

data class GpxTrack(
    val name: String,
    val segmentCount: Int,
    val totalRawPointCount: Int,
    val points: List<GpxTrackPoint>,
    val hasTimestamps: Boolean,
    val hasElevation: Boolean,
    val startEpochMillis: Long?,
    val endEpochMillis: Long?,
    val durationSeconds: Double,
    val minElevationMeters: Double?,
    val maxElevationMeters: Double?,
    val totalDistanceKm: Double,
    val kind: GpxTrackKind = GpxTrackKind.TRACK,
    val shape: AircraftShape = AircraftShape.inferFromTrack(name, ""),
    val aircraftType: String = shape.label,
    val originalName: String = name
) {
    val maxCalculatedSpeedKnots: Double?
        get() {
            var maxSpd: Double? = null
            for (pt in points) {
                val spd = pt.calculatedGroundSpeedKnots
                if (spd != null && (maxSpd == null || spd > maxSpd)) {
                    maxSpd = spd
                }
            }
            return maxSpd
        }
}

data class GpxRecording(
    val id: String,
    val title: String,
    val gpxVersion: String,
    val fileName: String,
    val fileSizeBytes: Long,
    val tracks: List<GpxTrack>,
    val waypoints: List<GpxWaypoint> = emptyList(),
    val referenceLat: Double,
    val referenceLon: Double,
    val rawHeaderPreview: String = ""
) {
    val primaryTrack: GpxTrack get() = tracks.first()
    val primaryTrackOrNull: GpxTrack? get() = tracks.firstOrNull()

    fun selectedTrack(index: Int): GpxTrack? = tracks.getOrNull(index) ?: tracks.firstOrNull()

    val trackCount: Int get() = tracks.count { it.kind == GpxTrackKind.TRACK }
    val routeCount: Int get() = tracks.count { it.kind == GpxTrackKind.ROUTE }
    val totalRawPointAllTracks: Int get() = tracks.sumOf { it.totalRawPointCount }
    val totalDistanceAllTracksKm: Double get() = tracks.sumOf { it.totalDistanceKm }
    val hasAnyElevation: Boolean get() = tracks.any { it.hasElevation } || waypoints.any { it.elevationMeters != null }
    val hasAnyTimestamps: Boolean get() = tracks.any { it.hasTimestamps } || waypoints.any { it.epochMillis != null }
}

enum class CompatibilityStatus(val label: String) {
    SYNC_COMPATIBLE("Coordinates & Timestamps Compatible"),
    SPATIAL_ONLY("Coordinates Compatible (No Overlapping Timestamps)"),
    INCOMPATIBLE_COORDS("Incompatible Geographic Coordinates (>250 km apart)"),
    MISSING_TIMESTAMPS("Coordinates Compatible (Timestamp Sync Unavailable)")
}

data class AcmiGpxAssociation(
    val acmiRecordingId: String,
    val gpxRecordingId: String,
    val syncByTimestamp: Boolean = true
)

data class GpxCompatibilityReport(
    val status: CompatibilityStatus,
    val distanceBetweenCentersKm: Double,
    val acmiStartEpochMs: Long?,
    val gpxStartEpochMs: Long?,
    val timeOverlapSeconds: Double?
)

object GpxCompatibilityAnalyzer {

    fun evaluate(
        acmi: FlightRecording,
        gpx: GpxRecording,
        selectedTrackIndex: Int = 0
    ): GpxCompatibilityReport {
        val distKm = haversineKm(
            acmi.referenceLat,
            acmi.referenceLon,
            gpx.referenceLat,
            gpx.referenceLon
        )
        val acmiStart = acmi.referenceTimeEpochMs
        val acmiEnd = acmiStart?.let { it + (acmi.durationSeconds * 1000.0).toLong() }
        val gpxTrack = gpx.selectedTrack(selectedTrackIndex)
        val gpxStart = gpxTrack?.startEpochMillis ?: gpx.waypoints.mapNotNull { it.epochMillis }.minOrNull()
        val gpxEnd = gpxTrack?.endEpochMillis ?: gpx.waypoints.mapNotNull { it.epochMillis }.maxOrNull()

        if (distKm > 250.0) {
            return GpxCompatibilityReport(
                status = CompatibilityStatus.INCOMPATIBLE_COORDS,
                distanceBetweenCentersKm = distKm,
                acmiStartEpochMs = acmiStart,
                gpxStartEpochMs = gpxStart,
                timeOverlapSeconds = null
            )
        }

        if (acmiStart == null || acmiEnd == null || gpxStart == null || gpxEnd == null) {
            return GpxCompatibilityReport(
                status = CompatibilityStatus.MISSING_TIMESTAMPS,
                distanceBetweenCentersKm = distKm,
                acmiStartEpochMs = acmiStart,
                gpxStartEpochMs = gpxStart,
                timeOverlapSeconds = null
            )
        }

        val overlapStart = maxOf(acmiStart, gpxStart)
        val overlapEnd = minOf(acmiEnd, gpxEnd)
        val overlapSec = (overlapEnd - overlapStart) / 1000.0

        val status = if (overlapSec > 0.0) {
            CompatibilityStatus.SYNC_COMPATIBLE
        } else {
            CompatibilityStatus.SPATIAL_ONLY
        }

        return GpxCompatibilityReport(
            status = status,
            distanceBetweenCentersKm = distKm,
            acmiStartEpochMs = acmiStart,
            gpxStartEpochMs = gpxStart,
            timeOverlapSeconds = overlapSec.takeIf { it > 0.0 }
        )
    }

    fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return r * c
    }
}

object GpxInterpolator {

    /**
     * Interpolates GPX position & elevation along [relativeSeconds].
     * Does NOT interpolate across distinct track segments or invent speed/track when unavailable.
     */
    fun sampleAtRelativeTime(track: GpxTrack, timeSeconds: Double): GpxTrackPoint? {
        val pts = track.points
        if (pts.isEmpty()) return null
        if (timeSeconds <= pts.first().relativeSeconds) return pts.first()
        if (timeSeconds >= pts.last().relativeSeconds) return pts.last()

        var low = 0
        var high = pts.lastIndex
        while (low <= high) {
            val mid = (low + high) ushr 1
            val v = pts[mid].relativeSeconds
            when {
                v < timeSeconds -> low = mid + 1
                v > timeSeconds -> high = mid - 1
                else -> return pts[mid]
            }
        }

        val i1 = low.coerceIn(1, pts.lastIndex)
        val i0 = i1 - 1
        val p0 = pts[i0]
        val p1 = pts[i1]
        if (p0.segmentIndex != p1.segmentIndex) {
            return if ((timeSeconds - p0.relativeSeconds) <= (p1.relativeSeconds - timeSeconds)) p0 else p1
        }
        val dt = p1.relativeSeconds - p0.relativeSeconds
        if (dt <= 1e-6) return p0
        val t = ((timeSeconds - p0.relativeSeconds) / dt).coerceIn(0.0, 1.0)

        val interpEle = if (p0.elevationMeters != null && p1.elevationMeters != null) {
            p0.elevationMeters + (p1.elevationMeters - p0.elevationMeters) * t
        } else {
            p0.elevationMeters ?: p1.elevationMeters
        }
        val interpEpoch = if (p0.epochMillis != null && p1.epochMillis != null) {
            p0.epochMillis + ((p1.epochMillis - p0.epochMillis) * t).toLong()
        } else {
            p0.epochMillis ?: p1.epochMillis
        }

        return GpxTrackPoint(
            latitude = p0.latitude + (p1.latitude - p0.latitude) * t,
            longitude = p0.longitude + (p1.longitude - p0.longitude) * t,
            elevationMeters = interpEle,
            epochMillis = interpEpoch,
            relativeSeconds = timeSeconds,
            segmentIndex = p0.segmentIndex,
            calculatedGroundSpeedKnots = p1.calculatedGroundSpeedKnots ?: p0.calculatedGroundSpeedKnots,
            calculatedTrackDeg = p1.calculatedTrackDeg ?: p0.calculatedTrackDeg
        )
    }

    /**
     * Resolves GPX position at an absolute UTC epoch timestamp (for ACMI + GPX sync).
     * Returns null if GPX lacks timestamps or [targetEpochMillis] is outside its recorded span.
     */
    fun sampleAtEpochMillis(track: GpxTrack, targetEpochMillis: Long): GpxTrackPoint? {
        val start = track.startEpochMillis ?: return null
        val end = track.endEpochMillis ?: return null
        if (!track.hasTimestamps || targetEpochMillis < start || targetEpochMillis > end) {
            return null
        }
        val relSec = (targetEpochMillis - start) / 1000.0
        return sampleAtRelativeTime(track, relSec)
    }
}
