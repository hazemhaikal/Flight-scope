package com.example.engine.render3d

import com.example.domain.model.AircraftShape
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class ShapeMeshBuffer(
    val shape: AircraftShape,
    val bodyFloatBuffer: FloatBuffer,
    val bodyVertexCount: Int,
    val accentFloatBuffer: FloatBuffer,
    val accentVertexCount: Int,
    val afterburnerFloatBuffer: FloatBuffer,
    val afterburnerVertexCount: Int,
    val wingtipSpanHalf: Float,
    /**
     * Local-space 3D coordinates for navigation strobe lights:
     * [portX, portY, portZ, stbdX, stbdY, stbdZ, tailX, tailY, tailZ]
     */
    val navLightOffsets: FloatArray
)

/**
 * High-detail procedural 3D meshes for each [AircraftShape] in local aircraft coordinates:
 * - +Z = nose forward
 * - +Y = dorsal up
 * - +X = starboard right
 *
 * Each vertex stores 6 floats: (posX, posY, posZ, normX, normY, normZ).
 * Every shape includes:
 * - `bodyFloatBuffer`: multi-station octagonal/chined fuselage, LERX strakes, main wings,
 *   control surface bevels, air intakes, engine nacelles, ventral fins, and wingtip rails/stores.
 * - `accentFloatBuffer`: multi-frame bubble canopy glass, dorsal spine accents, radome tip,
 *   and cockpit/window details.
 * - `afterburnerFloatBuffer`: 3D jet exhaust nozzle & afterburner plume cones (or main/tail
 *   rotor disk blades for `HELICOPTER`).
 */
object AircraftMesh {

    const val FLOATS_PER_VERTEX = 6
    const val STRIDE_BYTES = FLOATS_PER_VERTEX * 4

    private val meshByShape: Map<AircraftShape, ShapeMeshBuffer> by lazy {
        AircraftShape.entries.associateWith { buildShapeMesh(it) }
    }

    operator fun invoke(): AircraftMesh = this

    fun getMesh(shape: AircraftShape): ShapeMeshBuffer =
        meshByShape[shape] ?: meshByShape.getValue(AircraftShape.F16_VIPER)

    fun meshForShape(shape: AircraftShape): ShapeMeshBuffer = getMesh(shape)

    // Backwards-compatible default accessors
    val bodyFloatBuffer: FloatBuffer
        get() = getMesh(AircraftShape.STEALTH_GENERIC).bodyFloatBuffer

    val bodyVertexCount: Int
        get() = getMesh(AircraftShape.STEALTH_GENERIC).bodyVertexCount

    val canopyFloatBuffer: FloatBuffer
        get() = getMesh(AircraftShape.STEALTH_GENERIC).accentFloatBuffer

    val canopyVertexCount: Int
        get() = getMesh(AircraftShape.STEALTH_GENERIC).accentVertexCount

    val accentVertexCount: Int
        get() = getMesh(AircraftShape.STEALTH_GENERIC).accentVertexCount

    private fun buildShapeMesh(shape: AircraftShape): ShapeMeshBuffer {
        val body = ArrayList<Float>(2400)
        val accent = ArrayList<Float>(720)
        val burner = ArrayList<Float>(480)
        val wingSpanHalf: Float
        val navLights: FloatArray

        val tm0 = TexturedAircraftModel.forShape(shape)
        if (tm0 != null && shape != AircraftShape.MI24_HIND) {
            // Textured CC BY model: body buffer carries the rest-pose silhouette (shadow, ground clearance).
            tm0.silhouetteFloats().forEach { body.add(it) }
            wingSpanHalf = maxOf(tm0.navLightOffsets[3], 0.44f)
            navLights = tm0.navLightOffsets
        } else when (shape) {
            AircraftShape.F16_VIPER -> {
                buildF16Viper(body, accent, burner)
                wingSpanHalf = 1.04f
                navLights = floatArrayOf(
                    -1.05f, -0.02f, -0.22f,
                    1.05f, -0.02f, -0.22f,
                    0.0f, 0.44f, -1.02f
                )
            }
            AircraftShape.F22_RAPTOR -> {
                buildF22Raptor(body, accent, burner)
                wingSpanHalf = 1.12f
                navLights = floatArrayOf(
                    -1.12f, -0.01f, -0.28f,
                    1.12f, -0.01f, -0.28f,
                    0.38f, 0.38f, -0.96f
                )
            }
            AircraftShape.SU27_SUKHOI -> {
                // Procedural fallback only if the packaged Su-27 resources fail to load.
                buildSu27Flanker(body, accent, burner)
                wingSpanHalf = 1.16f
                navLights = floatArrayOf(-1.16f, -0.02f, -0.30f, 1.16f, -0.02f, -0.30f, 0.28f, 0.44f, -1.02f)
            }
            AircraftShape.STEALTH_GENERIC -> {
                buildF22Raptor(body, accent, burner)
                wingSpanHalf = 1.12f
                navLights = floatArrayOf(-1.12f, -0.01f, -0.28f, 1.12f, -0.01f, -0.28f, 0.38f, 0.38f, -0.96f)
            }
            AircraftShape.SU27_FLANKER -> {
                buildSu27Flanker(body, accent, burner)
                wingSpanHalf = 1.16f
                navLights = floatArrayOf(
                    -1.16f, -0.02f, -0.30f,
                    1.16f, -0.02f, -0.30f,
                    0.28f, 0.44f, -1.02f
                )
            }
            AircraftShape.DELTA_MIRAGE -> {
                buildDeltaMirage(body, accent, burner)
                wingSpanHalf = 1.06f
                navLights = floatArrayOf(
                    -1.06f, -0.03f, -0.52f,
                    1.06f, -0.03f, -0.52f,
                    0.0f, 0.46f, -1.02f
                )
            }
            AircraftShape.COMMERCIAL_AIRLINER -> {
                buildCommercialAirliner(body, accent, burner)
                wingSpanHalf = 1.42f
                navLights = floatArrayOf(
                    -1.42f, 0.14f, -0.36f,
                    1.42f, 0.14f, -0.36f,
                    0.0f, 0.52f, -1.24f
                )
            }
            AircraftShape.HELICOPTER -> {
                buildHelicopter(body, accent, burner)
                wingSpanHalf = 0.56f
                navLights = floatArrayOf(
                    -0.46f, -0.06f, 0.04f,
                    0.46f, -0.06f, 0.04f,
                    0.0f, 0.34f, -1.22f
                )
            }
            AircraftShape.MI24_HIND -> {
                val tm = TexturedAircraftModel.forShape(AircraftShape.MI24_HIND)
                if (tm != null) {
                    // Textured CC BY model: body buffer carries the rest-pose silhouette (shadow, ground clearance).
                    tm.silhouetteFloats().forEach { body.add(it) }
                    wingSpanHalf = 0.44f
                    navLights = tm.navLightOffsets
                } else {
                    buildMi24Hind(body, accent, burner)
                    wingSpanHalf = 0.70f
                    navLights = floatArrayOf(-0.44f, -0.08f, -0.05f, 0.44f, -0.08f, -0.05f, 0.0f, 0.52f, -1.26f)
                }
            }
            AircraftShape.AH64_APACHE -> {
                buildAh64Apache(body, accent, burner)
                wingSpanHalf = 0.55f
                navLights = floatArrayOf(-0.35f, -0.04f, -0.05f, 0.35f, -0.04f, -0.05f, 0.0f, 0.50f, -1.26f)
            }
            AircraftShape.CH47_CHINOOK -> {
                buildCh47Chinook(body, accent, burner)
                wingSpanHalf = 0.80f
                navLights = floatArrayOf(-0.36f, -0.20f, 0.45f, 0.36f, -0.20f, 0.45f, 0.0f, 0.64f, -1.15f)
            }
            AircraftShape.KA52_ALLIGATOR -> {
                buildKa52Alligator(body, accent, burner)
                wingSpanHalf = 0.80f
                navLights = floatArrayOf(-0.56f, -0.04f, -0.02f, 0.56f, -0.04f, -0.02f, 0.0f, 0.46f, -1.12f)
            }
            AircraftShape.RAFALE -> {
                buildRafale(body, accent, burner)
                wingSpanHalf = 1.02f
                navLights = floatArrayOf(-1.02f, -0.02f, -0.62f, 1.02f, -0.02f, -0.62f, 0.0f, 0.58f, -1.36f)
            }
            AircraftShape.MIRAGE2000 -> {
                buildMirage2000(body, accent, burner)
                wingSpanHalf = 0.93f
                navLights = floatArrayOf(-0.93f, -0.03f, -0.62f, 0.93f, -0.03f, -0.62f, 0.0f, 0.60f, -1.38f)
            }
            AircraftShape.C130_HERCULES -> {
                buildC130(body, accent, burner)
                wingSpanHalf = 1.63f
                navLights = floatArrayOf(-1.63f, 0.21f, -0.05f, 1.63f, 0.21f, -0.05f, 0.0f, 0.62f, -1.22f)
            }
            AircraftShape.CASA_C295 -> {
                buildC295(body, accent, burner)
                wingSpanHalf = 1.27f
                navLights = floatArrayOf(-1.27f, 0.19f, -0.05f, 1.27f, 0.19f, -0.05f, 0.0f, 0.66f, -1.24f)
            }
        }
        val bodyArr = body.toFloatArray()
        val accentArr = accent.toFloatArray()
        val burnerArr = burner.toFloatArray()
        return ShapeMeshBuffer(
            shape = shape,
            bodyFloatBuffer = toDirectFloatBuffer(bodyArr),
            bodyVertexCount = bodyArr.size / FLOATS_PER_VERTEX,
            accentFloatBuffer = toDirectFloatBuffer(accentArr),
            accentVertexCount = accentArr.size / FLOATS_PER_VERTEX,
            afterburnerFloatBuffer = toDirectFloatBuffer(burnerArr),
            afterburnerVertexCount = burnerArr.size / FLOATS_PER_VERTEX,
            wingtipSpanHalf = wingSpanHalf,
            navLightOffsets = navLights
        )
    }

    /**
     * 1. F-16C Fighting Falcon (Viper):
     * - Multi-station octagonal nose & blended fuselage
     * - Signature ventralchin scoop air intake
     * - Forebody LERX strakes blending into cropped delta wings
     * - Wingtip launcher rails + AIM-9X missiles
     * - Twin ventral stabilizing fins + tall single vertical tail + swept horizontal stabilators
     * - Sculpted frameless bubble canopy + dorsal avionics spine
     * - Convergent-divergent exhaust nozzle + glowing 3D afterburner plume
     */
    private fun buildF16Viper(
        body: MutableList<Float>,
        canopy: MutableList<Float>,
        burner: MutableList<Float>
    ) {
        // Radome tip cone (accent) and forward fuselage stations
        addOctagonalSection(
            canopy,
            z0 = 1.38f, rx0 = 0.001f, ryTop0 = 0.001f, ryBot0 = 0.001f, yCenter0 = -0.02f,
            z1 = 1.06f, rx1 = 0.095f, ryTop1 = 0.085f, ryBot1 = 0.075f, yCenter1 = -0.01f
        )
        addOctagonalSection(
            body,
            z0 = 1.06f, rx0 = 0.095f, ryTop0 = 0.085f, ryBot0 = 0.075f, yCenter0 = -0.01f,
            z1 = 0.56f, rx1 = 0.165f, ryTop1 = 0.145f, ryBot1 = 0.115f, yCenter1 = 0.0f
        )
        addOctagonalSection(
            body,
            z0 = 0.56f, rx0 = 0.165f, ryTop0 = 0.145f, ryBot0 = 0.115f, yCenter0 = 0.0f,
            z1 = -0.18f, rx1 = 0.195f, ryTop1 = 0.165f, ryBot1 = 0.135f, yCenter1 = 0.0f
        )
        addOctagonalSection(
            body,
            z0 = -0.18f, rx0 = 0.195f, ryTop0 = 0.165f, ryBot0 = 0.135f, yCenter0 = 0.0f,
            z1 = -0.84f, rx1 = 0.155f, ryTop1 = 0.140f, ryBot1 = 0.120f, yCenter1 = 0.0f
        )
        // Exhaust nozzle shroud
        addOctagonalSection(
            body,
            z0 = -0.84f, rx0 = 0.155f, ryTop0 = 0.140f, ryBot0 = 0.120f, yCenter0 = 0.0f,
            z1 = -1.04f, rx1 = 0.115f, ryTop1 = 0.110f, ryBot1 = 0.110f, yCenter1 = 0.0f
        )

        // Ventral scoop chin air intake under cockpit
        addSymmetricBox(
            body,
            zFront = 0.62f, zBack = -0.45f,
            xHalfFront = 0.11f, xHalfBack = 0.13f,
            yTop = -0.09f, yBotFront = -0.22f, yBotBack = -0.20f
        )

        // LERX (Leading-Edge Root Extensions) strakes
        addWingPair(
            body,
            rootZFront = 0.68f, rootZBack = 0.12f,
            tipZFront = 0.22f, tipZBack = 0.04f,
            rootX = 0.14f, tipX = 0.34f,
            rootY = 0.01f, tipY = 0.0f,
            thickness = 0.025f
        )

        // Main cropped-delta wings
        addWingPair(
            body,
            rootZFront = 0.24f, rootZBack = -0.48f,
            tipZFront = -0.14f, tipZBack = -0.42f,
            rootX = 0.17f, tipX = 1.02f,
            rootY = 0.0f, tipY = -0.02f,
            thickness = 0.032f
        )

        // Wingtip missile rails & AIM-9X/120 air-to-air missiles
        for (side in intArrayOf(-1, 1)) {
            val sx = side * 1.03f
            addSymmetricBoxAtX(
                body,
                centerX = sx,
                zFront = 0.05f, zBack = -0.52f,
                xHalf = 0.022f,
                yTop = 0.01f, yBot = -0.04f
            )
            // Missile body
            addMissileAt(canopy, centerX = sx, centerY = -0.015f, zNose = 0.24f, zTail = -0.54f, radius = 0.020f)
        }

        // All-moving swept horizontal stabilators
        addWingPair(
            body,
            rootZFront = -0.64f, rootZBack = -0.98f,
            tipZFront = -0.82f, tipZBack = -1.04f,
            rootX = 0.14f, tipX = 0.56f,
            rootY = -0.01f, tipY = -0.04f,
            thickness = 0.022f
        )

        // Single tall vertical tail fin + dorsal fairing
        addFin(
            body,
            baseX = 0.0f, tipX = 0.0f,
            rootZFront = -0.34f, rootZBack = -0.98f,
            tipZFront = -0.74f, tipZBack = -1.04f,
            rootY = 0.13f, tipY = 0.50f,
            halfThick = 0.022f
        )

        // Twin canted ventral stabilizing fins under rear fuselage
        for (side in intArrayOf(-1, 1)) {
            addFin(
                body,
                baseX = side * 0.08f, tipX = side * 0.14f,
                rootZFront = -0.48f, rootZBack = -0.82f,
                tipZFront = -0.60f, tipZBack = -0.84f,
                rootY = -0.12f, tipY = -0.25f,
                halfThick = 0.012f
            )
        }

        // Detailed multi-section bubble canopy
        addBubbleCanopy(
            canopy,
            zFront = 0.78f,
            zPeak = 0.42f,
            zRear = -0.04f,
            baseY = 0.12f,
            peakY = 0.28f,
            maxHalfWidth = 0.115f
        )

        // 3D Afterburner exhaust plume cone
        addAfterburnerCone(
            burner,
            centerX = 0.0f,
            centerY = 0.0f,
            zStart = -1.02f,
            zTip = -1.58f,
            radiusStart = 0.095f
        )
    }

    /**
     * 2. F-22A Raptor Stealth Fighter:
     * - Sharp diamond-chined stealth fuselage
     * - Caret side air intakes
     * - Wide diamond/trapezoidal wings with stealth trailing-edge alignment
     * - Outward-canted twin vertical tails
     * - Horizontal stabilators alongside twin rectangular thrust-vectoring nozzles
     * - Gold-tinted stealth bubble canopy
     * - Twin 3D afterburner plumes
     */
    private fun buildF22Raptor(
        body: MutableList<Float>,
        canopy: MutableList<Float>,
        burner: MutableList<Float>
    ) {
        // Stealth chined nose & forward fuselage
        addOctagonalSection(
            canopy,
            z0 = 1.38f, rx0 = 0.001f, ryTop0 = 0.001f, ryBot0 = 0.001f, yCenter0 = 0.0f,
            z1 = 1.04f, rx1 = 0.14f, ryTop1 = 0.065f, ryBot1 = 0.055f, yCenter1 = 0.0f
        )
        addOctagonalSection(
            body,
            z0 = 1.04f, rx0 = 0.14f, ryTop0 = 0.065f, ryBot0 = 0.055f, yCenter0 = 0.0f,
            z1 = 0.52f, rx1 = 0.28f, ryTop1 = 0.135f, ryBot1 = 0.105f, yCenter1 = 0.0f
        )
        addOctagonalSection(
            body,
            z0 = 0.52f, rx0 = 0.28f, ryTop0 = 0.135f, ryBot0 = 0.105f, yCenter0 = 0.0f,
            z1 = -0.35f, rx1 = 0.32f, ryTop1 = 0.155f, ryBot1 = 0.115f, yCenter1 = 0.0f
        )
        addOctagonalSection(
            body,
            z0 = -0.35f, rx0 = 0.32f, ryTop0 = 0.155f, ryBot0 = 0.115f, yCenter0 = 0.0f,
            z1 = -0.94f, rx1 = 0.24f, ryTop1 = 0.110f, ryBot1 = 0.095f, yCenter1 = 0.0f
        )

        // Caret stealth side intakes
        for (side in intArrayOf(-1, 1)) {
            addSymmetricBoxAtX(
                body,
                centerX = side * 0.22f,
                zFront = 0.56f, zBack = -0.38f,
                xHalf = 0.08f,
                yTop = 0.04f, yBot = -0.13f
            )
        }

        // Trapezoidal stealth main wings
        addWingPair(
            body,
            rootZFront = 0.36f, rootZBack = -0.54f,
            tipZFront = -0.18f, tipZBack = -0.44f,
            rootX = 0.26f, tipX = 1.12f,
            rootY = 0.02f, tipY = -0.01f,
            thickness = 0.034f
        )

        // Horizontal stealth stabilators
        addWingPair(
            body,
            rootZFront = -0.64f, rootZBack = -0.98f,
            tipZFront = -0.84f, tipZBack = -1.06f,
            rootX = 0.22f, tipX = 0.68f,
            rootY = 0.0f, tipY = -0.02f,
            thickness = 0.024f
        )

        // Outward-canted twin V-tails
        for (side in intArrayOf(-1, 1)) {
            addFin(
                body,
                baseX = side * 0.20f, tipX = side * 0.40f,
                rootZFront = -0.40f, rootZBack = -0.94f,
                tipZFront = -0.68f, tipZBack = -0.98f,
                rootY = 0.10f, tipY = 0.44f,
                halfThick = 0.020f
            )
        }

        // Stealth canopy
        addBubbleCanopy(
            canopy,
            zFront = 0.78f,
            zPeak = 0.40f,
            zRear = -0.08f,
            baseY = 0.12f,
            peakY = 0.27f,
            maxHalfWidth = 0.125f
        )

        // Twin 2D thrust-vectoring afterburner plumes
        addAfterburnerCone(
            burner,
            centerX = -0.11f,
            centerY = 0.0f,
            zStart = -0.92f,
            zTip = -1.48f,
            radiusStart = 0.072f
        )
        addAfterburnerCone(
            burner,
            centerX = 0.11f,
            centerY = 0.0f,
            zStart = -0.92f,
            zTip = -1.48f,
            radiusStart = 0.072f
        )
    }

    /**
     * 3. Su-27 / F-15 Twin-Jet Air Superiority Fighter:
     * - Drooped supersonic nose cone + high-visibility canopy
     * - Swept LERX blending into wide twin-engine nacelles with central tail stinger
     * - Twin tall vertical tail fins + twin ventral fins
     * - Wingtip rails + missiles
     * - Twin round afterburner nozzles & plumes
     */
    private fun buildSu27Flanker(
        body: MutableList<Float>,
        canopy: MutableList<Float>,
        burner: MutableList<Float>
    ) {
        // Drooped radome cone
        addOctagonalSection(
            canopy,
            z0 = 1.44f, rx0 = 0.001f, ryTop0 = 0.001f, ryBot0 = 0.001f, yCenter0 = -0.04f,
            z1 = 1.06f, rx1 = 0.095f, ryTop1 = 0.080f, ryBot1 = 0.075f, yCenter1 = -0.01f
        )
        // Forward fuselage + dorsal spine
        addOctagonalSection(
            body,
            z0 = 1.06f, rx0 = 0.095f, ryTop0 = 0.080f, ryBot0 = 0.075f, yCenter0 = -0.01f,
            z1 = 0.42f, rx1 = 0.18f, ryTop1 = 0.145f, ryBot1 = 0.105f, yCenter1 = 0.01f
        )
        addOctagonalSection(
            body,
            z0 = 0.42f, rx0 = 0.18f, ryTop0 = 0.145f, ryBot0 = 0.105f, yCenter0 = 0.01f,
            z1 = -0.35f, rx1 = 0.28f, ryTop1 = 0.155f, ryBot1 = 0.125f, yCenter1 = 0.0f
        )
        // Central tailboom stinger between engines
        addOctagonalSection(
            body,
            z0 = -0.35f, rx0 = 0.12f, ryTop0 = 0.09f, ryBot0 = 0.07f, yCenter0 = 0.0f,
            z1 = -1.10f, rx1 = 0.03f, ryTop1 = 0.03f, ryBot1 = 0.03f, yCenter1 = -0.01f
        )

        // Twin ventral engine nacelles
        for (side in intArrayOf(-1, 1)) {
            val nx = side * 0.16f
            addSymmetricBoxAtX(
                body,
                centerX = nx,
                zFront = 0.28f, zBack = -1.00f,
                xHalf = 0.085f,
                yTop = 0.08f, yBot = -0.15f
            )
        }

        // LERX strakes
        addWingPair(
            body,
            rootZFront = 0.72f, rootZBack = 0.16f,
            tipZFront = 0.24f, tipZBack = 0.06f,
            rootX = 0.14f, tipX = 0.40f,
            rootY = 0.02f, tipY = 0.01f,
            thickness = 0.026f
        )

        // Main swept wings
        addWingPair(
            body,
            rootZFront = 0.24f, rootZBack = -0.52f,
            tipZFront = -0.22f, tipZBack = -0.46f,
            rootX = 0.24f, tipX = 1.16f,
            rootY = 0.02f, tipY = 0.0f,
            thickness = 0.032f
        )

        // Wingtip ECM pods / missile rails
        for (side in intArrayOf(-1, 1)) {
            addMissileAt(canopy, centerX = side * 1.16f, centerY = 0.0f, zNose = 0.02f, zTail = -0.56f, radius = 0.022f)
        }

        // Swept horizontal tailplanes
        addWingPair(
            body,
            rootZFront = -0.66f, rootZBack = -0.98f,
            tipZFront = -0.88f, tipZBack = -1.06f,
            rootX = 0.24f, tipX = 0.66f,
            rootY = -0.01f, tipY = -0.03f,
            thickness = 0.022f
        )

        // Twin vertical tail fins
        for (side in intArrayOf(-1, 1)) {
            addFin(
                body,
                baseX = side * 0.24f, tipX = side * 0.26f,
                rootZFront = -0.38f, rootZBack = -0.96f,
                tipZFront = -0.70f, tipZBack = -1.02f,
                rootY = 0.08f, tipY = 0.48f,
                halfThick = 0.020f
            )
        }

        // High-visibility canopy
        addBubbleCanopy(
            canopy,
            zFront = 0.84f,
            zPeak = 0.48f,
            zRear = -0.02f,
            baseY = 0.12f,
            peakY = 0.28f,
            maxHalfWidth = 0.115f
        )

        // Twin afterburner plumes
        addAfterburnerCone(
            burner,
            centerX = -0.16f,
            centerY = -0.03f,
            zStart = -0.98f,
            zTip = -1.56f,
            radiusStart = 0.082f
        )
        addAfterburnerCone(
            burner,
            centerX = 0.16f,
            centerY = -0.03f,
            zStart = -0.98f,
            zTip = -1.56f,
            radiusStart = 0.082f
        )
    }

    /**
     * 4. Eurofighter Typhoon / Rafale / Mirage 2000 Delta-Canard Fighter:
     * - Sleek supersonic area-ruled fuselage with nose radome
     * - Forward close-coupled active canard foreplanes
     * - Large compound delta wings with wingtip missile pods
     * - Tall swept vertical tail fin with electronic warfare pod at tip
     * - Side intakes + single/twin exhaust afterburner plume
     */
    private fun buildDeltaMirage(
        body: MutableList<Float>,
        canopy: MutableList<Float>,
        burner: MutableList<Float>
    ) {
        // Pointed supersonic radome
        addOctagonalSection(
            canopy,
            z0 = 1.44f, rx0 = 0.001f, ryTop0 = 0.001f, ryBot0 = 0.001f, yCenter0 = -0.01f,
            z1 = 1.04f, rx1 = 0.09f, ryTop1 = 0.08f, ryBot1 = 0.075f, yCenter1 = 0.0f
        )
        addOctagonalSection(
            body,
            z0 = 1.04f, rx0 = 0.09f, ryTop0 = 0.08f, ryBot0 = 0.075f, yCenter0 = 0.0f,
            z1 = 0.36f, rx1 = 0.17f, ryTop1 = 0.15f, ryBot1 = 0.125f, yCenter1 = 0.0f
        )
        addOctagonalSection(
            body,
            z0 = 0.36f, rx0 = 0.17f, ryTop0 = 0.15f, ryBot0 = 0.125f, yCenter0 = 0.0f,
            z1 = -0.84f, rx1 = 0.19f, ryTop1 = 0.16f, ryBot1 = 0.135f, yCenter1 = 0.0f
        )
        addOctagonalSection(
            body,
            z0 = -0.84f, rx0 = 0.19f, ryTop0 = 0.16f, ryBot0 = 0.135f, yCenter0 = 0.0f,
            z1 = -1.04f, rx1 = 0.13f, ryTop1 = 0.12f, ryBot1 = 0.12f, yCenter1 = 0.0f
        )

        // Forward close-coupled canard foreplanes
        addWingPair(
            body,
            rootZFront = 0.72f, rootZBack = 0.42f,
            tipZFront = 0.52f, tipZBack = 0.36f,
            rootX = 0.12f, tipX = 0.44f,
            rootY = 0.05f, tipY = 0.07f,
            thickness = 0.020f
        )

        // Large compound triangular delta wing
        addWingPair(
            body,
            rootZFront = 0.34f, rootZBack = -0.86f,
            tipZFront = -0.50f, tipZBack = -0.84f,
            rootX = 0.16f, tipX = 1.06f,
            rootY = -0.02f, tipY = -0.04f,
            thickness = 0.034f
        )

        // Wingtip missile rails
        for (side in intArrayOf(-1, 1)) {
            addMissileAt(canopy, centerX = side * 1.06f, centerY = -0.03f, zNose = -0.32f, zTail = -0.90f, radius = 0.020f)
        }

        // Tall swept single vertical tail fin
        addFin(
            body,
            baseX = 0.0f, tipX = 0.0f,
            rootZFront = -0.26f, rootZBack = -0.96f,
            tipZFront = -0.72f, tipZBack = -1.02f,
            rootY = 0.14f, tipY = 0.54f,
            halfThick = 0.022f
        )

        // Cockpit canopy
        addBubbleCanopy(
            canopy,
            zFront = 0.86f,
            zPeak = 0.48f,
            zRear = -0.02f,
            baseY = 0.12f,
            peakY = 0.27f,
            maxHalfWidth = 0.11f
        )

        // Afterburner cone
        addAfterburnerCone(
            burner,
            centerX = 0.0f,
            centerY = 0.0f,
            zStart = -1.02f,
            zTip = -1.60f,
            radiusStart = 0.105f
        )
    }

    /**
     * 5. Commercial Airliner / Heavy Transport (Boeing 737 / Airbus A320 / C-17 style):
     * - Smooth 8-sided cylindrical widebody fuselage with rounded nose radome & upswept tailcone
     * - Swept supercritical wings with dihedral and tall upturned blended winglets
     * - Twin underwing high-bypass turbofan engine nacelles + pylons
     * - Swept horizontal tailplane & tall vertical stabilizer
     * - Cockpit windshield & cabin window strip accents
     */
    private fun buildCommercialAirliner(
        body: MutableList<Float>,
        canopy: MutableList<Float>,
        burner: MutableList<Float>
    ) {
        // Rounded nose cone
        addOctagonalSection(
            body,
            z0 = 1.42f, rx0 = 0.02f, ryTop0 = 0.02f, ryBot0 = 0.02f, yCenter0 = -0.02f,
            z1 = 1.18f, rx1 = 0.15f, ryTop1 = 0.15f, ryBot1 = 0.14f, yCenter1 = 0.0f
        )
        // Forward & main cylindrical cabin
        addOctagonalSection(
            body,
            z0 = 1.18f, rx0 = 0.15f, ryTop0 = 0.15f, ryBot0 = 0.14f, yCenter0 = 0.0f,
            z1 = 0.85f, rx1 = 0.20f, ryTop1 = 0.21f, ryBot1 = 0.19f, yCenter1 = 0.01f
        )
        addOctagonalSection(
            body,
            z0 = 0.85f, rx0 = 0.20f, ryTop0 = 0.21f, ryBot0 = 0.19f, yCenter0 = 0.01f,
            z1 = -0.68f, rx1 = 0.20f, ryTop1 = 0.21f, ryBot1 = 0.19f, yCenter1 = 0.01f
        )
        // Upswept tailcone
        addOctagonalSection(
            body,
            z0 = -0.68f, rx0 = 0.20f, ryTop0 = 0.21f, ryBot0 = 0.19f, yCenter0 = 0.01f,
            z1 = -1.26f, rx1 = 0.04f, ryTop1 = 0.05f, ryBot1 = 0.03f, yCenter1 = 0.08f
        )

        // High-aspect-ratio swept wings with positive dihedral
        addWingPair(
            body,
            rootZFront = 0.34f, rootZBack = -0.18f,
            tipZFront = -0.28f, tipZBack = -0.44f,
            rootX = 0.18f, tipX = 1.40f,
            rootY = -0.05f, tipY = 0.08f,
            thickness = 0.036f
        )

        // Upturned blended winglets at wingtips
        for (side in intArrayOf(-1, 1)) {
            addFin(
                body,
                baseX = side * 1.38f, tipX = side * 1.43f,
                rootZFront = -0.28f, rootZBack = -0.44f,
                tipZFront = -0.34f, tipZBack = -0.46f,
                rootY = 0.08f, tipY = 0.24f,
                halfThick = 0.014f
            )
        }

        // Twin underwing turbofan engine nacelles + pylons
        for (side in intArrayOf(-1, 1)) {
            val engX = side * 0.52f
            // Engine nacelle octagonal barrel
            addOctagonalSection(
                body,
                z0 = 0.32f, rx0 = 0.075f, ryTop0 = 0.075f, ryBot0 = 0.075f, yCenter0 = -0.13f,
                z1 = 0.02f, rx1 = 0.085f, ryTop1 = 0.085f, ryBot1 = 0.085f, yCenter1 = -0.13f,
                centerX = engX
            )
            addOctagonalSection(
                body,
                z0 = 0.02f, rx0 = 0.085f, ryTop0 = 0.085f, ryBot0 = 0.085f, yCenter0 = -0.13f,
                z1 = -0.18f, rx1 = 0.055f, ryTop1 = 0.055f, ryBot1 = 0.055f, yCenter1 = -0.13f,
                centerX = engX
            )
            // Intake fan face accent
            addAfterburnerCone(
                burner,
                centerX = engX,
                centerY = -0.13f,
                zStart = -0.16f,
                zTip = -0.38f,
                radiusStart = 0.050f
            )
        }

        // Swept horizontal tailplane
        addWingPair(
            body,
            rootZFront = -0.86f, rootZBack = -1.16f,
            tipZFront = -1.06f, tipZBack = -1.24f,
            rootX = 0.10f, tipX = 0.56f,
            rootY = 0.07f, tipY = 0.11f,
            thickness = 0.024f
        )

        // Tall swept vertical tail fin
        addFin(
            body,
            baseX = 0.0f, tipX = 0.0f,
            rootZFront = -0.62f, rootZBack = -1.18f,
            tipZFront = -0.98f, tipZBack = -1.26f,
            rootY = 0.16f, tipY = 0.62f,
            halfThick = 0.024f
        )

        // Cockpit flight-deck windows & dorsal antenna accent
        addBubbleCanopy(
            canopy,
            zFront = 1.24f,
            zPeak = 1.00f,
            zRear = 0.72f,
            baseY = 0.14f,
            peakY = 0.23f,
            maxHalfWidth = 0.14f
        )
    }

    /**
     * 6. Tactical Helicopter (AH-64 Apache / UH-60 Black Hawk Gunship style):
     * - Nose FLIR/radar turret pod
     * - Armored stepped tandem cockpit canopy
     * - Bulged turboshaft engine nacelles + rotor mast
     * - Stub weapon wings with rocket/missile pylons
     * - Tapered tailboom with stabilator & canted tail rotor pylon
     * - Landing skids/gear struts
     * - 4-blade main rotor + 4-blade tail rotor in `burner` buffer (rendered with high-contrast rotor accent)
     */
    private fun buildHelicopter(
        body: MutableList<Float>,
        canopy: MutableList<Float>,
        burner: MutableList<Float>
    ) {
        // Nose sensor turret
        addOctagonalSection(
            canopy,
            z0 = 1.08f, rx0 = 0.02f, ryTop0 = 0.02f, ryBot0 = 0.02f, yCenter0 = -0.05f,
            z1 = 0.90f, rx1 = 0.11f, ryTop1 = 0.10f, ryBot1 = 0.10f, yCenter1 = -0.04f
        )
        // Main fuselage cabin & engine cowling
        addOctagonalSection(
            body,
            z0 = 0.90f, rx0 = 0.14f, ryTop0 = 0.14f, ryBot0 = 0.14f, yCenter0 = -0.02f,
            z1 = 0.35f, rx1 = 0.22f, ryTop1 = 0.22f, ryBot1 = 0.18f, yCenter1 = 0.0f
        )
        addOctagonalSection(
            body,
            z0 = 0.35f, rx0 = 0.22f, ryTop0 = 0.22f, ryBot0 = 0.18f, yCenter0 = 0.0f,
            z1 = -0.28f, rx1 = 0.20f, ryTop1 = 0.22f, ryBot1 = 0.17f, yCenter1 = 0.01f
        )
        // Tapered tailboom
        addOctagonalSection(
            body,
            z0 = -0.28f, rx0 = 0.12f, ryTop0 = 0.12f, ryBot0 = 0.10f, yCenter0 = 0.02f,
            z1 = -1.24f, rx1 = 0.045f, ryTop1 = 0.05f, ryBot1 = 0.04f, yCenter1 = 0.05f
        )

        // Stub weapon wings + underwing rocket pods
        addWingPair(
            body,
            rootZFront = 0.22f, rootZBack = -0.14f,
            tipZFront = 0.12f, tipZBack = -0.12f,
            rootX = 0.18f, tipX = 0.52f,
            rootY = -0.03f, tipY = -0.06f,
            thickness = 0.026f
        )
        for (side in intArrayOf(-1, 1)) {
            addMissileAt(body, centerX = side * 0.38f, centerY = -0.10f, zNose = 0.24f, zTail = -0.18f, radius = 0.038f)
        }

        // Landing skids
        for (side in intArrayOf(-1, 1)) {
            val sx = side * 0.23f
            addSymmetricBoxAtX(
                body,
                centerX = sx,
                zFront = 0.56f, zBack = -0.24f,
                xHalf = 0.018f,
                yTop = -0.22f, yBot = -0.26f
            )
        }

        // Tail vertical fin & horizontal stabilator
        addFin(
            body,
            baseX = 0.0f, tipX = 0.0f,
            rootZFront = -1.00f, rootZBack = -1.24f,
            tipZFront = -1.10f, tipZBack = -1.28f,
            rootY = 0.05f, tipY = 0.38f,
            halfThick = 0.020f
        )
        addWingPair(
            body,
            rootZFront = -1.08f, rootZBack = -1.22f,
            tipZFront = -1.10f, tipZBack = -1.22f,
            rootX = 0.04f, tipX = 0.26f,
            rootY = 0.04f, tipY = 0.04f,
            thickness = 0.016f
        )

        // Cockpit armored glass canopy
        addBubbleCanopy(
            canopy,
            zFront = 0.82f,
            zPeak = 0.44f,
            zRear = 0.02f,
            baseY = 0.14f,
            peakY = 0.30f,
            maxHalfWidth = 0.16f
        )

        // Rotor mast
        addOctagonalSection(
            body,
            z0 = 0.14f, rx0 = 0.06f, ryTop0 = 0.14f, ryBot0 = 0.02f, yCenter0 = 0.22f,
            z1 = -0.02f, rx1 = 0.06f, ryTop1 = 0.14f, ryBot1 = 0.02f, yCenter1 = 0.22f
        )

        // 4-blade Main Rotor + swept tips (placed in both canopy and burner buffers so it gleams)
        val rotorY = 0.35f
        val hubZ = 0.06f
        val rotorRadius = 1.18f
        val bladeHalfW = 0.048f
        // Fore-aft blades
        addQuadDoubleSided(
            burner,
            floatArrayOf(-bladeHalfW, rotorY, hubZ + rotorRadius),
            floatArrayOf(bladeHalfW, rotorY, hubZ + rotorRadius),
            floatArrayOf(bladeHalfW, rotorY, hubZ - rotorRadius),
            floatArrayOf(-bladeHalfW, rotorY, hubZ - rotorRadius)
        )
        // Left-right blades
        addQuadDoubleSided(
            burner,
            floatArrayOf(-rotorRadius, rotorY, hubZ - bladeHalfW),
            floatArrayOf(-rotorRadius, rotorY, hubZ + bladeHalfW),
            floatArrayOf(rotorRadius, rotorY, hubZ + bladeHalfW),
            floatArrayOf(rotorRadius, rotorY, hubZ - bladeHalfW)
        )
        // Diagonal blades for 8-blade high-speed motion impression
        val diagR = rotorRadius * 0.707f
        addQuadDoubleSided(
            canopy,
            floatArrayOf(-diagR - 0.03f, rotorY + 0.005f, hubZ + diagR - 0.03f),
            floatArrayOf(-diagR + 0.03f, rotorY + 0.005f, hubZ + diagR + 0.03f),
            floatArrayOf(diagR + 0.03f, rotorY + 0.005f, hubZ - diagR + 0.03f),
            floatArrayOf(diagR - 0.03f, rotorY + 0.005f, hubZ - diagR - 0.03f)
        )
        addQuadDoubleSided(
            canopy,
            floatArrayOf(diagR - 0.03f, rotorY + 0.005f, hubZ + diagR + 0.03f),
            floatArrayOf(diagR + 0.03f, rotorY + 0.005f, hubZ + diagR - 0.03f),
            floatArrayOf(-diagR + 0.03f, rotorY + 0.005f, hubZ - diagR - 0.03f),
            floatArrayOf(-diagR - 0.03f, rotorY + 0.005f, hubZ - diagR + 0.03f)
        )
        // Tail rotor blades
        val trX = -0.05f
        val trY = 0.28f
        val trZ = -1.18f
        val trR = 0.22f
        addQuadDoubleSided(
            burner,
            floatArrayOf(trX, trY + trR, trZ - 0.025f),
            floatArrayOf(trX, trY + trR, trZ + 0.025f),
            floatArrayOf(trX, trY - trR, trZ + 0.025f),
            floatArrayOf(trX, trY - trR, trZ - 0.025f)
        )
    }

    // ---------------------------------------------------------------------------------------
    // Named rotorcraft. All geometry is original procedural code authored for this app (no
    // third-party meshes, no licensed assets). Proportions follow the published dimensions:
    //   Mi-24: fuselage 17.5 m, main rotor 17.3 m (5 blades), tail rotor 3.9 m (3), wing 6.5 m
    //   AH-64: length 17.73 m, rotor 14.63 m (4), stub-wing width 5.23 m
    //   CH-47: fuselage 15.6 m, rotor 18.29 m (3 each, tandem)
    //   Ka-52: airframe 14.2 m, coaxial rotors 14.5 m (3 each), wing 7.3 m
    // One mesh unit is about 7.6 m (Mi-24), 7.7 m (AH-64), 6.9 m (CH-47) and 6.6 m (Ka-52),
    // which sets the rotor radius and wing half-span used below. Shapes are simplified.
    // ---------------------------------------------------------------------------------------

    /** Radial rotor of [blades] flat blades around (cx, cy, cz), first blade at [phaseDeg]. */
    private fun addRotor(out: MutableList<Float>, cx: Float, cy: Float, cz: Float, radius: Float, blades: Int, phaseDeg: Float, halfW: Float) {
        for (b in 0 until blades) {
            val th = Math.toRadians((phaseDeg + 360.0 * b / blades))
            val dx = sin(th).toFloat(); val dz = cos(th).toFloat()
            val px = dz; val pz = -dx // perpendicular in the rotor plane
            val tipW = halfW * 0.7f
            addQuadDoubleSided(
                out,
                floatArrayOf(cx + px * halfW, cy, cz + pz * halfW),
                floatArrayOf(cx + dx * radius + px * tipW, cy, cz + dz * radius + pz * tipW),
                floatArrayOf(cx + dx * radius - px * tipW, cy, cz + dz * radius - pz * tipW),
                floatArrayOf(cx - px * halfW, cy, cz - pz * halfW)
            )
        }
    }

    /** Tail rotor in a vertical plane at x = [x], blades turning about the X axis. */
    private fun addTailRotor(out: MutableList<Float>, x: Float, y: Float, z: Float, radius: Float, blades: Int, halfW: Float) {
        for (b in 0 until blades) {
            val th = Math.toRadians(90.0 + 360.0 * b / blades)
            val dy = sin(th).toFloat(); val dz = cos(th).toFloat()
            addQuadDoubleSided(
                out,
                floatArrayOf(x, y + dz * halfW, z - dy * halfW),
                floatArrayOf(x, y + dy * radius + dz * halfW * 0.7f, z + dz * radius - dy * halfW * 0.7f),
                floatArrayOf(x, y + dy * radius - dz * halfW * 0.7f, z + dz * radius + dy * halfW * 0.7f),
                floatArrayOf(x, y - dz * halfW, z + dy * halfW)
            )
        }
    }

    /** Wheel stub: a short box standing for a tyre on a gear leg. */
    private fun addWheel(out: MutableList<Float>, x: Float, z: Float, yBot: Float, yTop: Float, halfX: Float = 0.022f, halfZ: Float = 0.05f) {
        addSymmetricBoxAtX(out, centerX = x, zFront = z + halfZ, zBack = z - halfZ, xHalf = halfX, yTop = yTop, yBot = yBot)
    }

    /** Mi-24 Hind: stepped tandem cockpits, big cabin, twin engines over cabin, stub wings with anhedral, 5-blade rotor. */
    private fun buildMi24Hind(body: MutableList<Float>, canopy: MutableList<Float>, burner: MutableList<Float>) {
        // nose and forward fuselage (gunner station low in the nose, pilot higher behind)
        addOctagonalSection(canopy, 1.06f, 0.02f, 0.02f, 0.02f, -0.07f, 0.88f, 0.10f, 0.09f, 0.09f, -0.06f)
        addOctagonalSection(body, 0.88f, 0.10f, 0.09f, 0.09f, -0.06f, 0.50f, 0.17f, 0.15f, 0.13f, -0.04f)
        addOctagonalSection(body, 0.50f, 0.17f, 0.15f, 0.13f, -0.04f, 0.18f, 0.25f, 0.27f, 0.19f, 0.0f)
        addOctagonalSection(body, 0.18f, 0.25f, 0.27f, 0.19f, 0.0f, -0.32f, 0.24f, 0.26f, 0.17f, 0.01f)
        // tail boom, upswept
        addOctagonalSection(body, -0.32f, 0.15f, 0.16f, 0.12f, 0.03f, -1.00f, 0.07f, 0.09f, 0.07f, 0.12f)
        addOctagonalSection(body, -1.00f, 0.07f, 0.09f, 0.07f, 0.12f, -1.26f, 0.04f, 0.06f, 0.05f, 0.16f)
        // twin engines side by side on top of the cabin, with intakes and exhausts
        for (side in intArrayOf(-1, 1)) {
            addSymmetricBoxAtX(body, side * 0.115f, 0.46f, -0.26f, 0.085f, 0.43f, 0.24f)
            addSymmetricBoxAtX(body, side * 0.115f, -0.26f, -0.38f, 0.045f, 0.38f, 0.30f)
        }
        // stepped canopies
        addBubbleCanopy(canopy, 1.00f, 0.90f, 0.80f, 0.01f, 0.13f, 0.10f)
        addBubbleCanopy(canopy, 0.78f, 0.64f, 0.46f, 0.12f, 0.31f, 0.14f)
        // cabin side windows (small dark panels)
        for (side in intArrayOf(-1, 1)) {
            addQuadDoubleSided(
                canopy,
                floatArrayOf(side * 0.245f, 0.14f, 0.12f), floatArrayOf(side * 0.245f, 0.14f, -0.12f),
                floatArrayOf(side * 0.245f, 0.04f, -0.12f), floatArrayOf(side * 0.245f, 0.04f, 0.12f)
            )
        }
        // stub wings with anhedral and weapon pylons
        addWingPair(body, 0.14f, -0.16f, 0.06f, -0.14f, 0.22f, 0.43f, -0.06f, -0.13f, 0.03f)
        for (side in intArrayOf(-1, 1)) {
            addMissileAt(body, side * 0.30f, -0.12f, 0.20f, -0.18f, 0.030f)
            addMissileAt(body, side * 0.42f, -0.15f, 0.12f, -0.14f, 0.030f)
        }
        // retractable tricycle gear shown extended: twin nose wheels, main wheels on struts
        addWheel(body, -0.025f, 0.58f, -0.28f, -0.20f); addWheel(body, 0.025f, 0.58f, -0.28f, -0.20f)
        for (side in intArrayOf(-1, 1)) addWheel(body, side * 0.24f, -0.02f, -0.30f, -0.14f, 0.03f, 0.06f)
        // tail fin and stabiliser
        addFin(body, 0f, 0f, -0.98f, -1.26f, -1.16f, -1.30f, 0.14f, 0.52f, 0.02f)
        addWingPair(body, -1.10f, -1.26f, -1.14f, -1.26f, 0.03f, 0.30f, 0.14f, 0.14f, 0.015f)
        // mast and rotor head
        addOctagonalSection(body, 0.10f, 0.07f, 0.12f, 0.02f, 0.46f, -0.06f, 0.07f, 0.12f, 0.02f, 0.46f)
        // 5 blade main rotor (r = 1.14), 3 blade tail rotor on the starboard side
        addRotor(burner, 0f, 0.58f, 0.02f, 1.14f, 5, 0f, 0.05f)
        addTailRotor(burner, 0.08f, 0.40f, -1.26f, 0.26f, 3, 0.03f)
    }

    /** AH-64 Apache: narrow tandem cockpit, chin sensor turret, side engine nacelles, stub wings, low stabilator, tailwheel. */
    private fun buildAh64Apache(body: MutableList<Float>, canopy: MutableList<Float>, burner: MutableList<Float>) {
        addOctagonalSection(canopy, 1.04f, 0.02f, 0.02f, 0.02f, -0.06f, 0.88f, 0.09f, 0.08f, 0.08f, -0.06f)
        addOctagonalSection(body, 0.88f, 0.09f, 0.08f, 0.08f, -0.06f, 0.48f, 0.13f, 0.13f, 0.11f, -0.04f)
        addOctagonalSection(body, 0.48f, 0.13f, 0.13f, 0.11f, -0.04f, -0.20f, 0.17f, 0.19f, 0.14f, 0.0f)
        addOctagonalSection(body, -0.20f, 0.17f, 0.19f, 0.14f, 0.0f, -0.50f, 0.11f, 0.12f, 0.10f, 0.06f)
        addOctagonalSection(body, -0.50f, 0.11f, 0.12f, 0.10f, 0.06f, -1.26f, 0.04f, 0.05f, 0.04f, 0.14f)
        // chin turret with sensor head and 30 mm gun
        addSymmetricBox(body, 0.98f, 0.80f, 0.07f, 0.09f, -0.03f, -0.13f, -0.12f)
        addSymmetricBoxAtX(body, 0.0f, 0.88f, 0.60f, 0.012f, -0.13f, -0.16f)
        // engine nacelles on both sides of the upper fuselage
        for (side in intArrayOf(-1, 1)) {
            addSymmetricBoxAtX(body, side * 0.205f, 0.34f, -0.46f, 0.075f, 0.29f, 0.10f)
            addSymmetricBoxAtX(body, side * 0.205f, -0.46f, -0.56f, 0.040f, 0.24f, 0.15f)
        }
        // tandem cockpit: gunner in front (low), pilot behind (high)
        addBubbleCanopy(canopy, 0.88f, 0.74f, 0.58f, 0.05f, 0.17f, 0.095f)
        addBubbleCanopy(canopy, 0.54f, 0.38f, 0.18f, 0.12f, 0.30f, 0.11f)
        // stub wings and weapons (2 Hellfire + 1 rocket pod per side)
        addWingPair(body, 0.06f, -0.20f, 0.0f, -0.18f, 0.19f, 0.34f, 0.0f, -0.03f, 0.028f)
        for (side in intArrayOf(-1, 1)) {
            addMissileAt(body, side * 0.25f, -0.07f, 0.14f, -0.14f, 0.028f)
            addMissileAt(body, side * 0.32f, -0.09f, 0.12f, -0.14f, 0.045f)
        }
        // gear: two main wheels forward, tail wheel at the rear
        for (side in intArrayOf(-1, 1)) addWheel(body, side * 0.19f, 0.10f, -0.24f, -0.10f, 0.025f, 0.06f)
        addWheel(body, 0f, -0.98f, -0.14f, -0.02f, 0.015f, 0.035f)
        // vertical fin, tail rotor on port side, low-set stabilator
        addFin(body, 0f, 0f, -0.92f, -1.26f, -1.14f, -1.30f, 0.12f, 0.50f, 0.02f)
        addWingPair(body, -1.02f, -1.18f, -1.04f, -1.20f, 0.04f, 0.31f, 0.06f, 0.06f, 0.016f)
        addOctagonalSection(body, 0.04f, 0.06f, 0.10f, 0.02f, 0.34f, -0.10f, 0.06f, 0.10f, 0.02f, 0.34f)
        // 4 blade main rotor (r = 0.95), 4 blade tail rotor (x4 crossed)
        addRotor(burner, 0f, 0.46f, -0.02f, 0.95f, 4, 45f, 0.045f)
        addTailRotor(burner, -0.07f, 0.34f, -1.27f, 0.18f, 4, 0.025f)
    }

    /** CH-47 Chinook: long boxy fuselage, two tandem pylons and rotors, sponsons, four wheels, rear ramp. */
    private fun buildCh47Chinook(body: MutableList<Float>, canopy: MutableList<Float>, burner: MutableList<Float>) {
        addOctagonalSection(body, 1.10f, 0.10f, 0.10f, 0.10f, 0.0f, 0.90f, 0.24f, 0.22f, 0.20f, 0.0f)
        addOctagonalSection(body, 0.90f, 0.24f, 0.22f, 0.20f, 0.0f, 0.70f, 0.30f, 0.27f, 0.22f, 0.0f)
        addOctagonalSection(body, 0.70f, 0.30f, 0.27f, 0.22f, 0.0f, -0.80f, 0.30f, 0.27f, 0.22f, 0.0f)
        addOctagonalSection(body, -0.80f, 0.30f, 0.27f, 0.22f, 0.0f, -1.15f, 0.20f, 0.18f, 0.06f, 0.10f)
        // forward pylon / transmission fairing and tall rear pylon
        addSymmetricBox(body, 0.78f, 0.38f, 0.10f, 0.12f, 0.36f, 0.20f, 0.24f)
        addSymmetricBox(body, -0.78f, -1.14f, 0.12f, 0.10f, 0.66f, 0.12f, 0.14f)
        // cockpit windscreens
        addBubbleCanopy(canopy, 1.04f, 0.94f, 0.80f, 0.10f, 0.22f, 0.20f)
        // side windows of the cabin
        for (side in intArrayOf(-1, 1)) {
            addQuadDoubleSided(
                canopy,
                floatArrayOf(side * 0.305f, 0.12f, 0.50f), floatArrayOf(side * 0.305f, 0.12f, 0.30f),
                floatArrayOf(side * 0.305f, 0.02f, 0.30f), floatArrayOf(side * 0.305f, 0.02f, 0.50f)
            )
        }
        // fuel sponsons and wheels (four-wheel layout)
        for (side in intArrayOf(-1, 1)) {
            addSymmetricBoxAtX(body, side * 0.33f, 0.50f, -0.20f, 0.07f, -0.04f, -0.22f)
            addWheel(body, side * 0.33f, 0.42f, -0.34f, -0.22f, 0.03f, 0.07f)
            addWheel(body, side * 0.30f, -0.72f, -0.34f, -0.18f, 0.03f, 0.07f)
        }
        // engine pods beside the rear pylon
        for (side in intArrayOf(-1, 1)) addSymmetricBoxAtX(body, side * 0.12f, -0.62f, -1.02f, 0.08f, 0.50f, 0.36f)
        // tandem rotors: 3 blades each, front lower, rear higher, discs overlap (r = 1.32)
        addOctagonalSection(body, 0.60f, 0.045f, 0.05f, 0.01f, 0.40f, 0.56f, 0.045f, 0.05f, 0.01f, 0.40f)
        addRotor(burner, 0f, 0.43f, 0.58f, 1.32f, 3, 0f, 0.06f)
        addRotor(burner, 0f, 0.70f, -1.04f, 1.32f, 3, 60f, 0.06f)
    }

    /** Ka-52 Alligator: wide side-by-side cockpit, coaxial rotors, short stub wings, twin endplate tail, no tail rotor. */
    private fun buildKa52Alligator(body: MutableList<Float>, canopy: MutableList<Float>, burner: MutableList<Float>) {
        addOctagonalSection(canopy, 1.04f, 0.02f, 0.02f, 0.02f, -0.02f, 0.82f, 0.14f, 0.13f, 0.12f, -0.02f)
        addOctagonalSection(body, 0.82f, 0.14f, 0.13f, 0.12f, -0.02f, 0.40f, 0.23f, 0.22f, 0.17f, 0.0f)
        addOctagonalSection(body, 0.40f, 0.23f, 0.22f, 0.17f, 0.0f, -0.10f, 0.25f, 0.25f, 0.19f, 0.02f)
        addOctagonalSection(body, -0.10f, 0.25f, 0.25f, 0.19f, 0.02f, -0.40f, 0.17f, 0.18f, 0.14f, 0.04f)
        addOctagonalSection(body, -0.40f, 0.17f, 0.18f, 0.14f, 0.04f, -1.10f, 0.05f, 0.06f, 0.05f, 0.09f)
        // wide canopy for two pilots side by side
        addBubbleCanopy(canopy, 0.80f, 0.56f, 0.20f, 0.10f, 0.33f, 0.22f)
        // engine cowling and exhausts
        addSymmetricBox(body, 0.16f, -0.38f, 0.17f, 0.15f, 0.38f, 0.22f, 0.24f)
        // short stub wings with pylons
        addWingPair(body, 0.12f, -0.14f, 0.02f, -0.14f, 0.22f, 0.55f, -0.03f, -0.05f, 0.03f)
        for (side in intArrayOf(-1, 1)) {
            addMissileAt(body, side * 0.32f, -0.09f, 0.20f, -0.14f, 0.030f)
            addMissileAt(body, side * 0.47f, -0.10f, 0.14f, -0.12f, 0.040f)
        }
        // tricycle gear
        addWheel(body, 0f, 0.62f, -0.30f, -0.18f, 0.025f, 0.05f)
        for (side in intArrayOf(-1, 1)) addWheel(body, side * 0.23f, -0.04f, -0.30f, -0.16f, 0.03f, 0.06f)
        // tail: central fin plus stabiliser with endplate fins
        addFin(body, 0f, 0f, -0.88f, -1.10f, -1.02f, -1.14f, 0.10f, 0.44f, 0.02f)
        addWingPair(body, -0.98f, -1.12f, -1.00f, -1.14f, 0.04f, 0.32f, 0.10f, 0.10f, 0.016f)
        for (side in intArrayOf(-1, 1)) addFin(body, side * 0.32f, side * 0.32f, -0.98f, -1.12f, -1.02f, -1.14f, 0.00f, 0.26f, 0.014f)
        // coaxial rotor masts and two counter-rotating 3 blade rotors (r = 1.10)
        addOctagonalSection(body, 0.04f, 0.06f, 0.12f, 0.02f, 0.40f, -0.06f, 0.06f, 0.12f, 0.02f, 0.40f)
        addRotor(burner, 0f, 0.50f, -0.01f, 1.10f, 3, 0f, 0.055f)
        addRotor(burner, 0f, 0.60f, -0.01f, 1.10f, 3, 60f, 0.055f)
    }

    /**
     * Adds an 8-faceted octagonal fuselage ring between z0 and z1.
     */
    /** Dassault Rafale: canard-delta, twin engines side by side in the rear fuselage, side intakes, single fin. */
    private fun buildRafale(body: MutableList<Float>, canopy: MutableList<Float>, burner: MutableList<Float>) {
        addOctagonalSection(canopy, 1.50f, 0.001f, 0.001f, 0.001f, -0.01f, 1.16f, 0.07f, 0.06f, 0.06f, 0.0f)
        addOctagonalSection(body, 1.16f, 0.07f, 0.06f, 0.06f, 0.0f, 0.50f, 0.15f, 0.13f, 0.11f, 0.0f)
        addOctagonalSection(body, 0.50f, 0.15f, 0.13f, 0.11f, 0.0f, -0.60f, 0.22f, 0.12f, 0.11f, 0.0f)
        // twin engine pods at the rear
        for (s in intArrayOf(-1, 1)) {
            addOctagonalSection(body, -0.60f, 0.10f, 0.10f, 0.09f, 0.0f, -1.30f, 0.09f, 0.09f, 0.085f, 0.0f, centerX = s * 0.115f)
        }
        // side intakes under the wing roots
        for (s in intArrayOf(-1, 1)) {
            addSymmetricBoxAtX(body, centerX = s * 0.21f, zFront = 0.30f, zBack = -0.15f, xHalf = 0.055f, yTop = 0.0f, yBot = -0.115f)
        }
        // close-coupled canards
        addWingPair(body, rootZFront = 0.62f, rootZBack = 0.42f, tipZFront = 0.46f, tipZBack = 0.36f, rootX = 0.13f, tipX = 0.42f, rootY = 0.07f, tipY = 0.08f, thickness = 0.018f)
        // cropped delta wing
        addWingPair(body, rootZFront = 0.32f, rootZBack = -1.15f, tipZFront = -0.62f, tipZBack = -1.02f, rootX = 0.20f, tipX = 1.02f, rootY = -0.01f, tipY = -0.02f, thickness = 0.032f)
        // underwing stores and wingtip missiles
        for (s in intArrayOf(-1, 1)) {
            addMissileAt(canopy, centerX = s * 1.02f, centerY = -0.025f, zNose = -0.55f, zTail = -1.05f, radius = 0.020f)
            addSymmetricBoxAtX(body, centerX = s * 0.62f, zFront = -0.25f, zBack = -0.75f, xHalf = 0.035f, yTop = -0.04f, yBot = -0.11f)
        }
        // fin
        addFin(body, baseX = 0f, tipX = 0f, rootZFront = -0.55f, rootZBack = -1.28f, tipZFront = -1.02f, tipZBack = -1.36f, rootY = 0.12f, tipY = 0.58f, halfThick = 0.022f)
        addBubbleCanopy(canopy, zFront = 0.98f, zPeak = 0.58f, zRear = 0.05f, baseY = 0.12f, peakY = 0.28f, maxHalfWidth = 0.10f)
        for (s in intArrayOf(-1, 1)) addAfterburnerCone(burner, centerX = s * 0.115f, centerY = 0.0f, zStart = -1.30f, zTip = -1.80f, radiusStart = 0.075f)
    }

    /** Dassault Mirage 2000: pure tailless delta, single engine, ogival nose, shoulder intakes, tall fin, no canard. */
    private fun buildMirage2000(body: MutableList<Float>, canopy: MutableList<Float>, burner: MutableList<Float>) {
        addOctagonalSection(canopy, 1.50f, 0.001f, 0.001f, 0.001f, -0.01f, 1.10f, 0.07f, 0.065f, 0.06f, 0.0f)
        addOctagonalSection(body, 1.10f, 0.07f, 0.065f, 0.06f, 0.0f, 0.40f, 0.16f, 0.14f, 0.12f, 0.0f)
        addOctagonalSection(body, 0.40f, 0.16f, 0.14f, 0.12f, 0.0f, -1.00f, 0.17f, 0.14f, 0.12f, 0.0f)
        addOctagonalSection(body, -1.00f, 0.17f, 0.14f, 0.12f, 0.0f, -1.30f, 0.12f, 0.11f, 0.11f, 0.0f)
        // half-cone intake shoulders with shock cones
        for (s in intArrayOf(-1, 1)) {
            addSymmetricBoxAtX(body, centerX = s * 0.20f, zFront = 0.52f, zBack = 0.0f, xHalf = 0.045f, yTop = 0.10f, yBot = -0.06f)
        }
        // large delta wing, fully tailless
        addWingPair(body, rootZFront = 0.42f, rootZBack = -1.30f, tipZFront = -0.62f, tipZBack = -1.30f, rootX = 0.17f, tipX = 0.93f, rootY = -0.02f, tipY = -0.03f, thickness = 0.034f)
        for (s in intArrayOf(-1, 1)) {
            addMissileAt(canopy, centerX = s * 0.93f, centerY = -0.04f, zNose = -0.60f, zTail = -1.28f, radius = 0.020f)
            addSymmetricBoxAtX(body, centerX = s * 0.50f, zFront = -0.35f, zBack = -0.95f, xHalf = 0.035f, yTop = -0.05f, yBot = -0.12f)
        }
        // centreline tank
        addSymmetricBoxAtX(body, centerX = 0f, zFront = -0.10f, zBack = -0.90f, xHalf = 0.04f, yTop = -0.12f, yBot = -0.18f)
        addFin(body, baseX = 0f, tipX = 0f, rootZFront = -0.35f, rootZBack = -1.30f, tipZFront = -1.00f, tipZBack = -1.38f, rootY = 0.14f, tipY = 0.60f, halfThick = 0.022f)
        addBubbleCanopy(canopy, zFront = 0.92f, zPeak = 0.55f, zRear = 0.05f, baseY = 0.13f, peakY = 0.28f, maxHalfWidth = 0.10f)
        addAfterburnerCone(burner, centerX = 0f, centerY = 0f, zStart = -1.30f, zTip = -1.90f, radiusStart = 0.10f)
    }

    /** Lockheed C-130 Hercules: high straight wing, four turboprops, boxy hold, upswept rear ramp, conventional tail. */
    private fun buildC130(body: MutableList<Float>, canopy: MutableList<Float>, burner: MutableList<Float>) {
        addOctagonalSection(body, 1.20f, 0.04f, 0.04f, 0.04f, 0.0f, 1.00f, 0.16f, 0.17f, 0.15f, 0.02f)
        addOctagonalSection(body, 1.00f, 0.16f, 0.17f, 0.15f, 0.02f, 0.80f, 0.22f, 0.22f, 0.20f, 0.02f)
        addOctagonalSection(body, 0.80f, 0.22f, 0.22f, 0.20f, 0.02f, -0.62f, 0.22f, 0.22f, 0.20f, 0.02f)
        // upswept rear ramp section
        addOctagonalSection(body, -0.62f, 0.22f, 0.22f, 0.20f, 0.02f, -1.18f, 0.08f, 0.08f, 0.04f, 0.12f)
        // cockpit glazing
        addBubbleCanopy(canopy, zFront = 1.06f, zPeak = 0.94f, zRear = 0.80f, baseY = 0.17f, peakY = 0.26f, maxHalfWidth = 0.14f)
        // straight high wing, thick
        addWingPair(body, rootZFront = 0.22f, rootZBack = -0.22f, tipZFront = 0.10f, tipZBack = -0.26f, rootX = 0.20f, tipX = 1.63f, rootY = 0.21f, tipY = 0.21f, thickness = 0.05f)
        // four turboprop nacelles with 4-blade props (static)
        for (x in floatArrayOf(-0.95f, -0.50f, 0.50f, 0.95f)) {
            addSymmetricBoxAtX(body, centerX = x, zFront = 0.42f, zBack = -0.16f, xHalf = 0.045f, yTop = 0.23f, yBot = 0.13f)
            for (b in 0 until 4) {
                val th = Math.toRadians(45.0 + 90.0 * b)
                val dx = sin(th).toFloat(); val dy = cos(th).toFloat()
                val px = -dy * 0.02f; val py = dx * 0.02f
                addQuadDoubleSided(
                    canopy,
                    floatArrayOf(x + px, 0.18f + py, 0.435f),
                    floatArrayOf(x + dx * 0.20f + px, 0.18f + dy * 0.20f + py, 0.435f),
                    floatArrayOf(x + dx * 0.20f - px, 0.18f + dy * 0.20f - py, 0.435f),
                    floatArrayOf(x - px, 0.18f - py, 0.435f)
                )
            }
        }
        // short turboprop exhaust stubs behind each nacelle
        for (x in floatArrayOf(-0.95f, -0.50f, 0.50f, 0.95f)) addAfterburnerCone(burner, centerX = x, centerY = 0.18f, zStart = -0.16f, zTip = -0.30f, radiusStart = 0.03f)
        // fuel pods under the outer wing
        for (s in intArrayOf(-1, 1)) addSymmetricBoxAtX(body, centerX = s * 0.73f, zFront = 0.05f, zBack = -0.30f, xHalf = 0.04f, yTop = 0.19f, yBot = 0.08f)
        // conventional tail: horizontal stabilizers sit on the rear fuselage, not on top of the fin (C-130 is not a T-tail)
        addFin(body, baseX = 0f, tipX = 0f, rootZFront = -0.72f, rootZBack = -1.18f, tipZFront = -1.00f, tipZBack = -1.24f, rootY = 0.20f, tipY = 0.62f, halfThick = 0.025f)
        addWingPair(body, rootZFront = -0.92f, rootZBack = -1.20f, tipZFront = -1.00f, tipZBack = -1.22f, rootX = 0.06f, tipX = 0.62f, rootY = 0.12f, tipY = 0.12f, thickness = 0.030f)
        // main landing gear sponsons (belly fairings)
        for (s in intArrayOf(-1, 1)) addSymmetricBoxAtX(body, centerX = s * 0.25f, zFront = 0.12f, zBack = -0.50f, xHalf = 0.06f, yTop = -0.10f, yBot = -0.24f)
    }

    /** CASA/Airbus C-295: high straight wing, two turboprops, slim hold, upswept ramp, conventional tail. */
    private fun buildC295(body: MutableList<Float>, canopy: MutableList<Float>, burner: MutableList<Float>) {
        addOctagonalSection(body, 1.20f, 0.04f, 0.04f, 0.04f, 0.0f, 1.00f, 0.14f, 0.15f, 0.13f, 0.02f)
        addOctagonalSection(body, 1.00f, 0.14f, 0.15f, 0.13f, 0.02f, 0.80f, 0.19f, 0.19f, 0.17f, 0.02f)
        addOctagonalSection(body, 0.80f, 0.19f, 0.19f, 0.17f, 0.02f, -0.55f, 0.19f, 0.19f, 0.17f, 0.02f)
        addOctagonalSection(body, -0.55f, 0.19f, 0.19f, 0.17f, 0.02f, -1.20f, 0.06f, 0.07f, 0.04f, 0.12f)
        addBubbleCanopy(canopy, zFront = 1.06f, zPeak = 0.94f, zRear = 0.80f, baseY = 0.15f, peakY = 0.24f, maxHalfWidth = 0.12f)
        addWingPair(body, rootZFront = 0.22f, rootZBack = -0.20f, tipZFront = 0.12f, tipZBack = -0.22f, rootX = 0.18f, tipX = 1.27f, rootY = 0.19f, tipY = 0.19f, thickness = 0.05f)
        for (x in floatArrayOf(-0.52f, 0.52f)) {
            addSymmetricBoxAtX(body, centerX = x, zFront = 0.40f, zBack = -0.18f, xHalf = 0.05f, yTop = 0.21f, yBot = 0.10f)
            for (b in 0 until 4) {
                val th = Math.toRadians(45.0 + 90.0 * b)
                val dx = sin(th).toFloat(); val dy = cos(th).toFloat()
                val px = -dy * 0.02f; val py = dx * 0.02f
                addQuadDoubleSided(
                    canopy,
                    floatArrayOf(x + px, 0.155f + py, 0.405f),
                    floatArrayOf(x + dx * 0.19f + px, 0.155f + dy * 0.19f + py, 0.405f),
                    floatArrayOf(x + dx * 0.19f - px, 0.155f + dy * 0.19f - py, 0.405f),
                    floatArrayOf(x - px, 0.155f - py, 0.405f)
                )
            }
            addAfterburnerCone(burner, centerX = x, centerY = 0.155f, zStart = -0.18f, zTip = -0.32f, radiusStart = 0.03f)
        }
        for (s in intArrayOf(-1, 1)) addSymmetricBoxAtX(body, centerX = s * 0.24f, zFront = 0.10f, zBack = -0.45f, xHalf = 0.05f, yTop = -0.08f, yBot = -0.20f)
        addFin(body, baseX = 0f, tipX = 0f, rootZFront = -0.70f, rootZBack = -1.18f, tipZFront = -1.00f, tipZBack = -1.24f, rootY = 0.20f, tipY = 0.66f, halfThick = 0.025f)
        addWingPair(body, rootZFront = -0.90f, rootZBack = -1.18f, tipZFront = -0.98f, tipZBack = -1.20f, rootX = 0.05f, tipX = 0.52f, rootY = 0.12f, tipY = 0.12f, thickness = 0.028f)
    }

    private fun addOctagonalSection(
        out: MutableList<Float>,
        z0: Float,
        rx0: Float,
        ryTop0: Float,
        ryBot0: Float,
        yCenter0: Float,
        z1: Float,
        rx1: Float,
        ryTop1: Float,
        ryBot1: Float,
        yCenter1: Float,
        centerX: Float = 0f
    ) {
        val angles = floatArrayOf(
            0f,
            45f,
            90f,
            135f,
            180f,
            225f,
            270f,
            315f
        )
        val ring0 = Array(8) { i ->
            val rad = Math.toRadians(angles[i].toDouble())
            val s = sin(rad).toFloat()
            val c = cos(rad).toFloat()
            val ry = if (c >= 0f) ryTop0 else ryBot0
            floatArrayOf(centerX + s * rx0, yCenter0 + c * ry, z0)
        }
        val ring1 = Array(8) { i ->
            val rad = Math.toRadians(angles[i].toDouble())
            val s = sin(rad).toFloat()
            val c = cos(rad).toFloat()
            val ry = if (c >= 0f) ryTop1 else ryBot1
            floatArrayOf(centerX + s * rx1, yCenter1 + c * ry, z1)
        }
        for (i in 0 until 8) {
            val next = (i + 1) % 8
            addQuadDoubleSided(out, ring0[i], ring0[next], ring1[next], ring1[i])
        }
    }

    private fun addSymmetricBox(
        out: MutableList<Float>,
        zFront: Float,
        zBack: Float,
        xHalfFront: Float,
        xHalfBack: Float,
        yTop: Float,
        yBotFront: Float,
        yBotBack: Float
    ) {
        val flt = floatArrayOf(-xHalfFront, yTop, zFront)
        val frt = floatArrayOf(xHalfFront, yTop, zFront)
        val flb = floatArrayOf(-xHalfFront, yBotFront, zFront)
        val frb = floatArrayOf(xHalfFront, yBotFront, zFront)

        val blt = floatArrayOf(-xHalfBack, yTop, zBack)
        val brt = floatArrayOf(xHalfBack, yTop, zBack)
        val blb = floatArrayOf(-xHalfBack, yBotBack, zBack)
        val brb = floatArrayOf(xHalfBack, yBotBack, zBack)

        addQuadDoubleSided(out, flb, frb, brb, blb) // bottom
        addQuadDoubleSided(out, flt, flb, blb, blt) // left
        addQuadDoubleSided(out, frb, frt, brt, brb) // right
        addQuadDoubleSided(out, flt, frt, frb, flb) // front intake face
    }

    private fun addSymmetricBoxAtX(
        out: MutableList<Float>,
        centerX: Float,
        zFront: Float,
        zBack: Float,
        xHalf: Float,
        yTop: Float,
        yBot: Float
    ) {
        val xL = centerX - xHalf
        val xR = centerX + xHalf
        val flt = floatArrayOf(xL, yTop, zFront)
        val frt = floatArrayOf(xR, yTop, zFront)
        val flb = floatArrayOf(xL, yBot, zFront)
        val frb = floatArrayOf(xR, yBot, zFront)

        val blt = floatArrayOf(xL, yTop, zBack)
        val brt = floatArrayOf(xR, yTop, zBack)
        val blb = floatArrayOf(xL, yBot, zBack)
        val brb = floatArrayOf(xR, yBot, zBack)

        addQuadDoubleSided(out, flt, frt, brt, blt)
        addQuadDoubleSided(out, flb, frb, brb, blb)
        addQuadDoubleSided(out, flt, flb, blb, blt)
        addQuadDoubleSided(out, frb, frt, brt, brb)
    }

    private fun addMissileAt(
        out: MutableList<Float>,
        centerX: Float,
        centerY: Float,
        zNose: Float,
        zTail: Float,
        radius: Float
    ) {
        val zMid = zNose - (zNose - zTail) * 0.22f
        val nose = floatArrayOf(centerX, centerY, zNose)
        val topM = floatArrayOf(centerX, centerY + radius, zMid)
        val botM = floatArrayOf(centerX, centerY - radius, zMid)
        val lftM = floatArrayOf(centerX - radius, centerY, zMid)
        val rgtM = floatArrayOf(centerX + radius, centerY, zMid)

        val topT = floatArrayOf(centerX, centerY + radius, zTail)
        val botT = floatArrayOf(centerX, centerY - radius, zTail)
        val lftT = floatArrayOf(centerX - radius, centerY, zTail)
        val rgtT = floatArrayOf(centerX + radius, centerY, zTail)

        addTriangleDoubleSided(out, nose, lftM, topM)
        addTriangleDoubleSided(out, nose, topM, rgtM)
        addTriangleDoubleSided(out, nose, rgtM, botM)
        addTriangleDoubleSided(out, nose, botM, lftM)

        addQuadDoubleSided(out, lftM, topM, topT, lftT)
        addQuadDoubleSided(out, topM, rgtM, rgtT, topT)
        addQuadDoubleSided(out, rgtM, botM, botT, rgtT)
        addQuadDoubleSided(out, botM, lftM, lftT, botT)
    }

    private fun addBubbleCanopy(
        canopy: MutableList<Float>,
        zFront: Float,
        zPeak: Float,
        zRear: Float,
        baseY: Float,
        peakY: Float,
        maxHalfWidth: Float
    ) {
        val zMidRear = (zPeak + zRear) * 0.5f
        val midY = baseY + (peakY - baseY) * 0.72f

        val cFront = floatArrayOf(0f, baseY, zFront)
        val cPeakTop = floatArrayOf(0f, peakY, zPeak)
        val cPeakL = floatArrayOf(-maxHalfWidth, baseY + 0.02f, zPeak)
        val cPeakR = floatArrayOf(maxHalfWidth, baseY + 0.02f, zPeak)

        val cMidTop = floatArrayOf(0f, midY, zMidRear)
        val cMidL = floatArrayOf(-maxHalfWidth * 0.82f, baseY + 0.01f, zMidRear)
        val cMidR = floatArrayOf(maxHalfWidth * 0.82f, baseY + 0.01f, zMidRear)

        val cRear = floatArrayOf(0f, baseY + 0.01f, zRear)

        // Forward windshield
        addTriangleDoubleSided(canopy, cFront, cPeakL, cPeakTop)
        addTriangleDoubleSided(canopy, cFront, cPeakTop, cPeakR)
        // Mid bubble section
        addQuadDoubleSided(canopy, cPeakL, cPeakTop, cMidTop, cMidL)
        addQuadDoubleSided(canopy, cPeakTop, cPeakR, cMidR, cMidTop)
        // Rear fairing
        addTriangleDoubleSided(canopy, cMidL, cMidTop, cRear)
        addTriangleDoubleSided(canopy, cMidTop, cMidR, cRear)
    }

    private fun addAfterburnerCone(
        burner: MutableList<Float>,
        centerX: Float,
        centerY: Float,
        zStart: Float,
        zTip: Float,
        radiusStart: Float
    ) {
        val zMid = (zStart + zTip) * 0.52f
        val rMid = radiusStart * 0.68f
        val tip = floatArrayOf(centerX, centerY, zTip)

        val angles = floatArrayOf(0f, 45f, 90f, 135f, 180f, 225f, 270f, 315f)
        val ring0 = Array(8) { i ->
            val rad = Math.toRadians(angles[i].toDouble())
            floatArrayOf(
                centerX + sin(rad).toFloat() * radiusStart,
                centerY + cos(rad).toFloat() * radiusStart,
                zStart
            )
        }
        val ring1 = Array(8) { i ->
            val rad = Math.toRadians(angles[i].toDouble())
            floatArrayOf(
                centerX + sin(rad).toFloat() * rMid,
                centerY + cos(rad).toFloat() * rMid,
                zMid
            )
        }
        for (i in 0 until 8) {
            val next = (i + 1) % 8
            addQuadDoubleSided(burner, ring0[i], ring0[next], ring1[next], ring1[i])
            addTriangleDoubleSided(burner, ring1[i], ring1[next], tip)
        }
    }

    private fun addWingPair(
        out: MutableList<Float>,
        rootZFront: Float,
        rootZBack: Float,
        tipZFront: Float,
        tipZBack: Float,
        rootX: Float,
        tipX: Float,
        rootY: Float,
        tipY: Float,
        thickness: Float
    ) {
        val halfT = thickness * 0.5f
        for (side in intArrayOf(-1, 1)) {
            val rx = side * rootX
            val tx = side * tipX

            val rfTop = floatArrayOf(rx, rootY + halfT, rootZFront)
            val rbTop = floatArrayOf(rx, rootY + halfT, rootZBack)
            val tfTop = floatArrayOf(tx, tipY + halfT * 0.4f, tipZFront)
            val tbTop = floatArrayOf(tx, tipY + halfT * 0.4f, tipZBack)

            val rfBot = floatArrayOf(rx, rootY - halfT, rootZFront)
            val rbBot = floatArrayOf(rx, rootY - halfT, rootZBack)
            val tfBot = floatArrayOf(tx, tipY - halfT * 0.4f, tipZFront)
            val tbBot = floatArrayOf(tx, tipY - halfT * 0.4f, tipZBack)

            // Upper & lower wing surfaces + leading/trailing/wingtip edges
            addQuadDoubleSided(out, rfTop, tfTop, tbTop, rbTop)
            addQuadDoubleSided(out, rfBot, rbBot, tbBot, tfBot)
            addQuadDoubleSided(out, rfTop, rfBot, tfBot, tfTop)
            addQuadDoubleSided(out, tfTop, tfBot, tbBot, tbTop)
            addQuadDoubleSided(out, tbTop, tbBot, rbBot, rbTop)
        }
    }

    private fun addFin(
        out: MutableList<Float>,
        baseX: Float,
        tipX: Float,
        rootZFront: Float,
        rootZBack: Float,
        tipZFront: Float,
        tipZBack: Float,
        rootY: Float,
        tipY: Float,
        halfThick: Float
    ) {
        val rfL = floatArrayOf(baseX - halfThick, rootY, rootZFront)
        val rbL = floatArrayOf(baseX - halfThick, rootY, rootZBack)
        val tfL = floatArrayOf(tipX - halfThick * 0.4f, tipY, tipZFront)
        val tbL = floatArrayOf(tipX - halfThick * 0.4f, tipY, tipZBack)

        val rfR = floatArrayOf(baseX + halfThick, rootY, rootZFront)
        val rbR = floatArrayOf(baseX + halfThick, rootY, rootZBack)
        val tfR = floatArrayOf(tipX + halfThick * 0.4f, tipY, tipZFront)
        val tbR = floatArrayOf(tipX + halfThick * 0.4f, tipY, tipZBack)

        addQuadDoubleSided(out, rfL, tfL, tbL, rbL)
        addQuadDoubleSided(out, rfR, rbR, tbR, tfR)
        addQuadDoubleSided(out, rfL, rfR, tfR, tfL)
        addQuadDoubleSided(out, tfL, tfR, tbR, tbL)
    }

    private fun addQuadDoubleSided(
        out: MutableList<Float>,
        a: FloatArray,
        b: FloatArray,
        c: FloatArray,
        d: FloatArray
    ) {
        addTriangleDoubleSided(out, a, b, c)
        addTriangleDoubleSided(out, a, c, d)
    }

    private fun addTriangleDoubleSided(
        out: MutableList<Float>,
        a: FloatArray,
        b: FloatArray,
        c: FloatArray
    ) {
        addTriangleWithNormal(out, a, b, c)
        addTriangleWithNormal(out, a, c, b)
    }

    private fun addTriangleWithNormal(
        out: MutableList<Float>,
        a: FloatArray,
        b: FloatArray,
        c: FloatArray
    ) {
        val ux = b[0] - a[0]
        val uy = b[1] - a[1]
        val uz = b[2] - a[2]

        val vx = c[0] - a[0]
        val vy = c[1] - a[1]
        val vz = c[2] - a[2]

        var nx = uy * vz - uz * vy
        var ny = uz * vx - ux * vz
        var nz = ux * vy - uy * vx
        val len = sqrt(nx * nx + ny * ny + nz * nz)
        if (len > 1e-6f) {
            nx /= len
            ny /= len
            nz /= len
        } else {
            nx = 0f
            ny = 1f
            nz = 0f
        }

        appendVertex(out, a, nx, ny, nz)
        appendVertex(out, b, nx, ny, nz)
        appendVertex(out, c, nx, ny, nz)
    }

    private fun appendVertex(
        out: MutableList<Float>,
        p: FloatArray,
        nx: Float,
        ny: Float,
        nz: Float
    ) {
        out.add(p[0])
        out.add(p[1])
        out.add(p[2])
        out.add(nx)
        out.add(ny)
        out.add(nz)
    }

    private fun toDirectFloatBuffer(data: FloatArray): FloatBuffer {
        return ByteBuffer
            .allocateDirect(data.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(data)
                position(0)
            }
    }
}
