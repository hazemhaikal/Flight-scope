package com.example

import com.example.domain.analysis.ChartChannel
import com.example.domain.analysis.ChartChannelCatalog
import com.example.domain.analysis.ChartCsvExporter
import com.example.domain.analysis.ChartXAxis
import com.example.engine.convert.TrackFormatConverters
import com.example.engine.gpx.GpxParser
import org.junit.Assert.*
import org.junit.Test

class GpxChartSourceTest {
    private fun parseGpx(xml: String) =
        GpxParser().parse(xml.byteInputStream(), "t.gpx", xml.length.toLong(), "gpx_t.gpx").getOrThrow()

    private val timedKml = """
        <kml xmlns="http://www.opengis.net/kml/2.2" xmlns:gx="http://www.google.com/kml/ext/2.2"><Document>
          <Placemark><name>Sortie, A</name><altitudeMode>absolute</altitudeMode><gx:Track>
            <when>2026-10-05T11:30:00Z</when><when>2026-10-05T11:30:20Z</when><when>2026-10-05T11:30:40Z</when>
            <gx:coord>-8.55 47.45 1000</gx:coord><gx:coord>-8.55 47.46 1200</gx:coord><gx:coord>-8.55 47.47 1100</gx:coord>
          </gx:Track></Placemark>
        </Document></kml>
    """.trimIndent()

    @Test fun kmlConvertedTrackOffersRecordedElevationAndDerivedChannels() {
        val t = parseGpx(TrackFormatConverters.kmlToGpx(timedKml.byteInputStream())).tracks.single()
        val src = ChartChannelCatalog.sourceFor(t)
        assertTrue(src.hasTimeAxis)
        assertTrue(ChartChannel.ALTITUDE in src.channels)
        assertTrue(ChartChannel.GROUND_SPEED in src.channels)
        assertTrue(ChartChannel.VERTICAL_SPEED in src.channels)
        assertFalse(ChartChannel.TAS in src.channels)
        assertFalse(ChartChannel.FUEL in src.channels)
        assertFalse(ChartChannel.PITCH in src.channels)
        assertEquals("RECORDED", src.badge(ChartChannel.ALTITUDE))
        assertEquals("FROM POSITION", src.badge(ChartChannel.GROUND_SPEED))
        assertEquals("FROM POSITION", src.badge(ChartChannel.VERTICAL_SPEED))
        // 200 m in 20 s = 10 m/s = 1968.5 fpm, then -100 m in 20 s
        assertEquals(1968.5, src.valueAt(ChartChannel.VERTICAL_SPEED, 1)!!, 1.0)
        assertEquals(-984.25, src.valueAt(ChartChannel.VERTICAL_SPEED, 2)!!, 1.0)
        assertNull(src.valueAt(ChartChannel.VERTICAL_SPEED, 0))
    }

    @Test fun untimedTrackHasNoTimeAxisAndNoSpeed() {
        val kml = """<kml xmlns="http://www.opengis.net/kml/2.2"><Document><Placemark><name>R</name><LineString>
            <coordinates>8.55,47.45,0 8.56,47.46,0 8.57,47.47,0</coordinates></LineString></Placemark></Document></kml>"""
        val t = parseGpx(TrackFormatConverters.kmlToGpx(kml.byteInputStream())).tracks.single()
        val src = ChartChannelCatalog.sourceFor(t)
        assertFalse(src.hasTimeAxis)
        assertFalse(ChartChannel.ALTITUDE in src.channels)
        assertFalse(ChartChannel.VERTICAL_SPEED in src.channels)
        assertFalse(ChartChannel.GROUND_SPEED in src.channels)
        assertNull(src.timeAt(0))
    }

    @Test fun csvExportKeepsMissingEmptyAndFullResolution() {
        val t = parseGpx(TrackFormatConverters.kmlToGpx(timedKml.byteInputStream())).tracks.single()
        val src = ChartChannelCatalog.sourceFor(t)
        val csv = ChartCsvExporter.toCsv(src, listOf(ChartChannel.ALTITUDE, ChartChannel.VERTICAL_SPEED, ChartChannel.TAS)).toString()
        val lines = csv.trim().lines()
        assertEquals(4, lines.size)
        assertEquals("sample,time_s,distance_km,Elevation (datum not stated) (m) [RECORDED],Vertical speed (fpm) [FROM POSITION]", lines[0])
        val first = lines[1].split(",")
        assertEquals("1", first[0]); assertEquals("0.000", first[1]); assertEquals("0.0000", first[2])
        assertEquals("1000.00", first[3]); assertEquals("", first[4])
        assertTrue(lines[2].split(",")[4].toDouble() > 1900.0)
    }

    @Test fun csvHeaderQuotesCellsWithCommas() {
        val src = ChartChannelCatalog.sourceFor(
            parseGpx(TrackFormatConverters.kmlToGpx(timedKml.byteInputStream())).tracks.single()
        )
        val csv = ChartCsvExporter.toCsv(src, listOf(ChartChannel.ALTITUDE)).toString()
        assertFalse(csv.contains("Sortie, A"))
    }

    @Test fun segmentBreakIsAGapNotABridgedLine() {
        val gpx = """<?xml version="1.0"?><gpx version="1.1" creator="t" xmlns="http://www.topografix.com/GPX/1/1"><trk><name>S</name>
          <trkseg><trkpt lat="30.0" lon="31.0"><ele>100</ele><time>2026-01-01T00:00:00Z</time></trkpt>
                  <trkpt lat="30.001" lon="31.0"><ele>110</ele><time>2026-01-01T00:00:10Z</time></trkpt></trkseg>
          <trkseg><trkpt lat="30.1" lon="31.1"><ele>200</ele><time>2026-01-01T00:05:00Z</time></trkpt>
                  <trkpt lat="30.101" lon="31.1"><ele>210</ele><time>2026-01-01T00:05:10Z</time></trkpt></trkseg></trk></gpx>"""
        val src = ChartChannelCatalog.sourceFor(parseGpx(gpx).tracks.single())
        val pts = ChartChannelCatalog.buildSeries(src, ChartChannel.ALTITUDE, ChartXAxis.TIME, decimate = false)
        assertEquals(5, pts.size)
        assertNull(pts[2].y)
        assertTrue(pts.last().x > pts[1].x)
    }
}
