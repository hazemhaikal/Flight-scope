package com.example.domain.analysis

import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/** Sun azimuth (degrees clockwise from true north) and elevation above the horizon (degrees). */
data class SunPosition(val azimuthDeg: Double, val elevationDeg: Double)

/**
 * Sun position from UTC time and place, using the NOAA solar position equations (accurate to a fraction of a degree
 * for modern dates). A small refraction correction is applied near the horizon.
 */
object SolarPosition {
    fun compute(latDeg: Double, lonDeg: Double, epochMs: Long): SunPosition {
        val jd = epochMs / 86_400_000.0 + 2440587.5
        val t = (jd - 2451545.0) / 36525.0
        val l0 = (280.46646 + t * (36000.76983 + t * 0.0003032)).mod(360.0)
        val m = 357.52911 + t * (35999.05029 - 0.0001537 * t)
        val mr = Math.toRadians(m)
        val e = 0.016708634 - t * (0.000042037 + 0.0000001267 * t)
        val c = sin(mr) * (1.914602 - t * (0.004817 + 0.000014 * t)) +
            sin(2 * mr) * (0.019993 - 0.000101 * t) + sin(3 * mr) * 0.000289
        val trueLong = l0 + c
        val omega = 125.04 - 1934.136 * t
        val lambda = trueLong - 0.00569 - 0.00478 * sin(Math.toRadians(omega))
        val eps0 = 23.0 + (26.0 + (21.448 - t * (46.815 + t * (0.00059 - t * 0.001813))) / 60.0) / 60.0
        val eps = eps0 + 0.00256 * cos(Math.toRadians(omega))
        val decl = asin(sin(Math.toRadians(eps)) * sin(Math.toRadians(lambda)))
        val y = tan(Math.toRadians(eps) / 2).let { it * it }
        val l0r = Math.toRadians(l0)
        val eqTimeMin = 4.0 * Math.toDegrees(
            y * sin(2 * l0r) - 2 * e * sin(mr) + 4 * e * y * sin(mr) * cos(2 * l0r) -
                0.5 * y * y * sin(4 * l0r) - 1.25 * e * e * sin(2 * mr)
        )
        val utcMinutes = (epochMs.mod(86_400_000L)) / 60_000.0
        val trueSolarTime = (utcMinutes + eqTimeMin + 4.0 * lonDeg).mod(1440.0)
        var hourAngle = trueSolarTime / 4.0 - 180.0
        if (hourAngle < -180.0) hourAngle += 360.0
        val ha = Math.toRadians(hourAngle)
        val lat = Math.toRadians(latDeg)
        val cosZ = (sin(lat) * sin(decl) + cos(lat) * cos(decl) * cos(ha)).coerceIn(-1.0, 1.0)
        val zenith = Math.toDegrees(kotlin.math.acos(cosZ))
        var elevation = 90.0 - zenith
        // Refraction (NOAA approximation)
        if (elevation < 85.0) {
            val te = tan(Math.toRadians(elevation))
            val corr = when {
                elevation > 5.0 -> 58.1 / te - 0.07 / (te * te * te) + 0.000086 / (te * te * te * te * te)
                elevation > -0.575 -> 1735.0 + elevation * (-518.2 + elevation * (103.4 + elevation * (-12.79 + elevation * 0.711)))
                else -> -20.772 / te
            }
            elevation += corr / 3600.0
        }
        val az = Math.toDegrees(atan2(sin(ha), cos(ha) * sin(lat) - tan(decl) * cos(lat))) + 180.0
        return SunPosition(az.mod(360.0), elevation)
    }
}
