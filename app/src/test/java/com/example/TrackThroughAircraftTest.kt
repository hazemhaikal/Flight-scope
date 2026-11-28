package com.example

import com.example.engine.render3d.AircraftPose
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackThroughAircraftTest {
    private val pad = AircraftPose.GROUND_PAD_KM

    @Test fun inFlightTheModelOriginIsExactlyOnTheTrackPoint() {
        for (agl in listOf(0.2f, 1f, 5f, 12f)) {
            val ground = 0.3f
            val posY = ground + pad + agl
            assertEquals(posY, AircraftPose.blendedOriginY(posY, ground, 0.01f), 1e-6f)
        }
    }

    @Test fun onTheGroundTheLowestPointRestsOnTheSurface() {
        val ground = 0.3f; val lift = 0.01f
        val o = AircraftPose.blendedOriginY(ground + pad, ground, lift)
        assertEquals(ground + lift, o, 1e-6f) // origin = surface + lift
    }

    @Test fun blendIsContinuousAndNeverBelowTheGroundRestHeight() {
        val ground = 0.0f; val lift = 0.01f
        var prev = AircraftPose.blendedOriginY(ground + pad, ground, lift)
        var agl = 0f
        while (agl < 0.1f) {
            val o = AircraftPose.blendedOriginY(ground + pad + agl, ground, lift)
            assertTrue(Math.abs(o - prev) < 0.0015f)
            assertTrue(o >= ground + lift - 1e-6f)
            prev = o; agl += 0.0005f
        }
    }
}
