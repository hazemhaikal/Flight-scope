package com.example

import com.example.domain.analysis.GpxGroundDatum
import com.example.domain.model.GpxTrackPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class GpxGroundDatumTest {
    private fun pt(i: Int, ele: Double, kt: Double) = GpxTrackPoint(30.0, 31.0, ele, null, i * 2.0, 0, kt, 0.0)

    @Test fun flightTrackGetsFieldDatumAndCruiseIsAirborne() {
        val pts = (0 until 40).map { pt(it, 120.0 + (it % 3), 5.0) } +
            (0 until 60).map { pt(40 + it, 120.0 + it * 4.0, 80.0) } +
            (0 until 60).map { pt(100 + it, 360.0, 90.0) } +
            (0 until 40).map { pt(160 + it, 121.0, 5.0) }
        val d = GpxGroundDatum.compute(pts)!!
        assertEquals(121.0, d, 2.0)
        assertEquals(0.0, GpxGroundDatum.heightAboveGroundM(122.0, d), 0.0)      // taxi: on ground
        assertEquals(360.0 - d, GpxGroundDatum.heightAboveGroundM(360.0, d), 1e-9) // cruise: airborne
    }

    @Test fun groundVehicleOnHillsGetsNoDatum() {
        // slow start, fast, climbing 100 m on a hill, but the track never has a slow ground phase at both... still qualifies by signature
        val hills = (0 until 100).map { pt(it, 100.0 + it, 20.0) } // never under 15 kt: no slow phase
        assertNull(GpxGroundDatum.compute(hills))
    }

    @Test fun shortOrFlatTracksGetNoDatum() {
        assertNull(GpxGroundDatum.compute((0 until 10).map { pt(it, 100.0, 5.0) }))
        assertNull(GpxGroundDatum.compute((0 until 60).map { pt(it, 100.0 + it % 3, 5.0) })) // never fast, never climbs
        assertNotNull(GpxGroundDatum.compute((0 until 20).map { pt(it, 100.0, 5.0) } + (20 until 40).map { pt(it, 200.0, 60.0) } + (40 until 60).map { pt(it, 100.0, 5.0) }))
    }

    @Test fun cacheReturnsSameResultForSameList() {
        val pts = (0 until 40).map { pt(it, 100.0, 5.0) }
        assertEquals(GpxGroundDatum.forTrack(pts), GpxGroundDatum.forTrack(pts))
    }
}
