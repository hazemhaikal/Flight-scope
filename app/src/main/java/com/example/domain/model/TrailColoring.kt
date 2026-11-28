package com.example.domain.model

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** How flight trails are colored. TRACK = the aircraft's own color. SPEED / ALTITUDE = per-vertex color ramp (Tacview-style). */
enum class TrailColorMode(val label: String) {
    TRACK("TRAIL: TRACK"),
    SPEED("TRAIL: SPEED"),
    ALTITUDE("TRAIL: ALT");

    fun next(): TrailColorMode = entries[(ordinal + 1) % entries.size]
}

/** Pure helpers for the trail color ramp and value range, kept free of GL so they can be unit tested. */
object TrailColoring {
    /** Ramp stops, low to high: blue, cyan, green, yellow, red. */
    private val STOPS = arrayOf(
        floatArrayOf(0.10f, 0.25f, 1.00f),
        floatArrayOf(0.00f, 0.85f, 1.00f),
        floatArrayOf(0.10f, 0.90f, 0.20f),
        floatArrayOf(1.00f, 0.90f, 0.10f),
        floatArrayOf(1.00f, 0.15f, 0.10f)
    )

    /** Normalized position of [v] inside [min]..[max], clamped to 0..1. A flat range maps to 0.5. */
    fun normalize(v: Float, min: Float, max: Float): Float {
        val span = max - min
        if (!(span > 1e-6f) || v.isNaN()) return 0.5f
        return ((v - min) / span).coerceIn(0f, 1f)
    }

    /** Writes the ramp color for t in 0..1 into out[off..off+2]. */
    fun ramp(t: Float, out: FloatArray, off: Int) {
        val x = t.coerceIn(0f, 1f) * (STOPS.size - 1)
        val i = x.toInt().coerceAtMost(STOPS.size - 2)
        val f = x - i
        for (c in 0..2) out[off + c] = STOPS[i][c] + (STOPS[i + 1][c] - STOPS[i][c]) * f
    }

    /** Min and max of the finite values, or null when there are none. */
    fun range(values: FloatArray, count: Int = values.size): Pair<Float, Float>? {
        var lo = Float.POSITIVE_INFINITY
        var hi = Float.NEGATIVE_INFINITY
        for (i in 0 until count) {
            val v = values[i]
            if (v.isNaN() || v.isInfinite()) continue
            if (v < lo) lo = v
            if (v > hi) hi = v
        }
        return if (lo <= hi) lo to hi else null
    }

    fun value(s: TelemetrySample, mode: TrailColorMode): Float = when (mode) {
        TrailColorMode.SPEED -> s.groundSpeedKnots.toFloat()
        TrailColorMode.ALTITUDE -> s.altitudeMeters.toFloat()
        TrailColorMode.TRACK -> 0f
    }

    fun value(p: GpxTrackPoint, mode: TrailColorMode): Float = when (mode) {
        TrailColorMode.SPEED -> p.calculatedGroundSpeedKnots?.toFloat() ?: Float.NaN
        TrailColorMode.ALTITUDE -> p.elevationMeters?.toFloat() ?: Float.NaN
        TrailColorMode.TRACK -> 0f
    }

    fun rangeOf(track: AircraftTrack, mode: TrailColorMode): Pair<Float, Float>? {
        if (mode == TrailColorMode.TRACK) return null
        val v = FloatArray(track.samples.size) { value(track.samples[it], mode) }
        return range(v)
    }

    fun rangeOf(track: GpxTrack, mode: TrailColorMode): Pair<Float, Float>? {
        if (mode == TrailColorMode.TRACK) return null
        val v = FloatArray(track.points.size) { value(track.points[it], mode) }
        return range(v)
    }
}

/** App-wide trail color mode (Compose state, display only). */
object TrailColorPrefs {
    var mode by mutableStateOf(TrailColorMode.TRACK)
    fun cycle() { mode = mode.next() }
}
