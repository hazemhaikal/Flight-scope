package com.example

import com.example.domain.model.CameraPreset
import com.example.domain.model.TelemetryInterpolator
import com.example.engine.acmi.Acmi2xParser
import com.example.engine.acmi.AcmiRecord
import com.example.engine.render3d.AircraftMesh
import com.example.engine.render3d.Camera3DConfig
import com.example.engine.render3d.Projection3D
import com.example.engine.render3d.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AcmiParserAndTelemetryTest {

    @Test
    fun `decodes modular ACMI records including timestamps, metadata, transforms, and removals`() {
        val acmi = """
            FileType=text/acmi/tacview
            FileVersion=2.2
            0,ReferenceTime=2026-10-05T11:30:00Z
            0,ReferenceLongitude=8.55000
            0,ReferenceLatitude=47.45000
            0,Title=Zurich Telemetry Log
            #0.0
            A01,T=0.0000|0.0000|1200|0|5|90|||90,Name=PC-21,CallSign=TRACK-1,Coalition=Allies
            #10.0
            A01,T=0.0150|0.0020|1850|12|8|85|||85
            -A01
        """.trimIndent()

        val parser = Acmi2xParser()
        val records = parser.decodeRecords(acmi.byteInputStream(), "zurich.txt.acmi").getOrThrow()

        assertTrue(records.any { it is AcmiRecord.Header })
        assertTrue(records.any { it is AcmiRecord.GlobalProperty && it.key == "Title" })
        assertEquals(2, records.count { it is AcmiRecord.TimeFrame })
        assertEquals(2, records.count { it is AcmiRecord.ObjectUpdate })
        assertEquals(1, records.count { it is AcmiRecord.ObjectRemove && it.objectId == "A01" })

        val recording = parser.parse(
            inputStream = acmi.byteInputStream(),
            fileName = "zurich.txt.acmi",
            fileSizeBytes = acmi.length.toLong(),
            recordingId = "local_zurich"
        ).getOrThrow()

        assertEquals("Zurich Telemetry Log", recording.title)
        assertEquals(1, recording.tracks.size)
        assertEquals("TRACK-1", recording.tracks.first().callsign)
        assertEquals(10.0, recording.durationSeconds, 0.01)

        val midSample = TelemetryInterpolator.sampleAt(recording.tracks.first(), 5.0)
        assertNotNull(midSample)
        assertEquals(1525.0, midSample!!.altitudeMeters, 1.0)
    }

    @Test
    fun `rejects invalid or non-ACMI file contents with failure result`() {
        val invalid = "This is not an ACMI telemetry file."
        val result = Acmi2xParser().parse(
            inputStream = invalid.byteInputStream(),
            fileName = "corrupt.acmi",
            fileSizeBytes = invalid.length.toLong(),
            recordingId = "local_invalid"
        )
        assertTrue(result.isFailure)
    }

    @Test
    fun `builds 3D aircraft mesh for all 6 shapes and projects right-handed ENU coordinates`() {
        val mesh = AircraftMesh()
        assertTrue(mesh.bodyVertexCount >= 180)
        assertTrue(mesh.accentVertexCount >= 18)
        assertEquals(0, mesh.bodyVertexCount % 3)

        for (shape in com.example.domain.model.AircraftShape.entries) {
            val shapeBuf = mesh.meshForShape(shape)
            assertTrue("Shape $shape body should have >= 180 vertices, got ${shapeBuf.bodyVertexCount}", shapeBuf.bodyVertexCount >= 180)
            // Textured models (Mi-24) carry canopy and rotors inside their textured parts, not in the accent/afterburner buffers.
            val textured = com.example.engine.render3d.TexturedAircraftModel.forShape(shape) != null
            if (!textured) {
                assertTrue("Shape $shape accent should have >= 18 vertices, got ${shapeBuf.accentVertexCount}", shapeBuf.accentVertexCount >= 18)
                assertTrue("Shape $shape afterburner/rotor should have >= 12 vertices, got ${shapeBuf.afterburnerVertexCount}", shapeBuf.afterburnerVertexCount >= 12)
            }
            assertEquals(0, shapeBuf.bodyVertexCount % 3)
            assertEquals(0, shapeBuf.accentVertexCount % 3)
            assertEquals(0, shapeBuf.afterburnerVertexCount % 3)
            assertTrue("Shape $shape wingtipSpanHalf > 0.4f", shapeBuf.wingtipSpanHalf > 0.4f)
            assertEquals(9, shapeBuf.navLightOffsets.size)
        }

        // Verify 3D Topographic Terrain Engine elevation, normals, ceiling clamping, and subdivided tile continuity
        val flatElev = com.example.engine.render3d.Terrain3DEngine.sampleTerrainElevationKm(3.5f, -4.2f, reliefScale = 0f, ceilingKm = 2.0f)
        assertEquals(0.01f, flatElev, 0.001f)

        val relief1x = com.example.engine.render3d.Terrain3DEngine.sampleTerrainElevationKm(3.5f, -4.2f, reliefScale = 1.0f, ceilingKm = 2.0f)
        val relief2x = com.example.engine.render3d.Terrain3DEngine.sampleTerrainElevationKm(3.5f, -4.2f, reliefScale = 2.2f, ceilingKm = 2.0f)
        assertTrue("3D terrain relief 1x ($relief1x) must exceed flat 0.01km", relief1x > 0.01f)
        assertTrue("3D terrain relief 2x ($relief2x) must exceed 1x ($relief1x)", relief2x > relief1x)

        // Verify terrain ceiling clamp prevents terrain from exceeding low-altitude aircraft
        val clampedElev = com.example.engine.render3d.Terrain3DEngine.sampleTerrainElevationKm(3.5f, -4.2f, reliefScale = 2.2f, ceilingKm = 0.08f)
        assertTrue("Clamped terrain ($clampedElev) must stay below 0.08km ceiling", clampedElev <= 0.056f)

        val norm = com.example.engine.render3d.Terrain3DEngine.sampleTerrainNormal(3.5f, -4.2f, reliefScale = 1.5f, ceilingKm = 2.0f)
        val normLen = kotlin.math.sqrt(norm[0] * norm[0] + norm[1] * norm[1] + norm[2] * norm[2])
        assertEquals(1.0f, normLen, 0.01f)
        assertTrue("Upward normal component ny should be positive", norm[1] > 0.2f)

        val (posNormBuf, uvBuf) = com.example.engine.render3d.Terrain3DEngine.buildSubdividedTileBuffers(
            westXKm = -5f,
            eastXKm = 5f,
            northZKm = -5f,
            southZKm = 5f,
            reliefScale = 1.0f,
            ceilingKm = 3.0f,
            subdivs = 8
        )
        assertEquals(8 * 8 * 6 * 6, posNormBuf.capacity())
        assertEquals(8 * 8 * 6 * 2, uvBuf.capacity())

        assertEquals(
            com.example.domain.model.AircraftShape.F22_RAPTOR,
            com.example.domain.model.AircraftShape.inferFromTrack("Raptor-1", "F-22A")
        )
        assertEquals(
            com.example.domain.model.AircraftShape.AH64_APACHE,
            com.example.domain.model.AircraftShape.inferFromTrack("Apache", "AH-64D")
        )
        assertEquals(
            com.example.domain.model.AircraftShape.HELICOPTER,
            com.example.domain.model.AircraftShape.inferFromTrack("Heli-1", "UH-60")
        )

        val enu = Projection3D.geoToEnuKm(
            lat = 47.54,
            lon = 8.55,
            altMeters = 5000.0,
            refLat = 47.45,
            refLon = 8.55
        )
        assertTrue(enu.z < 0f)
        assertTrue(enu.y > 0f)

        val cam = Camera3DConfig(
            yawDeg = 35f,
            pitchDeg = 25f,
            zoom = 1.0f,
            focusPoint = Vec3(0f, 2f, 0f),
            preset = CameraPreset.ORBIT
        )
        val proj = Projection3D.project(enu, cam, 1080f, 1920f)
        assertTrue(proj.visible)
    }

    @Test
    fun `parses ZIP ACMI, preserves explicit 0 deg heading, leaves missing AGL or Fuel null, and rejects empty ZIP`() {
        val acmi = """
            FileType=text/acmi/tacview
            FileVersion=2.2
            0,ReferenceLongitude=8.55000
            0,ReferenceLatitude=47.45000
            #0.0
            A01,T=0.0000|0.0000|1000|0|0|0|||0,Name=C172,CallSign=HB-CFI
            #5.0
            A01,T=0.0100|0.0000|1100
        """.trimIndent()

        val zipBytes = java.io.ByteArrayOutputStream().use { baos ->
            java.util.zip.ZipOutputStream(baos).use { zos ->
                zos.putNextEntry(java.util.zip.ZipEntry("flight.txt.acmi"))
                zos.write(acmi.toByteArray())
                zos.closeEntry()
            }
            baos.toByteArray()
        }

        val parser = Acmi2xParser()
        val rec = parser.parse(zipBytes.inputStream(), "flight.zip", zipBytes.size.toLong(), "local_zip").getOrThrow()
        val s0 = rec.tracks.first().samples[0]
        val s1 = rec.tracks.first().samples[1]
        // Explicit 0 deg North heading must be preserved even though aircraft moved East on s1
        assertEquals(0.0, s0.headingDeg, 0.1)
        assertEquals(0.0, s1.headingDeg, 0.1)
        // Missing AGL / Fuel must remain null rather than fabricated
        org.junit.Assert.assertNull(s0.radarAltMeters)
        org.junit.Assert.assertNull(s0.fuelPercent)
        // Delta compression kept latitude/longitude and updated altitude to 1100m
        assertEquals(1100.0, s1.altitudeMeters, 0.1)

        // ZIP with no .acmi/.txt entry should fail cleanly
        val badZip = java.io.ByteArrayOutputStream().use { baos ->
            java.util.zip.ZipOutputStream(baos).use { zos ->
                zos.putNextEntry(java.util.zip.ZipEntry("image.png"))
                zos.write(byteArrayOf(1, 2, 3))
                zos.closeEntry()
            }
            baos.toByteArray()
        }
        assertTrue(parser.parse(badZip.inputStream(), "bad.zip", badZip.size.toLong(), "bad").isFailure)
    }

    @Test
    fun `parses large 25000-sample ACMI stream efficiently`() {
        val sb = StringBuilder()
        sb.append("FileType=text/acmi/tacview\nFileVersion=2.2\n0,ReferenceLongitude=8.5\n0,ReferenceLatitude=47.4\n")
        for (i in 0 until 25_000) {
            sb.append("#").append(i * 0.1).append('\n')
            val lon = (i % 1000) * 0.0001
            val lat = i * 0.00001
            sb.append("A01,T=").append(lon).append('|').append(lat).append('|').append(1500 + (i % 500)).append('\n')
        }
        val bytes = sb.toString().toByteArray()
        val rec = Acmi2xParser().parse(bytes.inputStream(), "large.txt.acmi", bytes.size.toLong(), "local_large").getOrThrow()
        assertEquals(25_000, rec.tracks.first().samples.size)
        assertEquals(2499.9, rec.durationSeconds, 0.2)
    }

    @Test
    fun `respects ACMI object creation and removal timestamps and never extrapolates outside bounds`() {
        val acmi = """
            FileType=text/acmi/tacview
            FileVersion=2.2
            0,ReferenceTime=2026-10-05T12:00:00Z
            0,ReferenceLongitude=8.55000
            0,ReferenceLatitude=47.45000
            0,Title=Lifecycle Sortie
            #0.0
            B01,T=0.0000|0.0000|1000|0|0|0|||90,Name=Lead,CallSign=VIPER-1,Coalition=Allies
            #10.0
            B01,T=0.0100|0.0000|1200|0|0|0|||90
            A01,T=0.0050|0.0050|2000|0|0|180|||180,Name=Intercept,CallSign=BANDIT-1,Coalition=Enemies
            #30.0
            B01,T=0.0300|0.0000|1600|0|0|0|||90
            A01,T=0.0050|-0.0050|2400|0|0|180|||180
            #30.5
            -A01
            #50.0
            B01,T=0.0500|0.0000|2000|0|0|0|||90
        """.trimIndent()

        val rec = Acmi2xParser().parse(
            inputStream = acmi.byteInputStream(),
            fileName = "lifecycle.txt.acmi",
            fileSizeBytes = acmi.length.toLong(),
            recordingId = "local_lifecycle"
        ).getOrThrow()

        assertEquals(50.0, rec.durationSeconds, 0.01)
        val lead = rec.tracks.first { it.id == "B01" }
        val bandit = rec.tracks.first { it.id == "A01" }

        assertEquals(0.0, lead.createdAtSeconds, 0.01)
        org.junit.Assert.assertNull(lead.removedAtSeconds)
        assertEquals(10.0, bandit.createdAtSeconds, 0.01)
        assertEquals(30.5, bandit.removedAtSeconds!!, 0.01)

        // Before creation (#5.0 < #10.0): hidden (null), no backward extrapolation
        org.junit.Assert.assertNull(TelemetryInterpolator.sampleAt(bandit, 5.0))
        org.junit.Assert.assertNull(TelemetryInterpolator.sampleAt(bandit, 9.95))

        // Inside active recorded interval (#10.0..#30.0): valid smooth interpolation
        val atSpawn = TelemetryInterpolator.sampleAt(bandit, 10.0)
        assertNotNull(atSpawn)
        assertEquals(2000.0, atSpawn!!.altitudeMeters, 0.1)

        val mid = TelemetryInterpolator.sampleAt(bandit, 20.0)
        assertNotNull(mid)
        assertEquals(2200.0, mid!!.altitudeMeters, 0.5)

        // Between last telemetry sample (30.0) and explicit removal (30.5): must NOT extrapolate beyond last sample
        org.junit.Assert.assertNull(TelemetryInterpolator.sampleAt(bandit, 30.25))

        // At/after explicit removal (#30.5, #40.0): hidden (null)
        org.junit.Assert.assertNull(TelemetryInterpolator.sampleAt(bandit, 30.5))
        org.junit.Assert.assertNull(TelemetryInterpolator.sampleAt(bandit, 40.0))

        // Lead remains active up to #50.0, then not extrapolated beyond #50.0
        assertNotNull(TelemetryInterpolator.sampleAt(lead, 40.0))
        org.junit.Assert.assertNull(TelemetryInterpolator.sampleAt(lead, 51.0))
    }

    @Test
    fun `parses large multi-track ACMI recording with 4 aircraft and 40000 samples`() {
        val sb = StringBuilder(2_000_000)
        sb.append("FileType=text/acmi/tacview\nFileVersion=2.2\n0,ReferenceLongitude=8.5\n0,ReferenceLatitude=47.4\n")
        val ids = listOf("A01", "A02", "A03", "A04")
        for (t in 0 until 10_000) {
            sb.append('#').append(t * 0.1).append('\n')
            for ((idx, id) in ids.withIndex()) {
                sb.append(id).append(",T=")
                    .append((t % 1000) * 0.0001 + idx * 0.01).append('|')
                    .append(t * 0.00001 + idx * 0.01).append('|')
                    .append(1200 + idx * 250 + (t % 200))
                if (t == 0) {
                    sb.append(",Name=Jet").append(idx).append(",CallSign=WING-").append(idx + 1)
                }
                sb.append('\n')
            }
        }
        val bytes = sb.toString().toByteArray()
        val startNs = System.nanoTime()
        val rec = Acmi2xParser().parse(bytes.inputStream(), "multi_40k.txt.acmi", bytes.size.toLong(), "local_m40k").getOrThrow()
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
        assertEquals(4, rec.tracks.size)
        assertEquals(40_000, rec.tracks.sumOf { it.samples.size })
        assertTrue("40k multi-track ACMI parse took ${elapsedMs}ms", elapsedMs < 10_000.0)
    }

    @Test
    fun `computes recording centroid from actual aircraft samples when ReferenceLatitude is a distant grid origin and filters decoys`() {
        val acmi = """
            FileType=text/acmi/tacview
            FileVersion=2.2
            0,ReferenceTime=2026-11-13T10:00:00Z
            0,ReferenceLongitude=25.00000
            0,ReferenceLatitude=25.00000
            0,Title=ADYAT11 Egypt Offset Test
            #0.0
            A01,T=5.9200|5.1200|500|0|0|346|||346,Name=F-16C,CallSign=cro,Type=Air+FixedWing,Coalition=Allies
            F01,T=5.9201|5.1201|490,Name=Flare,Type=Decoy+Flare
            C01,T=5.9202|5.1202|485,Name=Chaff,Type=Decoy+Chaff
            G01,T=5.9200|5.1200|100,Name=T-72,Type=Ground+Heavy+Armor
            #10.0
            A01,T=5.9220|5.1240|520|0|0|346|||346
            F01,T=5.9205|5.1205|400
            C01,T=5.9206|5.1206|390
            G01,T=5.9201|5.1201|100
        """.trimIndent()

        val rec = Acmi2xParser().parse(
            inputStream = acmi.byteInputStream(),
            fileName = "ADYAT11.zip.acmi",
            fileSizeBytes = acmi.length.toLong(),
            recordingId = "local_adyat"
        ).getOrThrow()

        // Decoys, chaff, and ground armor must be filtered out; only aircraft A01 remains
        assertEquals(1, rec.tracks.size)
        assertEquals("cro", rec.tracks.first().callsign)

        // Recording referenceLat / referenceLon and theater string must reflect the actual ~30.12N 30.92E flight area, not 25.00N 25.00E
        assertEquals(30.122, rec.referenceLat, 0.01)
        assertEquals(30.921, rec.referenceLon, 0.01)
        assertTrue("Theater should display 30.12°N 30.92°E, got ${rec.theater}", rec.theater.contains("30.12°N") && rec.theater.contains("30.92°E"))
    }

    @Test
    fun `never fabricates IAS TAS or Mach from position displacement and preserves recorded ACMI airspeed when present`() {
        val acmiPositionOnly = """
            FileType=text/acmi/tacview
            FileVersion=2.2
            0,ReferenceLongitude=30.00000
            0,ReferenceLatitude=30.00000
            #0.0
            A01,T=0.0000|0.0000|1000,Name=F-16C,CallSign=POS-ONLY
            #10.0
            A01,T=0.0000|0.0100|1000
            #20.0
            A01,T=0.0000|0.0100|1000
        """.trimIndent()

        val parser = Acmi2xParser()
        val recPosOnly = parser.parse(
            acmiPositionOnly.byteInputStream(),
            "pos_only.acmi",
            acmiPositionOnly.length.toLong(),
            "pos_only"
        ).getOrThrow()

        val trackPosOnly = recPosOnly.tracks.first()
        val s0 = trackPosOnly.samples[0]
        val s1 = trackPosOnly.samples[1]
        val s2Stationary = trackPosOnly.samples[2]

        // Position-only ACMI must have calculated Ground Speed (> 0 on moving segment, 0 on stationary segment)
        assertTrue("Moving segment must have positive calculated Ground Speed", s1.groundSpeedKnots > 150.0)
        assertEquals("Stationary segment must have 0.0 kt Ground Speed", 0.0, s2Stationary.groundSpeedKnots, 0.01)

        // Position-only ACMI must NOT invent recorded TAS, IAS, Mach, or recorded Heading
        org.junit.Assert.assertNull(s0.recordedTasKnots)
        org.junit.Assert.assertNull(s0.recordedIasKnots)
        org.junit.Assert.assertNull(s0.recordedMach)
        org.junit.Assert.assertNull(s1.recordedTasKnots)
        org.junit.Assert.assertNull(s1.recordedIasKnots)
        org.junit.Assert.assertNull(s1.recordedMach)
        org.junit.Assert.assertNull(s1.recordedHeadingDeg)

        // Moving due North (lat +0.01, lon +0.0) produces calculatedTrackDeg = 0 deg, while stationary point s2 has null calculatedTrackDeg
        assertNotNull(s1.calculatedTrackDeg)
        assertEquals(0.0, s1.calculatedTrackDeg!!, 0.5)
        org.junit.Assert.assertNull(s2Stationary.calculatedTrackDeg)

        // Now verify an ACMI stream with explicit recorded TAS (m/s), IAS (m/s), Mach, and crabbed Heading vs Eastbound Ground Track
        val acmiWithAirData = """
            FileType=text/acmi/tacview
            FileVersion=2.2
            0,ReferenceLongitude=30.00000
            0,ReferenceLatitude=30.00000
            #0.0
            B01,T=0.0000|0.0000|3000|0|2|75|||75,Name=F-16C,CallSign=AIRDATA-1,TAS=150.0,IAS=120.0,Mach=0.48
            #10.0
            B01,T=0.0150|0.0000|3000|0|2|75|||75,TAS=160.0,IAS=128.0,Mach=0.51
        """.trimIndent()

        val recAir = parser.parse(
            acmiWithAirData.byteInputStream(),
            "airdata.acmi",
            acmiWithAirData.length.toLong(),
            "airdata"
        ).getOrThrow()

        val airTrack = recAir.tracks.first()
        val a1 = airTrack.samples[1]
        assertTrue(airTrack.hasRecordedTas)
        assertTrue(airTrack.hasRecordedHeading)
        assertEquals(160.0 * (3600.0 / 1852.0), a1.recordedTasKnots!!, 0.05)
        assertEquals(128.0 * (3600.0 / 1852.0), a1.recordedIasKnots!!, 0.05)
        assertEquals(0.51, a1.recordedMach!!, 0.001)
        // Recorded heading is 75 deg (crabbing into crosswind), while calculated ground track is 90 deg (due East)
        assertEquals(75.0, a1.recordedHeadingDeg!!, 0.1)
        assertEquals(90.0, a1.calculatedTrackDeg!!, 0.5)
    }
}
