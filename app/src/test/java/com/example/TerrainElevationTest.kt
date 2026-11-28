package com.example

import com.example.domain.geo.TerrainElevation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TerrainElevationTest {
    private fun lonOf(px: Double, z: Int) = px / (256.0 * (1L shl z)) * 360.0 - 180.0
    private fun latOf(py: Double, z: Int): Double {
        val n = 256.0 * (1L shl z)
        return Math.toDegrees(Math.atan(Math.sinh(Math.PI * (1 - 2 * py / n))))
    }

    @Test fun terrariumDecode() {
        assertEquals(0f, TerrainElevation.decode(128, 0, 0), 1e-3f)
        assertEquals(554.5f, TerrainElevation.decode(130, 42, 128), 1e-3f)
        assertEquals(-100f, TerrainElevation.decode(127, 156, 0), 1e-3f)
    }

    @Test fun planKeepsTileCountBoundedAndPicksSharperZoomForSmallAreas() {
        val small = TerrainElevation.plan(30.00, 30.05, 31.00, 31.05)
        assertTrue(small.tiles.size <= TerrainElevation.MAX_TILES)
        assertEquals(12, small.z)
        val big = TerrainElevation.plan(28.0, 32.0, 29.0, 34.0)
        assertTrue(big.tiles.size <= TerrainElevation.MAX_TILES)
        assertTrue(big.z < small.z)
        assertTrue(big.tiles.isNotEmpty())
    }

    @Test fun samplingAglAndFallbackWhenNoData() {
        TerrainElevation.clear()
        assertNull(TerrainElevation.sample(30.0, 31.0))
        assertNull(TerrainElevation.aglMeters(30.0, 31.0, 500.0))
        val z = 10; val tx = 596; val ty = 412
        // ground rises one metre per pixel column
        val m = FloatArray(256 * 256) { (it % 256).toFloat() }
        TerrainElevation.put(TerrainElevation.Tile(z, tx, ty, m))
        assertTrue(TerrainElevation.hasData)
        val lat = latOf(ty * 256 + 50.5, z); val lon = lonOf(tx * 256 + 100.5, z)
        assertEquals(100.0, TerrainElevation.sample(lat, lon)!!, 0.05)
        val lon2 = lonOf(tx * 256 + 101.0, z)   // halfway between columns 100 and 101
        assertEquals(100.5, TerrainElevation.sample(lat, lon2)!!, 0.05)
        // MSL vs AGL: 600 m MSL over 100 m ground = 500 m AGL; within 3 m of ground reads 0
        assertEquals(500.0, TerrainElevation.aglMeters(lat, lon, 600.0)!!, 0.1)
        assertEquals(0.0, TerrainElevation.aglMeters(lat, lon, 102.0)!!, 1e-9)
        assertNotNull(TerrainElevation.sample(lat, lon))
        // a place with no tile falls back to null
        assertNull(TerrainElevation.sample(10.0, 10.0))
        val v = TerrainElevation.version
        TerrainElevation.clear()
        assertTrue(TerrainElevation.version > v)
    }
}
