package com.example

import com.example.domain.analysis.RecordingOverlayText
import com.example.domain.geo.CoordinateDisplay
import com.example.domain.geo.CoordinateStyle
import com.example.domain.geo.UnitDisplay
import com.example.domain.geo.UnitSystem
import com.example.engine.render3d.OverlayPainter
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingOverlayTextTest {
    @After fun reset() { UnitDisplay.system = UnitSystem.AVIATION; CoordinateDisplay.style = CoordinateStyle.DMS }

    private fun lines() = RecordingOverlayText.build(
        callsign = "RED1", type = "Mi-24", altitudeMeters = 1000.0, speedKnots = 100.0, speedLabel = "GS",
        headingDeg = 45.4, verticalSpeedFpm = -500.0, lat = 30.5, lon = 31.25, timeSeconds = 3725.0
    )

    @Test fun aviationUnitsAndDmsByDefault() {
        val l = lines()
        assertEquals("RED1  Mi-24", l[0])
        assertTrue(l[1], l[1].contains("ALT 3,281 ft") && l[1].contains("GS 100 kt") && l[1].contains("HDG 045") && l[1].contains("VS -500 fpm"))
        assertEquals("30\u00b030'00.0\"N 31\u00b015'00.0\"E", l[2])
        assertEquals("T+01:02:05", l[3])
    }

    @Test fun metricAndUtmFollowToggles() {
        UnitDisplay.system = UnitSystem.METRIC
        CoordinateDisplay.style = CoordinateStyle.UTM
        val l = lines()
        assertTrue(l[1], l[1].contains("ALT 1,000 m") && l[1].contains("GS 185 km/h"))
        assertTrue(l[2], l[2].startsWith("36R") || l[2].contains("36"))
    }

    @Test fun missingFieldsAreSkippedNotInvented() {
        val l = RecordingOverlayText.build("TRK", "", null, null, "GS", null, null, 10.0, 20.0, 5.0)
        assertEquals("TRK", l[0])
        assertEquals(3, l.size) // name, position, time
    }

    @Test fun headingWrapsAndTextScalesWithWidth() {
        val l = RecordingOverlayText.build("A", "", null, null, "GS", -10.0, null, 0.0, 0.0, 0.0)
        assertTrue(l[1].contains("HDG 350"))
        assertTrue(OverlayPainter.textSizeFor(1280) in 24f..28f)
        assertTrue(OverlayPainter.textSizeFor(320) >= 12f)
    }
}
