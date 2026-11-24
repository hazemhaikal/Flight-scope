package com.example

import com.example.domain.model.CompatibilityStatus
import com.example.domain.model.GpxCompatibilityAnalyzer
import com.example.domain.model.GpxInterpolator
import com.example.domain.model.GpxTrackKind
import com.example.engine.acmi.Acmi2xParser
import com.example.engine.gpx.GpxParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class GpxParserAndAssociationTest {

    @Test
    fun `parses GPX 1_1 track points, segments, measured fields, and calculated speed or track`() {
        val gpx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1" creator="TestLogger">
              <metadata><name>Alpine Ridge GPS</name></metadata>
              <trk>
                <name>Test Sortie</name>
                <trkseg>
                  <trkpt lat="47.4500" lon="8.5500"><ele>1000</ele><time>2026-10-05T11:30:00Z</time></trkpt>
                  <trkpt lat="47.4600" lon="8.5500"><ele>1200</ele><time>2026-10-05T11:30:20Z</time></trkpt>
                </trkseg>
                <trkseg>
                  <trkpt lat="47.4800" lon="8.5700"><ele>1400</ele><time>2026-10-05T11:31:00Z</time></trkpt>
                  <trkpt lat="47.4900" lon="8.5700"><ele>1500</ele><time>2026-10-05T11:31:20Z</time></trkpt>
                </trkseg>
              </trk>
            </gpx>
        """.trimIndent()

        val rec = GpxParser().parse(
            inputStream = gpx.byteInputStream(),
            fileName = "alpine.gpx",
            fileSizeBytes = gpx.length.toLong(),
            recordingId = "gpx_alpine"
        ).getOrThrow()

        assertEquals("1.1", rec.gpxVersion)
        assertEquals("Alpine Ridge GPS", rec.title)
        val track = rec.primaryTrack
        assertEquals(2, track.segmentCount)
        assertEquals(4, track.totalRawPointCount)
        assertTrue(track.hasElevation)
        assertTrue(track.hasTimestamps)
        assertEquals(80.0, track.durationSeconds, 0.1)

        // First point in segment 0 has no prior delta -> calculated speed/track are null
        assertNull(track.points[0].calculatedGroundSpeedKnots)
        assertNull(track.points[0].calculatedTrackDeg)

        // Second point in segment 0 moved due North -> track ~0 deg, speed > 0
        assertNotNull(track.points[1].calculatedGroundSpeedKnots)
        assertNotNull(track.points[1].calculatedTrackDeg)
        assertEquals(0.0, track.points[1].calculatedTrackDeg!!, 2.0)

        // First point of segment 1 must NOT calculate speed/track across segment break!
        assertEquals(1, track.points[2].segmentIndex)
        assertNull(track.points[2].calculatedGroundSpeedKnots)
        assertNull(track.points[2].calculatedTrackDeg)

        // Interpolation across segments does not blend across segment boundary
        val midSeg0 = GpxInterpolator.sampleAtRelativeTime(track, 10.0)
        assertNotNull(midSeg0)
        assertEquals(1100.0, midSeg0!!.elevationMeters!!, 1.0)
    }

    @Test
    fun `parses GPX 1_0 without timestamps or elevation without inventing values`() {
        val gpx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.0" creator="LegacyGPS">
              <trk>
                <name>Untimed Route</name>
                <trkseg>
                  <trkpt lat="36.1000" lon="-115.1000" />
                  <trkpt lat="36.1100" lon="-115.1000" />
                </trkseg>
              </trk>
            </gpx>
        """.trimIndent()

        val rec = GpxParser().parse(
            inputStream = gpx.byteInputStream(),
            fileName = "legacy.gpx",
            fileSizeBytes = gpx.length.toLong(),
            recordingId = "gpx_legacy"
        ).getOrThrow()

        assertEquals("1.0", rec.gpxVersion)
        val track = rec.primaryTrack
        assertFalse(track.hasElevation)
        assertFalse(track.hasTimestamps)
        assertNull(track.minElevationMeters)
        assertNull(track.maxCalculatedSpeedKnots)
        assertNull(track.points[0].elevationMeters)
        assertNull(track.points[1].calculatedGroundSpeedKnots)
        // Bearing can still be computed geometrically between 2 distinct points, while speed remains null
        assertNotNull(track.points[1].calculatedTrackDeg)
    }

    @Test
    fun `decimates large GPX files efficiently while preserving exact raw count`() {
        val sb = StringBuilder()
        sb.append("""<gpx version="1.1"><trk><name>Large</name><trkseg>""")
        for (i in 0 until 5200) {
            val lat = 47.0 + i * 0.0001
            sb.append(String.format(Locale.US, """<trkpt lat="%.5f" lon="8.5000"><ele>%.1f</ele></trkpt>""", lat, 500.0 + (i % 100)))
        }
        sb.append("</trkseg></trk></gpx>")
        val xml = sb.toString()

        val rec = GpxParser().parse(
            inputStream = xml.byteInputStream(),
            fileName = "large.gpx",
            fileSizeBytes = xml.length.toLong(),
            recordingId = "gpx_large"
        ).getOrThrow()

        assertEquals(5200, rec.primaryTrack.totalRawPointCount)
        assertTrue(rec.primaryTrack.points.size <= GpxParser.MAX_RENDER_POINTS + 16)
    }

    @Test
    fun `evaluates ACMI and GPX coordinate and timestamp compatibility accurately`() {
        val acmi = """
            FileType=text/acmi/tacview
            FileVersion=2.2
            0,ReferenceTime=2026-10-05T11:30:00Z
            0,ReferenceLongitude=8.55000
            0,ReferenceLatitude=47.45000
            #0.0
            A01,T=0.0000|0.0000|1500|0|0|0|||0,CallSign=VIPER1
            #60.0
            A01,T=0.0100|0.0100|1600|0|0|0|||45
        """.trimIndent()
        val flight = Acmi2xParser().parse(acmi.byteInputStream(), "f.txt.acmi", acmi.length.toLong(), "local_f").getOrThrow()

        val matchingGpxXml = """
            <gpx version="1.1"><trk><name>Same Flight</name><trkseg>
              <trkpt lat="47.4500" lon="8.5500"><ele>1500</ele><time>2026-10-05T11:30:10Z</time></trkpt>
              <trkpt lat="47.4550" lon="8.5550"><ele>1550</ele><time>2026-10-05T11:30:50Z</time></trkpt>
            </trkseg></trk></gpx>
        """.trimIndent()
        val matchingGpx = GpxParser().parse(matchingGpxXml.byteInputStream(), "m.gpx", 100L, "gpx_m").getOrThrow()

        val compatible = GpxCompatibilityAnalyzer.evaluate(flight, matchingGpx)
        assertEquals(CompatibilityStatus.SYNC_COMPATIBLE, compatible.status)
        assertTrue((compatible.timeOverlapSeconds ?: 0.0) > 30.0)

        val distantGpxXml = """
            <gpx version="1.1"><trk><name>Distant</name><trkseg>
              <trkpt lat="35.0000" lon="-115.0000"><ele>1200</ele><time>2026-10-05T11:30:10Z</time></trkpt>
              <trkpt lat="35.0100" lon="-115.0100"><ele>1220</ele><time>2026-10-05T11:30:50Z</time></trkpt>
            </trkseg></trk></gpx>
        """.trimIndent()
        val distantGpx = GpxParser().parse(distantGpxXml.byteInputStream(), "d.gpx", 100L, "gpx_d").getOrThrow()

        val incompatible = GpxCompatibilityAnalyzer.evaluate(flight, distantGpx)
        assertEquals(CompatibilityStatus.INCOMPATIBLE_COORDS, incompatible.status)
        assertTrue(incompatible.distanceBetweenCentersKm > 250.0)

        // Synchronized UTC epoch lookup inside vs outside GPX window
        val startEpoch = matchingGpx.primaryTrack.startEpochMillis!!
        val midSync = GpxInterpolator.sampleAtEpochMillis(matchingGpx.primaryTrack, startEpoch + 20_000L)
        assertNotNull(midSync)
        assertEquals(1525.0, midSync!!.elevationMeters!!, 1.0)
        assertNull(GpxInterpolator.sampleAtEpochMillis(matchingGpx.primaryTrack, startEpoch - 5_000L))
    }

    @Test
    fun `handles ISO timezone offsets, partial missing timestamps, stationary points, and invalid XML`() {
        val gpx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1">
              <trk><trkseg>
                <trkpt lat="47.450000" lon="8.550000"><ele>500</ele><time>2026-10-05T13:30:00.250+02:00</time></trkpt>
                <trkpt lat="47.450001" lon="8.550000"><ele>500</ele><time>2026-10-05T11:30:10Z</time></trkpt>
                <trkpt lat="47.455000" lon="8.550000"><ele>520</ele></trkpt>
                <trkpt lat="47.460000" lon="8.550000"><ele>540</ele><time>2026-10-05T11:30:30Z</time></trkpt>
              </trkseg></trk>
            </gpx>
        """.trimIndent()

        val rec = GpxParser().parse(gpx.byteInputStream(), "offsets.gpx", gpx.length.toLong(), "gpx_off").getOrThrow()
        val pts = rec.primaryTrack.points
        assertEquals(4, pts.size)
        // Stationary GPS point (dist < 0.5m) with valid time delta should yield 0.0 kt speed and null bearing
        assertEquals(0.0, pts[1].calculatedGroundSpeedKnots!!, 0.01)
        assertNull(pts[1].calculatedTrackDeg)
        // Monotonic relativeSeconds even when point 2 has no <time>
        for (i in 1 until pts.size) {
            assertTrue(pts[i].relativeSeconds >= pts[i - 1].relativeSeconds)
        }
        assertEquals(29.75, rec.primaryTrack.durationSeconds, 0.1)

        // Invalid / malformed XML must fail gracefully
        val badXml = "<gpx><trk><trkseg><trkpt lat=\"bad\" lon=\"bad\"></trkpt></trkseg></trk></gpx>"
        assertTrue(GpxParser().parse(badXml.byteInputStream(), "bad.gpx", badXml.length.toLong(), "gpx_bad").isFailure)
    }

    @Test
    fun `parses multiple GPX tracks, routes, and standalone waypoints accurately`() {
        val gpx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1" creator="NavLog">
              <metadata><name>Multi-Leg Ops</name></metadata>
              <wpt lat="47.4500" lon="8.5500"><ele>430</ele><name>LSZH</name><desc>Zurich</desc></wpt>
              <wpt lat="47.3700" lon="8.5400"><name>HOLD-S</name></wpt>
              <trk>
                <name>Sortie Alpha</name>
                <trkseg>
                  <trkpt lat="47.4500" lon="8.5500"><ele>500</ele><time>2026-10-05T10:00:00Z</time></trkpt>
                  <trkpt lat="47.4600" lon="8.5500"><ele>600</ele><time>2026-10-05T10:00:30Z</time></trkpt>
                </trkseg>
              </trk>
              <trk>
                <name>Sortie Bravo</name>
                <trkseg>
                  <trkpt lat="47.4700" lon="8.5600"><ele>900</ele><time>2026-10-05T10:05:00Z</time></trkpt>
                  <trkpt lat="47.4800" lon="8.5600"><ele>1000</ele><time>2026-10-05T10:05:30Z</time></trkpt>
                </trkseg>
              </trk>
              <rte>
                <name>Planned IFR</name>
                <rtept lat="47.4500" lon="8.5500"><ele>1500</ele></rtept>
                <rtept lat="47.5000" lon="8.6000"><ele>2000</ele></rtept>
              </rte>
            </gpx>
        """.trimIndent()

        val rec = GpxParser().parse(
            inputStream = gpx.byteInputStream(),
            fileName = "multi_ops.gpx",
            fileSizeBytes = gpx.length.toLong(),
            recordingId = "gpx_multi_ops"
        ).getOrThrow()

        assertEquals(3, rec.tracks.size)
        assertEquals(2, rec.trackCount)
        assertEquals(1, rec.routeCount)
        assertEquals(2, rec.waypoints.size)
        assertEquals("LSZH", rec.waypoints[0].name)
        assertEquals(430.0, rec.waypoints[0].elevationMeters!!, 0.1)
        assertEquals("HOLD-S", rec.waypoints[1].name)
        assertNull(rec.waypoints[1].elevationMeters)

        assertEquals(GpxTrackKind.TRACK, rec.selectedTrack(0)?.kind)
        assertEquals("Sortie Bravo", rec.selectedTrack(1)?.name)
        assertEquals(GpxTrackKind.ROUTE, rec.selectedTrack(2)?.kind)
        assertEquals("Planned IFR", rec.selectedTrack(2)?.name)
        assertEquals(6, rec.totalRawPointAllTracks)
        assertTrue(rec.totalDistanceAllTracksKm > 6.0)
    }

    @Test
    fun `parses waypoint-only GPX without inventing tracks or coordinates`() {
        val gpx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1">
              <wpt lat="46.9141" lon="7.4971"><ele>510</ele><name>LSZB</name></wpt>
              <wpt lat="46.2381" lon="6.1090"><name>LSGG</name></wpt>
            </gpx>
        """.trimIndent()

        val rec = GpxParser().parse(
            inputStream = gpx.byteInputStream(),
            fileName = "waypoints_only.gpx",
            fileSizeBytes = gpx.length.toLong(),
            recordingId = "gpx_wpt"
        ).getOrThrow()

        assertTrue(rec.tracks.isEmpty())
        assertNull(rec.primaryTrackOrNull)
        assertEquals(2, rec.waypoints.size)
        assertEquals("LSZB", rec.waypoints[0].name)
        assertNull(rec.waypoints[1].elevationMeters)
    }

    @Test
    fun `benchmarks GPX parsing at 10k, 50k, 100k points and multi-track 50k without OOM`() {
        val sizes = listOf(10_000, 50_000, 100_000)
        for (count in sizes) {
            val xmlBytes = buildLargeGpxBytes(tracks = 1, pointsPerTrack = count)
            val startNs = System.nanoTime()
            val rec = GpxParser().parse(
                inputStream = xmlBytes.inputStream(),
                fileName = "bench_$count.gpx",
                fileSizeBytes = xmlBytes.size.toLong(),
                recordingId = "gpx_bench_$count"
            ).getOrThrow()
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0

            assertEquals(1, rec.tracks.size)
            assertEquals(count, rec.tracks.first().totalRawPointCount)
            assertTrue(rec.tracks.first().points.size <= GpxParser.MAX_RENDER_POINTS + 16)
            assertTrue("GPX $count pts took ${elapsedMs}ms", elapsedMs < 15_000.0)
        }

        // Multi-track: 5 tracks x 10,000 points = 50,000 total points
        val multiBytes = buildLargeGpxBytes(tracks = 5, pointsPerTrack = 10_000)
        val startMultiNs = System.nanoTime()
        val multiRec = GpxParser().parse(
            inputStream = multiBytes.inputStream(),
            fileName = "bench_multi_5x10k.gpx",
            fileSizeBytes = multiBytes.size.toLong(),
            recordingId = "gpx_bench_multi"
        ).getOrThrow()
        val elapsedMultiMs = (System.nanoTime() - startMultiNs) / 1_000_000.0

        assertEquals(5, multiRec.tracks.size)
        assertEquals(50_000, multiRec.totalRawPointAllTracks)
        assertTrue("Multi-track 5x10k GPX took ${elapsedMultiMs}ms", elapsedMultiMs < 15_000.0)
    }

    private fun buildLargeGpxBytes(tracks: Int, pointsPerTrack: Int): ByteArray {
        val sb = StringBuilder(tracks * pointsPerTrack * 68 + 256)
        sb.append("""<?xml version="1.0" encoding="UTF-8"?><gpx version="1.1">""")
        for (t in 0 until tracks) {
            sb.append("<trk><name>Track-").append(t + 1).append("</name><trkseg>")
            for (i in 0 until pointsPerTrack) {
                val lat = 47.0 + t * 0.05 + i * 0.00002
                val lon = 8.5 + t * 0.05 + (i % 500) * 0.00001
                val ele = 600 + (i % 400)
                sb.append("""<trkpt lat="""")
                    .append(lat)
                    .append("""" lon="""")
                    .append(lon)
                    .append(""""><ele>""")
                    .append(ele)
                    .append("""</ele></trkpt>""")
            }
            sb.append("</trkseg></trk>")
        }
        sb.append("</gpx>")
        return sb.toString().toByteArray()
    }
}
