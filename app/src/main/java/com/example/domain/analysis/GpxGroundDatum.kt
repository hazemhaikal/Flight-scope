package com.example.domain.analysis

import com.example.domain.model.GpxTrackPoint

/**
 * Estimates the ground elevation of an aircraft-like GPX track from the track itself (no terrain data
 * exists in the app). It returns a datum only when the track shows a clear ground-then-flight
 * signature: a slow phase (under [SLOW_KT]) at the start or end, and a later fast phase
 * (over [FAST_KT]) that climbs at least [MIN_CLIMB_M] above that slow-phase elevation. Otherwise null, and
 * callers keep their existing behavior (for example cars and hikers that follow terrain).
 * GPS elevation is noisy, so the datum is a median and the result is an estimate.
 */
object GpxGroundDatum {
    const val SLOW_KT = 15.0
    const val FAST_KT = 40.0
    const val MIN_CLIMB_M = 60.0
    const val DEADBAND_M = 10.0

    private var cachedKey: List<GpxTrackPoint>? = null
    private var cachedValue: Double? = null

    /** Cached by list identity, because the renderer asks for every point on every frame. */
    fun forTrack(points: List<GpxTrackPoint>): Double? {
        if (cachedKey === points) return cachedValue
        val v = compute(points)
        cachedKey = points; cachedValue = v
        return v
    }

    fun compute(points: List<GpxTrackPoint>): Double? {
        if (points.size < 20) return null
        val n = points.size
        val edge = maxOf(5, n / 5)
        fun slowElevations(range: IntRange): List<Double> = range.mapNotNull { i ->
            val p = points[i]
            val s = p.calculatedGroundSpeedKnots
            val e = p.elevationMeters
            if (s != null && e != null && s < SLOW_KT) e else null
        }
        val slow = slowElevations(0 until edge) + slowElevations((n - edge) until n)
        if (slow.size < 5) return null
        val datum = slow.sorted()[slow.size / 2]
        val climbs = points.any { p ->
            val e = p.elevationMeters; val s = p.calculatedGroundSpeedKnots
            e != null && s != null && s > FAST_KT && e - datum >= MIN_CLIMB_M
        }
        return if (climbs) datum else null
    }

    /**
     * Estimated height above the inferred ground datum in metres. Values within DEADBAND_M of the datum are
     * treated as 0 (GPS elevation noise); above it the full difference is used, with no systematic subtraction.
     * This is an inference from the track itself, not measured height or terrain data.
     */
    fun heightAboveGroundM(elevationM: Double, datumM: Double): Double =
        (elevationM - datumM).let { if (it <= DEADBAND_M) 0.0 else it }
}
