package com.example.domain.model

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Radar overlay around the selected aircraft: range rings (horizontal, at its altitude) and a forward radar cone. */
enum class RadarMode(val label: String, val rings: Boolean, val cone: Boolean) {
    OFF("RADAR: OFF", false, false),
    RINGS("RADAR: RINGS", true, false),
    CONE("RADAR: CONE", false, true),
    BOTH("RADAR: RINGS+CONE", true, true);

    fun next(): RadarMode = entries[(ordinal + 1) % entries.size]
}

object RadarRanges {
    private val AVIATION_NM = doubleArrayOf(5.0, 10.0, 25.0, 50.0)
    private val METRIC_KM = doubleArrayOf(10.0, 20.0, 50.0, 100.0)
    const val SIZE = 4

    fun km(index: Int, metric: Boolean): Float {
        val i = index.coerceIn(0, SIZE - 1)
        return if (metric) METRIC_KM[i].toFloat() else (AVIATION_NM[i] * 1.852).toFloat()
    }

    fun label(index: Int, metric: Boolean): String {
        val i = index.coerceIn(0, SIZE - 1)
        return if (metric) "%d km".format(METRIC_KM[i].toInt()) else "%d NM".format(AVIATION_NM[i].toInt())
    }
}

/** Fixed radar cone aperture (Tacview-like default sector). */
object RadarCone {
    const val AZIMUTH_HALF_DEG = 60f
    const val ELEVATION_HALF_DEG = 20f
}

/** App-wide overlay choices (Compose state, display only). */
object OverlayPrefs {
    var radarMode by mutableStateOf(RadarMode.OFF)
    var radarRangeIndex by mutableStateOf(1)
    /** Aircraft id of the comparison target; blank = off. The reference is the selected aircraft. */
    var compareAircraftId by mutableStateOf("")
    fun cycleRange() { radarRangeIndex = (radarRangeIndex + 1) % RadarRanges.SIZE }
}
