package com.example.domain.analysis

import com.example.domain.model.AircraftTrack
import com.example.domain.model.TelemetryInterpolator
import com.example.domain.model.TelemetrySample
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sqrt

/** Geometry between a reference aircraft A and a target aircraft B at one instant (Tacview-style comparison readout). */
data class PairReadout(
    /** 3D straight-line distance A to B, km. */
    val slantKm: Double,
    /** Horizontal distance, km. */
    val groundKm: Double,
    /** True bearing from A to B, degrees 0..360. */
    val bearingTrueDeg: Double,
    /** Bearing relative to A's heading, -180..180 (positive = to the right of A's nose). */
    val bearingRelativeDeg: Double,
    /** B altitude minus A altitude, meters (positive = B above A). */
    val deltaAltMeters: Double,
    /** Magnitude of the relative velocity vector, knots. */
    val relativeSpeedKnots: Double,
    /** Rate the range shrinks, knots. Positive = closing, negative = opening. */
    val closureKnots: Double,
    /** Seconds to closest approach (null when not closing). */
    val timeToCpaSeconds: Double?,
    /** Distance at closest approach, km (null when not closing). */
    val cpaKm: Double?
)

object PairGeometry {
    private const val KM_PER_DEG = 111.195
    private const val KNOTS_PER_KMS = 1943.844 // km/s to knots

    private class Enu(val e: Double, val n: Double, val u: Double)

    private fun enu(s: TelemetrySample, lat0: Double, lon0: Double, alt0: Double) = Enu(
        e = (s.longitude - lon0) * KM_PER_DEG * cos(Math.toRadians(lat0)),
        n = (s.latitude - lat0) * KM_PER_DEG,
        u = (s.altitudeMeters - alt0) / 1000.0
    )

    fun normalize180(d: Double): Double {
        var x = d % 360.0
        if (x > 180.0) x -= 360.0
        if (x < -180.0) x += 360.0
        return x
    }

    /**
     * [a] and [b] are the samples now; [a2] and [b2] are the same aircraft [dtSeconds] later (or earlier, dt may be negative),
     * used to get velocities. Pass null to treat that aircraft as stationary.
     */
    fun compute(
        a: TelemetrySample, b: TelemetrySample,
        a2: TelemetrySample?, b2: TelemetrySample?,
        dtSeconds: Double, headingADeg: Double
    ): PairReadout {
        val lat0 = a.latitude; val lon0 = a.longitude; val alt0 = a.altitudeMeters
        val pb = enu(b, lat0, lon0, alt0)
        val ground = hypot(pb.e, pb.n)
        val slant = sqrt(pb.e * pb.e + pb.n * pb.n + pb.u * pb.u)
        val brgTrue = (Math.toDegrees(atan2(pb.e, pb.n)) + 360.0) % 360.0

        // velocities in km/s
        fun vel(p: TelemetrySample, p2: TelemetrySample?): DoubleArray {
            if (p2 == null || dtSeconds == 0.0) return doubleArrayOf(0.0, 0.0, 0.0)
            val x0 = enu(p, lat0, lon0, alt0); val x1 = enu(p2, lat0, lon0, alt0)
            return doubleArrayOf((x1.e - x0.e) / dtSeconds, (x1.n - x0.n) / dtSeconds, (x1.u - x0.u) / dtSeconds)
        }
        val va = vel(a, a2); val vb = vel(b, b2)
        val vr = doubleArrayOf(vb[0] - va[0], vb[1] - va[1], vb[2] - va[2])
        val vmag = sqrt(vr[0] * vr[0] + vr[1] * vr[1] + vr[2] * vr[2])
        val dot = pb.e * vr[0] + pb.n * vr[1] + pb.u * vr[2]
        val closure = if (slant > 1e-6) -dot / slant else 0.0

        var tcpa: Double? = null; var cpa: Double? = null
        if (vmag > 1e-9 && dot < 0.0) {
            val t = -dot / (vmag * vmag)
            val ce = pb.e + vr[0] * t; val cn = pb.n + vr[1] * t; val cu = pb.u + vr[2] * t
            tcpa = t; cpa = sqrt(ce * ce + cn * cn + cu * cu)
        }
        return PairReadout(
            slantKm = slant, groundKm = ground,
            bearingTrueDeg = brgTrue,
            bearingRelativeDeg = normalize180(brgTrue - headingADeg),
            deltaAltMeters = pb.u * 1000.0,
            relativeSpeedKnots = vmag * KNOTS_PER_KMS,
            closureKnots = closure * KNOTS_PER_KMS,
            timeToCpaSeconds = tcpa, cpaKm = cpa
        )
    }

    /** Readout of [target] seen from [reference] at [timeSeconds], or null if either is not active then. */
    fun at(reference: AircraftTrack, target: AircraftTrack, timeSeconds: Double): PairReadout? {
        val a = TelemetryInterpolator.sampleAt(reference, timeSeconds) ?: return null
        val b = TelemetryInterpolator.sampleAt(target, timeSeconds) ?: return null
        var dt = 1.0
        var a2 = TelemetryInterpolator.sampleAt(reference, timeSeconds + dt)
        var b2 = TelemetryInterpolator.sampleAt(target, timeSeconds + dt)
        if (a2 == null || b2 == null) {
            dt = -1.0
            a2 = TelemetryInterpolator.sampleAt(reference, timeSeconds + dt)
            b2 = TelemetryInterpolator.sampleAt(target, timeSeconds + dt)
        }
        val heading = a.recordedHeadingDeg ?: a.calculatedTrackDeg ?: a.headingDeg
        return compute(a, b, a2, b2, dt, heading)
    }
}
