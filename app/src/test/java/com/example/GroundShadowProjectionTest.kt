package com.example

import com.example.engine.render3d.AircraftPose
import org.junit.Assert.assertEquals
import org.junit.Test

class GroundShadowProjectionTest {
    private fun project(m: FloatArray, x: Float, y: Float, z: Float): FloatArray {
        val o = FloatArray(4)
        // android.opengl.Matrix is a stub on the JVM, so multiply by hand (column-major).
        for (r in 0..3) o[r] = m[r] * x + m[4 + r] * y + m[8 + r] * z + m[12 + r]
        return o
    }

    @Test fun everyPointLandsOnThePlaneAndGroundPointsStay() {
        val m = FloatArray(16)
        AircraftPose.shadowProjection(m, 0.38f, 0.82f, 0.42f, 0.5f)
        for ((x, y, z) in listOf(Triple(1f, 3f, -2f), Triple(0f, 0.5f, 0f), Triple(-4f, 0.9f, 7f), Triple(2f, 0.2f, 1f))) {
            val o = project(m, x, y, z)
            assertEquals(0.5f, o[1], 1e-5f)
            assertEquals(1f, o[3], 1e-6f)
            // moves along the light ray: offset equals (height above plane) * (lx/ly, lz/ly)
            assertEquals(x - (y - 0.5f) * 0.38f / 0.82f, o[0], 1e-4f)
            assertEquals(z - (y - 0.5f) * 0.42f / 0.82f, o[2], 1e-4f)
        }
        val on = project(m, 3f, 0.5f, 4f)
        assertEquals(3f, on[0], 1e-5f); assertEquals(4f, on[2], 1e-5f)
    }
}

class GroundShadowSoftnessTest {
    @Test fun alphaFadesAndPenumbraGrows() {
        val near = AircraftPose.shadowAlpha(0f, 1f); val high = AircraftPose.shadowAlpha(0.6f, 1f)
        org.junit.Assert.assertTrue(near <= 0.42f + 1e-6f && high < near && high > 0.1f)
        org.junit.Assert.assertTrue(AircraftPose.penumbraKm(0.2f) > AircraftPose.penumbraKm(0f))
        org.junit.Assert.assertTrue(AircraftPose.penumbraKm(5f) <= 0.01f)
    }
    @Test fun tapsAddUpToTotalOpacity() {
        val a = AircraftPose.tapAlpha(0.3f, 7)
        assertEquals(0.3f, 1f - Math.pow((1f - a).toDouble(), 7.0).toFloat(), 1e-5f)
        // a 45 degree-ish sun would be a long trailing shadow; ours stays under 0.3 of the height
        org.junit.Assert.assertTrue(AircraftPose.SUN_X / AircraftPose.SUN_Y < 0.3f && AircraftPose.SUN_Z / AircraftPose.SUN_Y < 0.3f)
    }
}

class GroundShadowSlopeTest {
    @Test fun slopedPlaneProjectionLandsOnThePlane() {
        val m = FloatArray(16)
        // plane through (1, 2, 3) tilted: normal (0.2, 0.96, 0.1) normalised
        val len = Math.sqrt(0.2 * 0.2 + 0.96 * 0.96 + 0.1 * 0.1).toFloat()
        val nx = 0.2f / len; val ny = 0.96f / len; val nz = 0.1f / len
        AircraftPose.shadowProjectionOnPlane(m, 0.1f, 0.98f, 0.12f, nx, ny, nz, 1f, 2f, 3f)
        for ((x, y, z) in listOf(Triple(0f, 9f, 0f), Triple(4f, 2.5f, -2f), Triple(-3f, 20f, 8f))) {
            val ox = m[0] * x + m[4] * y + m[8] * z + m[12]
            val oy = m[1] * x + m[5] * y + m[9] * z + m[13]
            val oz = m[2] * x + m[6] * y + m[10] * z + m[14]
            assertEquals(0f, nx * (ox - 1f) + ny * (oy - 2f) + nz * (oz - 3f), 1e-4f)
        }
        // flat case equals the simple projection
        val a = FloatArray(16); val b = FloatArray(16)
        AircraftPose.shadowProjectionOnPlane(a, 0.1f, 0.98f, 0.12f, 0f, 1f, 0f, 0f, 0.5f, 0f)
        AircraftPose.shadowProjection(b, 0.1f, 0.98f, 0.12f, 0.5f)
        for (i in 0..15) assertEquals(b[i], a[i], 1e-5f)
    }
}
