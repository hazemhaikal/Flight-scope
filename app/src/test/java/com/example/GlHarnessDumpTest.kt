package com.example

import com.example.domain.model.AircraftShape
import com.example.engine.render3d.AircraftMesh
import com.example.engine.render3d.AircraftPose
import com.example.engine.render3d.AircraftScale
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Exports the REAL mesh data and the REAL pose/scale math so an offline rasterizer can draw them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GlHarnessDumpTest {
    private fun tris(shape: AircraftShape): List<FloatArray> {
        val m = AircraftMesh.getMesh(shape)
        val fb = m.bodyFloatBuffer.duplicate(); fb.position(0)
        val n = m.bodyVertexCount
        val arr = FloatArray(n * 6); fb.get(arr)
        return (0 until n / 3).map { t -> FloatArray(18) { arr[t * 18 + it] } }
    }

    @Test fun dump() {
        val dir = File("build/gl-harness").apply { mkdirs() }
        val sb = StringBuilder("{")
        for ((si, shape) in AircraftShape.entries.withIndex()) {
            val tr = tris(shape)
            var minX = 1e9f; var maxX = -1e9f; var minY = 1e9f; var maxY = -1e9f; var minZ = 1e9f; var maxZ = -1e9f
            tr.forEach { t -> for (v in 0 until 3) { val x = t[v * 6]; val y = t[v * 6 + 1]; val z = t[v * 6 + 2]
                minX = minOf(minX, x); maxX = maxOf(maxX, x); minY = minOf(minY, y); maxY = maxOf(maxY, y); minZ = minOf(minZ, z); maxZ = maxOf(maxZ, z) } }
            val half = AircraftMesh.getMesh(shape).wingtipSpanHalf
            if (si > 0) sb.append(",")
            sb.append("\"${shape.name}\":{\"x\":[$minX,$maxX],\"y\":[$minY,$maxY],\"z\":[$minZ,$maxZ],\"wingtipHalf\":$half,\"trueScaleKm\":${AircraftScale.trueScaleKm(shape, half)}}")
        }
        sb.append("}")
        File(dir, "extents.json").writeText(sb.toString())
        // scenes: pose matrices from the real code
        val shape = AircraftShape.F16_VIPER
        val half = AircraftMesh.getMesh(shape).wingtipSpanHalf
        val scenes = listOf(
            Triple("taxi_level_fit_close", doubleArrayOf(0.015, 0.0, 0.0), 0.35f to AircraftScale.MODE_FIT),
            Triple("taxi_level_OLD_DEFAULT_close", doubleArrayOf(0.015, 0.0, 0.0), 0.35f to -1f),
            Triple("airborne312_fit_close", doubleArrayOf(0.312, 0.0, 0.0), 0.35f to AircraftScale.MODE_FIT),
            Triple("climb8_right30_fit_close", doubleArrayOf(0.15, 8.0, 30.0), 0.35f to AircraftScale.MODE_FIT),
            Triple("descent6_left35_fit_close", doubleArrayOf(0.15, -6.0, -35.0), 0.35f to AircraftScale.MODE_FIT),
            Triple("att_level_true", doubleArrayOf(0.015, 0.0, 0.0), 0.35f to AircraftScale.MODE_TRUE),
            Triple("att_climb8_right30_true", doubleArrayOf(0.15, 8.0, 30.0), 0.35f to AircraftScale.MODE_TRUE),
            Triple("att_descent6_left35_true", doubleArrayOf(0.15, -6.0, -35.0), 0.35f to AircraftScale.MODE_TRUE),
            Triple("taxi_level_fit_far", doubleArrayOf(0.015, 0.0, 0.0), 5.0f to AircraftScale.MODE_FIT)
        )
        val out = StringBuilder("[")
        val tri = tris(shape)
        for ((i, sc) in scenes.withIndex()) {
            val (name, p, camMode) = sc
            val scale = if (camMode.second < 0f) (camMode.first * 0.055f).coerceIn(0.14f, 0.85f) else AircraftScale.worldScaleKm(shape, half, camMode.first, camMode.second)
            val rot = FloatArray(16); val model = FloatArray(16)
            AircraftPose.rotation(rot, 180f - 90f, -p[1].toFloat(), p[2].toFloat()) // heading 090
            AircraftPose.model(model, 0f, AircraftPose.originY(p[0].toFloat(), 0f, AircraftMesh.getMesh(shape), rot, scale), 0f, rot, scale)
            if (i > 0) out.append(",")
            out.append("{\"name\":\"$name\",\"cam\":${camMode.first},\"scale\":$scale,\"model\":${model.joinToString(",", "[", "]")},\"rot\":${rot.joinToString(",", "[", "]")}}")
        }
        out.append("]")
        File(dir, "scenes.json").writeText(out.toString())
        File(dir, "mesh_f16.json").writeText(tri.joinToString(",", "[", "]") { it.joinToString(",", "[", "]") })
        assertTrue(File(dir, "scenes.json").length() > 100)
    }

    private fun lowestY(shape: AircraftShape, model: FloatArray): Float {
        var lo = 1e9f
        for (t in tris(shape)) for (v in 0 until 3) {
            val x = t[v * 6]; val y = t[v * 6 + 1]; val z = t[v * 6 + 2]
            lo = minOf(lo, model[1] * x + model[5] * y + model[9] * z + model[13])
        }
        return lo
    }

    /** Lowest mesh vertex must rest on the surface (within 0.2 m) on the ground, for every shape and attitude. */
    @Test fun groundContact() {
        for (shape in AircraftShape.entries) {
            val half = AircraftMesh.getMesh(shape).wingtipSpanHalf
            for (mode in listOf(AircraftScale.MODE_TRUE, AircraftScale.MODE_FIT)) for (att in listOf(0f to 0f, 0f to 15f, 6f to -20f)) {
                val scale = AircraftScale.worldScaleKm(shape, half, 0.35f, mode)
                val rot = FloatArray(16); val model = FloatArray(16)
                AircraftPose.rotation(rot, 90f, -att.first, att.second)
                AircraftPose.model(model, 0f, AircraftPose.originY(0.015f, 0f, AircraftMesh.getMesh(shape), rot, scale), 0f, rot, scale)
                val low = lowestY(shape, model)
                assertTrue("$shape $mode $att lowest=${low * 1000} m", low >= -0.0002f && low <= 0.0002f)
            }
        }
    }

    /** Frames from the real GPX (AGL from GpxGroundDatum, attitude from AttitudeEstimator), true-scale F-16. */
    @Test fun dumpRealFrames() {
        val dir = File("build/gl-harness").apply { mkdirs() }
        val shape = AircraftShape.F16_VIPER
        val half = AircraftMesh.getMesh(shape).wingtipSpanHalf
        val frames = listOf(
            Triple("i15 taxi gs=6kt AGL=0m pitch=0 roll=0", 0.0, doubleArrayOf(0.0, 0.0)),
            Triple("i55 takeoff roll/climb gs=70kt AGL=65m pitch=5 roll=0", 65.0, doubleArrayOf(5.0, 0.0)),
            Triple("i75 climb gs=96kt AGL=193m pitch=2 roll=12", 193.0, doubleArrayOf(2.0, 12.0)),
            Triple("i228 max bank gs=78kt AGL=110m pitch=-4 roll=18", 110.0, doubleArrayOf(-4.0, 18.0)),
            Triple("i105 cruise gs=98kt AGL=204m pitch=0 roll=1", 204.0, doubleArrayOf(0.0, 1.0)),
            Triple("i225 descent gs=75kt AGL=125m pitch=-3 roll=14", 125.0, doubleArrayOf(-3.0, 14.0)),
            Triple("i270 landed taxi gs=4kt AGL=0m pitch=0 roll=0", 0.0, doubleArrayOf(0.0, 0.0))
        )
        val sb = StringBuilder("[")
        for ((i, f) in frames.withIndex()) {
            val agl = f.second / 1000.0
            val posY = (if (agl < 0.008) 0.015 else agl + 0.015).toFloat()
            val scale = AircraftScale.worldScaleKm(shape, half, 0.35f, AircraftScale.MODE_TRUE)
            val rot = FloatArray(16); val model = FloatArray(16)
            AircraftPose.rotation(rot, 90f, -f.third[0].toFloat(), f.third[1].toFloat())
            AircraftPose.model(model, 0f, AircraftPose.originY(posY, 0f, AircraftMesh.getMesh(shape), rot, scale), 0f, rot, scale)
            if (i > 0) sb.append(",")
            sb.append("{\"name\":\"${f.first}\",\"cam\":0.35,\"scale\":$scale,\"model\":${model.joinToString(",", "[", "]")},\"rot\":${rot.joinToString(",", "[", "]")}}")
        }
        sb.append("]")
        File(dir, "scenes_real.json").writeText(sb.toString())
    }

    @Test fun dumpAllMeshes() {
        val dir = File("build/gl-harness").apply { mkdirs() }
        for (shape in AircraftShape.entries) {
            val m = AircraftMesh.getMesh(shape)
            fun arr(fb: java.nio.FloatBuffer, n: Int): String { val d = fb.duplicate(); d.position(0); val a = FloatArray(n * 6); d.get(a); return a.joinToString(",", "[", "]") }
            File(dir, "mesh_${shape.name}.json").writeText("{\"body\":" + arr(m.bodyFloatBuffer, m.bodyVertexCount) + ",\"accent\":" + arr(m.accentFloatBuffer, m.accentVertexCount) + ",\"burner\":" + arr(m.afterburnerFloatBuffer, m.afterburnerVertexCount) + "}")
        }
    }
}
