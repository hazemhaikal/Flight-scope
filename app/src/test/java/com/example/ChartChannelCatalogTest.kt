package com.example

import com.example.domain.analysis.ChartChannel
import com.example.domain.analysis.ChartChannelCatalog
import com.example.domain.analysis.ChartXAxis
import com.example.domain.model.AircraftTrack
import com.example.domain.model.Coalition
import com.example.domain.model.TelemetrySample
import com.example.domain.model.TrackColorRole
import org.junit.Assert.*
import org.junit.Test

class ChartChannelCatalogTest {
    private fun s(t: Double, lon: Double, tas: Double? = null, fuel: Double? = null, pitch: Double = 0.0, hasPitch: Boolean = false, alt: Double = 1000.0) =
        TelemetrySample(
            timestampSeconds = t, latitude = 30.0, longitude = lon, altitudeMeters = alt, radarAltMeters = null,
            tasKnots = tas ?: 100.0, iasKnots = Double.NaN, mach = Double.NaN, headingDeg = 90.0,
            pitchDeg = pitch, rollDeg = 0.0, verticalSpeedFpm = 0.0, gLoad = 1.0, fuelPercent = fuel,
            recordedTasKnots = tas,
            hasRecordedPitch = hasPitch, hasRecordedRoll = false
        )

    private fun track(vararg samples: TelemetrySample) = AircraftTrack(
        id = "a", callsign = "X", aircraftType = "F-16", pilotName = "", coalition = Coalition.BLUE,
        colorRole = TrackColorRole.entries.first(), samples = samples.toList()
    )

    @Test fun unrecordedPropertiesAreNotOffered() {
        val ch = ChartChannelCatalog.availableChannels(track(s(0.0, 31.0), s(1.0, 31.001)))
        assertTrue(ChartChannel.ALTITUDE in ch)
        assertFalse(ChartChannel.TAS in ch)
        assertFalse(ChartChannel.FUEL in ch)
        assertFalse(ChartChannel.MACH in ch)
        assertFalse(ChartChannel.PITCH in ch)
        assertFalse(ChartChannel.RADAR_ALT in ch)
    }

    @Test fun recordedPropertiesAreOffered() {
        val ch = ChartChannelCatalog.availableChannels(track(s(0.0, 31.0, 300.0, 80.0, 5.0, true), s(1.0, 31.001, 310.0, 79.0, 6.0, true)))
        assertTrue(ChartChannel.TAS in ch)
        assertTrue(ChartChannel.FUEL in ch)
        assertTrue(ChartChannel.PITCH in ch)
    }

    @Test fun missingValuesBecomeGapsNotZero() {
        val pts = ChartChannelCatalog.buildSeries(
            track(s(0.0, 31.0, 300.0), s(1.0, 31.001, null), s(2.0, 31.002, 320.0)), ChartChannel.TAS, ChartXAxis.TIME
        )
        assertEquals(3, pts.size)
        assertNull(pts[1].y)
        assertEquals(300.0, pts[0].y!!, 0.0)
    }

    @Test fun distanceAxisIsCumulativeAndNegativeCoordinatesWork() {
        val pts = ChartChannelCatalog.buildSeries(
            track(s(0.0, -31.0), s(1.0, -31.01), s(2.0, -31.02)), ChartChannel.ALTITUDE, ChartXAxis.DISTANCE
        )
        assertEquals(0.0, pts[0].x, 0.0)
        assertTrue(pts[2].x > pts[1].x && pts[1].x > 0.0)
        assertEquals(2.0, pts[2].timeSeconds!!, 0.0)
    }

    @Test fun decimationKeepsGapBoundaries() {
        val samples = (0 until 3000).map { i -> s(i.toDouble(), 31.0 + i * 1e-5, tas = if (i in 1500..1510) null else 200.0) }
        val pts = ChartChannelCatalog.buildSeries(track(*samples.toTypedArray()), ChartChannel.TAS, ChartXAxis.TIME)
        assertTrue(pts.size < 3000)
        assertTrue(pts.any { it.y == null })
        assertEquals(2999.0, pts.last().x, 0.0)
    }

    @Test fun recordedZeroPitchIsOfferedButDefaultZeroIsNot() {
        val rec = ChartChannelCatalog.availableChannels(track(s(0.0, 31.0, pitch = 0.0, hasPitch = true), s(1.0, 31.001, pitch = 0.0, hasPitch = true)))
        assertTrue(ChartChannel.PITCH in rec)
        val none = ChartChannelCatalog.availableChannels(track(s(0.0, 31.0, pitch = 7.0), s(1.0, 31.001, pitch = 8.0)))
        assertFalse(ChartChannel.PITCH in none)
    }

    @Test fun sourceLabelsDistinguishRecordedFromDerived() {
        val t = track(s(0.0, 31.0, 300.0), s(1.0, 31.001, 300.0))
        assertEquals(com.example.domain.analysis.ChartValueSource.RECORDED, ChartChannel.TAS.source(t))
        assertEquals(com.example.domain.analysis.ChartValueSource.FROM_POSITION, ChartChannel.GROUND_SPEED.source(t))
        assertEquals(com.example.domain.analysis.ChartValueSource.FROM_POSITION, ChartChannel.VERTICAL_SPEED.source(t))
        assertEquals(com.example.domain.analysis.ChartValueSource.ESTIMATE, ChartChannel.G_LOAD.source(t))
        assertNotNull(ChartChannel.G_LOAD.note)
    }

    @Test fun mixedGroundSpeedIsNotLabelledRecorded() {
        fun gs(t: Double, rec: Boolean) = s(t, 31.0 + t * 1e-3).copy(hasRecordedGs = rec)
        val mixed = track(gs(0.0, false), gs(1.0, false), gs(2.0, true), gs(3.0, true))
        assertEquals(com.example.domain.analysis.ChartValueSource.MIXED, ChartChannel.GROUND_SPEED.source(mixed))
        assertEquals("MIXED (50% RECORDED)", ChartChannel.GROUND_SPEED.badge(mixed))
        val all = track(gs(0.0, true), gs(1.0, true))
        assertEquals("RECORDED", ChartChannel.GROUND_SPEED.badge(all))
        val none = track(gs(0.0, false), gs(1.0, false))
        assertEquals("FROM POSITION", ChartChannel.GROUND_SPEED.badge(none))
    }
}
