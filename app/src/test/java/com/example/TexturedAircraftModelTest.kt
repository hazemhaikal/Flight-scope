package com.example

import com.example.domain.model.AircraftShape
import com.example.engine.render3d.AircraftMesh
import com.example.engine.render3d.TexturedAircraftModel
import org.junit.Assert.*
import org.junit.Test

class TexturedAircraftModelTest {
    private fun xyz(buf: java.nio.FloatBuffer, n: Int): List<FloatArray> {
        val b = buf.duplicate(); b.position(0)
        val a = FloatArray(n * 8); b.get(a)
        return (0 until n).map { floatArrayOf(a[it * 8], a[it * 8 + 1], a[it * 8 + 2], a[it * 8 + 3], a[it * 8 + 4], a[it * 8 + 5], a[it * 8 + 6], a[it * 8 + 7]) }
    }

    private val texturedShapes = setOf(
        AircraftShape.MI24_HIND, AircraftShape.F16_VIPER, AircraftShape.F22_RAPTOR, AircraftShape.SU27_SUKHOI,
        AircraftShape.MIRAGE2000, AircraftShape.RAFALE, AircraftShape.C130_HERCULES, AircraftShape.AH64_APACHE,
        AircraftShape.CH47_CHINOOK, AircraftShape.KA52_ALLIGATOR
    )

    @Test fun exactlyTheImportedTypesHaveTexturedModels() {
        AircraftShape.entries.forEach {
            if (it in texturedShapes) assertNotNull(it.name, TexturedAircraftModel.forShape(it))
            else assertNull(it.name, TexturedAircraftModel.forShape(it))
        }
    }

    @Test fun importedModelsAreSaneAndCredited() {
        val creators = mapOf(
            AircraftShape.F16_VIPER to "iedalton", AircraftShape.F22_RAPTOR to "andertan", AircraftShape.SU27_SUKHOI to "Rhine_Lab_Muelsyse",
            AircraftShape.MIRAGE2000 to "manilov.ap", AircraftShape.RAFALE to "andertan", AircraftShape.C130_HERCULES to "EZ-GAZI",
            AircraftShape.AH64_APACHE to "ttfh3500", AircraftShape.CH47_CHINOOK to "maurib98", AircraftShape.KA52_ALLIGATOR to "S1Priv"
        )
        val lens = mapOf(
            AircraftShape.F16_VIPER to 2.10f, AircraftShape.F22_RAPTOR to 2.10f, AircraftShape.SU27_SUKHOI to 2.16f, AircraftShape.MIRAGE2000 to 2.88f,
            AircraftShape.RAFALE to 2.86f, AircraftShape.C130_HERCULES to 2.44f, AircraftShape.AH64_APACHE to 2.28f,
            AircraftShape.CH47_CHINOOK to 2.25f, AircraftShape.KA52_ALLIGATOR to 1.96f
        )
        creators.forEach { (shape, who) ->
            val m = TexturedAircraftModel.forShape(shape)!!
            assertTrue(shape.name, m.bodyVertexCount > 3000 && m.bodyVertexCount % 3 == 0)
            val v = xyz(m.body, m.bodyVertexCount)
            assertEquals(shape.name, lens[shape]!!, v.maxOf { it[2] } - v.minOf { it[2] }, 0.01f)
            v.forEach { assertTrue(it[6] in -0.01f..1.01f && it[7] in -0.01f..1.01f) }
            assertTrue(m.textureJpeg[0] == 0xFF.toByte() && m.textureJpeg[1] == 0xD8.toByte())
            listOf(who, "sketchfab.com/3d-models/", "CC BY 4.0", "creativecommons.org/licenses/by/4.0", "Modified").forEach { assertTrue("${shape.name} $it", m.creditLine.contains(it)) }
        }
        assertEquals(4, TexturedAircraftModel.forShape(AircraftShape.C130_HERCULES)!!.rotors.size)
        assertEquals(2, TexturedAircraftModel.forShape(AircraftShape.CH47_CHINOOK)!!.rotors.size)
        assertEquals(2, TexturedAircraftModel.forShape(AircraftShape.KA52_ALLIGATOR)!!.rotors.size)
        assertEquals(2, TexturedAircraftModel.forShape(AircraftShape.AH64_APACHE)!!.rotors.size)
        assertEquals(0, TexturedAircraftModel.forShape(AircraftShape.RAFALE)!!.rotors.size)
    }

    @Test fun typeInferenceNamesTheActualType() {
        fun inf(t: String) = AircraftShape.inferFromTrack("x", t)
        assertEquals(AircraftShape.SU27_SUKHOI, inf("Su-27"))
        assertEquals(AircraftShape.SU27_SUKHOI, inf("Su-35"))
        assertEquals(AircraftShape.SU27_FLANKER, inf("F-15C"))
        assertEquals(AircraftShape.STEALTH_GENERIC, inf("F-35A"))
        assertEquals(AircraftShape.F22_RAPTOR, inf("F-22A"))
        assertEquals(AircraftShape.DELTA_MIRAGE, inf("Eurofighter Typhoon"))
    }

    @Test fun counts_match_source_model() {
        val m = TexturedAircraftModel.forShape(AircraftShape.MI24_HIND)!!
        // Source: 4,237 triangles in total (body+gear 3,489, main rotor 430, tail rotor 318)
        assertEquals(4237 * 3, m.bodyVertexCount + m.rotors.sumOf { it.vertexCount })
        assertEquals(430 * 3, m.rotors[0].vertexCount)
        assertEquals(318 * 3, m.rotors[1].vertexCount)
    }

    @Test fun body_length_matches_scale_constant_and_axes() {
        val m = TexturedAircraftModel.forShape(AircraftShape.MI24_HIND)!!
        val v = xyz(m.body, m.bodyVertexCount)
        val zmin = v.minOf { it[2] }; val zmax = v.maxOf { it[2] }
        assertEquals(2.18f, zmax - zmin, 0.01f)   // AircraftScale MI24_LEN
        assertTrue("symmetric x", Math.abs(v.minOf { it[0] } + v.maxOf { it[0] }) < 0.01f)
        // nose (+Z) end is lower and narrower than the tail end top: canopy side; tail fin is at -Z
        val tailTop = v.filter { it[2] < -0.9f }.maxOf { it[1] }
        val noseTop = v.filter { it[2] > 0.9f }.maxOf { it[1] }
        assertTrue(tailTop > noseTop)
    }

    @Test fun uv_normals_and_pivots_sane() {
        val m = TexturedAircraftModel.forShape(AircraftShape.MI24_HIND)!!
        listOf(m.body to m.bodyVertexCount, m.rotors[0].buffer to m.rotors[0].vertexCount, m.rotors[1].buffer to m.rotors[1].vertexCount).forEach { (b, n) ->
            xyz(b, n).forEach {
                assertTrue(it[6] in -0.01f..1.01f && it[7] in -0.01f..1.01f)
                val len = Math.sqrt((it[3] * it[3] + it[4] * it[4] + it[5] * it[5]).toDouble())
                assertEquals(1.0, len, 0.02)
            }
        }
        // main rotor spans about 1.87 units around its hub (about 15 m at the 17.5 m fuselage scale)
        val r = xyz(m.rotors[0].buffer, m.rotors[0].vertexCount)
        val reach = r.maxOf { Math.hypot(it[0].toDouble(), it[2].toDouble()) }
        assertTrue(reach in 0.85..1.05)
        assertTrue(m.textureJpeg.size > 100_000 && m.textureJpeg[0] == 0xFF.toByte() && m.textureJpeg[1] == 0xD8.toByte())
    }

    @Test fun mesh_buffer_uses_silhouette_and_credit_has_required_parts() {
        val mesh = AircraftMesh.getMesh(AircraftShape.MI24_HIND)
        val m = TexturedAircraftModel.forShape(AircraftShape.MI24_HIND)!!
        assertEquals(m.bodyVertexCount + m.rotors.sumOf { it.vertexCount }, mesh.bodyVertexCount)
        val c = m.creditLine
        listOf("Duane's Mind", "sketchfab.com/3d-models/mi-24-hind-004d68143e1a4df88e136dbc0a05f181", "CC BY 4.0", "creativecommons.org/licenses/by/4.0", "Modified").forEach { assertTrue(it, c.contains(it)) }
    }
}
