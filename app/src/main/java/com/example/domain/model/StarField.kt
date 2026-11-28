package com.example.domain.model

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Procedural night-sky star data: x, y, z (unit direction, y up) and a brightness 0.2..1 per star, plus a faint Milky Way band. */
object StarField {
    const val FIELD_STARS = 1100
    const val BAND_STARS = 800

    /** Fraction of star brightness shown for a sun elevation: 0 in daylight and civil twilight, 1 from nautical twilight on. */
    fun visibility(sunElevationDeg: Double): Float =
        (((-sunElevationDeg - 2.0) / 10.0).coerceIn(0.0, 1.0)).toFloat().let { it * it * (3f - 2f * it) }

    fun generate(seed: Long = 20261128L): FloatArray {
        val rnd = java.util.Random(seed)
        val out = FloatArray((FIELD_STARS + BAND_STARS) * 4)
        var i = 0
        for (n in 0 until FIELD_STARS) {
            val y = rnd.nextDouble() * 2 - 1
            val a = rnd.nextDouble() * 2 * Math.PI
            val r = sqrt(1 - y * y)
            // brightness: many faint stars, few bright ones
            val b = (0.2 + 0.8 * Math.pow(rnd.nextDouble(), 3.2)).toFloat()
            out[i++] = (r * cos(a)).toFloat(); out[i++] = y.toFloat(); out[i++] = (r * sin(a)).toFloat(); out[i++] = b
        }
        // Milky Way: faint stars clustered around a great circle with normal nx
        val nx = doubleArrayOf(0.35, 0.80, 0.49)
        val nl = sqrt(nx[0] * nx[0] + nx[1] * nx[1] + nx[2] * nx[2])
        val n = doubleArrayOf(nx[0] / nl, nx[1] / nl, nx[2] / nl)
        // two orthonormal vectors u, v spanning the band plane
        var ux = -n[1]; var uy = n[0]; var uz = 0.0
        val ul = sqrt(ux * ux + uy * uy); ux /= ul; uy /= ul
        val vx = n[1] * uz - n[2] * uy; val vy = n[2] * ux - n[0] * uz; val vz = n[0] * uy - n[1] * ux
        for (k in 0 until BAND_STARS) {
            val a = rnd.nextDouble() * 2 * Math.PI
            val off = rnd.nextGaussian() * 0.11
            var px = cos(a) * ux + sin(a) * vx + off * n[0]
            var py = cos(a) * uy + sin(a) * vy + off * n[1]
            var pz = cos(a) * uz + sin(a) * vz + off * n[2]
            val l = sqrt(px * px + py * py + pz * pz); px /= l; py /= l; pz /= l
            val b = (0.14 + 0.22 * rnd.nextDouble()).toFloat()
            out[i++] = px.toFloat(); out[i++] = py.toFloat(); out[i++] = pz.toFloat(); out[i++] = b
        }
        return out
    }
}
