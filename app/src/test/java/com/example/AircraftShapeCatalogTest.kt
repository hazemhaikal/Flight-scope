package com.example

import com.example.domain.model.AircraftShape
import com.example.engine.render3d.AircraftMesh
import com.example.engine.render3d.AircraftScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AircraftShapeCatalogTest {
    @Test fun everyShapeHasMeshAndSaneScale() {
        for (s in AircraftShape.entries) {
            val m = AircraftMesh.getMesh(s)
            assertTrue("$s body", m.bodyVertexCount > 60 && m.bodyVertexCount % 3 == 0)
            val (span, len) = AircraftScale.realSpanLengthMeters(s)
            assertTrue("$s length", len in 10f..40f)
            assertTrue("$s span", span == 0f || span in 5f..45f)
            val k = AircraftScale.trueScaleKm(s, m.wingtipSpanHalf)
            assertTrue("$s scale $k", k in 0.003f..0.02f)
        }
    }

    @Test fun inferencePicksNamedTypes() {
        assertEquals(AircraftShape.RAFALE, AircraftShape.inferFromTrack("X", "Dassault Rafale"))
        assertEquals(AircraftShape.MIRAGE2000, AircraftShape.inferFromTrack("X", "Mirage 2000-5"))
        assertEquals(AircraftShape.DELTA_MIRAGE, AircraftShape.inferFromTrack("X", "Mirage III"))
        assertEquals(AircraftShape.C130_HERCULES, AircraftShape.inferFromTrack("X", "C-130H"))
        assertEquals(AircraftShape.MI24_HIND, AircraftShape.inferFromTrack("X", "Mi-24P"))
        assertEquals(AircraftShape.AH64_APACHE, AircraftShape.inferFromTrack("X", "AH-64E"))
        assertEquals(AircraftShape.CH47_CHINOOK, AircraftShape.inferFromTrack("X", "CH-47F"))
        assertEquals(AircraftShape.KA52_ALLIGATOR, AircraftShape.inferFromTrack("X", "Ka-52"))
        assertEquals(AircraftShape.CASA_C295, AircraftShape.inferFromTrack("X", "CASA C295M"))
        assertEquals(AircraftShape.F16_VIPER, AircraftShape.inferFromTrack("X", "F-16C"))
    }

    @Test fun rotorcraftFlagOnlyOnHelicopters() {
        val rot = AircraftShape.entries.filter { it.isRotorcraft }.toSet()
        assertEquals(setOf(AircraftShape.HELICOPTER, AircraftShape.MI24_HIND, AircraftShape.AH64_APACHE, AircraftShape.CH47_CHINOOK, AircraftShape.KA52_ALLIGATOR), rot)
    }
}
