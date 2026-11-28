package com.example.domain.analysis

import com.example.domain.model.GpxTrackPoint
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2

/**
 * ESTIMATED aircraft attitude for display only, used when the file has no recorded pitch/roll.
 * Pitch is the flight-path angle (climb or descent angle of the path), roll is the bank a coordinated
 * turn would need at the observed speed and turn rate. Both are NOT recorded values. Because GPS
 * derived rates are noise at low speed, the estimate fades linearly to level between
 * [FADE_OUT_BELOW_MS] and [FULL_STRENGTH_AT_MS]. This is a noise filter, not a taxi detector: it says
 * nothing about whether the aircraft is on the ground.
 */
object AttitudeEstimator {
    /** Below this speed GPS-derived turn rate and climb angle are mostly noise: estimate fully faded to level. */
    const val FADE_OUT_BELOW_MS = 5.0
    /** At or above this speed the estimate is used at full strength. */
    const val FULL_STRENGTH_AT_MS = 20.0
    private const val G = 9.80665
    private const val MAX_PITCH = 30.0
    private const val MAX_ROLL = 70.0

    data class Att(val pitchDeg: Double, val rollDeg: Double)

    /** [turnRateRadPerSec] is positive for a right turn (heading increasing). */
    fun estimate(speedMs: Double, turnRateRadPerSec: Double, verticalSpeedMs: Double): Att {
        if (!speedMs.isFinite() || speedMs <= FADE_OUT_BELOW_MS) return Att(0.0, 0.0)
        val w = ((speedMs - FADE_OUT_BELOW_MS) / (FULL_STRENGTH_AT_MS - FADE_OUT_BELOW_MS)).coerceIn(0.0, 1.0)
        val pitch = Math.toDegrees(atan2(if (verticalSpeedMs.isFinite()) verticalSpeedMs else 0.0, speedMs))
            .coerceIn(-MAX_PITCH, MAX_PITCH)
        val roll = Math.toDegrees(atan(speedMs * (if (turnRateRadPerSec.isFinite()) turnRateRadPerSec else 0.0) / G))
            .coerceIn(-MAX_ROLL, MAX_ROLL)
        return Att(pitch * w, roll * w)
    }

    /** Exponential smoothing so GPS jitter does not flicker the model. */
    fun smooth(prev: Att?, next: Att, alpha: Double = 0.4): Att =
        if (prev == null) next else Att(prev.pitchDeg + (next.pitchDeg - prev.pitchDeg) * alpha, prev.rollDeg + (next.rollDeg - prev.rollDeg) * alpha)

    /** Estimate at [index] from a window of +-2 points in the same segment. Level when data is missing. */
    fun forGpx(points: List<GpxTrackPoint>, index: Int): Att {
        if (points.size < 3 || index !in points.indices) return Att(0.0, 0.0)
        val seg = points[index].segmentIndex
        var k0 = index; var k1 = index
        while (k0 > 0 && index - k0 < 2 && points[k0 - 1].segmentIndex == seg) k0--
        while (k1 < points.lastIndex && k1 - index < 2 && points[k1 + 1].segmentIndex == seg) k1++
        val a = points[k0]; val b = points[k1]
        val dt = b.relativeSeconds - a.relativeSeconds
        if (k1 == k0 || dt < 0.5) return Att(0.0, 0.0)
        val speedKt = points[index].calculatedGroundSpeedKnots ?: return Att(0.0, 0.0)
        val h0 = a.calculatedTrackDeg; val h1 = b.calculatedTrackDeg
        val turn = if (h0 != null && h1 != null) Math.toRadians(((h1 - h0 + 540.0) % 360.0) - 180.0) / dt else 0.0
        val vs = if (a.elevationMeters != null && b.elevationMeters != null) (b.elevationMeters - a.elevationMeters) / dt else 0.0
        return estimate(speedKt / 1.943844, turn, vs)
    }
}
