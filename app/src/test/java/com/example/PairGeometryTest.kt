package com.example

import com.example.domain.analysis.PairGeometry
import com.example.domain.model.RadarMode
import com.example.domain.model.RadarRanges
import com.example.domain.model.TelemetrySample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PairGeometryTest {
    private fun s(lat: Double, lon: Double, alt: Double) = TelemetrySample(
        timestampSeconds = 0.0, latitude = lat, longitude = lon, altitudeMeters = alt, radarAltMeters = null,
        tasKnots = 0.0, iasKnots = 0.0, mach = 0.0, headingDeg = 0.0, pitchDeg = 0.0, rollDeg = 0.0,
        verticalSpeedFpm = 0.0, gLoad = 1.0, fuelPercent = null
    )

    private val kmPerDegLat = 111.195

    @Test fun targetDueNorthTenKm() {
        val a = s(30.0, 31.0, 100.0)
        val b = s(30.0 + 10.0 / kmPerDegLat, 31.0, 100.0)
        val r = PairGeometry.compute(a, b, null, null, 1.0, 90.0)
        assertEquals(10.0, r.slantKm, 0.01); assertEquals(10.0, r.groundKm, 0.01)
        assertEquals(0.0, r.bearingTrueDeg, 0.01)
        assertEquals(-90.0, r.bearingRelativeDeg, 0.01) // nose east, target north = 90 deg to the left
        assertEquals(0.0, r.deltaAltMeters, 1e-6)
        assertNull(r.timeToCpaSeconds)
    }

    @Test fun bearingEastAndAltitudeDifference() {
        val a = s(30.0, 31.0, 100.0)
        val kmPerDegLon = kmPerDegLat * Math.cos(Math.toRadians(30.0))
        val b = s(30.0, 31.0 + 3.0 / kmPerDegLon, 1100.0)
        val r = PairGeometry.compute(a, b, null, null, 1.0, 0.0)
        assertEquals(90.0, r.bearingTrueDeg, 0.01)
        assertEquals(90.0, r.bearingRelativeDeg, 0.01)
        assertEquals(1000.0, r.deltaAltMeters, 1e-6)
        assertEquals(Math.sqrt(3.0 * 3.0 + 1.0), r.slantKm, 0.01)
    }

    @Test fun closureAndClosestApproachForHeadOnTarget() {
        val a = s(30.0, 31.0, 100.0)
        val b = s(30.0 + 10.0 / kmPerDegLat, 31.0, 100.0)
        // B moves 0.1 km/s (about 194 kt) south toward A in 1 s
        val b2 = s(30.0 + 9.9 / kmPerDegLat, 31.0, 100.0)
        val r = PairGeometry.compute(a, b, a, b2, 1.0, 0.0)
        assertEquals(194.4, r.closureKnots, 0.5)
        assertEquals(194.4, r.relativeSpeedKnots, 0.5)
        assertNotNull(r.timeToCpaSeconds)
        assertEquals(100.0, r.timeToCpaSeconds!!, 0.5)
        assertEquals(0.0, r.cpaKm!!, 0.02)
    }

    @Test fun openingWhenTargetMovesAway() {
        val a = s(30.0, 31.0, 100.0)
        val b = s(30.0 + 10.0 / kmPerDegLat, 31.0, 100.0)
        val b2 = s(30.0 + 10.1 / kmPerDegLat, 31.0, 100.0)
        val r = PairGeometry.compute(a, b, a, b2, 1.0, 0.0)
        assertTrue(r.closureKnots < -190.0)
        assertNull(r.cpaKm)
    }

    @Test fun normalizeAngle() {
        assertEquals(-170.0, PairGeometry.normalize180(190.0), 1e-9)
        assertEquals(170.0, PairGeometry.normalize180(-190.0), 1e-9)
    }

    @Test fun radarModesAndRanges() {
        assertEquals(RadarMode.RINGS, RadarMode.OFF.next())
        assertEquals(RadarMode.OFF, RadarMode.BOTH.next())
        assertTrue(RadarMode.BOTH.rings && RadarMode.BOTH.cone && !RadarMode.RINGS.cone && !RadarMode.CONE.rings)
        assertEquals(18.52f, RadarRanges.km(1, false), 0.01f) // 10 NM
        assertEquals(20f, RadarRanges.km(1, true), 0.01f)
        assertEquals("10 NM", RadarRanges.label(1, false))
        assertEquals("100 km", RadarRanges.label(99, true)) // index clamps to the last entry
    }
}
