package com.example.engine.render3d

import android.opengl.Matrix
import com.example.domain.model.CameraPreset
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

data class Vec3(
    val x: Float,
    val y: Float,
    val z: Float
)

data class ProjectedPoint(
    val x: Float,
    val y: Float,
    val depth: Float,
    val visible: Boolean
) {
    val screenX: Float get() = x
    val screenY: Float get() = y
}

data class Camera3DConfig(
    val yawDeg: Float = 38f,
    val pitchDeg: Float = 28f,
    val zoom: Float = 2.8f,
    val focusPoint: Vec3 = Vec3(0f, 1.5f, 0f),
    val preset: CameraPreset = CameraPreset.ORBIT
)

/**
 * Right-handed OpenGL ES 3D world coordinate and perspective projection utilities:
 * - +X = East (km)
 * - +Y = Altitude Up (km, scaled for 3D tactical clarity)
 * - -Z = North (km), +Z = South (km)
 */
object Projection3D {
    private const val KM_PER_DEG_LAT = 111.32
    const val ALTITUDE_WORLD_SCALE = 1.0f

    fun geoToEnuKm(
        lat: Double,
        lon: Double,
        altMeters: Double,
        refLat: Double,
        refLon: Double,
        groundDatumMeters: Double = 0.0
    ): Vec3 {
        val dLat = lat - refLat
        val dLon = lon - refLon
        val northKm = (dLat * KM_PER_DEG_LAT).toFloat()
        val eastKm = (dLon * KM_PER_DEG_LAT * cos(Math.toRadians(refLat)).coerceAtLeast(0.2)).toFloat()
        val calibratedAltMeters = (altMeters - groundDatumMeters).coerceAtLeast(0.0)
        val upWorld = ((calibratedAltMeters / 1000.0).toFloat() * ALTITUDE_WORLD_SCALE).coerceAtLeast(0.012f)
        return Vec3(
            x = eastKm,
            y = upWorld,
            z = -northKm
        )
    }

    /**
     * Inverse horizontal projection from local ENU kilometers (`eastKm`, `northKm`) back to `(latitude, longitude)`.
     */
    fun enuKmToGeo(
        eastKm: Float,
        northKm: Float,
        refLat: Double,
        refLon: Double
    ): Pair<Double, Double> {
        val lat = (refLat + (northKm.toDouble() / KM_PER_DEG_LAT)).coerceIn(-85.0, 85.0)
        val lonScale = KM_PER_DEG_LAT * cos(Math.toRadians(refLat)).coerceAtLeast(0.2)
        val rawLon = refLon + (eastKm.toDouble() / lonScale)
        val normLon = ((((rawLon + 180.0) % 360.0) + 360.0) % 360.0) - 180.0
        return lat to normLon
    }

    fun altitudeFeetToWorldY(altFeet: Double): Float {
        val altKm = (altFeet * 0.3048) / 1000.0
        return (altKm.toFloat() * ALTITUDE_WORLD_SCALE).coerceAtLeast(0.012f)
    }

    /**
     * Builds the OpenGL ES View, Projection, and combined View-Projection 4x4 matrices.
     *
     * At zoom = 1.0f, distanceKm = 18 km (preserving unit test expectations).
     * At default tactical presets (ORBIT = 2.8, FOLLOW = 4.5, CHASE = 6.2), distanceKm = 2.9–6.4 km,
     * giving realistic ground map scale and sharp close-up perspective.
     */
    fun buildCameraMatrices(
        camera: Camera3DConfig,
        viewportWidth: Int,
        viewportHeight: Int,
        viewMatrixOut: FloatArray,
        projMatrixOut: FloatArray,
        vpMatrixOut: FloatArray
    ) {
        val aspect = (viewportWidth.toFloat() / viewportHeight.coerceAtLeast(1).toFloat()).coerceAtLeast(0.1f)
        val fovY = 48f
        Matrix.perspectiveM(projMatrixOut, 0, fovY, aspect, 0.08f, 380f)

        val zoomClamped = camera.zoom.coerceIn(0.35f, 12.0f)
        val distance = (18.0f / zoomClamped).coerceIn(0.45f, 75.0f)

        val pitchDeg = when (camera.preset) {
            CameraPreset.TOP -> 88.5f
            CameraPreset.SIDE -> 6.0f
            else -> camera.pitchDeg.coerceIn(-15f, 88.5f)
        }
        val yawDeg = when (camera.preset) {
            CameraPreset.SIDE -> 90.0f
            else -> camera.yawDeg
        }

        val yawRad = Math.toRadians(yawDeg.toDouble())
        val pitchRad = Math.toRadians(pitchDeg.toDouble())
        val cosPitch = cos(pitchRad).toFloat()
        val sinPitch = sin(pitchRad).toFloat()
        val sinYaw = sin(yawRad).toFloat()
        val cosYaw = cos(yawRad).toFloat()

        val eyeX = camera.focusPoint.x + distance * cosPitch * sinYaw
        val eyeY = (camera.focusPoint.y + distance * sinPitch).coerceAtLeast(0.08f)
        val eyeZ = camera.focusPoint.z + distance * cosPitch * cosYaw

        Matrix.setLookAtM(
            viewMatrixOut,
            0,
            eyeX, eyeY, eyeZ,
            camera.focusPoint.x, camera.focusPoint.y, camera.focusPoint.z,
            0f, 1f, 0f
        )

        Matrix.multiplyMM(vpMatrixOut, 0, projMatrixOut, 0, viewMatrixOut, 0)
    }

    /**
     * Builds the 4x4 model matrix for an aircraft at [origin] with true heading, pitch, and roll.
     */
    fun buildAircraftModelMatrix(
        outMatrix: FloatArray,
        origin: Vec3,
        headingDeg: Double,
        pitchDeg: Double,
        rollDeg: Double,
        scaleKm: Float
    ) {
        Matrix.setIdentityM(outMatrix, 0)
        Matrix.translateM(outMatrix, 0, origin.x, origin.y, origin.z)
        // Heading: 0° = North (-Z), 90° = East (+X) -> rotate around +Y by -headingDeg
        Matrix.rotateM(outMatrix, 0, -headingDeg.toFloat(), 0f, 1f, 0f)
        // Pitch: positive nose up -> rotate around +X by +pitchDeg
        Matrix.rotateM(outMatrix, 0, pitchDeg.toFloat(), 1f, 0f, 0f)
        // Roll: positive right wing down -> rotate around -Z (or +Z by -rollDeg)
        Matrix.rotateM(outMatrix, 0, -rollDeg.toFloat(), 0f, 0f, 1f)
        Matrix.scaleM(outMatrix, 0, scaleKm, scaleKm, scaleKm)
    }

    /**
     * Projects a 3D world point using a precomputed 4x4 View-Projection matrix.
     */
    fun projectWithVpMatrix(
        world: Vec3,
        vpMatrix: FloatArray,
        viewportWidth: Float,
        viewportHeight: Float
    ): ProjectedPoint {
        val clipX = vpMatrix[0] * world.x + vpMatrix[4] * world.y + vpMatrix[8] * world.z + vpMatrix[12]
        val clipY = vpMatrix[1] * world.x + vpMatrix[5] * world.y + vpMatrix[9] * world.z + vpMatrix[13]
        val clipZ = vpMatrix[2] * world.x + vpMatrix[6] * world.y + vpMatrix[10] * world.z + vpMatrix[14]
        val clipW = vpMatrix[3] * world.x + vpMatrix[7] * world.y + vpMatrix[11] * world.z + vpMatrix[15]

        if (clipW <= 0.08f) {
            return ProjectedPoint(0f, 0f, clipW, false)
        }

        val ndcX = clipX / clipW
        val ndcY = clipY / clipW
        val ndcZ = clipZ / clipW

        val screenX = (ndcX * 0.5f + 0.5f) * viewportWidth
        val screenY = (1.0f - (ndcY * 0.5f + 0.5f)) * viewportHeight
        val visible = ndcZ in -1.0f..1.0f && ndcX in -1.15f..1.15f && ndcY in -1.15f..1.15f

        return ProjectedPoint(
            x = screenX,
            y = screenY,
            depth = clipW,
            visible = visible
        )
    }

    /**
     * Standalone software projection matching [buildCameraMatrices] for unit tests and HUD overlays.
     */
    fun project(
        world: Vec3,
        camera: Camera3DConfig,
        viewportWidth: Float,
        viewportHeight: Float
    ): ProjectedPoint {
        val zoomClamped = camera.zoom.coerceIn(0.35f, 12.0f)
        val distance = (18.0f / zoomClamped).coerceIn(0.45f, 75.0f)

        val pitchDeg = when (camera.preset) {
            CameraPreset.TOP -> 88.5f
            CameraPreset.SIDE -> 6.0f
            else -> camera.pitchDeg.coerceIn(-15f, 88.5f)
        }
        val yawDeg = when (camera.preset) {
            CameraPreset.SIDE -> 90.0f
            else -> camera.yawDeg
        }

        val yawRad = Math.toRadians(yawDeg.toDouble())
        val pitchRad = Math.toRadians(pitchDeg.toDouble())
        val cosPitch = cos(pitchRad).toFloat()
        val sinPitch = sin(pitchRad).toFloat()
        val sinYaw = sin(yawRad).toFloat()
        val cosYaw = cos(yawRad).toFloat()

        val eyeX = camera.focusPoint.x + distance * cosPitch * sinYaw
        val eyeY = (camera.focusPoint.y + distance * sinPitch).coerceAtLeast(0.08f)
        val eyeZ = camera.focusPoint.z + distance * cosPitch * cosYaw

        // Forward vector F = normalize(focus - eye)
        var fx = camera.focusPoint.x - eyeX
        var fy = camera.focusPoint.y - eyeY
        var fz = camera.focusPoint.z - eyeZ
        val fLen = kotlin.math.sqrt(fx * fx + fy * fy + fz * fz).coerceAtLeast(1e-5f)
        fx /= fLen; fy /= fLen; fz /= fLen

        // Right vector R = normalize(F x Up(0,1,0)) = normalize((-fz, 0, fx))
        var rx = -fz
        var ry = 0f
        var rz = fx
        val rLen = kotlin.math.sqrt(rx * rx + rz * rz).coerceAtLeast(1e-5f)
        rx /= rLen; rz /= rLen

        // Up vector U = R x F
        val ux = ry * fz - rz * fy
        val uy = rz * fx - rx * fz
        val uz = rx * fy - ry * fx

        val dx = world.x - eyeX
        val dy = world.y - eyeY
        val dz = world.z - eyeZ

        val camX = dx * rx + dy * ry + dz * rz
        val camY = dx * ux + dy * uy + dz * uz
        val camZ = dx * fx + dy * fy + dz * fz

        if (camZ <= 0.08f) {
            return ProjectedPoint(0f, 0f, camZ, false)
        }

        val aspect = (viewportWidth / viewportHeight.coerceAtLeast(1f)).coerceAtLeast(0.1f)
        val f = (1.0 / tan(Math.toRadians(48.0 * 0.5))).toFloat()

        val ndcX = (camX * (f / aspect)) / camZ
        val ndcY = (camY * f) / camZ

        val screenX = (ndcX * 0.5f + 0.5f) * viewportWidth
        val screenY = (1.0f - (ndcY * 0.5f + 0.5f)) * viewportHeight
        val visible = ndcX in -1.2f..1.2f && ndcY in -1.2f..1.2f

        return ProjectedPoint(
            x = screenX,
            y = screenY,
            depth = camZ,
            visible = visible
        )
    }
}
