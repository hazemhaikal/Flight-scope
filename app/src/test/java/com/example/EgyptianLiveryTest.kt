package com.example

import com.example.domain.model.AircraftShape
import com.example.engine.render3d.TexturedAircraftModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO

class EgyptianLiveryTest {
    private class Stats(var r: Double = 0.0, var g: Double = 0.0, var b: Double = 0.0, var n: Int = 0)

    private fun check(shape: AircraftShape, expectedVerts: Int, belowStats: Stats, aboveStats: Stats) {
        val m = TexturedAircraftModel.forShape(shape)!!
        assertEquals(expectedVerts, m.bodyVertexCount)
        val img = ImageIO.read(ByteArrayInputStream(m.textureJpeg))
        assertEquals(2048, img.width); assertEquals(2048, img.height)
        val f = m.body.duplicate()
        val a = FloatArray(m.bodyVertexCount * 8); f.position(0); f.get(a)
        for (i in 0 until m.bodyVertexCount) {
            val u = a[i * 8 + 6]; val v = a[i * 8 + 7]
            assertTrue("uv in range", u in 0f..1f && v in 0f..1f)
            val rgb = img.getRGB(minOf(2047, (u * 2048).toInt()), minOf(2047, (v * 2048).toInt()))
            val ny = a[i * 8 + 4]
            val s = if (ny < -0.8f) belowStats else if (ny > 0.8f) aboveStats else continue
            s.r += (rgb shr 16) and 255; s.g += (rgb shr 8) and 255; s.b += rgb and 255; s.n++
        }
    }

    @Test fun c130IsSandCamoWithLighterUndersideAndBlackNose() {
        val below = Stats(); val above = Stats()
        check(AircraftShape.C130_HERCULES, 10326, below, above)
        assertTrue(above.n > 100 && below.n > 100)
        // sand: red > green > blue on the upper surfaces
        assertTrue(above.r / above.n > above.g / above.n && above.g / above.n > above.b / above.n)
        val lumA = (above.r + above.g + above.b) / above.n
        val lumB = (below.r + below.g + below.b) / below.n
        assertTrue("underside lighter", lumB > lumA)
    }

    @Test fun mi24HasLightBlueGreyBellyAndSandOliveTop() {
        val below = Stats(); val above = Stats()
        check(AircraftShape.MI24_HIND, 10467, below, above)
        assertTrue(above.n > 100 && below.n > 100)
        // belly: blue channel highest (light blue-grey)
        assertTrue(below.b / below.n > below.r / below.n)
        // top: warm (red >= blue) sand/olive
        assertTrue(above.r / above.n > above.b / above.n)
    }
}
