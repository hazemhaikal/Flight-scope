package com.example

import com.example.domain.model.SceneLighting
import com.example.domain.model.StarField
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StarFieldTest {
    @Test fun starsAppearOnlyAfterSunsetAndFullyAtNight() {
        assertEquals(0f, StarField.visibility(30.0), 0f)
        assertEquals(0f, StarField.visibility(-1.0), 0f)
        val dusk = StarField.visibility(-6.0)
        assertTrue(dusk > 0.2f && dusk < 0.8f)
        assertEquals(1f, StarField.visibility(-12.0), 0f)
        assertEquals(1f, StarField.visibility(-40.0), 0f)
        var prev = -1f
        for (el in 0 downTo -20) { val v = StarField.visibility(el.toDouble()); assertTrue(v >= prev); prev = v }
    }

    @Test fun starDataIsDeterministicUnitVectorsWithBrightness() {
        val a = StarField.generate(); val b = StarField.generate()
        assertTrue(a.contentEquals(b))
        assertEquals((StarField.FIELD_STARS + StarField.BAND_STARS) * 4, a.size)
        for (i in a.indices step 4) {
            val l = Math.sqrt((a[i] * a[i] + a[i + 1] * a[i + 1] + a[i + 2] * a[i + 2]).toDouble())
            assertEquals(1.0, l, 1e-3)
            assertTrue(a[i + 3] in 0.1f..1f)
        }
        val upper = (0 until a.size / 4).count { a[it * 4 + 1] > 0f }
        assertTrue(upper > a.size / 4 / 3)
    }

    @Test fun aircraftStayBrightAtNight() {
        val night = SceneLighting.at(-40.0, 0.0)
        val ac = SceneLighting.aircraftTint(night.tint)
        for (c in ac) assertTrue("aircraft tint $c", c >= 0.8f)
        assertTrue(night.tint[0] < 0.4f) // terrain itself is still dark
        val day = SceneLighting.aircraftTint(SceneLighting.at(60.0, 180.0).tint)
        for (c in day) assertEquals(1f, c, 1e-4f)
    }

    @Test fun dumpStarsForReplica() {
        val f = java.io.File(System.getProperty("java.io.tmpdir"), "star_field.txt")
        f.writeText(StarField.generate().toList().joinToString(","))
    }
}
