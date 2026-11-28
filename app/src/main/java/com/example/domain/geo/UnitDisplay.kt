package com.example.domain.geo

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

enum class UnitSystem { AVIATION, METRIC }

/**
 * App-wide display unit system (Compose state). AVIATION: ft, kt, NM, ft/min. METRIC: m, km/h, km, m/s.
 * Display only: recordings, exports and calculations stay in their stored units.
 */
object UnitDisplay {
    var system by mutableStateOf(UnitSystem.AVIATION)
    fun toggle() { system = if (system == UnitSystem.AVIATION) UnitSystem.METRIC else UnitSystem.AVIATION }
    val label: String get() = if (system == UnitSystem.AVIATION) "FT KT NM" else "M KM/H KM"
    val metric: Boolean get() = system == UnitSystem.METRIC

    const val FT_PER_M = 3.28084
    const val KMH_PER_KT = 1.852
    const val MS_PER_KT = 0.514444
    const val KM_PER_NM = 1.852

    fun altitudeM(m: Double): String = if (metric) String.format(Locale.US, "%,d m", Math.round(m)) else String.format(Locale.US, "%,d ft", Math.round(m * FT_PER_M))
    fun altitudeFt(ft: Double): String = altitudeM(ft / FT_PER_M)
    fun altitudeMsl(m: Double): String = altitudeM(m) + " MSL"
    fun altitudeValue(ft: Double): Double = if (metric) ft / FT_PER_M else ft
    fun altitudeUnit(): String = if (metric) "m" else "ft"
    fun speedKt(kt: Double, decimals: Int = 0): String =
        if (metric) String.format(Locale.US, "%.${decimals}f km/h", kt * KMH_PER_KT) else String.format(Locale.US, "%.${decimals}f kt", kt)
    fun speedValue(kt: Double): Double = if (metric) kt * KMH_PER_KT else kt
    fun speedUnit(): String = if (metric) "km/h" else "kt"
    fun distanceKm(km: Double, decimals: Int = 2): String =
        if (metric) String.format(Locale.US, "%.${decimals}f km", km) else String.format(Locale.US, "%.${decimals}f NM", km / KM_PER_NM)
    fun distanceNm(nm: Double, decimals: Int = 2): String = distanceKm(nm * KM_PER_NM, decimals)
    fun verticalSpeedFpm(fpm: Double, signed: Boolean = true): String {
        val s = if (signed) "+" else ""
        return if (metric) String.format(Locale.US, "%${s}.1f m/s", fpm * 0.00508) else String.format(Locale.US, "%${s}.0f fpm", fpm)
    }
    fun verticalSpeedValue(fpm: Double): Double = if (metric) fpm * 0.00508 else fpm
    fun verticalSpeedUnit(): String = if (metric) "m/s" else "fpm"
}
