package com.example.engine.render3d

import android.opengl.Matrix

/** Model transform of an aircraft mesh: translate, then yaw (Y), pitch (X), roll (Z), then uniform scale. */
object AircraftPose {
    fun rotation(out: FloatArray, yawDeg: Float, pitchDeg: Float, rollDeg: Float) {
        Matrix.setIdentityM(out, 0)
        Matrix.rotateM(out, 0, yawDeg, 0f, 1f, 0f)
        Matrix.rotateM(out, 0, pitchDeg, 1f, 0f, 0f)
        Matrix.rotateM(out, 0, rollDeg, 0f, 0f, 1f)
    }

    /**
     * Models use +Z nose and +Y up, which is a right-handed frame, so the aircraft's right (starboard) side is local -X.
     * The older "+X starboard" note was wrong, so nav lights were mirrored. Starboard = green, port = red.
     */
    fun isStarboardLocalX(localX: Float): Boolean = localX < 0f

    fun model(out: FloatArray, x: Float, y: Float, z: Float, rotation: FloatArray, scale: Float) {
        val t = FloatArray(16); val tr = FloatArray(16); val s = FloatArray(16)
        Matrix.setIdentityM(t, 0)
        Matrix.translateM(t, 0, x, y, z)
        Matrix.multiplyMM(tr, 0, t, 0, rotation, 0)
        Matrix.setIdentityM(s, 0)
        Matrix.scaleM(s, 0, scale, scale, scale)
        Matrix.multiplyMM(out, 0, tr, 0, s, 0)
    }

    /** Column-major matrix that flattens world points onto the plane y = [planeY] along the light direction (lx, ly, lz), ly > 0. */
    fun shadowProjection(out: FloatArray, lx: Float, ly: Float, lz: Float, planeY: Float) {
        java.util.Arrays.fill(out, 0f)
        out[0] = 1f; out[10] = 1f; out[15] = 1f
        out[4] = -lx / ly; out[6] = -lz / ly
        out[12] = lx / ly * planeY; out[13] = planeY; out[14] = lz / ly * planeY
    }

    /** Sun direction (towards the sun). High sun, so a shadow stays near the aircraft instead of trailing far away. */
    const val SUN_X = 0.10f
    const val SUN_Y = 0.98f
    const val SUN_Z = 0.12f

    /** Shadow plane sits this far (km) above the surface sample: just enough to avoid depth fighting, with a polygon offset on top. */
    const val SHADOW_LIFT_KM = 0.002f

    /**
     * Column-major matrix that projects points along light direction (lx, ly, lz) onto the plane through (px, py, pz)
     * with unit normal (nx, ny, nz), so the shadow lies on a sloped surface instead of a flat plane.
     */
    fun shadowProjectionOnPlane(out: FloatArray, lx: Float, ly: Float, lz: Float, nx: Float, ny: Float, nz: Float, px: Float, py: Float, pz: Float) {
        val d = nx * lx + ny * ly + nz * lz
        val l = floatArrayOf(lx, ly, lz); val n = floatArrayOf(nx, ny, nz)
        java.util.Arrays.fill(out, 0f)
        for (c in 0..2) for (r in 0..2) out[c * 4 + r] = (if (r == c) 1f else 0f) - l[r] * n[c] / d
        val k = (nx * px + ny * py + nz * pz) / d
        out[12] = lx * k; out[13] = ly * k; out[14] = lz * k; out[15] = 1f
    }

    /** Shadow opacity: firm near the ground, fading with height (km above the surface). */
    fun shadowAlpha(aglKm: Float, strength: Float): Float =
        (0.42f - 0.16f * (aglKm / 0.5f).coerceIn(0f, 1f)) * strength

    /** Penumbra radius in km: sharp at touchdown, softer with height, capped. */
    fun penumbraKm(aglKm: Float): Float = (0.0004f + aglKm * 0.002f).coerceAtMost(0.002f)

    /** Per-copy alpha so that n overlapping copies add up to [total] opacity in the core. */
    fun tapAlpha(total: Float, n: Int): Float = if (n <= 1) total else 1f - Math.pow((1f - total).toDouble(), 1.0 / n).toFloat()

    private val vertexCache = java.util.IdentityHashMap<ShapeMeshBuffer, FloatArray>()

    /** Lowest vertex height of the mesh after rotation, in mesh units (the meshes have no landing gear). */
    fun lowestUnits(mesh: ShapeMeshBuffer, rot: FloatArray): Float {
        val xyz = synchronized(vertexCache) {
            vertexCache.getOrPut(mesh) {
                val fb = mesh.bodyFloatBuffer.duplicate(); fb.position(0)
                val n = mesh.bodyVertexCount
                val all = FloatArray(n * 6); fb.get(all)
                FloatArray(n * 3) { all[(it / 3) * 6 + it % 3] }
            }
        }
        var lo = Float.MAX_VALUE
        var k = 0
        while (k < xyz.size) {
            val y = rot[1] * xyz[k] + rot[5] * xyz[k + 1] + rot[9] * xyz[k + 2]
            if (y < lo) lo = y
            k += 3
        }
        return lo
    }

    /** The renderer adds this much above the surface to keep ground items from z-fighting (km). */
    const val GROUND_PAD_KM = 0.015f

    /**
     * Model origin height. The track point and trail sit GROUND_PAD_KM above the surface when on the ground.
     * On the ground the pad is removed and the model is lifted so its lowest point (including wingtip/nose dip
     * from roll and pitch) rests on the surface. Above about twice that lift, the origin is exactly at the
     * track position, so the trail runs through the aircraft instead of sitting a pad (15 m) above it.
     * Between the two it blends smoothly.
     */
    fun originY(posY: Float, groundY: Float, mesh: ShapeMeshBuffer, rot: FloatArray, scale: Float): Float {
        val lift = scale * (-lowestUnits(mesh, rot)).coerceAtLeast(0f)
        return blendedOriginY(posY, groundY, lift)
    }

    /** Pure form of [originY] for a given ground lift (km), so it can be tested without a mesh. */
    fun blendedOriginY(posY: Float, groundY: Float, lift: Float): Float {
        val agl = posY - GROUND_PAD_KM - groundY
        val span = maxOf(lift, 0.004f)
        val w = (2f - agl / span).coerceIn(0f, 1f)
        return posY - GROUND_PAD_KM * w + lift * w
    }
}
