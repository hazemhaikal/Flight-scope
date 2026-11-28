package com.example

import com.example.domain.model.TrailColorMode
import com.example.domain.model.TrailColoring
import com.example.engine.render3d.CaptureSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrailColoringTest {
    @Test fun normalizeClampsAndHandlesFlatRange() {
        assertEquals(0f, TrailColoring.normalize(-5f, 0f, 10f), 1e-6f)
        assertEquals(1f, TrailColoring.normalize(50f, 0f, 10f), 1e-6f)
        assertEquals(0.5f, TrailColoring.normalize(5f, 0f, 10f), 1e-6f)
        assertEquals(0.5f, TrailColoring.normalize(3f, 3f, 3f), 1e-6f)
        assertEquals(0.5f, TrailColoring.normalize(Float.NaN, 0f, 10f), 1e-6f)
    }

    @Test fun rampEndpointsAreBlueAndRedAndMidIsGreenish() {
        val c = FloatArray(3)
        TrailColoring.ramp(0f, c, 0)
        assertTrue(c[2] > c[0] && c[2] > 0.9f)           // blue at the low end
        TrailColoring.ramp(1f, c, 0)
        assertTrue(c[0] > 0.9f && c[2] < 0.2f)           // red at the high end
        TrailColoring.ramp(0.5f, c, 0)
        assertTrue(c[1] > c[0] && c[1] > c[2])           // green dominant in the middle
        TrailColoring.ramp(7f, c, 0)                      // out of range is clamped, no crash
        assertTrue(c[0] > 0.9f)
    }

    @Test fun rampIsContinuous() {
        val a = FloatArray(3); val b = FloatArray(3)
        var t = 0f
        while (t < 0.99f) {
            TrailColoring.ramp(t, a, 0); TrailColoring.ramp(t + 0.01f, b, 0)
            for (k in 0..2) assertTrue(Math.abs(a[k] - b[k]) < 0.1f)
            t += 0.01f
        }
    }

    @Test fun rangeSkipsNaNAndReportsMinMax() {
        val r = TrailColoring.range(floatArrayOf(Float.NaN, 40f, 10f, 90f, Float.POSITIVE_INFINITY))
        assertNotNull(r)
        assertEquals(10f, r!!.first, 0f); assertEquals(90f, r.second, 0f)
        assertNull(TrailColoring.range(floatArrayOf(Float.NaN, Float.NaN)))
    }

    @Test fun modeCyclesThroughAllThree() {
        assertEquals(TrailColorMode.SPEED, TrailColorMode.TRACK.next())
        assertEquals(TrailColorMode.ALTITUDE, TrailColorMode.SPEED.next())
        assertEquals(TrailColorMode.TRACK, TrailColorMode.ALTITUDE.next())
    }

    @Test fun captureSizeKeepsAspectAndAlignment() {
        val (w, h) = CaptureSize.fit(2400, 1080)
        assertTrue(w <= 1280 && w % 16 == 0 && h % 16 == 0)
        assertEquals(2400f / 1080f, w.toFloat() / h, 0.05f)
        val (w2, h2) = CaptureSize.fit(800, 400)
        assertEquals(800, w2); assertEquals(400, h2)
        val (w3, h3) = CaptureSize.fit(10, 10)
        assertTrue(w3 >= 16 && h3 >= 16)
    }
}
