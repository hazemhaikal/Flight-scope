package com.example

import com.example.domain.analysis.ChartChannel
import com.example.domain.analysis.ChartSource
import com.example.domain.analysis.MeasurementEngine
import com.example.ui.components.measurementRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeasurementEngineTest {
    private class Pt(val lat: Double, val lon: Double, val alt: Double?, val t: Double?)

    private class Fake(val pts: List<Pt>) : ChartSource {
        override val key: Any get() = this
        override val label: String get() = "fake"
        override val sampleCount: Int get() = pts.size
        override val hasTimeAxis: Boolean get() = pts.all { it.t != null }
        override val channels: List<ChartChannel> get() = listOf(ChartChannel.ALTITUDE)
        override fun timeAt(i: Int) = pts[i].t
        override fun latAt(i: Int) = pts[i].lat
        override fun lonAt(i: Int) = pts[i].lon
        override fun valueAt(channel: ChartChannel, i: Int) = if (channel == ChartChannel.ALTITUDE) pts[i].alt else null
        override fun badge(channel: ChartChannel) = "RECORDED"
        override fun note(channel: ChartChannel): String? = null
    }

    @Test fun northwardOneDegree() {
        val m = MeasurementEngine.measure(Fake(listOf(Pt(0.0, 0.0, 0.0, 0.0), Pt(1.0, 0.0, 1000.0, 600.0))), 0, 1)!!
        assertEquals(111.19, m.distanceKm, 0.05)
        assertEquals(0.0, m.bearingDeg!!, 0.001)
        assertEquals(1000.0, m.altitudeDiffM!!, 1e-9)
        assertEquals(3280.84, m.altitudeDiffFt!!, 0.01)
        assertEquals(600.0, m.elapsedSeconds!!, 1e-9)
        assertEquals(111.19 / 1.852, m.distanceNm, 0.03)
        assertEquals(111190.0 / 600.0 * 1.943844, m.averageGroundSpeedKnots!!, 0.2)
        assertEquals(1000.0 / 600.0 * 196.8504, m.averageVerticalSpeedFpm!!, 0.1)
        assertTrue(m.slantKm!! > m.distanceKm)
    }

    @Test fun southWestNegativeCoordinates() {
        val m = MeasurementEngine.measure(Fake(listOf(Pt(-33.9, -70.7, null, null), Pt(-34.9, -71.7, null, null))), 0, 1)!!
        val b = m.bearingDeg!!
        assertTrue("bearing $b should be SW", b in 180.0..270.0)
    }

    @Test fun eastAcrossAntimeridianTakesShortWay() {
        val m = MeasurementEngine.measure(Fake(listOf(Pt(0.0, 179.5, null, null), Pt(0.0, -179.5, null, null))), 0, 1)!!
        assertEquals(111.19, m.distanceKm, 0.1)
        assertEquals(90.0, m.bearingDeg!!, 0.001)
    }

    @Test fun westBearingIs270() {
        assertEquals(270.0, MeasurementEngine.bearing(0.0, 10.0, 0.0, 9.0), 0.001)
    }

    @Test fun samePointHasNoBearingAndNoSpeed() {
        val m = MeasurementEngine.measure(Fake(listOf(Pt(10.0, 10.0, 5.0, 3.0), Pt(10.0, 10.0, 5.0, 3.0))), 1, 1)!!
        assertEquals(0.0, m.distanceKm, 1e-9)
        assertNull(m.bearingDeg)
        assertEquals(0.0, m.elapsedSeconds!!, 1e-9)
        assertNull(m.averageGroundSpeedKnots)
        assertNull(m.averageVerticalSpeedFpm)
        assertTrue(measurementRows(m, true).any { it.second.startsWith("undefined") })
    }

    @Test fun missingAltitudeOrTimeGivesNullsNotZeros() {
        val src = Fake(listOf(Pt(0.0, 0.0, 10.0, null), Pt(0.0, 0.1, null, null)))
        val m = MeasurementEngine.measure(src, 0, 1)!!
        assertNull(m.altitudeDiffM); assertNull(m.elapsedSeconds); assertNull(m.slantKm)
        assertNull(m.averageGroundSpeedKnots); assertNull(m.averageVerticalSpeedFpm)
        val rows = measurementRows(m, true).toMap()
        assertTrue(rows.getValue("Altitude difference (B minus A)").startsWith("unavailable"))
        assertTrue(rows.getValue("Elapsed (B minus A)").startsWith("unavailable"))
        assertFalse(rows.keys.any { it.startsWith("Avg ground") })
    }

    @Test fun bEarlierThanAIsSignedAndSpeedStaysPositive() {
        val src = Fake(listOf(Pt(0.0, 0.0, 0.0, 0.0), Pt(0.0, 0.1, 100.0, 60.0)))
        val m = MeasurementEngine.measure(src, 1, 0)!!
        assertEquals(-60.0, m.elapsedSeconds!!, 1e-9)
        assertEquals(-100.0, m.altitudeDiffM!!, 1e-9)
        assertTrue(m.averageGroundSpeedKnots!! > 0)
        assertEquals(m.bearingDeg!!, 270.0, 0.01)
        assertTrue(measurementRows(m, true).toMap().getValue("Elapsed (B minus A)").startsWith("-1:00"))
    }

    @Test fun curvedPathSpeedUsesPathNotDisplacement() {
        // out 1 deg north then back to start: displacement 0, path ~222 km
        val src = Fake(listOf(Pt(0.0, 0.0, 0.0, 0.0), Pt(1.0, 0.0, 0.0, 300.0), Pt(0.0, 0.0, 0.0, 600.0)))
        val m = MeasurementEngine.measure(src, 0, 2)!!
        assertEquals(0.0, m.distanceKm, 1e-6)
        assertEquals(222.4, m.pathKm, 0.2)
        assertEquals(0.0, m.netSpeedKnots!!, 1e-6)
        assertEquals(222390.0 / 600.0 * 1.943844, m.averageGroundSpeedKnots!!, 0.5)
        val r = measurementRows(m, true).map { it.first }
        assertTrue(r.any { it.startsWith("Avg ground speed (path") } && r.any { it.startsWith("Net speed") })
    }

    @Test fun reversedABKeepsVerticalSpeedSignAndPathEqual() {
        val src = Fake(listOf(Pt(0.0, 0.0, 0.0, 0.0), Pt(0.0, 0.1, 100.0, 60.0)))
        val f = MeasurementEngine.measure(src, 0, 1)!!; val r = MeasurementEngine.measure(src, 1, 0)!!
        assertEquals(f.averageVerticalSpeedFpm!!, r.averageVerticalSpeedFpm!!, 1e-9)
        assertTrue(f.averageVerticalSpeedFpm!! > 0)
        assertEquals(f.pathKm, r.pathKm, 1e-9)
    }

    @Test fun segmentBreakIsSkippedAndReported() {
        val pts = listOf(Pt(0.0, 0.0, 0.0, 0.0), Pt(0.0, 0.1, 0.0, 10.0), Pt(0.0, 5.0, 0.0, 20.0), Pt(0.0, 5.1, 0.0, 30.0))
        val seg = intArrayOf(0, 0, 1, 1)
        val src = object : ChartSource by Fake(pts) { override fun segmentAt(i: Int) = seg[i] }
        val m = MeasurementEngine.measure(src, 0, 3)!!
        assertEquals(1, m.pathGapsSkipped)
        assertEquals(22.2, m.pathKm, 0.1)
        assertTrue(measurementRows(m, true).toMap().getValue("Path length along track").contains("segment break"))
    }

    @Test fun chordMatchesTrueGeometry() {
        // 10 km altitude difference, zero arc: chord = 10 km
        assertEquals(10.0, MeasurementEngine.chordKm(0.0, 0.0, 10000.0), 1e-6)
        // quarter circle at surface: chord = R*sqrt2
        assertEquals(6371.0 * Math.sqrt(2.0), MeasurementEngine.chordKm(6371.0 * Math.PI / 2, 0.0, 0.0), 1e-6)
    }

    @Test fun outOfRangeIndexReturnsNull() {
        val src = Fake(listOf(Pt(0.0, 0.0, 0.0, 0.0), Pt(0.0, 0.1, 0.0, 1.0)))
        assertNull(MeasurementEngine.measure(src, -1, 1)); assertNull(MeasurementEngine.measure(src, 0, 2))
    }

    @Test fun nearestIndexAtTime() {
        val src = Fake(listOf(Pt(0.0, 0.0, 0.0, 0.0), Pt(0.0, 0.1, 0.0, 10.0), Pt(0.0, 0.2, 0.0, 20.0)))
        assertEquals(1, MeasurementEngine.nearestIndexAtTime(src, 12.0))
        assertEquals(2, MeasurementEngine.nearestIndexAtTime(src, 99.0))
        assertNull(MeasurementEngine.nearestIndexAtTime(Fake(listOf(Pt(0.0, 0.0, 0.0, null), Pt(0.0, 0.0, 0.0, null))), 1.0))
        assertNotNull(MeasurementEngine.measure(src, 0, 2))
    }
}

class AircraftScaleTest {
    private val f16 = com.example.domain.model.AircraftShape.F16_VIPER
    private val S = com.example.engine.render3d.AircraftScale

    @Test fun trueScaleGivesRealWingspan() {
        val k = S.worldScaleKm(f16, 1.04f, 5.0f, S.MODE_TRUE)
        // the F-16 mesh is now the imported real-proportion model, scaled so its 2.10-unit extent equals the 15.03 m catalogue length
        val spanM = k * 2.10 * 1000
        assertEquals(15.03, spanM, 0.1)
        assertTrue(spanM > 9.96 * 0.75 && spanM < 15.03 * 1.25)
    }

    @Test fun fitIsTrueWhenZoomedInAndLargerWhenFar() {
        val near = S.worldScaleKm(f16, 1.04f, 0.15f, S.MODE_FIT)
        assertEquals(S.worldScaleKm(f16, 1.04f, 0.15f, S.MODE_TRUE), near, 1e-9f)
        val far = S.worldScaleKm(f16, 1.04f, 20f, S.MODE_FIT)
        assertEquals(0.6f, far, 1e-6f)
    }

    @Test fun markerIsOldOversizedIcon() {
        val m = S.worldScaleKm(f16, 1.04f, 5f, S.MODE_MARKER)
        assertTrue(m * 1.04 * 2 * 1000 > 250)
    }

    @Test fun cycleVisitsAllFourAndLabelsMatch() {
        var m = S.MODE_FIT; val seen = mutableListOf<String>()
        repeat(4) { seen.add(S.label(m)); m = S.nextMode(m) }
        assertEquals(listOf("SIZE FIT", "SIZE ~TYPE", "SIZE MARK", "SIZE MARK 2x"), seen)
        assertEquals(S.MODE_FIT, m, 0f)
    }
}

class AttitudeEstimatorTest {
    private val A = com.example.domain.analysis.AttitudeEstimator
    private fun pt(i: Int, lat: Double, lon: Double, ele: Double, hdg: Double, kt: Double, seg: Int = 0) =
        com.example.domain.model.GpxTrackPoint(lat, lon, ele, null, i * 1.0, seg, kt, hdg)

    @Test fun lowSpeedFadesToLevelAndFullSpeedIsUnattenuated() {
        val still = A.estimate(2.0, 0.5, 3.0)
        assertEquals(0.0, still.pitchDeg, 0.0); assertEquals(0.0, still.rollDeg, 0.0)
        val mid = A.estimate(12.5, 0.2, 2.0).rollDeg
        val full = Math.toDegrees(Math.atan(12.5 * 0.2 / 9.80665))
        assertEquals(full * 0.5, mid, 1e-9)
        assertEquals(Math.toDegrees(Math.atan2(5.0, 25.0)), A.estimate(25.0, 0.0, 5.0).pitchDeg, 1e-9)
    }

    @Test fun climbPitchesUpDescentPitchesDown() {
        assertEquals(Math.toDegrees(Math.atan2(5.0, 100.0)), A.estimate(100.0, 0.0, 5.0).pitchDeg, 1e-9)
        assertTrue(A.estimate(100.0, 0.0, -5.0).pitchDeg < 0)
    }

    @Test fun rightTurnBanksRightLeftBanksLeftAndSizeIsCoordinated() {
        val r = A.estimate(100.0, Math.toRadians(3.0), 0.0).rollDeg
        assertEquals(Math.toDegrees(Math.atan(100.0 * Math.toRadians(3.0) / 9.80665)), r, 1e-9) // about 28 deg
        assertTrue(A.estimate(100.0, -Math.toRadians(3.0), 0.0).rollDeg < 0)
        assertTrue(A.estimate(100.0, 5.0, 0.0).rollDeg <= 70.0)
    }

    @Test fun gpxClimbAndTurnAreEstimatedFromThePath() {
        val pts = (0..8).map { pt(it, 30.0 + it * 0.001, 31.0, 100.0 + it * 5.0, it * 3.0, 150.0) } // 5 m/s climb, 3 deg/s right turn
        val a = A.forGpx(pts, 4)
        assertTrue("pitch ${a.pitchDeg}", a.pitchDeg > 3.0)
        assertTrue("roll ${a.rollDeg}", a.rollDeg > 10.0)
    }

    @Test fun gpxMissingDataOrSegmentBreakIsLevel() {
        val noEle = (0..8).map { com.example.domain.model.GpxTrackPoint(30.0, 31.0, null, null, it.toDouble(), 0, 150.0, 0.0) }
        assertEquals(0.0, A.forGpx(noEle, 4).pitchDeg, 0.0)
        val lone = listOf(pt(0, 30.0, 31.0, 0.0, 0.0, 150.0, 0), pt(1, 30.0, 31.0, 0.0, 0.0, 150.0, 1), pt(2, 30.0, 31.0, 0.0, 0.0, 150.0, 2))
        assertEquals(0.0, A.forGpx(lone, 1).rollDeg, 0.0)
        assertEquals(0.0, A.forGpx(emptyList(), 0).rollDeg, 0.0)
    }

    @Test fun gpxStationaryTrackStaysLevel() {
        val pts = (0..8).map { pt(it, 30.0, 31.0, 100.0, 0.0, 0.0) }
        assertEquals(0.0, A.forGpx(pts, 4).pitchDeg, 0.0)
    }
}
