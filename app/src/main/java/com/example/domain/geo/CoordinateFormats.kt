package com.example.domain.geo

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atanh
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.math.cosh

enum class CoordinateStyle { DMS, UTM }

/** App-wide coordinate display style (Compose state, so readouts recompose when it changes). Display only; recordings and exports keep decimal degrees. */
object CoordinateDisplay {
    var style by mutableStateOf(CoordinateStyle.DMS)
    fun toggle() { style = if (style == CoordinateStyle.DMS) CoordinateStyle.UTM else CoordinateStyle.DMS }
    val label: String get() = if (style == CoordinateStyle.DMS) "DD MM SS" else "UTM"
    fun format(lat: Double, lon: Double): String = CoordinateFormats.format(style, lat, lon)
}

object CoordinateFormats {
    fun format(style: CoordinateStyle, lat: Double, lon: Double): String =
        if (style == CoordinateStyle.UTM) utm(lat, lon) else dms(lat, lon)

    /** One axis as degrees, minutes, seconds (0.1 s resolution, about 3 m), carrying rounding into minutes and degrees. */
    fun dmsAxis(value: Double, positive: String, negative: String): String {
        val tenths = Math.round(abs(value) * 3600.0 * 10.0)
        val deg = tenths / 36000
        val min = (tenths % 36000) / 600
        val secTenths = tenths % 600
        val hemi = if (value < 0.0 && tenths != 0L) negative else positive
        return String.format(Locale.US, "%d°%02d'%02d.%d\"%s", deg, min, secTenths / 10, secTenths % 10, hemi)
    }

    fun dms(lat: Double, lon: Double): String = dmsAxis(lat, "N", "S") + " " + dmsAxis(lon, "E", "W")

    /** UTM (WGS84) for the standard zone grid including the Norway and Svalbard exceptions. Outside 80S..84N the UPS area is not covered. */
    fun utm(lat: Double, lon: Double): String {
        if (lat < -80.0 || lat > 84.0 || lat.isNaN() || lon.isNaN()) return dms(lat, lon)
        val lonN = ((lon + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
        var zone = floor((lonN + 180.0) / 6.0).toInt() + 1
        if (lat >= 56.0 && lat < 64.0 && lonN >= 3.0 && lonN < 12.0) zone = 32
        if (lat >= 72.0 && lat < 84.0) {
            zone = when {
                lonN >= 0.0 && lonN < 9.0 -> 31
                lonN >= 9.0 && lonN < 21.0 -> 33
                lonN >= 21.0 && lonN < 33.0 -> 35
                lonN >= 33.0 && lonN < 42.0 -> 37
                else -> zone
            }
        }
        val lon0 = Math.toRadians((zone - 1) * 6.0 - 180.0 + 3.0)
        val a = 6378137.0
        val f = 1.0 / 298.257223563
        val k0 = 0.9996
        val n = f / (2.0 - f)
        val aa = a / (1.0 + n) * (1.0 + n * n / 4.0 + n * n * n * n / 64.0)
        val a1 = n / 2.0 - 2.0 * n * n / 3.0 + 5.0 * n * n * n / 16.0
        val a2 = 13.0 * n * n / 48.0 - 3.0 * n * n * n / 5.0
        val a3 = 61.0 * n * n * n / 240.0
        val phi = Math.toRadians(lat)
        val lam = Math.toRadians(lonN) - lon0
        val e = sqrt(f * (2.0 - f))
        val t = sinh(atanh(sin(phi)) - e * atanh(e * sin(phi)))
        val xiP = atan(t / cos(lam))
        val etaP = atanh(sin(lam) / sqrt(1.0 + t * t))
        val xi = xiP + a1 * sin(2 * xiP) * cosh(2 * etaP) + a2 * sin(4 * xiP) * cosh(4 * etaP) + a3 * sin(6 * xiP) * cosh(6 * etaP)
        val eta = etaP + a1 * cos(2 * xiP) * sinh(2 * etaP) + a2 * cos(4 * xiP) * sinh(4 * etaP) + a3 * cos(6 * xiP) * sinh(6 * etaP)
        val easting = 500000.0 + k0 * aa * eta
        var northing = k0 * aa * xi
        if (lat < 0.0) northing += 10000000.0
        val bands = "CDEFGHJKLMNPQRSTUVWX"
        val band = bands[(((lat + 80.0) / 8.0).toInt()).coerceIn(0, bands.length - 1)]
        return String.format(Locale.US, "%d%c %d E %d N", zone, band, Math.round(easting), Math.round(northing))
    }
}
