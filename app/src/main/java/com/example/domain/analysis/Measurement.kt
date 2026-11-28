package com.example.domain.analysis

import com.example.domain.model.GpxCompatibilityAnalyzer
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Result of measuring from sample A to sample B on one track. Every value is computed from the
 * recorded coordinates, altitudes and timestamps. A field is null when its inputs are missing.
 */
data class Measurement(
    val indexA: Int,
    val indexB: Int,
    /** Great-circle (haversine, sphere R = 6371 km) distance along the ground. */
    val distanceKm: Double,
    /** Initial bearing from A to B in degrees [0, 360). Null when A and B are within 1 m. */
    val bearingDeg: Double?,
    /** B minus A, metres. Null unless both samples have an altitude. */
    val altitudeDiffM: Double?,
    /** B minus A, seconds, signed. Null unless both samples have a timestamp. */
    val elapsedSeconds: Double?,
    /** True 3D chord between the two points on a sphere of radius R + recorded altitude. */
    val slantKm: Double?,
    /** Sum of leg lengths between A and B along the recorded samples, skipping segment breaks. */
    val pathKm: Double,
    /** Number of segment breaks between A and B whose gap is NOT included in pathKm. */
    val pathGapsSkipped: Int,
    /** Endpoint displacement / elapsed. Not a traveled-path speed. Null when elapsed missing or under 0.5 s. */
    val netSpeedKnots: Double?,
    /** pathKm / elapsed. Null when elapsed missing or under 0.5 s. */
    val averageGroundSpeedKnots: Double?,
    /** altitude difference / elapsed, ft/min. Null when elapsed or altitude is missing or elapsed under 0.5 s. */
    val averageVerticalSpeedFpm: Double?
) {
    val distanceNm: Double get() = distanceKm / 1.852
    val altitudeDiffFt: Double? get() = altitudeDiffM?.let { it * 3.28084 }
}

object MeasurementEngine {
    private const val MIN_ELAPSED_S = 0.5
    private const val MIN_BEARING_DISTANCE_KM = 0.001

    fun measure(source: ChartSource, a: Int, b: Int): Measurement? {
        val n = source.sampleCount
        if (a !in 0 until n || b !in 0 until n) return null
        val lat1 = source.latAt(a); val lon1 = source.lonAt(a)
        val lat2 = source.latAt(b); val lon2 = source.lonAt(b)
        val d = GpxCompatibilityAnalyzer.haversineKm(lat1, lon1, lat2, lon2)
        val bearing = if (d >= MIN_BEARING_DISTANCE_KM) bearing(lat1, lon1, lat2, lon2) else null
        val altA = source.valueAt(ChartChannel.ALTITUDE, a)
        val altB = source.valueAt(ChartChannel.ALTITUDE, b)
        val dAlt = if (altA != null && altB != null) altB - altA else null
        val tA = source.timeAt(a)
        val tB = source.timeAt(b)
        val dt = if (tA != null && tB != null) tB - tA else null
        val slant = if (altA != null && altB != null) chordKm(d, altA, altB) else null
        var path = 0.0; var gaps = 0
        for (k in minOf(a, b) until maxOf(a, b)) {
            if (source.segmentAt(k) != source.segmentAt(k + 1)) gaps++
            else path += GpxCompatibilityAnalyzer.haversineKm(source.latAt(k), source.lonAt(k), source.latAt(k + 1), source.lonAt(k + 1))
        }
        val usableDt = dt?.takeIf { abs(it) >= MIN_ELAPSED_S }
        val net = usableDt?.let { d * 1000.0 / abs(it) * 1.943844 }
        val gs = usableDt?.let { path * 1000.0 / abs(it) * 1.943844 }
        val vs = if (usableDt != null && dAlt != null) dAlt / usableDt * 196.8504 else null
        return Measurement(a, b, d, bearing, dAlt, dt, slant, path, gaps, net, gs, vs)
    }

    /** Chord between points at radius R+alt1 and R+alt2 separated by surface arc [arcKm] at R. */
    fun chordKm(arcKm: Double, alt1M: Double, alt2M: Double): Double {
        val r = 6371.0
        val r1 = r + alt1M / 1000.0; val r2 = r + alt2M / 1000.0
        val theta = arcKm / r
        return sqrt(maxOf(0.0, (r1 - r2) * (r1 - r2) + 4 * r1 * r2 * sin(theta / 2) * sin(theta / 2)))
    }

    /** Forward azimuth in degrees [0, 360). Works for negative longitudes and across the antimeridian. */
    fun bearing(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1); val p2 = Math.toRadians(lat2)
        val dl = Math.toRadians(lon2 - lon1)
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    /** Index of the sample closest in time to [timeSeconds], or null when the source has no time axis. */
    fun nearestIndexAtTime(source: ChartSource, timeSeconds: Double): Int? {
        if (!source.hasTimeAxis || source.sampleCount == 0) return null
        var best = -1; var bestD = Double.POSITIVE_INFINITY
        for (i in 0 until source.sampleCount) {
            val t = source.timeAt(i) ?: continue
            val d = abs(t - timeSeconds)
            if (d < bestD) { bestD = d; best = i }
        }
        return best.takeIf { it >= 0 }
    }
}
