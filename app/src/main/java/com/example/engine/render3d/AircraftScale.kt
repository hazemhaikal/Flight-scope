package com.example.engine.render3d

import com.example.domain.model.AircraftShape

/**
 * World scale of the aircraft mesh (km per mesh unit; the mesh half-span is about 1 unit).
 * The mesh is a stylized shape; ~TYPE scale is only approximately the size of the type (not verified physical scale).
 */
object AircraftScale {
    const val MODE_TRUE = 0.5f
    const val MODE_FIT = 1.0f
    const val MODE_MARKER = 1.8f
    const val MODE_MARKER_2X = 2.8f

    // Measured body z-extent (nose to tail, mesh units) of the named rotorcraft meshes.
    private const val MI24_LEN = 2.18f
    private const val AH64_LEN = 2.28f
    private const val CH47_LEN = 2.25f
    private const val KA52_LEN = 1.96f

    /** Approximate typical wingspan and length in metres (rounded values recalled for the type, not source-verified) of the type each mesh stands for. */
    fun realSpanLengthMeters(shape: AircraftShape): Pair<Float, Float> = when (shape) {
        AircraftShape.F16_VIPER -> 0f to 15.03f
        AircraftShape.F22_RAPTOR -> 0f to 18.9f
        AircraftShape.SU27_FLANKER -> 14.0f to 20.6f
        AircraftShape.SU27_SUKHOI -> 0f to 21.9f // approximate overall length of the Su-27 (recalled, not source-verified)
        AircraftShape.STEALTH_GENERIC -> 13.56f to 18.9f // generic stealth fighter silhouette, F-22 class size (approximate)
        AircraftShape.DELTA_MIRAGE -> 9.1f to 14.4f
        AircraftShape.COMMERCIAL_AIRLINER -> 35.8f to 37.6f
        AircraftShape.HELICOPTER -> 16.4f to 19.8f
        // Named rotorcraft: span 0 means 'fit by length only' (rotors are not part of the body extents).
        AircraftShape.MI24_HIND -> 0f to 17.5f   // fuselage length (globalsecurity.org Mi-24 specs)
        AircraftShape.AH64_APACHE -> 0f to 17.73f // overall length (vertipedia.vtol.org AH-64)
        AircraftShape.CH47_CHINOOK -> 0f to 15.6f // fuselage length (boeing.com H-47 page)
        AircraftShape.KA52_ALLIGATOR -> 0f to 14.2f // airframe length (vertipedia.vtol.org Ka-52)
        AircraftShape.RAFALE -> 0f to 15.27f // seaforces.org Rafale technical data
        AircraftShape.MIRAGE2000 -> 0f to 14.36f // fas.org / milavia.net Mirage 2000C
        AircraftShape.CASA_C295 -> 25.81f to 24.5f // airpower.gv.at / Airbus Military C295 spec
        AircraftShape.C130_HERCULES -> 0f to 29.3f // af.mil C-130 fact sheet (E/H/J)
    }

    /** Measured mesh extents in mesh units (span along X, length along Z), from the vertex data. */
    private fun meshSpanLengthUnits(shape: AircraftShape): Pair<Float, Float> = when (shape) {
        AircraftShape.F16_VIPER -> 0f to 2.10f
        AircraftShape.F22_RAPTOR -> 0f to 2.10f
        AircraftShape.SU27_FLANKER -> 2.32f to 2.16f
        AircraftShape.SU27_SUKHOI -> 0f to 2.16f
        AircraftShape.STEALTH_GENERIC -> 2.24f to 2.10f
        AircraftShape.DELTA_MIRAGE -> 2.12f to 2.08f
        AircraftShape.COMMERCIAL_AIRLINER -> 2.87f to 2.68f
        AircraftShape.HELICOPTER -> 1.04f to 2.18f
        AircraftShape.MI24_HIND -> 0f to MI24_LEN
        AircraftShape.AH64_APACHE -> 0f to AH64_LEN
        AircraftShape.CH47_CHINOOK -> 0f to CH47_LEN
        AircraftShape.KA52_ALLIGATOR -> 0f to KA52_LEN
        AircraftShape.RAFALE -> 0f to 2.86f
        AircraftShape.MIRAGE2000 -> 0f to 2.88f
        AircraftShape.CASA_C295 -> 2.54f to 2.44f
        AircraftShape.C130_HERCULES -> 0f to 2.44f
    }

    /**
     * The meshes are stylized, so span and length cannot both match a real type. The scale is the
     * geometric mean fit: sqrt(real span * real length / (mesh span * mesh length)).
     */
    @Suppress("UNUSED_PARAMETER")
    fun trueScaleKm(shape: AircraftShape, meshHalfSpan: Float): Float {
        val (rs, rl) = realSpanLengthMeters(shape)
        val (ms, ml) = meshSpanLengthUnits(shape)
        if (rs == 0f) return rl / ml / 1000f
        return kotlin.math.sqrt(rs * rl / (ms * ml)) / 1000f
    }

    fun label(mode: Float): String = when {
        mode < 0.75f -> "SIZE ~TYPE"
        mode < 1.3f -> "SIZE FIT"
        mode < 2.2f -> "SIZE MARK"
        else -> "SIZE MARK 2x"
    }

    fun nextMode(cur: Float): Float = when {
        cur < 0.75f -> MODE_MARKER
        cur < 1.3f -> MODE_TRUE
        cur < 2.2f -> MODE_MARKER_2X
        else -> MODE_FIT
    }

    /**
     * ~TYPE: approximate typical size of the type, however small it looks. FIT: never smaller than 3 percent of the
     * camera distance, so it GROWS with camera distance and equals ~TYPE size only when zoomed in.
     * MARKER: the old oversized icon (at least ~290 m across), kept as an option.
     */
    fun worldScaleKm(shape: AircraftShape, meshHalfSpan: Float, camDistKm: Float, mode: Float, selectedBoost: Float = 1f): Float {
        val truth = trueScaleKm(shape, meshHalfSpan)
        return when {
            mode < 0.75f -> truth
            mode < 1.3f -> maxOf(truth, camDistKm * 0.03f)
            else -> (camDistKm * 0.055f).coerceIn(0.14f, 0.85f) * selectedBoost * (mode / 1f).coerceIn(0.5f, 4.0f)
        }
    }
}
