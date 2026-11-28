package com.example

import com.example.domain.analysis.ChartChannel
import com.example.domain.analysis.ChartChannelCatalog
import com.example.engine.acmi.Acmi2xParser
import org.junit.Assert.*
import org.junit.Test

class ParserAttitudePresenceTest {
    @Test fun attitudePresenceSurvivesParsing() {
        val acmi = """
            FileType=text/acmi/tacview
            FileVersion=2.2
            0,ReferenceTime=2024-01-01T00:00:00Z
            #0.0
            A01,T=-31.0|30.0|1000,Name=F-16C,CallSign=POS-ONLY,Coalition=Allies
            A02,T=-31.1|30.1|1000|10|5|90,Name=F-16C,CallSign=WITH-ATT,Coalition=Allies
            #10.0
            A01,T=-31.01|30.0|1100
            A02,T=-31.11|30.1|1100|12|6|91
        """.trimIndent()
        val bytes = acmi.toByteArray()
        val flight = Acmi2xParser().parse(bytes.inputStream(), "att.txt.acmi", bytes.size.toLong(), "att").getOrThrow()
        val pos = flight.tracks.first { it.callsign == "POS-ONLY" }
        val att = flight.tracks.first { it.callsign == "WITH-ATT" }
        val posCh = ChartChannelCatalog.availableChannels(pos)
        val attCh = ChartChannelCatalog.availableChannels(att)
        assertFalse(ChartChannel.PITCH in posCh)
        assertFalse(ChartChannel.ROLL in posCh)
        assertTrue(ChartChannel.PITCH in attCh)
        assertTrue(ChartChannel.ROLL in attCh)
        assertEquals(6.0, ChartChannel.PITCH.extract(att.samples.last())!!, 1e-9)
        assertNull(ChartChannel.PITCH.extract(pos.samples.last()))
    }

    @Test fun positionOnlyTrackGetsEstimatedPitchAndRollButNeverRecordedFlags() {
        // 120 m/s east-ish, climbing 10 m/s, heading turning right about 3 deg/s
        val sb = StringBuilder("FileType=text/acmi/tacview\nFileVersion=2.2\n0,ReferenceTime=2024-01-01T00:00:00Z\n")
        var lon = 30.0; var lat = 30.0
        for (k in 0..12) {
            val hdg = Math.toRadians(90.0 + 3.0 * k)
            sb.append("#${k}.0\nA01,T=${lon}|${lat}|${1000 + 10 * k},Name=F-16C,CallSign=EST,Coalition=Allies\n")
            lon += 120.0 * Math.sin(hdg) / (111320.0 * Math.cos(Math.toRadians(lat)))
            lat += 120.0 * Math.cos(hdg) / 111320.0
        }
        val b = sb.toString().toByteArray()
        val f = Acmi2xParser().parse(b.inputStream(), "e.acmi", b.size.toLong(), "e").getOrThrow()
        val t = f.tracks.single()
        val s = t.samples[8]
        assertFalse(s.hasRecordedPitch); assertFalse(s.hasRecordedRoll)
        assertTrue("est pitch ${s.estPitchDeg}", s.estPitchDeg > 2.0)
        assertTrue("est roll ${s.estRollDeg}", s.estRollDeg > 8.0)
        assertEquals(0.0, s.pitchDeg, 0.0) // recorded fields stay untouched
        assertEquals(0.0, s.rollDeg, 0.0)
        val mid = com.example.domain.model.TelemetryInterpolator.sampleAt(t, 8.5)!!
        assertTrue(mid.estRollDeg > 8.0)
        assertFalse(mid.hasRecordedRoll)
    }
}
