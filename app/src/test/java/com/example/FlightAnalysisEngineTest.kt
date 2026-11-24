package com.example

import com.example.domain.analysis.AnalysisSeriesType
import com.example.domain.analysis.ComparisonSourceRef
import com.example.domain.analysis.DataProvenance
import com.example.domain.analysis.FlightAnalysisEngine
import com.example.engine.acmi.Acmi2xParser
import com.example.engine.gpx.GpxParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlightAnalysisEngineTest {

    private val acmiParser = Acmi2xParser()
    private val gpxParser = GpxParser()

    @Test
    fun `analyzes ACMI statistics and separates measured vs calculated provenance`() {
        val acmiContent = """
            FileType=text/acmi/tacview
            FileVersion=2.2
            0,ReferenceTime=2026-10-10T10:00:00Z
            0,ReferenceLongitude=8.55000
            0,ReferenceLatitude=47.45000
            0,Title=Climb Descent Test
            #0.0
            A01,T=0.0000|0.0000|1000|0|0|0|||0,Name=PC12,CallSign=ALPHA-1,Coalition=Allies
            #30.0
            A01,T=0.0000|0.0500|1600|0|0|0|||0
            #60.0
            A01,T=0.0000|0.1000|2200|0|0|0|||0
            #90.0
            A01,T=0.0000|0.1500|1600|0|0|0|||0
        """.trimIndent()

        val bytes = acmiContent.toByteArray()
        val flight = acmiParser.parse(
            bytes.inputStream(),
            "climb_descent.txt.acmi",
            bytes.size.toLong(),
            "acmi-1"
        ).getOrThrow()

        val bundle = FlightAnalysisEngine.analyzeAcmiFlight(flight, filterTrackId = null)
        val stats = bundle.statistics

        assertEquals(90.0, stats.durationSeconds!!, 0.01)
        assertEquals(DataProvenance.MEASURED, stats.durationProvenance)
        assertEquals(1000.0, stats.minAltitudeMeters!!, 0.1)
        assertEquals(2200.0, stats.maxAltitudeMeters!!, 0.1)
        assertTrue("Track distance should be ~16.7 km", stats.trackDistanceKm in 14.0..20.0)
        assertNotNull(stats.maxSpeedKnots)
        assertNotNull(stats.averageGroundSpeedKnots)
        assertEquals(DataProvenance.CALCULATED, stats.speedProvenance)
        assertEquals(DataProvenance.CALCULATED, stats.avgGroundSpeedProvenance)
        assertEquals(DataProvenance.CALCULATED, stats.verticalRateProvenance)

        // +600m / 30s = +20 m/s (~3937 fpm); -600m / 30s = -20 m/s (~3937 fpm descent)
        assertEquals(20.0, stats.maxClimbRateMps!!, 0.5)
        assertEquals(20.0, stats.maxDescentRateMps!!, 0.5)

        // All 5 required series exist and vertical profile matches ALTITUDE_VS_DISTANCE
        assertEquals(5, bundle.seriesByType.size)
        AnalysisSeriesType.entries.forEach { type ->
            val list = bundle.seriesByType[type].orEmpty()
            assertTrue("Series $type should be non-empty", list.isNotEmpty())
            assertTrue("Series $type should have valid data", list.first().hasValidData)
        }
        assertEquals(
            bundle.seriesByType[AnalysisSeriesType.ALTITUDE_VS_DISTANCE]?.first()?.points?.size,
            bundle.verticalProfileSeries.first().points.size
        )
    }

    @Test
    fun `GPX missing timestamps and elevations remain Unavailable and never invented`() {
        val gpxXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1">
              <trk>
                <name>Bare Track</name>
                <trkseg>
                  <trkpt lat="47.4500" lon="8.5500"/>
                  <trkpt lat="47.4600" lon="8.5600"/>
                  <trkpt lat="47.4700" lon="8.5700"/>
                </trkseg>
              </trk>
            </gpx>
        """.trimIndent()
        val bytes = gpxXml.toByteArray()
        val gpx = gpxParser.parse(bytes.inputStream(), "bare.gpx", bytes.size.toLong(), "gpx-bare").getOrThrow()

        val bundle = FlightAnalysisEngine.analyzeGpxTrack(gpx, 0)
        val stats = bundle.statistics

        assertNull(stats.durationSeconds)
        assertEquals(DataProvenance.UNAVAILABLE, stats.durationProvenance)
        assertNull(stats.minAltitudeMeters)
        assertNull(stats.maxAltitudeMeters)
        assertNull(stats.maxSpeedKnots)
        assertNull(stats.averageGroundSpeedKnots)
        assertNull(stats.maxClimbRateFpm)
        assertNull(stats.maxDescentRateFpm)
        assertEquals(DataProvenance.UNAVAILABLE, stats.speedProvenance)
        assertEquals(DataProvenance.UNAVAILABLE, stats.verticalRateProvenance)
        assertTrue("Track distance still computable from lat/lon", stats.trackDistanceKm > 2.0)

        assertFalse(bundle.seriesByType[AnalysisSeriesType.ALTITUDE_VS_TIME]!!.first().hasValidData)
        assertFalse(bundle.seriesByType[AnalysisSeriesType.SPEED_VS_TIME]!!.first().hasValidData)
        assertFalse(bundle.seriesByType[AnalysisSeriesType.VERTICAL_SPEED_VS_TIME]!!.first().hasValidData)
        assertFalse(bundle.verticalProfileSeries.first().hasValidData)
    }

    @Test
    fun `preserves missing data and segment gaps in GPX series`() {
        val gpxXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1">
              <trk>
                <name>Segmented Gaps</name>
                <trkseg>
                  <trkpt lat="47.4500" lon="8.5500"><ele>1000</ele><time>2026-10-10T10:00:00Z</time></trkpt>
                  <trkpt lat="47.4550" lon="8.5500"><time>2026-10-10T10:00:10Z</time></trkpt>
                  <trkpt lat="47.4600" lon="8.5500"><ele>1300</ele><time>2026-10-10T10:00:20Z</time></trkpt>
                </trkseg>
                <trkseg>
                  <trkpt lat="47.4700" lon="8.5600"><ele>1400</ele><time>2026-10-10T10:00:40Z</time></trkpt>
                  <trkpt lat="47.4750" lon="8.5600"><ele>1500</ele><time>2026-10-10T10:00:50Z</time></trkpt>
                </trkseg>
              </trk>
            </gpx>
        """.trimIndent()
        val bytes = gpxXml.toByteArray()
        val gpx = gpxParser.parse(bytes.inputStream(), "gaps.gpx", bytes.size.toLong(), "gpx-gaps").getOrThrow()
        val bundle = FlightAnalysisEngine.analyzeGpxTrack(gpx, 0)

        val altSeries = bundle.seriesByType[AnalysisSeriesType.ALTITUDE_VS_TIME]!!.first()
        assertTrue(altSeries.hasValidData)
        assertTrue("Missing <ele> middle point and segment break should flag hasGaps", altSeries.hasGaps)
        assertTrue("Middle point without <ele> must keep y == null", altSeries.points.any { it.y == null })
        assertTrue("Distinct <trkseg> ids must be preserved", altSeries.points.map { it.segmentId }.distinct().size >= 2)
    }

    @Test
    fun `bounds memory via min-max bucket decimation on large 60k point GPX track`() {
        val sb = StringBuilder(60_000 * 95)
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?><gpx version=\"1.1\"><trk><name>Large 60k</name><trkseg>")
        val baseLat = 47.0
        for (i in 0 until 60_000) {
            val secTotal = i
            val hh = (secTotal / 3600) % 24
            val mm = (secTotal / 60) % 60
            val ss = secTotal % 60
            val day = 10 + (secTotal / 86400)
            val lat = baseLat + i * 0.00001
            val ele = if (i == 30_000) 4500.0 else 1000.0 + (i % 200)
            sb.append(
                "<trkpt lat=\"$lat\" lon=\"8.5000\"><ele>$ele</ele>" +
                    "<time>2026-10-${day}T${hh.toString().padStart(2, '0')}:${mm.toString().padStart(2, '0')}:${ss.toString().padStart(2, '0')}Z</time></trkpt>"
            )
        }
        sb.append("</trkseg></trk></gpx>")
        val bytes = sb.toString().toByteArray()
        val gpx = gpxParser.parse(bytes.inputStream(), "large60k.gpx", bytes.size.toLong(), "gpx-60k").getOrThrow()

        val bundle = FlightAnalysisEngine.analyzeGpxTrack(gpx, 0)
        val altPoints = bundle.seriesByType[AnalysisSeriesType.ALTITUDE_VS_TIME]!!.first().points
        assertTrue("Decimated chart render buffer must remain bounded (<= 500)", altPoints.size <= 500)
        assertEquals(4500.0, bundle.statistics.maxAltitudeMeters!!, 0.1)
    }

    @Test
    fun `compares two manually selected recordings across ACMI and GPX`() {
        val acmiContent = """
            FileType=text/acmi/tacview
            FileVersion=2.2
            0,ReferenceTime=2026-10-10T10:00:00Z
            0,ReferenceLongitude=8.55000
            0,ReferenceLatitude=47.45000
            0,Title=Flight One
            #0.0
            A01,T=0.0000|0.0000|1200|0|0|90|||90,Name=F16,CallSign=VIPER-1,Coalition=Allies
            #20.0
            A01,T=0.0200|0.0000|1800|0|0|90|||90
        """.trimIndent().toByteArray()
        val flight = acmiParser.parse(acmiContent.inputStream(), "one.txt.acmi", acmiContent.size.toLong(), "f1").getOrThrow()

        val gpxXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1">
              <trk>
                <name>Track Two</name>
                <trkseg>
                  <trkpt lat="47.4500" lon="8.5500"><ele>1500</ele><time>2026-10-10T10:00:00Z</time></trkpt>
                  <trkpt lat="47.4700" lon="8.5700"><ele>2100</ele><time>2026-10-10T10:00:40Z</time></trkpt>
                </trkseg>
              </trk>
            </gpx>
        """.trimIndent().toByteArray()
        val gpx = gpxParser.parse(gpxXml.inputStream(), "two.gpx", gpxXml.size.toLong(), "g2").getOrThrow()

        val refA = ComparisonSourceRef.AcmiRef(flight.id, flight.title, flight.tracks.size)
        val refB = ComparisonSourceRef.GpxRef(gpx.id, 0, "Track Two")

        val report = FlightAnalysisEngine.buildComparisonReport(refA, refB, listOf(flight), listOf(gpx))
        assertNotNull(report)
        assertEquals(20.0, report!!.entryA.statistics.durationSeconds!!, 0.01)
        assertEquals(40.0, report.entryB.statistics.durationSeconds!!, 0.01)
        assertTrue(report.entryA.geoPoints.size >= 2)
        assertTrue(report.entryB.geoPoints.size >= 2)
        assertTrue(report.entryA.altitudeProfile.hasValidData)
        assertTrue(report.entryB.altitudeProfile.hasValidData)
        assertTrue(report.centerSeparationKm >= 0.0)
    }

    @Test
    fun `distinguishes measured ACMI airspeed and heading from calculated ground speed and track and scopes single-aircraft filter duration`() {
        val acmiContent = """
            FileType=text/acmi/tacview
            FileVersion=2.2
            0,ReferenceTime=2026-10-10T10:00:00Z
            0,ReferenceLongitude=8.55000
            0,ReferenceLatitude=47.45000
            0,Title=Multi Track Provenance Test
            #0.0
            A01,T=0.0000|0.0000|1000|0|0|45|||45,Name=F16,CallSign=MEASURED-JET,TAS=200.0
            B01,T=0.0000|0.0000|1500,Name=C172,CallSign=CALC-PROP
            #25.0
            A01,T=0.0200|0.0200|1200|0|0|45|||45,TAS=220.0
            B01,T=0.0000|0.0100|1550
            -B01
            #60.0
            A01,T=0.0500|0.0500|1500|0|0|45|||45,TAS=210.0
        """.trimIndent().toByteArray()

        val flight = acmiParser.parse(acmiContent.inputStream(), "prov.acmi", acmiContent.size.toLong(), "f-prov").getOrThrow()

        // Filter to A01 (has recorded TAS and recorded heading, active 0..60s)
        val bundleA = FlightAnalysisEngine.analyzeAcmiFlight(flight, filterTrackId = "A01")
        assertEquals(60.0, bundleA.statistics.durationSeconds!!, 0.01)
        assertEquals(DataProvenance.MEASURED, bundleA.statistics.speedProvenance)
        assertEquals(220.0 * (3600.0 / 1852.0), bundleA.statistics.maxSpeedKnots!!, 0.1)
        assertEquals(
            DataProvenance.MEASURED,
            bundleA.seriesByType[AnalysisSeriesType.SPEED_VS_TIME]!!.first().provenance
        )
        assertEquals(
            DataProvenance.MEASURED,
            bundleA.seriesByType[AnalysisSeriesType.HEADING_VS_TIME]!!.first().provenance
        )

        // Filter to B01 (position-only: no recorded TAS, no recorded heading, removed at 25.0s)
        val bundleB = FlightAnalysisEngine.analyzeAcmiFlight(flight, filterTrackId = "B01")
        assertEquals(25.0, bundleB.statistics.durationSeconds!!, 0.01)
        assertEquals(DataProvenance.CALCULATED, bundleB.statistics.speedProvenance)
        assertEquals(
            DataProvenance.CALCULATED,
            bundleB.seriesByType[AnalysisSeriesType.SPEED_VS_TIME]!!.first().provenance
        )
        assertEquals(
            DataProvenance.CALCULATED,
            bundleB.seriesByType[AnalysisSeriesType.HEADING_VS_TIME]!!.first().provenance
        )
    }
}
