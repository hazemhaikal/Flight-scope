package com.example.engine.render3d

import com.example.domain.model.AircraftShape
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Textured aircraft model loaded from packaged resources (src/main/resources/aircraft/<name>/).
 * Vertex layout: 8 floats = position(3), normal(3), uv(2), triangle list without indices.
 * Local axes match [AircraftMesh]: +Z nose, +Y up, +X starboard. Rotor and propeller parts are stored relative to
 * their pivot so the renderer can spin them about the pivot.
 */
class TexturedAircraftModel(
    val body: FloatBuffer, val bodyVertexCount: Int,
    val rotors: List<Rotor>,
    val textureJpeg: ByteArray,
    val navLightOffsets: FloatArray,
    val creditLine: String
) {
    /** One spinning part (main/tail rotor, coaxial rotor, propeller). Vertices are relative to [pivot]; [degPerFrame] is decorative. */
    class Rotor(
        val buffer: FloatBuffer, val vertexCount: Int,
        val pivot: FloatArray, val axis: FloatArray, val degPerFrame: Float
    )

    /** Position+normal (6 floats) copy of body and all rotors at rest, for shadow, ground clearance and the mesh harness. */
    fun silhouetteFloats(): FloatArray {
        val out = ArrayList<Float>(bodyVertexCount * 6)
        fun add(buf: FloatBuffer, n: Int, dx: Float, dy: Float, dz: Float) {
            val b = buf.duplicate(); b.position(0)
            val a = FloatArray(n * FLOATS); b.get(a)
            for (i in 0 until n) {
                val o = i * FLOATS
                out.add(a[o] + dx); out.add(a[o + 1] + dy); out.add(a[o + 2] + dz)
                out.add(a[o + 3]); out.add(a[o + 4]); out.add(a[o + 5])
            }
        }
        add(body, bodyVertexCount, 0f, 0f, 0f)
        for (r in rotors) add(r.buffer, r.vertexCount, r.pivot[0], r.pivot[1], r.pivot[2])
        return out.toFloatArray()
    }

    companion object {
        const val FLOATS = 8
        const val STRIDE_BYTES = FLOATS * 4

        /** Attribution text shown in the app (CC BY 4.0 requires creator, source link, license link and a change notice). */
        const val MI24_CREDIT =
            "Mi-24 Hind 3D model by Duane's Mind (@duanesmind), https://sketchfab.com/3d-models/mi-24-hind-004d68143e1a4df88e136dbc0a05f181 , " +
                "licensed CC BY 4.0, https://creativecommons.org/licenses/by/4.0/ . Modified for FlightScope: converted, " +
                "rescaled, split into body and rotors, texture downscaled; livery re-textured from a user-provided reference image (Egyptian Air Force camouflage)."

        private const val CREDIT_SUFFIX = " . Licensed CC BY 4.0, https://creativecommons.org/licenses/by/4.0/ . Modified for FlightScope: converted, rescaled, unneeded parts removed, rotors and propellers separated, textures repacked and downscaled."

        private fun read(path: String): ByteArray? =
            TexturedAircraftModel::class.java.getResourceAsStream(path)?.use { it.readBytes() }

        private fun floats(bytes: ByteArray): Pair<FloatBuffer, Int> {
            val bb = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
            val src = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
            val fb = bb.asFloatBuffer()
            fb.put(src); fb.position(0)
            return fb to bytes.size / STRIDE_BYTES
        }

        private val mi24: TexturedAircraftModel? by lazy {
            try {
                val b = read("/aircraft/mi24/mi24_body.f32") ?: return@lazy null
                val m = read("/aircraft/mi24/mi24_main.f32") ?: return@lazy null
                val t = read("/aircraft/mi24/mi24_tail.f32") ?: return@lazy null
                val tex = read("/aircraft/mi24/mi24_tex.jpg") ?: return@lazy null
                if (b.size % STRIDE_BYTES != 0 || m.size % STRIDE_BYTES != 0 || t.size % STRIDE_BYTES != 0) return@lazy null
                val (bf, bn) = floats(b); val (mf, mn) = floats(m); val (tf, tn) = floats(t)
                TexturedAircraftModel(
                    bf, bn,
                    listOf(
                        // pivots in body-local mesh units (the model's own hub and tail-rotor centre)
                        Rotor(mf, mn, floatArrayOf(0.0f, 0.2446f, 0.3146f), floatArrayOf(0f, 1f, 0f), 9f),
                        Rotor(tf, tn, floatArrayOf(0.0733f, 0.2160f, -0.9430f), floatArrayOf(1f, 0f, 0f), 18f)
                    ),
                    tex,
                    navLightOffsets = floatArrayOf(-0.42f, -0.15f, 0.17f, 0.42f, -0.15f, 0.17f, 0.0f, 0.28f, -1.04f),
                    creditLine = MI24_CREDIT
                )
            } catch (e: Exception) { null }
        }

        /**
         * Manifest-driven model: /aircraft/<dir>/model.txt lines: `atlas FILE`, `body FILE`,
         * `rotor FILE px py pz ax ay az degPerFrame`, `nav x y z x y z x y z`, `credit TEXT`.
         */
        private fun loadManifest(dir: String): TexturedAircraftModel? = try {
            val man = read("/aircraft/$dir/model.txt")?.toString(Charsets.UTF_8)?.lines() ?: return null
            var atlas: ByteArray? = null
            var body: Pair<FloatBuffer, Int>? = null
            val rotors = ArrayList<Rotor>()
            var nav = FloatArray(0)
            var credit = ""
            for (line in man) {
                val t = line.trim().split(' ')
                when (t[0]) {
                    "atlas" -> atlas = read("/aircraft/$dir/${t[1]}")
                    "body" -> read("/aircraft/$dir/${t[1]}")?.let { if (it.size % STRIDE_BYTES == 0) body = floats(it) }
                    "rotor" -> read("/aircraft/$dir/${t[1]}")?.let {
                        if (it.size % STRIDE_BYTES == 0) {
                            val (f, n) = floats(it)
                            val v = t.drop(2).map { x -> x.toFloat() }
                            rotors.add(Rotor(f, n, floatArrayOf(v[0], v[1], v[2]), floatArrayOf(v[3], v[4], v[5]), v[6]))
                        }
                    }
                    "nav" -> nav = t.drop(1).map { it.toFloat() }.toFloatArray()
                    "credit" -> credit = line.trim().removePrefix("credit").trim()
                }
            }
            val b = body
            val a = atlas
            if (b == null || a == null || nav.size < 9) null
            else TexturedAircraftModel(b.first, b.second, rotors, a, nav, credit + CREDIT_SUFFIX)
        } catch (e: Exception) { null }

        private val manifestDirs = mapOf(
            AircraftShape.F16_VIPER to "f16_viper",
            AircraftShape.F22_RAPTOR to "f22_raptor",
            AircraftShape.SU27_SUKHOI to "su27_sukhoi",
            AircraftShape.MIRAGE2000 to "mirage2000",
            AircraftShape.RAFALE to "rafale",
            AircraftShape.C130_HERCULES to "c130_hercules",
            AircraftShape.AH64_APACHE to "ah64_apache",
            AircraftShape.CH47_CHINOOK to "ch47_chinook",
            AircraftShape.KA52_ALLIGATOR to "ka52_alligator"
        )
        private val manifestCache = HashMap<AircraftShape, TexturedAircraftModel?>()

        fun forShape(shape: AircraftShape): TexturedAircraftModel? {
            if (shape == AircraftShape.MI24_HIND) return mi24
            val dir = manifestDirs[shape] ?: return null
            return synchronized(manifestCache) { manifestCache.getOrPut(shape) { loadManifest(dir) } }
        }
    }
}
