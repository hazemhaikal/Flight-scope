package com.example

import com.example.domain.model.GpxTrackKind
import com.example.engine.convert.TrackExporter
import com.example.engine.convert.TrackFormatConverters
import com.example.engine.gpx.GpxParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TrackFormatConvertersTest {

    private fun parseGpx(xml: String) =
        GpxParser().parse(xml.byteInputStream(), "t.gpx", xml.length.toLong(), "gpx_t.gpx").getOrThrow()

    @Test
    fun `detects convertible extensions case-insensitively`() {
        assertTrue(TrackFormatConverters.isKml("A.KML"))
        assertTrue(TrackFormatConverters.isCsv("log.csv"))
        assertFalse(TrackFormatConverters.isConvertible("a.gpx"))
    }

    @Test
    fun `KML LineString and Point import without inventing altitude or time`() {
        val kml = """
            <?xml version="1.0"?>
            <kml xmlns="http://www.opengis.net/kml/2.2"><Document>
              <Placemark><name>Route A</name><LineString><altitudeMode>clampToGround</altitudeMode>
                <coordinates>8.55,47.45,0 8.56,47.46,0 8.57,47.47,0</coordinates></LineString></Placemark>
              <Placemark><name>Tower &amp; Co</name><Point><coordinates>8.5,47.4,420</coordinates></Point></Placemark>
            </Document></kml>
        """.trimIndent()
        val rec = parseGpx(TrackFormatConverters.kmlToGpx(kml.byteInputStream()))
        assertEquals(1, rec.tracks.size)
        assertEquals("Route A", rec.tracks[0].name)
        assertEquals(3, rec.tracks[0].points.size)
        assertFalse(rec.tracks[0].hasElevation)
        assertFalse(rec.tracks[0].hasTimestamps)
        assertEquals(1, rec.waypoints.size)
        assertEquals("Tower & Co", rec.waypoints[0].name)
        assertNull(rec.waypoints[0].elevationMeters)
    }

    @Test
    fun `KML gx Track keeps timestamps and absolute altitude`() {
        val kml = """
            <kml xmlns="http://www.opengis.net/kml/2.2" xmlns:gx="http://www.google.com/kml/ext/2.2"><Document>
              <Placemark><name>Sortie</name><altitudeMode>absolute</altitudeMode><gx:Track>
                <when>2026-10-05T11:30:00Z</when><when>2026-10-05T11:30:20Z</when>
                <gx:coord>8.55 47.45 1000</gx:coord><gx:coord>8.55 47.46 1200</gx:coord>
              </gx:Track></Placemark>
            </Document></kml>
        """.trimIndent()
        val rec = parseGpx(TrackFormatConverters.kmlToGpx(kml.byteInputStream()))
        val t = rec.tracks.single()
        assertEquals(2, t.points.size)
        assertTrue(t.hasTimestamps)
        assertTrue(t.hasElevation)
        assertEquals(1000.0, t.points[0].elevationMeters!!, 0.01)
        assertEquals(20.0, t.durationSeconds, 0.5)
    }

    @Test
    fun `KML with DOCTYPE or no coordinates is rejected`() {
        try {
            TrackFormatConverters.kmlToGpx("<kml><Document></Document></kml>".byteInputStream())
            fail("expected failure")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("No usable coordinates"))
        }
        try {
            TrackFormatConverters.kmlToGpx("<!DOCTYPE kml [<!ENTITY x \"y\">]><kml/>".byteInputStream())
            fail("expected failure")
        } catch (e: Exception) {
            // DOCTYPE is blocked
        }
    }

    @Test
    fun `CSV with ISO time and feet altitude converts to metres`() {
        val csv = "Time,Latitude,Longitude,Altitude (ft)\n" +
            "2026-10-05T11:30:00Z,47.45,8.55,1000\n" +
            "2026-10-05T11:30:20Z,47.46,8.55,2000\n"
        val rec = parseGpx(TrackFormatConverters.csvToGpx(csv.byteInputStream(), "My log"))
        val t = rec.tracks.single()
        assertEquals("My log", t.name)
        assertEquals(2, t.points.size)
        assertEquals(304.8, t.points[0].elevationMeters!!, 0.01)
        assertTrue(t.hasTimestamps)
    }

    @Test
    fun `CSV semicolon delimiter, epoch seconds, quoted fields and bad rows`() {
        val csv = "\"timestamp\";\"lat\";\"lon\"\n" +
            "1790000000;47.45;8.55\n" +
            "1790000010;abc;8.55\n" +
            "1790000020;47.47;8.55\n" +
            "1790000030;95.0;8.55\n"
        val rec = parseGpx(TrackFormatConverters.csvToGpx(csv.byteInputStream()))
        assertEquals(2, rec.tracks.single().points.size)
        assertFalse(rec.tracks.single().hasElevation)
        assertTrue(rec.tracks.single().hasTimestamps)
    }

    @Test
    fun `CSV without time column or with relative seconds has no timestamps`() {
        val csv = "lat,lon,time\n47.45,8.55,0\n47.46,8.55,10\n"
        val rec = parseGpx(TrackFormatConverters.csvToGpx(csv.byteInputStream()))
        assertFalse(rec.tracks.single().hasTimestamps)
    }

    @Test
    fun `CSV missing coordinate columns fails with clear message`() {
        try {
            TrackFormatConverters.csvToGpx("a,b,c\n1,2,3\n".byteInputStream())
            fail("expected failure")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("latitude and longitude"))
        }
    }

    @Test
    fun `large CSV with 100k rows converts and parses`() {
        val sb = StringBuilder("time,lat,lon,alt\n")
        for (i in 0 until 100_000) {
            sb.append("2026-10-05T11:30:00Z".let { "1790000000" }).append(',')
                .append(47.0 + i * 1e-5).append(',').append(8.0 + i * 1e-5).append(',').append(500 + i % 50).append('\n')
        }
        val rec = parseGpx(TrackFormatConverters.csvToGpx(sb.toString().byteInputStream()))
        assertEquals(100_000, rec.tracks.single().totalRawPointCount)
    }

    @Test
    fun `GPX export round trips through the parser and CSV leaves missing values empty`() {
        val gpx = """
            <gpx version="1.1"><trk><name>R, "x"</name><trkseg>
              <trkpt lat="47.45" lon="8.55"><ele>1000</ele><time>2026-10-05T11:30:00Z</time></trkpt>
              <trkpt lat="47.46" lon="8.55"><time>2026-10-05T11:30:20Z</time></trkpt>
            </trkseg></trk></gpx>
        """.trimIndent()
        val rec = parseGpx(gpx)
        val out = TrackExporter.gpxToGpx(rec)
        val again = parseGpx(out)
        assertEquals(2, again.tracks.single().points.size)
        assertEquals(GpxTrackKind.TRACK, again.tracks.single().kind)
        assertEquals(1000.0, again.tracks.single().points[0].elevationMeters!!, 0.01)
        assertNull(again.tracks.single().points[1].elevationMeters)

        val csv = TrackExporter.gpxToCsv(rec).lines()
        assertEquals(TrackExporter.GPX_CSV_HEADER, csv[0])
        assertTrue(csv[1].startsWith("\"R, \"\"x\"\"\",0,"))
        // second point has no elevation: empty cell between longitude and speed
        assertTrue(csv[2].contains(",8.55000000,,"))
        // exported CSV can be re-imported
        val back = parseGpx(TrackFormatConverters.csvToGpx(TrackExporter.gpxToCsv(rec).byteInputStream()))
        assertEquals(2, back.tracks.single().points.size)
    }

    @Test
    fun `entity expansion and DOCTYPE tricks are rejected even when hidden after a long comment`() {
        val bomb = "<?xml version=\"1.0\"?><!DOCTYPE lolz [<!ENTITY a \"aaaaaaaaaa\"><!ENTITY b \"&a;&a;&a;&a;\">]><kml><Placemark><name>&b;</name></Placemark></kml>"
        val padded = "<?xml version=\"1.0\"?><!--" + "x".repeat(200_000) + "-->" + bomb.substringAfter("?>")
        for (doc in listOf(bomb, padded, bomb.uppercase().replace("<!DOCTYPE", "<!doctype"))) {
            try {
                TrackFormatConverters.kmlToGpx(doc.byteInputStream())
                fail("expected rejection")
            } catch (e: Exception) {
                assertTrue(e.message.orEmpty().contains("DOCTYPE") || e is org.xml.sax.SAXException || e is java.io.IOException)
            }
        }
    }

    @Test
    fun `KML with out-of-range or non numeric coordinates skips them`() {
        val kml = "<kml><Placemark><name>x</name><LineString><coordinates>200,10 8.5,47.4 a,b 8.6,95</coordinates></LineString></Placemark></kml>"
        val rec = parseGpx(TrackFormatConverters.kmlToGpx(kml.byteInputStream()))
        assertEquals(1, rec.tracks.single().points.size)
    }

    @Test
    fun `binary or endless-line CSV is rejected without exhausting memory`() {
        try {
            TrackFormatConverters.csvToGpx(ByteArray(50_000) { 0x41 }.inputStream())
            fail("expected rejection")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("too long"))
        }
        try {
            TrackFormatConverters.csvToGpx("lat,lon\n\u0000\u0001\u0002,\n".byteInputStream())
            fail("expected rejection")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("binary"))
        }
    }

    @Test
    fun `hostile names are escaped in GPX and neutralized in CSV`() {
        val csv = "lat,lon\n47.0,8.0\n"
        val gpx = TrackFormatConverters.csvToGpx(csv.byteInputStream(), "</name><evil/>&")
        assertFalse(gpx.contains("<evil/>"))
        parseGpx(gpx)
        val kml = "<kml><Placemark><name>=HYPERLINK(\"http://x\")</name><LineString><coordinates>8,47 8.1,47.1</coordinates></LineString></Placemark></kml>"
        val rec = parseGpx(TrackFormatConverters.kmlToGpx(kml.byteInputStream()))
        val out = TrackExporter.gpxToCsv(rec).lines()[1]
        assertTrue(out.startsWith("\"'=HYPERLINK("))
    }

    @Test
    fun `KML to GPX to CSV to GPX round trip keeps coordinates and time`() {
        val kml = "<kml xmlns:gx=\"http://www.google.com/kml/ext/2.2\"><Placemark><name>S</name><altitudeMode>absolute</altitudeMode><gx:Track>" +
            "<when>2026-10-05T11:30:00Z</when><when>2026-10-05T11:30:10Z</when><when>2026-10-05T11:30:20Z</when>" +
            "<gx:coord>8.55 47.45 1000</gx:coord><gx:coord>8.56 47.46 1100</gx:coord><gx:coord>8.57 47.47 1200</gx:coord></gx:Track></Placemark></kml>"
        val a = parseGpx(TrackFormatConverters.kmlToGpx(kml.byteInputStream()))
        val b = parseGpx(TrackFormatConverters.csvToGpx(TrackExporter.gpxToCsv(a).byteInputStream(), "S"))
        val c = parseGpx(TrackExporter.gpxToGpx(b))
        val pa = a.tracks.single().points
        val pc = c.tracks.single().points
        assertEquals(pa.size, pc.size)
        for (i in pa.indices) {
            assertEquals(pa[i].latitude, pc[i].latitude, 1e-7)
            assertEquals(pa[i].longitude, pc[i].longitude, 1e-7)
            assertEquals(pa[i].elevationMeters!!, pc[i].elevationMeters!!, 0.01)
            assertEquals(pa[i].epochMillis, pc[i].epochMillis)
        }
    }

    @Test
    fun `southern and western hemisphere negative values stay numeric through every round trip`() {
        val csv = "time,lat,lon,alt_m\n" +
            "2026-10-05T11:30:00Z,-33.8688,-151.2093,-12.5\n" +
            "2026-10-05T11:30:10Z,-33.8700,-151.2100,25.0\n"
        val a = parseGpx(TrackFormatConverters.csvToGpx(csv.byteInputStream(), "Sydney"))
        val exported = TrackExporter.gpxToCsv(a)
        val row = exported.lines()[1].split(",")
        // columns: track,segment,time_s,time_utc,latitude,longitude,elevation_m,...
        assertEquals("-33.86880000", row[4])
        assertEquals("-151.20930000", row[5])
        assertEquals("-12.50", row[6])
        assertFalse(exported.contains("'-33"))
        val b = parseGpx(TrackFormatConverters.csvToGpx(exported.byteInputStream(), "Sydney"))
        val pa = a.tracks.single().points
        val pb = b.tracks.single().points
        assertEquals(pa.size, pb.size)
        for (i in pa.indices) {
            assertEquals(pa[i].latitude, pb[i].latitude, 1e-7)
            assertEquals(pa[i].longitude, pb[i].longitude, 1e-7)
            assertEquals(pa[i].elevationMeters!!, pb[i].elevationMeters!!, 0.01)
        }
        // GPX export keeps the signs as well
        val g = parseGpx(TrackExporter.gpxToGpx(a)).tracks.single().points[0]
        assertEquals(-33.8688, g.latitude, 1e-7)
        assertEquals(-151.2093, g.longitude, 1e-7)
        assertEquals(-12.5, g.elevationMeters!!, 0.01)
    }

    @Test
    fun `KML southern western coordinates with absolute negative altitude round trip`() {
        val kml = "<kml><Placemark><name>-Dead Sea</name><altitudeMode>absolute</altitudeMode><LineString>" +
            "<coordinates>-70.5,-33.4,-430 -70.6,-33.5,-420</coordinates></LineString></Placemark></kml>"
        val rec = parseGpx(TrackFormatConverters.kmlToGpx(kml.byteInputStream()))
        val p = rec.tracks.single().points
        assertEquals(-33.4, p[0].latitude, 1e-7)
        assertEquals(-70.5, p[0].longitude, 1e-7)
        assertEquals(-430.0, p[0].elevationMeters!!, 0.01)
        val line = TrackExporter.gpxToCsv(rec).lines()[1]
        // the text name gets the formula guard, the numbers do not
        assertTrue(line.startsWith("'-Dead Sea,"))
        assertTrue(line.contains(",-33.40000000,-70.50000000,-430.00,"))
    }
}
