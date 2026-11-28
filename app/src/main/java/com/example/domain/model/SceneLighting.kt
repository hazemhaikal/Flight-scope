package com.example.domain.model

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Scene lighting source: sun and sky computed from the recording's time and place, or the original fixed daylight. */
enum class LightMode(val label: String) {
    AUTO("LIGHT: AUTO"),
    DAY("LIGHT: FIXED DAY");

    fun next(): LightMode = if (this == AUTO) DAY else AUTO
}

object LightPrefs {
    var mode by mutableStateOf(LightMode.AUTO)
}

/** Sky, tint and shadow settings for one sun elevation. Colours are linear 0..1 RGB, stylised not physical. */
class SceneLight(
    val sunAzimuthDeg: Float,
    val sunElevationDeg: Float,
    val haze: FloatArray,
    val mid: FloatArray,
    val zenith: FloatArray,
    val below: FloatArray,
    /** Multiplies the lit colour of terrain and aircraft (sun colour and overall brightness). */
    val tint: FloatArray,
    /** 0 = no ground shadow (sun below horizon), 1 = full. */
    val shadowStrength: Float,
    val phase: String
) {
    /** Unit vector towards the sun in renderer world space (x east, y up, z south), elevation floored at [minElevationDeg]. */
    fun direction(minElevationDeg: Float): FloatArray {
        val el = Math.toRadians(maxOf(sunElevationDeg, minElevationDeg).toDouble())
        val az = Math.toRadians(sunAzimuthDeg.toDouble())
        return floatArrayOf(
            (kotlin.math.cos(el) * kotlin.math.sin(az)).toFloat(),
            kotlin.math.sin(el).toFloat(),
            (-kotlin.math.cos(el) * kotlin.math.cos(az)).toFloat()
        )
    }
}

object SceneLighting {
    private class Key(val el: Float, val haze: FloatArray, val mid: FloatArray, val zen: FloatArray, val below: FloatArray, val tint: FloatArray)
    private fun k(el: Float, h: FloatArray, m: FloatArray, z: FloatArray, b: FloatArray, t: FloatArray) = Key(el, h, m, z, b, t)
    private fun c(r: Float, g: Float, b: Float) = floatArrayOf(r, g, b)

    private val KEYS = listOf(
        k(-18f, c(.06f, .08f, .14f), c(.03f, .045f, .10f), c(.012f, .018f, .05f), c(.04f, .05f, .08f), c(.30f, .34f, .50f)),
        k(-12f, c(.14f, .17f, .30f), c(.07f, .09f, .20f), c(.03f, .04f, .11f), c(.08f, .09f, .14f), c(.36f, .40f, .56f)),
        k(-6f, c(.45f, .36f, .50f), c(.16f, .19f, .36f), c(.06f, .09f, .22f), c(.18f, .17f, .24f), c(.52f, .48f, .62f)),
        k(-2f, c(.95f, .50f, .35f), c(.45f, .35f, .55f), c(.14f, .20f, .42f), c(.30f, .26f, .32f), c(.80f, .60f, .58f)),
        k(3f, c(1.0f, .72f, .45f), c(.70f, .58f, .68f), c(.28f, .36f, .62f), c(.50f, .45f, .45f), c(1.0f, .78f, .60f)),
        k(12f, c(.90f, .88f, .86f), c(.52f, .66f, .86f), c(.22f, .40f, .72f), c(.58f, .62f, .64f), c(1.0f, .95f, .88f)),
        k(30f, c(.80f, .88f, .95f), c(.45f, .67f, .91f), c(.17f, .38f, .74f), c(.60f, .67f, .70f), c(1f, 1f, 1f))
    )

    /** The original fixed daylight look. */
    val FIXED_DAY: SceneLight = at(60.0, 40.0).let {
        SceneLight(40f, 60f, it.haze, it.mid, it.zenith, it.below, it.tint, 1f, "DAY")
    }

    /** Aircraft keep most of their brightness whatever the light, so they stay clearly visible at night. */
    fun aircraftTint(tint: FloatArray): FloatArray = FloatArray(3) { tint[it] + (1f - tint[it]) * 0.8f }

    private fun mix(a: FloatArray, b: FloatArray, f: Float) = FloatArray(3) { a[it] + (b[it] - a[it]) * f }

    fun phaseName(elevationDeg: Double): String = when {
        elevationDeg >= 10.0 -> "DAY"
        elevationDeg >= 0.0 -> "GOLDEN"
        elevationDeg >= -6.0 -> "DUSK"
        elevationDeg >= -12.0 -> "TWILIGHT"
        else -> "NIGHT"
    }

    fun at(elevationDeg: Double, azimuthDeg: Double): SceneLight {
        val e = elevationDeg.toFloat().coerceIn(KEYS.first().el, KEYS.last().el)
        var i = 0
        while (i < KEYS.size - 2 && e > KEYS[i + 1].el) i++
        val a = KEYS[i]; val b = KEYS[i + 1]
        val f = ((e - a.el) / (b.el - a.el)).coerceIn(0f, 1f)
        val sh = ((elevationDeg.toFloat() + 1f) / 7f).coerceIn(0f, 1f)
        return SceneLight(
            azimuthDeg.toFloat(), elevationDeg.toFloat(),
            mix(a.haze, b.haze, f), mix(a.mid, b.mid, f), mix(a.zen, b.zen, f), mix(a.below, b.below, f), mix(a.tint, b.tint, f),
            sh * sh * (3f - 2f * sh), phaseName(elevationDeg)
        )
    }
}
