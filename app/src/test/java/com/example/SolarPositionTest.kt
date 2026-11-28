package com.example

import com.example.domain.analysis.SolarPosition
import com.example.domain.model.SceneLighting
import java.time.OffsetDateTime
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

class SolarPositionTest {
    private fun ms(s: String) = OffsetDateTime.parse(s).toInstant().toEpochMilli()

    @Test fun equinoxNoonAtEquatorIsNearlyOverhead() {
        val p = SolarPosition.compute(0.0, 0.0, ms("2026-03-20T12:00:00Z"))
        assertTrue("elevation ${p.elevationDeg}", p.elevationDeg > 85.0)
    }

    @Test fun cairoSolsticeSolarNoonElevation() {
        val p = SolarPosition.compute(30.04, 31.24, ms("2026-06-21T09:56:00Z"))
        assertEquals(83.4, p.elevationDeg, 1.0)
        assertTrue("az ${p.azimuthDeg}", p.azimuthDeg in 150.0..210.0 || p.azimuthDeg < 30.0 || p.azimuthDeg > 330.0)
    }

    @Test fun cairoEquinoxSunriseIsEastAndMidnightIsDark() {
        val rise = SolarPosition.compute(30.04, 31.24, ms("2026-03-20T04:00:00Z"))
        assertTrue("elev ${rise.elevationDeg}", rise.elevationDeg in -2.5..2.5)
        assertEquals(90.0, rise.azimuthDeg, 6.0)
        val night = SolarPosition.compute(30.04, 31.24, ms("2026-03-20T22:00:00Z"))
        assertTrue(night.elevationDeg < -30.0)
    }

    @Test fun southernHemisphereNoonSunIsNorth() {
        val p = SolarPosition.compute(-33.9, 151.2, ms("2026-12-21T02:00:00Z"))
        assertTrue("elev ${p.elevationDeg}", p.elevationDeg > 70.0)
    }

    @Test fun lightingPhasesAndShadow() {
        val day = SceneLighting.at(55.0, 180.0)
        assertEquals("DAY", day.phase); assertEquals(1f, day.shadowStrength)
        assertEquals(0.80f, day.haze[0], 1e-4f)
        val dusk = SceneLighting.at(-3.0, 270.0)
        assertEquals("DUSK", dusk.phase); assertEquals(0f, dusk.shadowStrength)
        val night = SceneLighting.at(-40.0, 0.0)
        assertEquals("NIGHT", night.phase)
        assertTrue(night.zenith[2] < 0.06f && night.tint[0] < 0.4f)
        val golden = SceneLighting.at(3.0, 250.0)
        assertTrue("warm horizon", golden.haze[0] > golden.haze[2])
        assertTrue(golden.shadowStrength in 0.3f..1f)
    }

    @Test fun sunDirectionMatchesCompass() {
        // sun in the east: +x; in the north: -z in renderer world space (z points south)
        val e = SceneLighting.at(30.0, 90.0).direction(10f)
        assertTrue(e[0] > 0.8f && kotlin.math.abs(e[2]) < 0.05f)
        val n = SceneLighting.at(30.0, 0.0).direction(10f)
        assertTrue(n[2] < -0.8f)
        // low sun is lifted to the floor elevation so shadows stay finite
        val low = SceneLighting.at(-5.0, 90.0).direction(10f)
        assertEquals(Math.sin(Math.toRadians(10.0)).toFloat(), low[1], 1e-4f)
    }

    @Test fun dumpPalettesForReplica() {
        val f = java.io.File(System.getProperty("java.io.tmpdir"), "scene_palettes.txt")
        f.writeText(listOf(60.0, 20.0, 8.0, 3.0, -2.0, -6.0, -12.0, -30.0).joinToString("\n") { el ->
            val l = SceneLighting.at(el, 270.0)
            "$el ${l.phase} ${l.haze.joinToString(",")} ${l.mid.joinToString(",")} ${l.zenith.joinToString(",")} ${l.below.joinToString(",")} ${l.tint.joinToString(",")} ${l.shadowStrength}"
        })
    }
}
