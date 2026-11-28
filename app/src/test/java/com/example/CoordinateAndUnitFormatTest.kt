package com.example

import com.example.domain.geo.CoordinateFormats
import com.example.domain.geo.CoordinateStyle
import com.example.domain.geo.UnitDisplay
import com.example.domain.geo.UnitSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoordinateAndUnitFormatTest {
    @Test fun dmsFormatsAndCarriesRounding() {
        assertEquals("47°32'24.0\"N 8°33'00.0\"E", CoordinateFormats.dms(47.54, 8.55))
        assertEquals("33°51'24.5\"S 151°12'55.1\"E", CoordinateFormats.dms(-33.856819, 151.215297))
        // 59.96 s rounds up into the next minute, not "60.0"
        assertEquals("10°01'00.0\"N", CoordinateFormats.dmsAxis(10.0 + 59.96 / 3600.0, "N", "S"))
        assertEquals("0°00'00.0\"N", CoordinateFormats.dmsAxis(-0.0, "N", "S"))
    }

    @Test fun utmMatchesKnownPoints() {
        // Eiffel Tower, checked against an independent Redfearn series: 448250.6 E 5411951.6 N, zone 31U
        val e = CoordinateFormats.format(CoordinateStyle.UTM, 48.858370, 2.294481)
        val m = Regex("(\\d+)([A-Z]) (\\d+) E (\\d+) N").matchEntire(e)!!
        assertEquals("31", m.groupValues[1]); assertEquals("U", m.groupValues[2])
        assertEquals(448251.0, m.groupValues[3].toDouble(), 5.0)
        assertEquals(5411952.0, m.groupValues[4].toDouble(), 5.0)
        // Southern hemisphere uses the 10,000,000 m false northing
        val s = Regex("(\\d+)([A-Z]) (\\d+) E (\\d+) N").matchEntire(CoordinateFormats.format(CoordinateStyle.UTM, -33.856819, 151.215297))!!
        assertEquals("56", s.groupValues[1]); assertEquals("H", s.groupValues[2])
        assertEquals(334900.0, s.groupValues[3].toDouble(), 3.0)
        assertEquals(6252287.0, s.groupValues[4].toDouble(), 3.0)
        // Equator at the central meridian of zone 31 (3E): E 500000, N 0
        val q = CoordinateFormats.format(CoordinateStyle.UTM, 0.0, 3.0)
        assertEquals("31N 500000 E 0 N", q)
        // Cairo falls in zone 36R
        assertTrue(CoordinateFormats.format(CoordinateStyle.UTM, 30.0444, 31.2357).startsWith("36R "))
    }

    @Test fun unitsSwitchTogether() {
        val prev = UnitDisplay.system
        try {
            UnitDisplay.system = UnitSystem.AVIATION
            assertEquals("3,281 ft", UnitDisplay.altitudeM(1000.0))
            assertEquals("100 kt", UnitDisplay.speedKt(100.0))
            assertEquals("1.00 NM", UnitDisplay.distanceKm(1.852))
            assertEquals("+1000 fpm", UnitDisplay.verticalSpeedFpm(1000.0))
            UnitDisplay.system = UnitSystem.METRIC
            assertEquals("1,000 m", UnitDisplay.altitudeM(1000.0))
            assertEquals("185 km/h", UnitDisplay.speedKt(100.0))
            assertEquals("1.85 km", UnitDisplay.distanceKm(1.852))
            assertEquals("+5.1 m/s", UnitDisplay.verticalSpeedFpm(1000.0))
        } finally { UnitDisplay.system = prev }
    }
}
