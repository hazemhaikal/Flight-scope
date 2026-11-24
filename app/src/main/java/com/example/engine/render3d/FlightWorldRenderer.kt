package com.example.engine.render3d

import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import com.example.domain.model.AircraftShape
import com.example.domain.model.AircraftTrack
import com.example.domain.model.CameraPreset
import com.example.domain.model.FlightRecording
import com.example.domain.model.GpxRecording
import com.example.domain.model.GpxTrack
import com.example.domain.model.GpxTrackKind
import com.example.domain.model.GpxTrackPoint
import com.example.domain.model.GpxWaypoint
import com.example.domain.model.GroundCalibrationMode
import com.example.domain.model.PlaybackUiState
import com.example.domain.model.TelemetryInterpolator
import com.example.domain.model.TelemetrySample
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class WorldRenderSnapshot(
    val recording: FlightRecording? = null,
    val gpxRecording: GpxRecording? = null,
    val gpxCurrentPoint: GpxTrackPoint? = null,
    val selectedGpxTrackIndex: Int = 0,
    val gpxOverlayAllowed: Boolean = true,
    val playback: PlaybackUiState = PlaybackUiState()
)

data class RendererDiagnosticsSnapshot(
    val isInitialized: Boolean = false,
    val glVersion: String = "Initializing...",
    val glRenderer: String = "",
    val skyShaderCompiled: Boolean = false,
    val unlitShaderCompiled: Boolean = false,
    val litShaderCompiled: Boolean = false,
    val programsLinked: Boolean = false,
    val acmiVertexCount: Int = 0,
    val gpxVertexCount: Int = 0,
    val waypointVertexCount: Int = 0,
    val totalSceneVertexCount: Int = 0,
    val frameCount: Long = 0L,
    val fps: Float = 0f,
    val lastFrameTimeMs: Float = 0f,
    val viewportWidth: Int = 0,
    val viewportHeight: Int = 0,
    val totalFramesRendered: Long = 0L,
    val activeAcmiTrackCount: Int = 0,
    val activeGpxPointCount: Int = 0,
    val activeGpxTrackName: String = "None",
    val activeCameraMode: String = "ORBIT 3D",
    val cameraDistanceKm: Float = 0f,
    val cameraFocusEnuKm: String = "(0.0, 0.0, 0.0)",
    val sceneHasData: Boolean = false,
    val terrainTileCount: Int = 0,
    val terrainReliefScale: Float = 1.0f,
    val gpuErrors: List<String> = emptyList()
)

data class ProjectedHudLabel(
    val id: String,
    val title: String,
    val subtitle: String,
    val screenPos: Offset,
    val color: Color,
    val isSelected: Boolean
)

data class ProjectedGeoTickLabel(
    val text: String,
    val screenPos: Offset,
    val color: Color
)

data class HudProjectionSnapshot(
    val aircraftLabels: List<ProjectedHudLabel> = emptyList(),
    val geoTickLabels: List<ProjectedGeoTickLabel> = emptyList()
)

data class GroundTileSpec(
    val key: String,
    val westXKm: Float,
    val eastXKm: Float,
    val northZKm: Float,
    val southZKm: Float,
    val bitmap: Bitmap
)

/**
 * Deterministic 3D Topographic Terrain Relief Engine.
 * Evaluates continuous multi-octave ridge/valley terrain elevation (in km) and analytical
 * 3D surface normals at any world coordinate `(eastKm, northKm)` so adjacent slippy map tiles
 * share identical boundary vertices without seams, while clamping below `ceilingKm` so low-altitude
 * aircraft and GPX tracks never clip underground.
 */
object Terrain3DEngine {

    const val TILE_SUBDIVISIONS = 12 // 12x12 quads = 288 triangles = 864 vertices per slippy tile

    fun sampleTerrainElevationKm(
        eastKm: Float,
        northKm: Float,
        reliefScale: Float,
        ceilingKm: Float = 10f
    ): Float {
        if (reliefScale <= 0.001f) return 0.01f
        // Multi-octave topographic synthesis (major mountain range + secondary ridges + foothills)
        val oct1 = sin(eastKm * 0.24f + 0.4f) * cos(northKm * 0.21f - 0.3f)
        val oct2 = sin((eastKm * 0.52f) + (northKm * 0.46f) + 1.1f) * 0.52f
        val oct3 = cos((eastKm * 1.15f) - (northKm * 0.95f) - 0.6f) * 0.24f
        // Ridge sharpening (creates realistic valleys and mountain crests)
        val ridge = (1.0f - abs(sin(eastKm * 0.33f - northKm * 0.29f))) * 0.42f

        val rawNormalized = ((oct1 + oct2 + oct3 + ridge + 1.35f) * 0.36f).coerceIn(0f, 1.45f)
        val desiredKm = 0.01f + rawNormalized * 0.26f * reliefScale
        val safeMaxKm = (ceilingKm - 0.025f).coerceAtLeast(0.012f)
        return min(desiredKm, safeMaxKm)
    }

    fun sampleTerrainNormal(
        eastKm: Float,
        northKm: Float,
        reliefScale: Float,
        ceilingKm: Float = 10f
    ): FloatArray {
        if (reliefScale <= 0.001f) return floatArrayOf(0f, 1f, 0f)
        val eps = 0.08f
        val hL = sampleTerrainElevationKm(eastKm - eps, northKm, reliefScale, ceilingKm)
        val hR = sampleTerrainElevationKm(eastKm + eps, northKm, reliefScale, ceilingKm)
        val hD = sampleTerrainElevationKm(eastKm, northKm - eps, reliefScale, ceilingKm)
        val hU = sampleTerrainElevationKm(eastKm, northKm + eps, reliefScale, ceilingKm)

        // Exaggerate normal slope slightly for crisp 3D tactical hillshading
        val slopeBoost = 2.4f
        var nx = -(hR - hL) * slopeBoost
        var ny = 2.0f * eps
        var nz = -(hU - hD) * slopeBoost
        val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
        nx /= len
        ny /= len
        nz /= len
        return floatArrayOf(nx, ny, nz)
    }

    /**
     * Builds a subdivided 3D terrain mesh (`subdivs x subdivs` grid of quads = `subdivs * subdivs * 6` vertices)
     * for a slippy map tile or ground patch.
     * Returns a Pair of `(posNormFloats, uvFloats)` where `posNormFloats` has 6 floats per vertex
     * `(x, y, z, nx, ny, nz)` and `uvFloats` has 2 floats per vertex `(u, v)`.
     */
    fun buildSubdividedTileBuffers(
        westXKm: Float,
        eastXKm: Float,
        northZKm: Float,
        southZKm: Float,
        reliefScale: Float,
        ceilingKm: Float,
        subdivs: Int = TILE_SUBDIVISIONS
    ): Pair<FloatBuffer, FloatBuffer> {
        val n = subdivs.coerceAtLeast(2)
        val vertCount = n * n * 6
        val posNorm = FloatArray(vertCount * 6)
        val uvs = FloatArray(vertCount * 2)

        val gridX = FloatArray((n + 1) * (n + 1))
        val gridY = FloatArray((n + 1) * (n + 1))
        val gridZ = FloatArray((n + 1) * (n + 1))
        val gridNx = FloatArray((n + 1) * (n + 1))
        val gridNy = FloatArray((n + 1) * (n + 1))
        val gridNz = FloatArray((n + 1) * (n + 1))
        val gridU = FloatArray((n + 1) * (n + 1))
        val gridV = FloatArray((n + 1) * (n + 1))

        for (row in 0..n) {
            val vFrac = row.toFloat() / n.toFloat()
            val zKm = northZKm + (southZKm - northZKm) * vFrac
            for (col in 0..n) {
                val uFrac = col.toFloat() / n.toFloat()
                val xKm = westXKm + (eastXKm - westXKm) * uFrac
                val idx = row * (n + 1) + col
                val yKm = sampleTerrainElevationKm(xKm, zKm, reliefScale, ceilingKm)
                val norm = sampleTerrainNormal(xKm, zKm, reliefScale, ceilingKm)
                gridX[idx] = xKm
                gridY[idx] = yKm
                gridZ[idx] = zKm
                gridNx[idx] = norm[0]
                gridNy[idx] = norm[1]
                gridNz[idx] = norm[2]
                gridU[idx] = uFrac
                gridV[idx] = vFrac
            }
        }

        var pCursor = 0
        var uvCursor = 0
        fun emitGridVertex(gridIdx: Int) {
            posNorm[pCursor++] = gridX[gridIdx]
            posNorm[pCursor++] = gridY[gridIdx]
            posNorm[pCursor++] = gridZ[gridIdx]
            posNorm[pCursor++] = gridNx[gridIdx]
            posNorm[pCursor++] = gridNy[gridIdx]
            posNorm[pCursor++] = gridNz[gridIdx]
            uvs[uvCursor++] = gridU[gridIdx]
            uvs[uvCursor++] = gridV[gridIdx]
        }

        for (row in 0 until n) {
            for (col in 0 until n) {
                val i00 = row * (n + 1) + col
                val i10 = row * (n + 1) + (col + 1)
                val i01 = (row + 1) * (n + 1) + col
                val i11 = (row + 1) * (n + 1) + (col + 1)

                emitGridVertex(i00)
                emitGridVertex(i01)
                emitGridVertex(i10)

                emitGridVertex(i10)
                emitGridVertex(i01)
                emitGridVertex(i11)
            }
        }

        val posBuf = ByteBuffer
            .allocateDirect(posNorm.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(posNorm)
                position(0)
            }
        val uvBuf = ByteBuffer
            .allocateDirect(uvs.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(uvs)
                position(0)
            }
        return posBuf to uvBuf
    }
}

/**
 * Hardware-accelerated OpenGL ES 2.0 3D renderer for FlightScope.
 *
 * Features:
 * - Subdivided 3D topographic terrain mesh tiles with directional sun hillshading,
 *   contour band accents, and multi-resolution Z-11/13/15/16 slippy map textures
 * - Procedural 3D lit topographic terrain surface + hypsometric elevation contours when offline
 * - High-detail 3D aircraft models with Blinn-Phong specular highlights, hemisphere ambient lighting,
 *   Fresnel rim lighting, glowing 3D afterburner exhaust plumes, spinning helicopter rotors,
 *   wingtip navigation strobe lights, 3D projected ground shadows, and dual wingtip vortex contrail ribbons
 * - Full 3D trajectories, terrain-clamped altitude drop stalks, and waypoint markers
 */
class FlightWorldRenderer(
    private val onHudProjectionUpdated: (HudProjectionSnapshot) -> Unit,
    private val onDiagnosticsUpdated: (RendererDiagnosticsSnapshot) -> Unit = {}
) : GLSurfaceView.Renderer {

    @Volatile
    private var activeRecording: FlightRecording? = null

    @Volatile
    private var activeGpxRecording: GpxRecording? = null

    @Volatile
    private var activeGpxPoint: GpxTrackPoint? = null

    @Volatile
    private var selectedGpxTrackIndex: Int = 0

    @Volatile
    private var gpxOverlayAllowed: Boolean = true

    @Volatile
    private var playbackState: PlaybackUiState = PlaybackUiState()

    private class UploadedGroundTile(
        val key: String,
        val textureId: Int,
        val westXKm: Float,
        val eastXKm: Float,
        val northZKm: Float,
        val southZKm: Float,
        var builtReliefScale: Float,
        var builtCeilingKm: Float,
        var posNormBuffer: FloatBuffer,
        var uvBuffer: FloatBuffer,
        val vertexCount: Int
    ) {
        val spanKm: Float = abs(eastXKm - westXKm).coerceAtLeast(0.001f)
    }

    @Volatile
    private var pendingGroundTileSpecs: List<GroundTileSpec> = emptyList()

    private val uploadedGroundTiles = LinkedHashMap<String, UploadedGroundTile>()

    private var surfaceWidth: Int = 1
    private var surfaceHeight: Int = 1

    private var litProgram = 0
    private var lineProgram = 0
    private var texProgram = 0

    // Lit shader handles (3D aircraft, procedural 3D terrain, afterburners)
    private var litMvpHandle = 0
    private var litModelHandle = 0
    private var litPosHandle = 0
    private var litNormHandle = 0
    private var litColorHandle = 0
    private var litLightDirHandle = 0
    private var litSpecPowerHandle = 0

    // Line / Point / Ribbon shader handles
    private var lineMvpHandle = 0
    private var linePosHandle = 0
    private var lineColorHandle = 0
    private var linePointSizeHandle = 0

    // Textured 3D Terrain shader handles
    private var texMvpHandle = 0
    private var texPosHandle = 0
    private var texNormHandle = 0
    private var texCoordHandle = 0
    private var texSamplerHandle = 0
    private var texAlphaHandle = 0
    private var texLightDirHandle = 0
    private var texReliefActiveHandle = 0

    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)
    private val rotMatrix = FloatArray(16)
    private val scaleMatrix = FloatArray(16)
    private val tempMatrix = FloatArray(16)

    // Pre-built static grid buffer
    private var gridFloatBuffer: FloatBuffer? = null
    private var gridVertexCount: Int = 0
    private var axesFloatBuffer: FloatBuffer? = null
    private var axesVertexCount: Int = 0

    // Cached procedural 3D terrain mesh & contours
    private var procTerrainBuffer: FloatBuffer? = null
    private var procTerrainVertexCount: Int = 0
    private var procContourBuffer: FloatBuffer? = null
    private var procContourVertexCount: Int = 0
    private var procTerrainSectorX: Int = Int.MIN_VALUE
    private var procTerrainSectorZ: Int = Int.MIN_VALUE
    private var procTerrainReliefScale: Float = -1f
    private var procTerrainCeilingKm: Float = -1f

    // Reusable dynamic float buffer for trails, ribbons, and drop lines
    private var dynamicBufferCapacityFloats = 16384
    private var dynamicFloatBuffer: FloatBuffer = allocateDirectFloats(dynamicBufferCapacityFloats)

    private var cachedTrailTrackId: String = ""
    private var cachedTrailFlightId: String = ""
    private var cachedTrailCalMode: GroundCalibrationMode = GroundCalibrationMode.AUTO_AGL
    private var cachedTrailReliefScale: Float = -1f
    private var cachedFullTrackVertices: FloatArray = FloatArray(0)
    private var cachedSampleTimestamps: DoubleArray = DoubleArray(0)

    private var cachedGpxId: String = ""
    private var cachedGpxTrackIdx: Int = -1
    private var cachedGpxRefLat: Double = Double.NaN
    private var cachedGpxRefLon: Double = Double.NaN
    private var cachedGpxCalMode: GroundCalibrationMode = GroundCalibrationMode.AUTO_AGL
    private var cachedGpxReliefScale: Float = -1f
    private var cachedGpxVertices: FloatArray = FloatArray(0)
    private var cachedGpxTimestampsSec: DoubleArray = DoubleArray(0)
    private var cachedGpxEpochMs: LongArray = LongArray(0)

    private var lastHudCallbackMs: Long = 0L
    private var lastDiagCallbackMs: Long = 0L
    private var lastFrameNanoTime: Long = 0L
    private var smoothedFps: Float = 60f
    private var lastFrameDurationMs: Float = 16.6f
    private var totalFramesRendered: Long = 0L
    private var glVersionString: String = "OpenGL ES 2.0"
    private var glRendererString: String = ""
    private val recentGpuErrors = ArrayDeque<String>(8)

    fun updateSnapshot(snapshot: WorldRenderSnapshot) {
        updateScene(
            recording = snapshot.recording,
            gpxRecording = snapshot.gpxRecording,
            gpxCurrentPoint = snapshot.gpxCurrentPoint,
            selectedGpxTrackIndex = snapshot.selectedGpxTrackIndex,
            gpxOverlayAllowed = snapshot.gpxOverlayAllowed,
            playback = snapshot.playback
        )
    }

    fun updateScene(
        recording: FlightRecording?,
        gpxRecording: GpxRecording?,
        gpxCurrentPoint: GpxTrackPoint?,
        selectedGpxTrackIndex: Int,
        gpxOverlayAllowed: Boolean,
        playback: PlaybackUiState
    ) {
        this.activeRecording = recording
        this.activeGpxRecording = gpxRecording
        this.activeGpxPoint = gpxCurrentPoint
        this.selectedGpxTrackIndex = selectedGpxTrackIndex
        this.gpxOverlayAllowed = gpxOverlayAllowed
        this.playbackState = playback

        if (totalFramesRendered == 0L) {
            val acmiVerts = recording?.tracks?.sumOf { it.samples.size } ?: 0
            val effectiveGpx = if (gpxOverlayAllowed) gpxRecording else null
            val gpxTrack = effectiveGpx?.selectedTrack(selectedGpxTrackIndex)
            val gpxVerts = gpxTrack?.points?.size ?: 0
            val wptVerts = (effectiveGpx?.waypoints?.size ?: 0) * 6
            val totalVerts = acmiVerts + gpxVerts + wptVerts
            onDiagnosticsUpdated(
                RendererDiagnosticsSnapshot(
                    isInitialized = litProgram != 0 && lineProgram != 0 && texProgram != 0,
                    glVersion = glVersionString,
                    glRenderer = glRendererString,
                    skyShaderCompiled = texProgram != 0,
                    unlitShaderCompiled = lineProgram != 0,
                    litShaderCompiled = litProgram != 0,
                    programsLinked = litProgram != 0 && lineProgram != 0 && texProgram != 0,
                    acmiVertexCount = acmiVerts,
                    gpxVertexCount = gpxVerts,
                    waypointVertexCount = wptVerts,
                    totalSceneVertexCount = totalVerts,
                    frameCount = totalFramesRendered,
                    fps = 0f,
                    lastFrameTimeMs = 0f,
                    viewportWidth = surfaceWidth,
                    viewportHeight = surfaceHeight,
                    totalFramesRendered = totalFramesRendered,
                    activeAcmiTrackCount = recording?.tracks?.size ?: 0,
                    activeGpxPointCount = gpxVerts,
                    activeGpxTrackName = gpxTrack?.name ?: "None",
                    activeCameraMode = playback.cameraPreset.label,
                    cameraDistanceKm = (14.0f / playback.cameraZoom.coerceIn(0.4f, 12.0f)).coerceIn(1.1f, 38.0f),
                    cameraFocusEnuKm = "(0.00, 0.00, 0.00)",
                    sceneHasData = recording != null || gpxTrack != null,
                    terrainTileCount = uploadedGroundTiles.size,
                    terrainReliefScale = playback.terrainReliefScale,
                    gpuErrors = recentGpuErrors.toList()
                )
            )
        }
    }

    fun updateGroundTiles(specs: List<GroundTileSpec>) {
        this.pendingGroundTileSpecs = specs
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        glVersionString = GLES20.glGetString(GLES20.GL_VERSION) ?: "OpenGL ES 2.0"
        glRendererString = GLES20.glGetString(GLES20.GL_RENDERER) ?: "Hardware GPU"

        GLES20.glClearColor(0.024f, 0.043f, 0.078f, 1.0f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthFunc(GLES20.GL_LEQUAL)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)

        litProgram = createShaderProgram(LIT_VERT_SHADER, LIT_FRAG_SHADER)
        litMvpHandle = GLES20.glGetUniformLocation(litProgram, "uMVP")
        litModelHandle = GLES20.glGetUniformLocation(litProgram, "uModel")
        litPosHandle = GLES20.glGetAttribLocation(litProgram, "aPosition")
        litNormHandle = GLES20.glGetAttribLocation(litProgram, "aNormal")
        litColorHandle = GLES20.glGetUniformLocation(litProgram, "uColor")
        litLightDirHandle = GLES20.glGetUniformLocation(litProgram, "uLightDir")
        litSpecPowerHandle = GLES20.glGetUniformLocation(litProgram, "uSpecPower")

        lineProgram = createShaderProgram(LINE_VERT_SHADER, LINE_FRAG_SHADER)
        lineMvpHandle = GLES20.glGetUniformLocation(lineProgram, "uMVP")
        linePosHandle = GLES20.glGetAttribLocation(lineProgram, "aPosition")
        lineColorHandle = GLES20.glGetUniformLocation(lineProgram, "uColor")
        linePointSizeHandle = GLES20.glGetUniformLocation(lineProgram, "uPointSize")

        texProgram = createShaderProgram(TEX_VERT_SHADER, TEX_FRAG_SHADER)
        texMvpHandle = GLES20.glGetUniformLocation(texProgram, "uMVP")
        texPosHandle = GLES20.glGetAttribLocation(texProgram, "aPosition")
        texNormHandle = GLES20.glGetAttribLocation(texProgram, "aNormal")
        texCoordHandle = GLES20.glGetAttribLocation(texProgram, "aTexCoord")
        texSamplerHandle = GLES20.glGetUniformLocation(texProgram, "uTexture")
        texAlphaHandle = GLES20.glGetUniformLocation(texProgram, "uAlpha")
        texLightDirHandle = GLES20.glGetUniformLocation(texProgram, "uLightDir")
        texReliefActiveHandle = GLES20.glGetUniformLocation(texProgram, "uReliefActive")

        uploadedGroundTiles.clear()
        procTerrainSectorX = Int.MIN_VALUE
        buildStaticGroundGeometry()
        checkGlError("onSurfaceCreated")
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        surfaceWidth = max(1, width)
        surfaceHeight = max(1, height)
        GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight)
        val aspect = surfaceWidth.toFloat() / surfaceHeight.toFloat()
        // 950 km far plane so z=7/9/11 regional tiles fill the entire horizon even from FL400+
        Matrix.perspectiveM(projMatrix, 0, 48f, aspect, 0.05f, 950.0f)
    }

    override fun onDrawFrame(gl: GL10?) {
        val frameStartNs = System.nanoTime()
        if (lastFrameNanoTime != 0L) {
            val dtMs = ((frameStartNs - lastFrameNanoTime) / 1_000_000f).coerceIn(1f, 500f)
            lastFrameDurationMs = dtMs
            val instFps = 1000f / dtMs
            smoothedFps = smoothedFps * 0.85f + instFps * 0.15f
        }
        lastFrameNanoTime = frameStartNs
        totalFramesRendered++
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        val recording = activeRecording
        val rawGpx = activeGpxRecording
        val gpx = if (gpxOverlayAllowed) rawGpx else null
        val gpxPointNow = if (gpxOverlayAllowed) activeGpxPoint else null
        val gpxTrackNow = gpx?.selectedTrack(selectedGpxTrackIndex)
        val playback = playbackState

        if (recording == null && gpxTrackNow == null) {
            Matrix.setLookAtM(
                viewMatrix, 0,
                10f, 7f, 10f,
                0f, 0f, 0f,
                0f, 1f, 0f
            )
            Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)
            if (playback.showGroundGrid) {
                drawGroundGridAndTerrain(
                    vp = vpMatrix,
                    hasMapTiles = false,
                    focusEastKm = 0f,
                    focusNorthKm = 0f,
                    reliefScale = playback.terrainReliefScale,
                    terrainCeilingKm = 2.0f
                )
            }
            reportDiagnosticsIfNeeded(
                activeAcmiCount = 0,
                activeGpxPoints = 0,
                activeGpxName = "None",
                preset = playback.cameraPreset,
                camDistKm = 14f,
                focus = Vec3(0f, 0f, 0f),
                hasData = false,
                reliefScale = playback.terrainReliefScale
            )
            return
        }

        val refLat = recording?.referenceLat ?: gpx?.referenceLat ?: 0.0
        val refLon = recording?.referenceLon ?: gpx?.referenceLon ?: 0.0

        val currentStates = LinkedHashMap<String, Pair<AircraftTrack, TelemetrySample>>()
        var minRecordedAltMeters = Double.POSITIVE_INFINITY
        if (recording != null) {
            for (track in recording.tracks) {
                for (s in track.samples) {
                    if (s.altitudeMeters < minRecordedAltMeters) {
                        minRecordedAltMeters = s.altitudeMeters
                    }
                }
                val sample = TelemetryInterpolator.sampleAt(track, playback.currentTimeSeconds)
                if (sample != null) {
                    currentStates[track.id] = track to sample
                }
            }
        }

        val terrainCeilingKm = 2.5f

        val gpxActiveWorldPos: Vec3? = if (gpxTrackNow != null && gpxPointNow != null) {
            val nearIdx = findNearestGpxPointIndex(gpxTrackNow.points, gpxPointNow.relativeSeconds)
            gpxPointToWorldEnu(
                points = gpxTrackNow.points,
                index = nearIdx,
                point = gpxPointNow,
                refLat = refLat,
                refLon = refLon,
                playback = playback,
                terrainCeilingKm = terrainCeilingKm
            )
        } else if (gpxTrackNow != null && gpxTrackNow.points.isNotEmpty()) {
            val pt = gpxTrackNow.points.first()
            gpxPointToWorldEnu(
                points = gpxTrackNow.points,
                index = 0,
                point = pt,
                refLat = refLat,
                refLon = refLon,
                playback = playback,
                terrainCeilingKm = terrainCeilingKm
            )
        } else {
            null
        }

        val selectedPair = currentStates[playback.selectedAircraftId]
            ?: currentStates.values.firstOrNull()

        val fallbackSamplePair: Pair<AircraftTrack, TelemetrySample>? = if (selectedPair == null && recording != null) {
            val selectedTrack = recording.tracks.firstOrNull { it.id == playback.selectedAircraftId }
                ?: recording.tracks.firstOrNull()
            val edgeSample = selectedTrack?.let { trk ->
                if (playback.currentTimeSeconds <= trk.createdAtSeconds) {
                    trk.samples.firstOrNull()
                } else {
                    trk.samples.lastOrNull()
                }
            }
            if (selectedTrack != null && edgeSample != null) selectedTrack to edgeSample else null
        } else {
            null
        }

        val cameraAnchorPair = selectedPair ?: fallbackSamplePair
        val focusPoint = when {
            cameraAnchorPair != null -> {
                val s = cameraAnchorPair.second
                acmiSampleToWorldEnu(
                    sample = s,
                    refLat = refLat,
                    refLon = refLon,
                    minRecordedAltMeters = minRecordedAltMeters,
                    playback = playback,
                    terrainCeilingKm = terrainCeilingKm
                )
            }
            gpxActiveWorldPos != null -> gpxActiveWorldPos
            else -> Vec3(0f, 0f, 0f)
        }

        val anchorHeadingDeg = cameraAnchorPair?.second?.let {
            it.recordedHeadingDeg ?: it.calculatedTrackDeg ?: it.headingDeg
        }?.toFloat()
            ?: gpxPointNow?.calculatedTrackDeg?.toFloat()
            ?: 0f
        val anchorPitchDeg = cameraAnchorPair?.second?.pitchDeg?.toFloat() ?: 0f

        val camDistKm = setupCameraAndMatrices(
            focus = focusPoint,
            anchorHeadingDeg = anchorHeadingDeg,
            anchorPitchDeg = anchorPitchDeg,
            playback = playback
        )

        // 1. Draw 3D Subdivided Ground Map Tiles (extending to the horizon with z=7..16 pyramid)
        val hasRenderedTiles = syncAndDrawGroundTiles(
            vp = vpMatrix,
            reliefScale = playback.terrainReliefScale,
            terrainCeilingKm = terrainCeilingKm
        )

        // 2. Draw 3D Procedural Terrain, Hypsometric Contours, Tactical Grid, and Compass Axes
        if (playback.showGroundGrid) {
            val panEnabled = playback.cameraPreset != CameraPreset.FOLLOW &&
                playback.cameraPreset != CameraPreset.CHASE
            val terrainCenterEastKm = focusPoint.x + if (panEnabled) playback.cameraPanEastKm else 0f
            val terrainCenterSouthKm = focusPoint.z - if (panEnabled) playback.cameraPanNorthKm else 0f
            drawGroundGridAndTerrain(
                vp = vpMatrix,
                hasMapTiles = hasRenderedTiles,
                focusEastKm = terrainCenterEastKm,
                focusNorthKm = terrainCenterSouthKm,
                reliefScale = playback.terrainReliefScale,
                terrainCeilingKm = terrainCeilingKm
            )
        }

        val hudLabels = ArrayList<ProjectedHudLabel>(currentStates.size + 4)

        // 3. Draw ACMI aircraft trajectories, wingtip vortices, 3D ground shadows, and 3D aircraft meshes
        if (recording != null) {
            for (track in recording.tracks) {
                val isSelected = track.id == (selectedPair?.first?.id ?: playback.selectedAircraftId)
                val activePair = currentStates[track.id]
                val currentSample = activePair?.second
                val currentWorldPos = currentSample?.let {
                    acmiSampleToWorldEnu(
                        sample = it,
                        refLat = refLat,
                        refLon = refLon,
                        minRecordedAltMeters = minRecordedAltMeters,
                        playback = playback,
                        terrainCeilingKm = terrainCeilingKm
                    )
                }

                drawAircraftTrajectoryAndDropLines(
                    recordingId = recording.id,
                    track = track,
                    currentPos = currentWorldPos,
                    refLat = refLat,
                    refLon = refLon,
                    minRecordedAltMeters = minRecordedAltMeters,
                    playback = playback,
                    isSelected = isSelected,
                    terrainCeilingKm = terrainCeilingKm
                )

                if (currentSample != null && currentWorldPos != null) {
                    if (playback.showTrailHistory && playback.showWingtipVortices) {
                        drawWingtipVortexContrails(
                            track = track,
                            currentTimeSeconds = playback.currentTimeSeconds,
                            refLat = refLat,
                            refLon = refLon,
                            minRecordedAltMeters = minRecordedAltMeters,
                            playback = playback,
                            terrainCeilingKm = terrainCeilingKm,
                            camDistKm = camDistKm,
                            aircraftScaleMultiplier = playback.aircraftScaleMultiplier,
                            isSelected = isSelected
                        )
                    }

                    drawAircraft3DModel(
                        track = track,
                        sample = currentSample,
                        pos = currentWorldPos,
                        isSelected = isSelected,
                        camDistKm = camDistKm,
                        playback = playback,
                        terrainCeilingKm = terrainCeilingKm
                    )

                    if (playback.showHudLabels) {
                        projectToScreen(currentWorldPos, vpMatrix)?.let { screenOffset ->
                            val spdKt = (currentSample.recordedTasKnots ?: currentSample.groundSpeedKnots).roundToInt()
                            val spdSuffix = if (currentSample.recordedTasKnots != null) "KT TAS" else "KT GS"
                            hudLabels.add(
                                ProjectedHudLabel(
                                    id = track.id,
                                    title = track.callsign,
                                    subtitle = "FL${currentSample.flightLevel}  $spdKt $spdSuffix",
                                    screenPos = screenOffset,
                                    color = track.colorRole.color,
                                    isSelected = isSelected
                                )
                            )
                        }
                    }
                }
            }
        }

        // 4. Draw GPX Track / Route 3D Ribbon, Waypoints, and Active GPX 3D Aircraft Model
        if (gpx != null && gpxTrackNow != null) {
            drawGpxTrack3D(
                gpx = gpx,
                track = gpxTrackNow,
                trackIndex = selectedGpxTrackIndex,
                currentPoint = gpxPointNow,
                currentPos = gpxActiveWorldPos,
                refLat = refLat,
                refLon = refLon,
                playback = playback,
                camDistKm = camDistKm,
                terrainCeilingKm = terrainCeilingKm,
                hudLabels = hudLabels
            )
            drawGpxWaypoints3D(
                waypoints = gpx.waypoints,
                refLat = refLat,
                refLon = refLon,
                camDistKm = camDistKm,
                playback = playback,
                terrainCeilingKm = terrainCeilingKm,
                hudLabels = hudLabels
            )
        }

        val nowMs = System.currentTimeMillis()
        if (nowMs - lastHudCallbackMs >= 32L) {
            lastHudCallbackMs = nowMs
            val geoTicks = if (playback.showGroundGrid) {
                buildProjectedGeoTicks(refLat = refLat, refLon = refLon, vp = vpMatrix)
            } else {
                emptyList()
            }
            onHudProjectionUpdated(
                HudProjectionSnapshot(
                    aircraftLabels = hudLabels,
                    geoTickLabels = geoTicks
                )
            )
        }

        reportDiagnosticsIfNeeded(
            activeAcmiCount = currentStates.size,
            activeGpxPoints = gpxTrackNow?.points?.size ?: 0,
            activeGpxName = gpxTrackNow?.name ?: "None",
            preset = playback.cameraPreset,
            camDistKm = camDistKm,
            focus = focusPoint,
            hasData = true,
            reliefScale = playback.terrainReliefScale
        )
    }

    /**
     * Calibrates an ACMI sample's 3D world position `(East, Up, South)` in km so aircraft on the
     * ground/runway sit directly on the 3D terrain surface (`groundY + 0.015f`) while airborne
     * altitudes rise at a true 1:1 scale above the ground datum.
     */
    private fun acmiSampleToWorldEnu(
        sample: TelemetrySample,
        refLat: Double,
        refLon: Double,
        minRecordedAltMeters: Double,
        playback: PlaybackUiState,
        terrainCeilingKm: Float
    ): Vec3 {
        val horiz = Projection3D.geoToEnuKm(
            lat = sample.latitude,
            lon = sample.longitude,
            altMeters = 0.0,
            refLat = refLat,
            refLon = refLon
        )
        val groundY = Terrain3DEngine.sampleTerrainElevationKm(
            eastKm = horiz.x,
            northKm = horiz.z,
            reliefScale = playback.terrainReliefScale,
            ceilingKm = terrainCeilingKm
        )

        return when (playback.groundCalibrationMode) {
            GroundCalibrationMode.ON_GROUND -> Vec3(horiz.x, groundY + 0.015f, horiz.z)
            GroundCalibrationMode.RAW_MSL -> {
                val raw = Projection3D.geoToEnuKm(
                    lat = sample.latitude,
                    lon = sample.longitude,
                    altMeters = sample.altitudeMeters,
                    refLat = refLat,
                    refLon = refLon,
                    groundDatumMeters = 0.0
                )
                Vec3(raw.x, max(groundY + 0.015f, raw.y), raw.z)
            }
            GroundCalibrationMode.AUTO_AGL -> {
                val datumMeters = playback.customGroundDatumMeters
                    ?: sample.radarAltMeters?.let { rAlt ->
                        (sample.altitudeMeters - rAlt).coerceAtLeast(0.0)
                    }
                    ?: if (minRecordedAltMeters.isFinite() && minRecordedAltMeters < 3500.0) {
                        minRecordedAltMeters.coerceAtLeast(0.0)
                    } else {
                        0.0
                    }
                val aglEnu = Projection3D.geoToEnuKm(
                    lat = sample.latitude,
                    lon = sample.longitude,
                    altMeters = sample.altitudeMeters,
                    refLat = refLat,
                    refLon = refLon,
                    groundDatumMeters = datumMeters
                )
                // When within 8 meters of the runway/ground datum, clamp directly onto the 3D ground surface
                val aglKm = if (aglEnu.y < 0.008f) 0.015f else aglEnu.y + 0.015f
                Vec3(horiz.x, groundY + aglKm, horiz.z)
            }
        }
    }

    private fun findNearestGpxPointIndex(points: List<GpxTrackPoint>, targetRelSeconds: Double): Int {
        if (points.isEmpty()) return 0
        var low = 0
        var high = points.lastIndex
        while (low <= high) {
            val mid = (low + high) ushr 1
            val midSec = points[mid].relativeSeconds
            if (midSec < targetRelSeconds) {
                low = mid + 1
            } else if (midSec > targetRelSeconds) {
                high = mid - 1
            } else {
                return mid
            }
        }
        return low.coerceIn(0, points.lastIndex)
    }

    /**
     * Calibrates a GPX point's 3D world position `(East, Up, South)` in km.
     * In `AUTO_AGL` mode, local terrain plateau elevation (such as a 554 m desert plateau in Sinai)
     * is calibrated out using the local terrain window baseline so surface or ground-skimming GPX
     * tracks sit directly on the 3D ground map instead of floating hundreds of meters in the air.
     */
    private fun gpxPointToWorldEnu(
        points: List<GpxTrackPoint>,
        index: Int,
        point: GpxTrackPoint,
        refLat: Double,
        refLon: Double,
        playback: PlaybackUiState,
        terrainCeilingKm: Float
    ): Vec3 {
        val horiz = Projection3D.geoToEnuKm(
            lat = point.latitude,
            lon = point.longitude,
            altMeters = 0.0,
            refLat = refLat,
            refLon = refLon
        )
        val groundY = Terrain3DEngine.sampleTerrainElevationKm(
            eastKm = horiz.x,
            northKm = horiz.z,
            reliefScale = playback.terrainReliefScale,
            ceilingKm = terrainCeilingKm
        )

        return when (playback.groundCalibrationMode) {
            GroundCalibrationMode.ON_GROUND -> Vec3(horiz.x, groundY + 0.015f, horiz.z)
            GroundCalibrationMode.RAW_MSL -> {
                val ele = point.elevationMeters ?: 0.0
                val raw = Projection3D.geoToEnuKm(
                    lat = point.latitude,
                    lon = point.longitude,
                    altMeters = ele,
                    refLat = refLat,
                    refLon = refLon,
                    groundDatumMeters = 0.0
                )
                Vec3(horiz.x, max(groundY + 0.015f, raw.y), horiz.z)
            }
            GroundCalibrationMode.AUTO_AGL -> {
                val ele = point.elevationMeters
                if (ele == null || points.isEmpty()) {
                    Vec3(horiz.x, groundY + 0.015f, horiz.z)
                } else {
                    val customDatum = playback.customGroundDatumMeters
                    if (customDatum != null) {
                        val aglKm = ((ele - customDatum).coerceAtLeast(0.0) / 1000.0).toFloat()
                        Vec3(horiz.x, groundY + max(0.015f, aglKm + 0.015f), horiz.z)
                    } else {
                        val winHalf = 10
                        val startIdx = max(0, index - winHalf)
                        val endIdx = min(points.lastIndex, index + winHalf)
                        var localMin = Double.POSITIVE_INFINITY
                        var localMax = Double.NEGATIVE_INFINITY
                        for (k in startIdx..endIdx) {
                            val e = points[k].elevationMeters ?: continue
                            if (e < localMin) localMin = e
                            if (e > localMax) localMax = e
                        }
                        if (!localMin.isFinite()) localMin = ele
                        if (!localMax.isFinite()) localMax = ele

                        val localClimbMeters = (ele - localMin).coerceAtLeast(0.0)
                        val localSpreadMeters = (localMax - localMin).coerceAtLeast(0.0)
                        // If local elevation variation is gradual (< 35m across the local window),
                        // the GPX elevation represents the terrain surface itself (e.g., 554m plateau),
                        // so place the aircraft/vehicle directly on the 3D ground map surface.
                        val effectiveAglMeters = if (localSpreadMeters <= 35.0 || localClimbMeters <= 25.0) {
                            0.0
                        } else {
                            localClimbMeters - 25.0
                        }
                        val aglKm = (effectiveAglMeters / 1000.0).toFloat()
                        Vec3(horiz.x, groundY + 0.015f + aglKm, horiz.z)
                    }
                }
            }
        }
    }

    private fun setupCameraAndMatrices(
        focus: Vec3,
        anchorHeadingDeg: Float,
        anchorPitchDeg: Float,
        playback: PlaybackUiState
    ): Float {
        val zoom = playback.cameraZoom.coerceIn(0.25f, 28.0f)
        val baseDist = (14.0f / zoom).coerceIn(0.35f, 65.0f)

        val focusCenter = when (playback.cameraPreset) {
            CameraPreset.ORBIT, CameraPreset.TOP, CameraPreset.SIDE, CameraPreset.FREE -> Vec3(
                x = focus.x + playback.cameraPanEastKm,
                y = if (playback.cameraPreset == CameraPreset.FREE) {
                    playback.cameraFreeAltKm.coerceIn(0.2f, 22f)
                } else {
                    focus.y
                },
                z = focus.z - playback.cameraPanNorthKm
            )
            CameraPreset.FOLLOW, CameraPreset.CHASE -> focus
        }

        val eye: Vec3
        var upX = 0f
        var upY = 1f
        var upZ = 0f

        when (playback.cameraPreset) {
            CameraPreset.CHASE -> {
                val hdgRad = Math.toRadians(anchorHeadingDeg.toDouble())
                val pitchRad = Math.toRadians((anchorPitchDeg * 0.35f + 12f).toDouble())
                val chaseDist = (baseDist * 0.45f).coerceIn(0.8f, 6.0f)

                val forwardX = sin(hdgRad).toFloat()
                val forwardZ = -cos(hdgRad).toFloat()
                val upOffset = sin(pitchRad).toFloat() * chaseDist + 0.35f

                eye = Vec3(
                    x = focusCenter.x - forwardX * chaseDist,
                    y = max(0.15f, focusCenter.y + upOffset),
                    z = focusCenter.z - forwardZ * chaseDist
                )
            }
            CameraPreset.TOP -> {
                val yawRad = Math.toRadians(playback.cameraYawDeg.toDouble())
                eye = Vec3(
                    x = focusCenter.x,
                    y = focusCenter.y + baseDist * 1.35f,
                    z = focusCenter.z + 0.01f
                )
                upX = sin(yawRad).toFloat()
                upY = 0f
                upZ = -cos(yawRad).toFloat()
            }
            CameraPreset.SIDE -> {
                eye = Vec3(
                    x = focusCenter.x + baseDist * 1.15f,
                    y = max(0.3f, focusCenter.y + 0.4f),
                    z = focusCenter.z
                )
            }
            CameraPreset.FOLLOW, CameraPreset.ORBIT, CameraPreset.FREE -> {
                val yawRad = Math.toRadians(playback.cameraYawDeg.toDouble())
                val pitchRad = Math.toRadians(playback.cameraPitchDeg.coerceIn(4f, 88f).toDouble())
                val horiz = (cos(pitchRad) * baseDist).toFloat()
                val vert = (sin(pitchRad) * baseDist).toFloat()
                eye = Vec3(
                    x = focusCenter.x + sin(yawRad).toFloat() * horiz,
                    y = max(0.12f, focusCenter.y + vert),
                    z = focusCenter.z + cos(yawRad).toFloat() * horiz
                )
            }
        }

        Matrix.setLookAtM(
            viewMatrix, 0,
            eye.x, eye.y, eye.z,
            focusCenter.x, focusCenter.y, focusCenter.z,
            upX, upY, upZ
        )
        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)
        return baseDist
    }

    private fun buildStaticGroundGeometry() {
        val halfExtent = 120f
        val step = 4f
        val lines = ArrayList<Float>(1600)
        var v = -halfExtent
        while (v <= halfExtent + 0.001f) {
            lines.add(-halfExtent); lines.add(0f); lines.add(v)
            lines.add(halfExtent); lines.add(0f); lines.add(v)

            lines.add(v); lines.add(0f); lines.add(-halfExtent)
            lines.add(v); lines.add(0f); lines.add(halfExtent)
            v += step
        }
        val gridArr = lines.toFloatArray()
        gridFloatBuffer = allocateDirectFloats(gridArr.size).apply {
            put(gridArr)
            position(0)
        }
        gridVertexCount = gridArr.size / 3

        val axesArr = floatArrayOf(
            0f, 0.02f, 0f, 0f, 0.02f, -halfExtent, // North (-Z)
            0f, 0.02f, 0f, halfExtent, 0.02f, 0f   // East (+X)
        )
        axesFloatBuffer = allocateDirectFloats(axesArr.size).apply {
            put(axesArr)
            position(0)
        }
        axesVertexCount = axesArr.size / 3
    }

    /**
     * Builds a procedural 3D topographic surface mesh + hypsometric contour rings centered around
     * `(sectorCenterXKm, sectorCenterZKm)` so the 3D viewport has rich 3D terrain relief even when
     * offline or outside downloaded slippy map tiles.
     */
    private fun ensureProcedural3DTerrain(
        focusEastKm: Float,
        focusNorthKm: Float,
        reliefScale: Float,
        terrainCeilingKm: Float
    ) {
        val secX = (focusEastKm / 12f).roundToInt()
        val secZ = (focusNorthKm / 12f).roundToInt()
        if (secX == procTerrainSectorX &&
            secZ == procTerrainSectorZ &&
            abs(reliefScale - procTerrainReliefScale) < 0.02f &&
            abs(terrainCeilingKm - procTerrainCeilingKm) < 0.02f &&
            procTerrainBuffer != null
        ) {
            return
        }

        procTerrainSectorX = secX
        procTerrainSectorZ = secZ
        procTerrainReliefScale = reliefScale
        procTerrainCeilingKm = terrainCeilingKm

        val centerX = secX * 12f
        val centerZ = secZ * 12f
        val halfSpan = 80f
        val subdivs = 24

        val (posNormBuf, _) = Terrain3DEngine.buildSubdividedTileBuffers(
            westXKm = centerX - halfSpan,
            eastXKm = centerX + halfSpan,
            northZKm = centerZ - halfSpan,
            southZKm = centerZ + halfSpan,
            reliefScale = reliefScale,
            ceilingKm = terrainCeilingKm,
            subdivs = subdivs
        )
        procTerrainBuffer = posNormBuf
        procTerrainVertexCount = subdivs * subdivs * 6

        // Build 3D topographic ridge wireframe lines matching the 3D terrain height
        val contourLines = ArrayList<Float>(3200)
        val lineStep = 6.0f
        val sampleStep = 3.2f
        var zLine = centerZ - halfSpan
        while (zLine <= centerZ + halfSpan + 0.01f) {
            var xCur = centerX - halfSpan
            while (xCur < centerX + halfSpan - 0.01f) {
                val xNext = min(centerX + halfSpan, xCur + sampleStep)
                val y0 = Terrain3DEngine.sampleTerrainElevationKm(xCur, zLine, reliefScale, terrainCeilingKm) + 0.008f
                val y1 = Terrain3DEngine.sampleTerrainElevationKm(xNext, zLine, reliefScale, terrainCeilingKm) + 0.008f
                contourLines.add(xCur); contourLines.add(y0); contourLines.add(zLine)
                contourLines.add(xNext); contourLines.add(y1); contourLines.add(zLine)
                xCur = xNext
            }
            zLine += lineStep
        }
        var xLine = centerX - halfSpan
        while (xLine <= centerX + halfSpan + 0.01f) {
            var zCur = centerZ - halfSpan
            while (zCur < centerZ + halfSpan - 0.01f) {
                val zNext = min(centerZ + halfSpan, zCur + sampleStep)
                val y0 = Terrain3DEngine.sampleTerrainElevationKm(xLine, zCur, reliefScale, terrainCeilingKm) + 0.008f
                val y1 = Terrain3DEngine.sampleTerrainElevationKm(xLine, zNext, reliefScale, terrainCeilingKm) + 0.008f
                contourLines.add(xLine); contourLines.add(y0); contourLines.add(zCur)
                contourLines.add(xLine); contourLines.add(y1); contourLines.add(zNext)
                zCur = zNext
            }
            xLine += lineStep
        }

        val cArr = contourLines.toFloatArray()
        procContourBuffer = allocateDirectFloats(cArr.size).apply {
            put(cArr)
            position(0)
        }
        procContourVertexCount = cArr.size / 3
    }

    private fun syncAndDrawGroundTiles(
        vp: FloatArray,
        reliefScale: Float,
        terrainCeilingKm: Float
    ): Boolean {
        val specs = pendingGroundTileSpecs
        val desiredKeys = HashSet<String>(specs.size)
        for (s in specs) desiredKeys.add(s.key)

        val it = uploadedGroundTiles.entries.iterator()
        while (it.hasNext()) {
            val entry = it.next()
            if (entry.key !in desiredKeys) {
                GLES20.glDeleteTextures(1, intArrayOf(entry.value.textureId), 0)
                it.remove()
            }
        }

        for (spec in specs) {
            val existing = uploadedGroundTiles[spec.key]
            if (existing != null) {
                if (abs(existing.builtReliefScale - reliefScale) > 0.02f ||
                    abs(existing.builtCeilingKm - terrainCeilingKm) > 0.02f
                ) {
                    val (posNormBuf, uvBuf) = Terrain3DEngine.buildSubdividedTileBuffers(
                        westXKm = spec.westXKm,
                        eastXKm = spec.eastXKm,
                        northZKm = spec.northZKm,
                        southZKm = spec.southZKm,
                        reliefScale = reliefScale,
                        ceilingKm = terrainCeilingKm,
                        subdivs = Terrain3DEngine.TILE_SUBDIVISIONS
                    )
                    existing.posNormBuffer = posNormBuf
                    existing.uvBuffer = uvBuf
                    existing.builtReliefScale = reliefScale
                    existing.builtCeilingKm = terrainCeilingKm
                }
                continue
            }
            if (spec.bitmap.isRecycled) continue

            val texIds = IntArray(1)
            GLES20.glGenTextures(1, texIds, 0)
            val texId = texIds[0]
            if (texId == 0) continue

            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
            GLES20.glTexParameteri(
                GLES20.GL_TEXTURE_2D,
                GLES20.GL_TEXTURE_MIN_FILTER,
                GLES20.GL_LINEAR_MIPMAP_LINEAR
            )
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, spec.bitmap, 0)
            GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)

            val subdivs = Terrain3DEngine.TILE_SUBDIVISIONS
            val (posNormBuf, uvBuf) = Terrain3DEngine.buildSubdividedTileBuffers(
                westXKm = spec.westXKm,
                eastXKm = spec.eastXKm,
                northZKm = spec.northZKm,
                southZKm = spec.southZKm,
                reliefScale = reliefScale,
                ceilingKm = terrainCeilingKm,
                subdivs = subdivs
            )

            uploadedGroundTiles[spec.key] = UploadedGroundTile(
                key = spec.key,
                textureId = texId,
                westXKm = spec.westXKm,
                eastXKm = spec.eastXKm,
                northZKm = spec.northZKm,
                southZKm = spec.southZKm,
                builtReliefScale = reliefScale,
                builtCeilingKm = terrainCeilingKm,
                posNormBuffer = posNormBuf,
                uvBuffer = uvBuf,
                vertexCount = subdivs * subdivs * 6
            )
        }

        if (uploadedGroundTiles.isEmpty()) return false

        GLES20.glUseProgram(texProgram)
        GLES20.glUniformMatrix4fv(texMvpHandle, 1, false, vp, 0)
        GLES20.glUniform1f(texAlphaHandle, 0.96f)
        GLES20.glUniform3f(texLightDirHandle, 0.42f, 0.78f, 0.46f)
        GLES20.glUniform1f(texReliefActiveHandle, if (reliefScale > 0.01f) 1.0f else 0.0f)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glUniform1i(texSamplerHandle, 0)

        GLES20.glEnableVertexAttribArray(texPosHandle)
        GLES20.glEnableVertexAttribArray(texNormHandle)
        GLES20.glEnableVertexAttribArray(texCoordHandle)

        // Sort tiles coarsely-to-finely by spanKm and apply polygon offset so higher-zoom tiles
        // sit cleanly on top of broader background tiles on the 3D terrain mesh without Z-fighting.
        val sortedTiles = uploadedGroundTiles.values.sortedByDescending { it.spanKm }
        GLES20.glEnable(GLES20.GL_POLYGON_OFFSET_FILL)

        var tierOrder = 0
        var prevSpan = -1f
        for (tile in sortedTiles) {
            if (prevSpan < 0f || abs(tile.spanKm - prevSpan) > 0.25f) {
                tierOrder++
                prevSpan = tile.spanKm
            }
            GLES20.glPolygonOffset(-0.6f * tierOrder, -1.5f * tierOrder)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tile.textureId)

            tile.posNormBuffer.position(0)
            GLES20.glVertexAttribPointer(texPosHandle, 3, GLES20.GL_FLOAT, false, 6 * 4, tile.posNormBuffer)
            tile.posNormBuffer.position(3)
            GLES20.glVertexAttribPointer(texNormHandle, 3, GLES20.GL_FLOAT, false, 6 * 4, tile.posNormBuffer)

            tile.uvBuffer.position(0)
            GLES20.glVertexAttribPointer(texCoordHandle, 2, GLES20.GL_FLOAT, false, 0, tile.uvBuffer)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, tile.vertexCount)
        }

        GLES20.glDisable(GLES20.GL_POLYGON_OFFSET_FILL)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        GLES20.glDisableVertexAttribArray(texPosHandle)
        GLES20.glDisableVertexAttribArray(texNormHandle)
        GLES20.glDisableVertexAttribArray(texCoordHandle)
        return true
    }

    private fun drawGroundGridAndTerrain(
        vp: FloatArray,
        hasMapTiles: Boolean,
        focusEastKm: Float,
        focusNorthKm: Float,
        reliefScale: Float,
        terrainCeilingKm: Float
    ) {
        ensureProcedural3DTerrain(
            focusEastKm = focusEastKm,
            focusNorthKm = focusNorthKm,
            reliefScale = reliefScale,
            terrainCeilingKm = terrainCeilingKm
        )

        // When no slippy map tiles are loaded (e.g. offline), render the lit 3D procedural topographic terrain mesh
        if (!hasMapTiles) {
            procTerrainBuffer?.let { buf ->
                Matrix.setIdentityM(modelMatrix, 0)
                GLES20.glUseProgram(litProgram)
                GLES20.glUniformMatrix4fv(litMvpHandle, 1, false, vp, 0)
                GLES20.glUniformMatrix4fv(litModelHandle, 1, false, modelMatrix, 0)
                GLES20.glUniform3f(litLightDirHandle, 0.42f, 0.80f, 0.42f)
                GLES20.glUniform1f(litSpecPowerHandle, 6.0f)
                GLES20.glUniform4f(litColorHandle, 0.055f, 0.125f, 0.195f, 0.88f)

                buf.position(0)
                GLES20.glEnableVertexAttribArray(litPosHandle)
                GLES20.glVertexAttribPointer(litPosHandle, 3, GLES20.GL_FLOAT, false, 6 * 4, buf)
                buf.position(3)
                GLES20.glEnableVertexAttribArray(litNormHandle)
                GLES20.glVertexAttribPointer(litNormHandle, 3, GLES20.GL_FLOAT, false, 6 * 4, buf)

                GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, procTerrainVertexCount)
                GLES20.glDisableVertexAttribArray(litPosHandle)
                GLES20.glDisableVertexAttribArray(litNormHandle)
            }
        }

        GLES20.glUseProgram(lineProgram)
        GLES20.glUniformMatrix4fv(lineMvpHandle, 1, false, vp, 0)
        GLES20.glEnableVertexAttribArray(linePosHandle)

        // Draw 3D topographic contour wireframe over the terrain
        if (!hasMapTiles || reliefScale > 0.01f) {
            procContourBuffer?.let { buf ->
                buf.position(0)
                GLES20.glLineWidth(1.0f)
                val alpha = if (hasMapTiles) 0.16f else 0.42f
                GLES20.glUniform4f(lineColorHandle, 0.10f, 0.56f, 0.68f, alpha)
                GLES20.glVertexAttribPointer(linePosHandle, 3, GLES20.GL_FLOAT, false, 0, buf)
                GLES20.glDrawArrays(GLES20.GL_LINES, 0, procContourVertexCount)
            }
        }

        // Sea-level tactical reference grid
        gridFloatBuffer?.let { buf ->
            buf.position(0)
            GLES20.glLineWidth(1.0f)
            val gridAlpha = if (hasMapTiles) 0.18f else 0.48f
            GLES20.glUniform4f(lineColorHandle, 0.08f, 0.24f, 0.38f, gridAlpha)
            GLES20.glVertexAttribPointer(linePosHandle, 3, GLES20.GL_FLOAT, false, 0, buf)
            GLES20.glDrawArrays(GLES20.GL_LINES, 0, gridVertexCount)
        }

        axesFloatBuffer?.let { buf ->
            buf.position(0)
            GLES20.glLineWidth(2.0f)
            GLES20.glUniform4f(lineColorHandle, 0.0f, 0.85f, 1.0f, 0.68f)
            GLES20.glVertexAttribPointer(linePosHandle, 3, GLES20.GL_FLOAT, false, 0, buf)
            GLES20.glDrawArrays(GLES20.GL_LINES, 0, axesVertexCount)
        }

        GLES20.glDisableVertexAttribArray(linePosHandle)
    }

    private fun drawAircraftTrajectoryAndDropLines(
        recordingId: String,
        track: AircraftTrack,
        currentPos: Vec3?,
        refLat: Double,
        refLon: Double,
        minRecordedAltMeters: Double,
        playback: PlaybackUiState,
        isSelected: Boolean,
        terrainCeilingKm: Float
    ) {
        val samples = track.samples
        if (samples.isEmpty()) return

        val trackActiveNow = currentPos != null
        val color = track.colorRole.color
        val r = color.red
        val g = color.green
        val b = color.blue

        GLES20.glUseProgram(lineProgram)
        GLES20.glUniformMatrix4fv(lineMvpHandle, 1, false, vpMatrix, 0)
        GLES20.glEnableVertexAttribArray(linePosHandle)

        val maxRenderSamples = 1600
        val step = max(1, samples.size / maxRenderSamples)

        if (isSelected) {
            if (cachedTrailFlightId != recordingId ||
                cachedTrailTrackId != track.id ||
                cachedTrailCalMode != playback.groundCalibrationMode ||
                abs(cachedTrailReliefScale - playback.terrainReliefScale) > 0.01f
            ) {
                val count = (samples.size + step - 1) / step
                cachedFullTrackVertices = FloatArray(count * 3)
                cachedSampleTimestamps = DoubleArray(count)
                var outIdx = 0
                var i = 0
                while (i < samples.size && outIdx < count) {
                    val s = samples[i]
                    val p = acmiSampleToWorldEnu(
                        sample = s,
                        refLat = refLat,
                        refLon = refLon,
                        minRecordedAltMeters = minRecordedAltMeters,
                        playback = playback,
                        terrainCeilingKm = terrainCeilingKm
                    )
                    cachedFullTrackVertices[outIdx * 3] = p.x
                    cachedFullTrackVertices[outIdx * 3 + 1] = p.y
                    cachedFullTrackVertices[outIdx * 3 + 2] = p.z
                    cachedSampleTimestamps[outIdx] = s.timestampSeconds
                    outIdx++
                    i += step
                }
                cachedTrailFlightId = recordingId
                cachedTrailTrackId = track.id
                cachedTrailCalMode = playback.groundCalibrationMode
                cachedTrailReliefScale = playback.terrainReliefScale
            }
        }

        val currentSec = playback.currentTimeSeconds

        // Past Trail History (up to track removal timestamp)
        if (playback.showTrailHistory && currentSec >= track.createdAtSeconds) {
            val effectivePastTime = track.removedAtSeconds?.let { min(currentSec, it) } ?: currentSec
            var pastPoints = 0
            val neededFloats = (samples.size / step + 4) * 3
            ensureDynamicBufferCapacity(neededFloats)
            dynamicFloatBuffer.clear()

            var i = 0
            while (i < samples.size) {
                val s = samples[i]
                if (s.timestampSeconds > effectivePastTime) break
                val p = acmiSampleToWorldEnu(
                    sample = s,
                    refLat = refLat,
                    refLon = refLon,
                    minRecordedAltMeters = minRecordedAltMeters,
                    playback = playback,
                    terrainCeilingKm = terrainCeilingKm
                )
                dynamicFloatBuffer.put(p.x)
                dynamicFloatBuffer.put(p.y)
                dynamicFloatBuffer.put(p.z)
                pastPoints++
                i += step
            }
            if (currentPos != null) {
                dynamicFloatBuffer.put(currentPos.x)
                dynamicFloatBuffer.put(currentPos.y)
                dynamicFloatBuffer.put(currentPos.z)
                pastPoints++
            }
            dynamicFloatBuffer.position(0)

            if (pastPoints >= 2) {
                GLES20.glLineWidth(if (isSelected) 3.5f else 2.2f)
                val baseAlpha = if (trackActiveNow) {
                    if (isSelected) 0.95f else 0.68f
                } else {
                    0.35f
                }
                GLES20.glUniform4f(lineColorHandle, r, g, b, baseAlpha)
                GLES20.glVertexAttribPointer(linePosHandle, 3, GLES20.GL_FLOAT, false, 0, dynamicFloatBuffer)
                GLES20.glDrawArrays(GLES20.GL_LINE_STRIP, 0, pastPoints)
            }
        }

        // Future Path (only while aircraft is still active)
        if (playback.showFuturePath && trackActiveNow) {
            var futurePoints = 0
            ensureDynamicBufferCapacity((samples.size / step + 4) * 3)
            dynamicFloatBuffer.clear()

            if (currentPos != null) {
                dynamicFloatBuffer.put(currentPos.x)
                dynamicFloatBuffer.put(currentPos.y)
                dynamicFloatBuffer.put(currentPos.z)
                futurePoints++
            }

            val removedLimit = track.removedAtSeconds ?: Double.MAX_VALUE
            var i = 0
            while (i < samples.size) {
                val s = samples[i]
                if (s.timestampSeconds > currentSec && s.timestampSeconds <= removedLimit) {
                    val p = acmiSampleToWorldEnu(
                        sample = s,
                        refLat = refLat,
                        refLon = refLon,
                        minRecordedAltMeters = minRecordedAltMeters,
                        playback = playback,
                        terrainCeilingKm = terrainCeilingKm
                    )
                    dynamicFloatBuffer.put(p.x)
                    dynamicFloatBuffer.put(p.y)
                    dynamicFloatBuffer.put(p.z)
                    futurePoints++
                }
                i += step
            }
            dynamicFloatBuffer.position(0)

            if (futurePoints >= 2) {
                GLES20.glLineWidth(1.5f)
                GLES20.glUniform4f(lineColorHandle, r, g, b, if (isSelected) 0.34f else 0.16f)
                GLES20.glVertexAttribPointer(linePosHandle, 3, GLES20.GL_FLOAT, false, 0, dynamicFloatBuffer)
                GLES20.glDrawArrays(GLES20.GL_LINE_STRIP, 0, futurePoints)
            }
        }

        // Altitude Drop Stalks (only drawn when airborne above the 3D terrain surface!)
        if (playback.showDropLines && currentPos != null) {
            val dropInterval = max(1, samples.size / 18)
            ensureDynamicBufferCapacity(160 * 3)
            dynamicFloatBuffer.clear()
            var lineVerts = 0

            var i = 0
            while (i < samples.size) {
                val s = samples[i]
                if (s.timestampSeconds <= currentSec) {
                    val p = acmiSampleToWorldEnu(
                        sample = s,
                        refLat = refLat,
                        refLon = refLon,
                        minRecordedAltMeters = minRecordedAltMeters,
                        playback = playback,
                        terrainCeilingKm = terrainCeilingKm
                    )
                    val groundY = Terrain3DEngine.sampleTerrainElevationKm(
                        eastKm = p.x,
                        northKm = p.z,
                        reliefScale = playback.terrainReliefScale,
                        ceilingKm = terrainCeilingKm
                    )
                    if (p.y > groundY + 0.03f) {
                        dynamicFloatBuffer.put(p.x); dynamicFloatBuffer.put(p.y); dynamicFloatBuffer.put(p.z)
                        dynamicFloatBuffer.put(p.x); dynamicFloatBuffer.put(groundY); dynamicFloatBuffer.put(p.z)
                        lineVerts += 2
                    }
                }
                i += dropInterval
            }

            val currentGroundY = Terrain3DEngine.sampleTerrainElevationKm(
                eastKm = currentPos.x,
                northKm = currentPos.z,
                reliefScale = playback.terrainReliefScale,
                ceilingKm = terrainCeilingKm
            )
            if (currentPos.y > currentGroundY + 0.03f) {
                dynamicFloatBuffer.put(currentPos.x); dynamicFloatBuffer.put(currentPos.y); dynamicFloatBuffer.put(currentPos.z)
                dynamicFloatBuffer.put(currentPos.x); dynamicFloatBuffer.put(currentGroundY); dynamicFloatBuffer.put(currentPos.z)
                lineVerts += 2
            }

            // Ground shadow target cross on the 3D terrain surface
            val cross = 0.24f
            dynamicFloatBuffer.put(currentPos.x - cross); dynamicFloatBuffer.put(currentGroundY + 0.012f); dynamicFloatBuffer.put(currentPos.z)
            dynamicFloatBuffer.put(currentPos.x + cross); dynamicFloatBuffer.put(currentGroundY + 0.012f); dynamicFloatBuffer.put(currentPos.z)
            dynamicFloatBuffer.put(currentPos.x); dynamicFloatBuffer.put(currentGroundY + 0.012f); dynamicFloatBuffer.put(currentPos.z - cross)
            dynamicFloatBuffer.put(currentPos.x); dynamicFloatBuffer.put(currentGroundY + 0.012f); dynamicFloatBuffer.put(currentPos.z + cross)
            lineVerts += 4

            dynamicFloatBuffer.position(0)
            GLES20.glLineWidth(1.2f)
            GLES20.glUniform4f(lineColorHandle, r, g, b, if (isSelected) 0.45f else 0.24f)
            GLES20.glVertexAttribPointer(linePosHandle, 3, GLES20.GL_FLOAT, false, 0, dynamicFloatBuffer)
            GLES20.glDrawArrays(GLES20.GL_LINES, 0, lineVerts)
        }

        GLES20.glDisableVertexAttribArray(linePosHandle)
    }

    /**
     * Renders dual 3D wingtip vortex contrail ribbons trailing behind the aircraft over the last ~18 seconds
     * of flight, rotated by historical roll and heading so high-G turns leave realistic 3D banked ribbons.
     */
    private fun drawWingtipVortexContrails(
        track: AircraftTrack,
        currentTimeSeconds: Double,
        refLat: Double,
        refLon: Double,
        minRecordedAltMeters: Double,
        playback: PlaybackUiState,
        terrainCeilingKm: Float,
        camDistKm: Float,
        aircraftScaleMultiplier: Float,
        isSelected: Boolean
    ) {
        val mesh = AircraftMesh.getMesh(track.shape)
        val scale = (camDistKm * 0.055f).coerceIn(0.14f, 0.85f) *
            (if (isSelected) 1.18f else 0.96f) *
            aircraftScaleMultiplier.coerceIn(0.5f, 4.0f)
        val wingHalfSpanKm = mesh.wingtipSpanHalf * scale

        val windowSeconds = 18.0
        val startSec = max(track.createdAtSeconds, currentTimeSeconds - windowSeconds)
        if (currentTimeSeconds <= startSec + 0.2) return

        val steps = 18
        ensureDynamicBufferCapacity((steps + 2) * 6)

        GLES20.glUseProgram(lineProgram)
        GLES20.glUniformMatrix4fv(lineMvpHandle, 1, false, vpMatrix, 0)
        GLES20.glEnableVertexAttribArray(linePosHandle)
        GLES20.glLineWidth(if (isSelected) 1.8f else 1.2f)
        GLES20.glUniform4f(lineColorHandle, 0.86f, 0.95f, 1.0f, if (isSelected) 0.52f else 0.30f)

        for (wingSide in intArrayOf(-1, 1)) {
            dynamicFloatBuffer.clear()
            var count = 0
            for (k in 0..steps) {
                val tSec = startSec + (currentTimeSeconds - startSec) * (k.toDouble() / steps.toDouble())
                val s = TelemetryInterpolator.sampleAt(track, tSec) ?: continue
                val p = acmiSampleToWorldEnu(
                    sample = s,
                    refLat = refLat,
                    refLon = refLon,
                    minRecordedAltMeters = minRecordedAltMeters,
                    playback = playback,
                    terrainCeilingKm = terrainCeilingKm
                )
                val hdgRad = Math.toRadians(s.recordedHeadingDeg ?: s.calculatedTrackDeg ?: s.headingDeg)
                val rollRad = Math.toRadians(s.rollDeg)

                // Right vector in world ENU (+X East, +Y Up, -Z North)
                val rightHorizX = cos(hdgRad).toFloat()
                val rightHorizZ = sin(hdgRad).toFloat()
                val cosR = cos(rollRad).toFloat()
                val sinR = sin(rollRad).toFloat()

                val offsetX = rightHorizX * cosR * wingHalfSpanKm * wingSide
                val offsetY = -sinR * wingHalfSpanKm * wingSide
                val offsetZ = rightHorizZ * cosR * wingHalfSpanKm * wingSide

                dynamicFloatBuffer.put(p.x + offsetX)
                dynamicFloatBuffer.put(p.y + offsetY)
                dynamicFloatBuffer.put(p.z + offsetZ)
                count++
            }
            dynamicFloatBuffer.position(0)
            if (count >= 2) {
                GLES20.glVertexAttribPointer(linePosHandle, 3, GLES20.GL_FLOAT, false, 0, dynamicFloatBuffer)
                GLES20.glDrawArrays(GLES20.GL_LINE_STRIP, 0, count)
            }
        }

        GLES20.glDisableVertexAttribArray(linePosHandle)
    }

    private fun drawGpxTrack3D(
        gpx: GpxRecording,
        track: GpxTrack,
        trackIndex: Int,
        currentPoint: GpxTrackPoint?,
        currentPos: Vec3?,
        refLat: Double,
        refLon: Double,
        playback: PlaybackUiState,
        camDistKm: Float,
        terrainCeilingKm: Float,
        hudLabels: MutableList<ProjectedHudLabel>
    ) {
        val points = track.points
        if (points.isEmpty()) return

        if (cachedGpxId != gpx.id ||
            cachedGpxTrackIdx != trackIndex ||
            cachedGpxRefLat != refLat ||
            cachedGpxRefLon != refLon ||
            cachedGpxCalMode != playback.groundCalibrationMode ||
            abs(cachedGpxReliefScale - playback.terrainReliefScale) > 0.01f
        ) {
            val maxRenderPts = 1800
            val step = max(1, points.size / maxRenderPts)
            val count = (points.size + step - 1) / step
            cachedGpxVertices = FloatArray(count * 3)
            cachedGpxTimestampsSec = DoubleArray(count)
            cachedGpxEpochMs = LongArray(count)

            var outIdx = 0
            var i = 0
            while (i < points.size && outIdx < count) {
                val pt = points[i]
                val p = gpxPointToWorldEnu(
                    points = points,
                    index = i,
                    point = pt,
                    refLat = refLat,
                    refLon = refLon,
                    playback = playback,
                    terrainCeilingKm = terrainCeilingKm
                )
                cachedGpxVertices[outIdx * 3] = p.x
                cachedGpxVertices[outIdx * 3 + 1] = p.y
                cachedGpxVertices[outIdx * 3 + 2] = p.z
                cachedGpxTimestampsSec[outIdx] = pt.relativeSeconds
                cachedGpxEpochMs[outIdx] = pt.epochMillis ?: -1L
                outIdx++
                i += step
            }
            cachedGpxId = gpx.id
            cachedGpxTrackIdx = trackIndex
            cachedGpxRefLat = refLat
            cachedGpxRefLon = refLon
            cachedGpxCalMode = playback.groundCalibrationMode
            cachedGpxReliefScale = playback.terrainReliefScale
        }

        val count = cachedGpxTimestampsSec.size
        if (count == 0) return

        val isRoute = track.kind == GpxTrackKind.ROUTE
        val r = if (isRoute) 0.0f else 0.0f
        val g = if (isRoute) 0.84f else 0.92f
        val b = if (isRoute) 1.0f else 0.52f

        GLES20.glUseProgram(lineProgram)
        GLES20.glUniformMatrix4fv(lineMvpHandle, 1, false, vpMatrix, 0)
        GLES20.glEnableVertexAttribArray(linePosHandle)

        val currentRelSec = currentPoint?.relativeSeconds ?: playback.currentTimeSeconds

        if (playback.showTrailHistory) {
            ensureDynamicBufferCapacity((count + 4) * 3)
            dynamicFloatBuffer.clear()
            var pastCount = 0
            for (idx in 0 until count) {
                if (cachedGpxTimestampsSec[idx] > currentRelSec + 1e-4) break
                dynamicFloatBuffer.put(cachedGpxVertices[idx * 3])
                dynamicFloatBuffer.put(cachedGpxVertices[idx * 3 + 1])
                dynamicFloatBuffer.put(cachedGpxVertices[idx * 3 + 2])
                pastCount++
            }
            if (currentPos != null) {
                dynamicFloatBuffer.put(currentPos.x)
                dynamicFloatBuffer.put(currentPos.y)
                dynamicFloatBuffer.put(currentPos.z)
                pastCount++
            }
            dynamicFloatBuffer.position(0)
            if (pastCount >= 2) {
                GLES20.glLineWidth(3.6f)
                GLES20.glUniform4f(lineColorHandle, r, g, b, 0.94f)
                GLES20.glVertexAttribPointer(linePosHandle, 3, GLES20.GL_FLOAT, false, 0, dynamicFloatBuffer)
                GLES20.glDrawArrays(GLES20.GL_LINE_STRIP, 0, pastCount)
            }
        }

        if (playback.showFuturePath) {
            ensureDynamicBufferCapacity((count + 4) * 3)
            dynamicFloatBuffer.clear()
            var futureCount = 0
            if (currentPos != null) {
                dynamicFloatBuffer.put(currentPos.x)
                dynamicFloatBuffer.put(currentPos.y)
                dynamicFloatBuffer.put(currentPos.z)
                futureCount++
            }
            for (idx in 0 until count) {
                if (cachedGpxTimestampsSec[idx] >= currentRelSec) {
                    dynamicFloatBuffer.put(cachedGpxVertices[idx * 3])
                    dynamicFloatBuffer.put(cachedGpxVertices[idx * 3 + 1])
                    dynamicFloatBuffer.put(cachedGpxVertices[idx * 3 + 2])
                    futureCount++
                }
            }
            dynamicFloatBuffer.position(0)
            if (futureCount >= 2) {
                GLES20.glLineWidth(1.8f)
                GLES20.glUniform4f(lineColorHandle, r, g, b, 0.36f)
                GLES20.glVertexAttribPointer(linePosHandle, 3, GLES20.GL_FLOAT, false, 0, dynamicFloatBuffer)
                GLES20.glDrawArrays(GLES20.GL_LINE_STRIP, 0, futureCount)
            }
        }

        if (playback.showDropLines && currentPos != null) {
            val dropInterval = max(1, count / 16)
            ensureDynamicBufferCapacity(96 * 3)
            dynamicFloatBuffer.clear()
            var lineVerts = 0
            var idx = 0
            while (idx < count) {
                if (cachedGpxTimestampsSec[idx] <= currentRelSec) {
                    val x = cachedGpxVertices[idx * 3]
                    val y = cachedGpxVertices[idx * 3 + 1]
                    val z = cachedGpxVertices[idx * 3 + 2]
                    val groundY = Terrain3DEngine.sampleTerrainElevationKm(
                        eastKm = x,
                        northKm = z,
                        reliefScale = playback.terrainReliefScale,
                        ceilingKm = terrainCeilingKm
                    )
                    if (y > groundY + 0.03f) {
                        dynamicFloatBuffer.put(x); dynamicFloatBuffer.put(y); dynamicFloatBuffer.put(z)
                        dynamicFloatBuffer.put(x); dynamicFloatBuffer.put(groundY); dynamicFloatBuffer.put(z)
                        lineVerts += 2
                    }
                }
                idx += dropInterval
            }
            val curGroundY = Terrain3DEngine.sampleTerrainElevationKm(
                eastKm = currentPos.x,
                northKm = currentPos.z,
                reliefScale = playback.terrainReliefScale,
                ceilingKm = terrainCeilingKm
            )
            if (currentPos.y > curGroundY + 0.03f) {
                dynamicFloatBuffer.put(currentPos.x); dynamicFloatBuffer.put(currentPos.y); dynamicFloatBuffer.put(currentPos.z)
                dynamicFloatBuffer.put(currentPos.x); dynamicFloatBuffer.put(curGroundY); dynamicFloatBuffer.put(currentPos.z)
                lineVerts += 2
            }
            if (lineVerts >= 2) {
                dynamicFloatBuffer.position(0)
                GLES20.glLineWidth(1.1f)
                GLES20.glUniform4f(lineColorHandle, r, g, b, 0.35f)
                GLES20.glVertexAttribPointer(linePosHandle, 3, GLES20.GL_FLOAT, false, 0, dynamicFloatBuffer)
                GLES20.glDrawArrays(GLES20.GL_LINES, 0, lineVerts)
            }
        }

        GLES20.glDisableVertexAttribArray(linePosHandle)

        if (currentPoint != null && currentPos != null) {
            drawGpxCursorMesh(
                track = track,
                point = currentPoint,
                pos = currentPos,
                camDistKm = camDistKm,
                playback = playback,
                terrainCeilingKm = terrainCeilingKm,
                r = r,
                g = g,
                b = b
            )

            if (playback.showHudLabels) {
                projectToScreen(currentPos, vpMatrix)?.let { screenOffset ->
                    val eleStr = currentPoint.elevationMeters?.let { "${it.roundToInt()}m" } ?: "2D"
                    val spdStr = currentPoint.calculatedGroundSpeedKnots?.let { "${it.roundToInt()}KT GS" } ?: "GPX"
                    hudLabels.add(
                        ProjectedHudLabel(
                            id = "gpx_${gpx.id}_$trackIndex",
                            title = track.name,
                            subtitle = "$eleStr  $spdStr",
                            screenPos = screenOffset,
                            color = Color(r, g, b, 1f),
                            isSelected = activeRecording == null
                        )
                    )
                }
            }
        }
    }

    private fun drawGpxWaypoints3D(
        waypoints: List<GpxWaypoint>,
        refLat: Double,
        refLon: Double,
        camDistKm: Float,
        playback: PlaybackUiState,
        terrainCeilingKm: Float,
        hudLabels: MutableList<ProjectedHudLabel>
    ) {
        if (waypoints.isEmpty()) return
        val maxWpts = min(waypoints.size, 40)

        GLES20.glUseProgram(lineProgram)
        GLES20.glUniformMatrix4fv(lineMvpHandle, 1, false, vpMatrix, 0)
        GLES20.glEnableVertexAttribArray(linePosHandle)

        ensureDynamicBufferCapacity(maxWpts * 18)
        dynamicFloatBuffer.clear()
        var lineVerts = 0

        val diamondHalf = (camDistKm * 0.022f).coerceIn(0.05f, 0.35f)
        for (i in 0 until maxWpts) {
            val wpt = waypoints[i]
            val p = Projection3D.geoToEnuKm(
                lat = wpt.latitude,
                lon = wpt.longitude,
                altMeters = 0.0,
                refLat = refLat,
                refLon = refLon
            )
            val groundY = Terrain3DEngine.sampleTerrainElevationKm(
                eastKm = p.x,
                northKm = p.z,
                reliefScale = playback.terrainReliefScale,
                ceilingKm = terrainCeilingKm
            )
            val pinTopY = groundY + 0.14f
            // Vertical pin stalk
            dynamicFloatBuffer.put(p.x); dynamicFloatBuffer.put(groundY); dynamicFloatBuffer.put(p.z)
            dynamicFloatBuffer.put(p.x); dynamicFloatBuffer.put(pinTopY); dynamicFloatBuffer.put(p.z)
            // Crossbar
            dynamicFloatBuffer.put(p.x - diamondHalf); dynamicFloatBuffer.put(pinTopY); dynamicFloatBuffer.put(p.z)
            dynamicFloatBuffer.put(p.x + diamondHalf); dynamicFloatBuffer.put(pinTopY); dynamicFloatBuffer.put(p.z)
            dynamicFloatBuffer.put(p.x); dynamicFloatBuffer.put(pinTopY); dynamicFloatBuffer.put(p.z - diamondHalf)
            dynamicFloatBuffer.put(p.x); dynamicFloatBuffer.put(pinTopY); dynamicFloatBuffer.put(p.z + diamondHalf)
            lineVerts += 6

            if (playback.showHudLabels && i < 12) {
                val pinPos = Vec3(p.x, pinTopY, p.z)
                projectToScreen(pinPos, vpMatrix)?.let { screenOffset ->
                    hudLabels.add(
                        ProjectedHudLabel(
                            id = "gpx_wpt_$i",
                            title = "WPT: ${wpt.name}",
                            subtitle = wpt.elevationMeters?.let { "${it.roundToInt()}m" } ?: "Pin",
                            screenPos = screenOffset,
                            color = Color(1.0f, 0.78f, 0.18f, 1f),
                            isSelected = false
                        )
                    )
                }
            }
        }
        dynamicFloatBuffer.position(0)
        GLES20.glLineWidth(2.0f)
        GLES20.glUniform4f(lineColorHandle, 1.0f, 0.78f, 0.18f, 0.85f)
        GLES20.glVertexAttribPointer(linePosHandle, 3, GLES20.GL_FLOAT, false, 0, dynamicFloatBuffer)
        GLES20.glDrawArrays(GLES20.GL_LINES, 0, lineVerts)
        GLES20.glDisableVertexAttribArray(linePosHandle)
    }

    /**
     * Renders the customizable 3D Aircraft Model (`track.shape`) for GPX tracks with full
     * metallic airframe, specular glass canopy, 3D afterburner exhaust plume / helicopter rotor blades,
     * wingtip navigation strobe lights, 3D projected ground shadow, and `playback.aircraftScaleMultiplier`.
     */
    private fun drawGpxCursorMesh(
        track: GpxTrack,
        point: GpxTrackPoint,
        pos: Vec3,
        camDistKm: Float,
        playback: PlaybackUiState,
        terrainCeilingKm: Float,
        r: Float,
        g: Float,
        b: Float
    ) {
        val mesh = AircraftMesh.getMesh(track.shape)
        val scale = (camDistKm * 0.052f).coerceIn(0.14f, 0.85f) *
            playback.aircraftScaleMultiplier.coerceIn(0.5f, 4.0f)
        val yawDeg = 180f - (point.calculatedTrackDeg ?: 0.0).toFloat()

        val groundY = Terrain3DEngine.sampleTerrainElevationKm(
            eastKm = pos.x,
            northKm = pos.z,
            reliefScale = playback.terrainReliefScale,
            ceilingKm = terrainCeilingKm
        )

        // 1. Projected 3D Ground Shadow on the terrain surface
        if (pos.y > groundY + 0.02f) {
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, pos.x, groundY + 0.012f, pos.z)
            Matrix.setIdentityM(rotMatrix, 0)
            Matrix.rotateM(rotMatrix, 0, yawDeg, 0f, 1f, 0f)
            Matrix.multiplyMM(tempMatrix, 0, modelMatrix, 0, rotMatrix, 0)
            Matrix.setIdentityM(scaleMatrix, 0)
            val shadowScale = scale * 0.92f
            Matrix.scaleM(scaleMatrix, 0, shadowScale, 0.01f, shadowScale)
            Matrix.multiplyMM(modelMatrix, 0, tempMatrix, 0, scaleMatrix, 0)
            Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)

            GLES20.glUseProgram(litProgram)
            GLES20.glUniformMatrix4fv(litMvpHandle, 1, false, mvpMatrix, 0)
            GLES20.glUniformMatrix4fv(litModelHandle, 1, false, rotMatrix, 0)
            GLES20.glUniform3f(litLightDirHandle, 0f, 1f, 0f)
            GLES20.glUniform1f(litSpecPowerHandle, 1.0f)

            val bodyBuf = mesh.bodyFloatBuffer
            bodyBuf.position(0)
            GLES20.glEnableVertexAttribArray(litPosHandle)
            GLES20.glVertexAttribPointer(litPosHandle, 3, GLES20.GL_FLOAT, false, AircraftMesh.STRIDE_BYTES, bodyBuf)
            bodyBuf.position(3)
            GLES20.glEnableVertexAttribArray(litNormHandle)
            GLES20.glVertexAttribPointer(litNormHandle, 3, GLES20.GL_FLOAT, false, AircraftMesh.STRIDE_BYTES, bodyBuf)

            GLES20.glUniform4f(litColorHandle, 0.01f, 0.02f, 0.04f, 0.45f)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, mesh.bodyVertexCount)
            GLES20.glDisableVertexAttribArray(litPosHandle)
            GLES20.glDisableVertexAttribArray(litNormHandle)
        }

        // 2. 3D Aircraft Model Transform
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, pos.x, pos.y, pos.z)

        Matrix.setIdentityM(rotMatrix, 0)
        Matrix.rotateM(rotMatrix, 0, yawDeg, 0f, 1f, 0f)

        Matrix.multiplyMM(tempMatrix, 0, modelMatrix, 0, rotMatrix, 0)
        Matrix.setIdentityM(scaleMatrix, 0)
        Matrix.scaleM(scaleMatrix, 0, scale, scale, scale)
        Matrix.multiplyMM(modelMatrix, 0, tempMatrix, 0, scaleMatrix, 0)
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)

        GLES20.glUseProgram(litProgram)
        GLES20.glUniformMatrix4fv(litMvpHandle, 1, false, mvpMatrix, 0)
        GLES20.glUniformMatrix4fv(litModelHandle, 1, false, rotMatrix, 0)
        GLES20.glUniform3f(litLightDirHandle, 0.38f, 0.82f, 0.42f)
        GLES20.glUniform1f(litSpecPowerHandle, 32.0f)

        val bodyBuf = mesh.bodyFloatBuffer
        bodyBuf.position(0)
        GLES20.glEnableVertexAttribArray(litPosHandle)
        GLES20.glVertexAttribPointer(litPosHandle, 3, GLES20.GL_FLOAT, false, AircraftMesh.STRIDE_BYTES, bodyBuf)
        bodyBuf.position(3)
        GLES20.glEnableVertexAttribArray(litNormHandle)
        GLES20.glVertexAttribPointer(litNormHandle, 3, GLES20.GL_FLOAT, false, AircraftMesh.STRIDE_BYTES, bodyBuf)

        GLES20.glUniform4f(litColorHandle, r, g, b, 0.98f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, mesh.bodyVertexCount)

        // Canopy & Accents
        val canopyBuf = mesh.accentFloatBuffer
        canopyBuf.position(0)
        GLES20.glVertexAttribPointer(litPosHandle, 3, GLES20.GL_FLOAT, false, AircraftMesh.STRIDE_BYTES, canopyBuf)
        canopyBuf.position(3)
        GLES20.glVertexAttribPointer(litNormHandle, 3, GLES20.GL_FLOAT, false, AircraftMesh.STRIDE_BYTES, canopyBuf)
        GLES20.glUniform1f(litSpecPowerHandle, 64.0f)
        GLES20.glUniform4f(litColorHandle, 0.90f, 0.98f, 1.0f, 0.94f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, mesh.accentVertexCount)

        // Afterburner Plume / Helicopter Rotor Blades
        if (mesh.afterburnerVertexCount > 0) {
            val burnerBuf = mesh.afterburnerFloatBuffer
            burnerBuf.position(0)
            GLES20.glVertexAttribPointer(litPosHandle, 3, GLES20.GL_FLOAT, false, AircraftMesh.STRIDE_BYTES, burnerBuf)
            burnerBuf.position(3)
            GLES20.glVertexAttribPointer(litNormHandle, 3, GLES20.GL_FLOAT, false, AircraftMesh.STRIDE_BYTES, burnerBuf)
            val pulse = 0.84f + 0.16f * sin(totalFramesRendered * 0.35f)
            if (track.shape == AircraftShape.HELICOPTER) {
                GLES20.glUniform1f(litSpecPowerHandle, 48.0f)
                GLES20.glUniform4f(litColorHandle, 0.85f, 0.95f, 1.0f, 0.78f)
            } else {
                GLES20.glUniform1f(litSpecPowerHandle, 96.0f)
                GLES20.glUniform4f(litColorHandle, 1.0f, 0.62f * pulse, 0.14f, 0.88f)
            }
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, mesh.afterburnerVertexCount)
        }

        GLES20.glDisableVertexAttribArray(litPosHandle)
        GLES20.glDisableVertexAttribArray(litNormHandle)

        // Wingtip & Tail Navigation Strobe Lights
        val nav = mesh.navLightOffsets
        if (nav.size >= 9) {
            GLES20.glUseProgram(lineProgram)
            GLES20.glUniformMatrix4fv(lineMvpHandle, 1, false, mvpMatrix, 0)
            GLES20.glEnableVertexAttribArray(linePosHandle)
            ensureDynamicBufferCapacity(16)

            dynamicFloatBuffer.clear()
            dynamicFloatBuffer.put(nav[0]); dynamicFloatBuffer.put(nav[1]); dynamicFloatBuffer.put(nav[2])
            dynamicFloatBuffer.position(0)
            GLES20.glUniform1f(linePointSizeHandle, 7.0f)
            GLES20.glUniform4f(lineColorHandle, 1.0f, 0.18f, 0.22f, 0.96f)
            GLES20.glVertexAttribPointer(linePosHandle, 3, GLES20.GL_FLOAT, false, 0, dynamicFloatBuffer)
            GLES20.glDrawArrays(GLES20.GL_POINTS, 0, 1)

            dynamicFloatBuffer.clear()
            dynamicFloatBuffer.put(nav[3]); dynamicFloatBuffer.put(nav[4]); dynamicFloatBuffer.put(nav[5])
            dynamicFloatBuffer.position(0)
            GLES20.glUniform4f(lineColorHandle, 0.12f, 1.0f, 0.42f, 0.96f)
            GLES20.glVertexAttribPointer(linePosHandle, 3, GLES20.GL_FLOAT, false, 0, dynamicFloatBuffer)
            GLES20.glDrawArrays(GLES20.GL_POINTS, 0, 1)

            dynamicFloatBuffer.clear()
            dynamicFloatBuffer.put(nav[6]); dynamicFloatBuffer.put(nav[7]); dynamicFloatBuffer.put(nav[8])
            dynamicFloatBuffer.position(0)
            GLES20.glUniform4f(lineColorHandle, 0.96f, 0.98f, 1.0f, 0.95f)
            GLES20.glVertexAttribPointer(linePosHandle, 3, GLES20.GL_FLOAT, false, 0, dynamicFloatBuffer)
            GLES20.glDrawArrays(GLES20.GL_POINTS, 0, 1)

            GLES20.glDisableVertexAttribArray(linePosHandle)
        }
    }

    /**
     * Renders the 3D Aircraft Model along with:
     * 1. Projected 3D Ground Shadow Silhouette on the terrain surface directly underneath
     * 2. Blinn-Phong metallic fuselage + specular glass canopy
     * 3. Dynamic 3D Afterburner Exhaust Plume (or spinning main/tail rotor blades for `HELICOPTER`)
     * 4. Red/Green/White 3D Wingtip & Tail Navigation Strobe Lights
     * 5. 3D Attitude Orientation Ring & Velocity Vector on the selected aircraft
     */
    private fun drawAircraft3DModel(
        track: AircraftTrack,
        sample: TelemetrySample,
        pos: Vec3,
        isSelected: Boolean,
        camDistKm: Float,
        playback: PlaybackUiState,
        terrainCeilingKm: Float
    ) {
        val mesh = AircraftMesh.getMesh(track.shape)
        val scale = (camDistKm * 0.055f).coerceIn(0.14f, 0.85f) *
            (if (isSelected) 1.18f else 0.96f) *
            playback.aircraftScaleMultiplier.coerceIn(0.5f, 4.0f)

        val orientDeg = (sample.recordedHeadingDeg ?: sample.calculatedTrackDeg ?: sample.headingDeg).toFloat()
        val yawDeg = 180f - orientDeg
        val pitchDeg = -sample.pitchDeg.toFloat()
        val rollDeg = -sample.rollDeg.toFloat()

        // 1. Draw 3D Projected Ground Shadow on the terrain surface beneath the aircraft
        val groundY = Terrain3DEngine.sampleTerrainElevationKm(
            eastKm = pos.x,
            northKm = pos.z,
            reliefScale = playback.terrainReliefScale,
            ceilingKm = terrainCeilingKm
        )
        if (pos.y > groundY + 0.02f) {
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, pos.x, groundY + 0.015f, pos.z)
            Matrix.setIdentityM(rotMatrix, 0)
            Matrix.rotateM(rotMatrix, 0, yawDeg, 0f, 1f, 0f)
            Matrix.multiplyMM(tempMatrix, 0, modelMatrix, 0, rotMatrix, 0)
            Matrix.setIdentityM(scaleMatrix, 0)
            // Flatten Y to project shadow silhouette onto terrain plane
            val shadowScale = scale * 0.92f
            Matrix.scaleM(scaleMatrix, 0, shadowScale, 0.01f, shadowScale)
            Matrix.multiplyMM(modelMatrix, 0, tempMatrix, 0, scaleMatrix, 0)
            Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)

            GLES20.glUseProgram(litProgram)
            GLES20.glUniformMatrix4fv(litMvpHandle, 1, false, mvpMatrix, 0)
            GLES20.glUniformMatrix4fv(litModelHandle, 1, false, rotMatrix, 0)
            GLES20.glUniform3f(litLightDirHandle, 0f, 1f, 0f)
            GLES20.glUniform1f(litSpecPowerHandle, 1.0f)

            val bodyBuf = mesh.bodyFloatBuffer
            bodyBuf.position(0)
            GLES20.glEnableVertexAttribArray(litPosHandle)
            GLES20.glVertexAttribPointer(litPosHandle, 3, GLES20.GL_FLOAT, false, AircraftMesh.STRIDE_BYTES, bodyBuf)
            bodyBuf.position(3)
            GLES20.glEnableVertexAttribArray(litNormHandle)
            GLES20.glVertexAttribPointer(litNormHandle, 3, GLES20.GL_FLOAT, false, AircraftMesh.STRIDE_BYTES, bodyBuf)

            GLES20.glUniform4f(litColorHandle, 0.01f, 0.02f, 0.04f, if (isSelected) 0.52f else 0.34f)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, mesh.bodyVertexCount)
            GLES20.glDisableVertexAttribArray(litPosHandle)
            GLES20.glDisableVertexAttribArray(litNormHandle)
        }

        // 2. Build Aircraft 3D World Transform (Translate -> Yaw -> Pitch -> Roll -> Scale)
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, pos.x, pos.y, pos.z)

        Matrix.setIdentityM(rotMatrix, 0)
        Matrix.rotateM(rotMatrix, 0, yawDeg, 0f, 1f, 0f)
        Matrix.rotateM(rotMatrix, 0, pitchDeg, 1f, 0f, 0f)
        Matrix.rotateM(rotMatrix, 0, rollDeg, 0f, 0f, 1f)

        Matrix.multiplyMM(tempMatrix, 0, modelMatrix, 0, rotMatrix, 0)
        Matrix.setIdentityM(scaleMatrix, 0)
        Matrix.scaleM(scaleMatrix, 0, scale, scale, scale)
        Matrix.multiplyMM(modelMatrix, 0, tempMatrix, 0, scaleMatrix, 0)
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)

        GLES20.glUseProgram(litProgram)
        GLES20.glUniformMatrix4fv(litMvpHandle, 1, false, mvpMatrix, 0)
        GLES20.glUniformMatrix4fv(litModelHandle, 1, false, rotMatrix, 0)
        GLES20.glUniform3f(litLightDirHandle, 0.38f, 0.82f, 0.42f)

        // Draw Metallic Aircraft Airframe Body
        val bodyBuf = mesh.bodyFloatBuffer
        bodyBuf.position(0)
        GLES20.glEnableVertexAttribArray(litPosHandle)
        GLES20.glVertexAttribPointer(litPosHandle, 3, GLES20.GL_FLOAT, false, AircraftMesh.STRIDE_BYTES, bodyBuf)
        bodyBuf.position(3)
        GLES20.glEnableVertexAttribArray(litNormHandle)
        GLES20.glVertexAttribPointer(litNormHandle, 3, GLES20.GL_FLOAT, false, AircraftMesh.STRIDE_BYTES, bodyBuf)

        val c = track.colorRole.color
        GLES20.glUniform1f(litSpecPowerHandle, 32.0f)
        GLES20.glUniform4f(litColorHandle, c.red, c.green, c.blue, 1.0f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, mesh.bodyVertexCount)

        // Draw High-Gloss Bubble Canopy & Radome / Missile Accents
        val canopyBuf = mesh.accentFloatBuffer
        canopyBuf.position(0)
        GLES20.glVertexAttribPointer(litPosHandle, 3, GLES20.GL_FLOAT, false, AircraftMesh.STRIDE_BYTES, canopyBuf)
        canopyBuf.position(3)
        GLES20.glVertexAttribPointer(litNormHandle, 3, GLES20.GL_FLOAT, false, AircraftMesh.STRIDE_BYTES, canopyBuf)

        GLES20.glUniform1f(litSpecPowerHandle, 64.0f)
        if (isSelected) {
            GLES20.glUniform4f(litColorHandle, 0.92f, 0.98f, 1.0f, 0.96f)
        } else {
            GLES20.glUniform4f(litColorHandle, 0.72f, 0.88f, 0.98f, 0.88f)
        }
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, mesh.accentVertexCount)

        // 3. Draw 3D Afterburner Exhaust Plume (or Helicopter Rotor Blades)
        if (mesh.afterburnerVertexCount > 0) {
            val burnerBuf = mesh.afterburnerFloatBuffer
            burnerBuf.position(0)
            GLES20.glVertexAttribPointer(litPosHandle, 3, GLES20.GL_FLOAT, false, AircraftMesh.STRIDE_BYTES, burnerBuf)
            burnerBuf.position(3)
            GLES20.glVertexAttribPointer(litNormHandle, 3, GLES20.GL_FLOAT, false, AircraftMesh.STRIDE_BYTES, burnerBuf)

            val pulse = 0.84f + 0.16f * sin(totalFramesRendered * 0.35f)
            if (track.shape == AircraftShape.HELICOPTER) {
                GLES20.glUniform1f(litSpecPowerHandle, 48.0f)
                GLES20.glUniform4f(litColorHandle, 0.85f, 0.95f, 1.0f, 0.78f)
            } else {
                // Glowing amber-cyan afterburner flame cone
                GLES20.glUniform1f(litSpecPowerHandle, 96.0f)
                GLES20.glUniform4f(litColorHandle, 1.0f, 0.62f * pulse, 0.14f, 0.88f)
            }
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, mesh.afterburnerVertexCount)
        }

        GLES20.glDisableVertexAttribArray(litPosHandle)
        GLES20.glDisableVertexAttribArray(litNormHandle)

        // 4. Draw 3D Navigation Strobe Lights (Red Port, Green Starboard, White Tail) & Selected 3D Attitude Ring
        drawAircraftNavLightsAndGizmo(
            mesh = mesh,
            sample = sample,
            isSelected = isSelected
        )
    }

    /**
     * Draws 3D wingtip navigation lights (Red Port, Green Starboard, White Tail strobe)
     * in local aircraft space using `mvpMatrix`, plus a 3D bank/attitude ring around the selected aircraft.
     */
    private fun drawAircraftNavLightsAndGizmo(
        mesh: ShapeMeshBuffer,
        sample: TelemetrySample,
        isSelected: Boolean
    ) {
        GLES20.glUseProgram(lineProgram)
        GLES20.glUniformMatrix4fv(lineMvpHandle, 1, false, mvpMatrix, 0)
        GLES20.glEnableVertexAttribArray(linePosHandle)

        val nav = mesh.navLightOffsets
        if (nav.size >= 9) {
            ensureDynamicBufferCapacity(16)
            // Port Red Navigation Light
            dynamicFloatBuffer.clear()
            dynamicFloatBuffer.put(nav[0]); dynamicFloatBuffer.put(nav[1]); dynamicFloatBuffer.put(nav[2])
            dynamicFloatBuffer.position(0)
            GLES20.glUniform1f(linePointSizeHandle, if (isSelected) 7.5f else 5.5f)
            GLES20.glUniform4f(lineColorHandle, 1.0f, 0.18f, 0.22f, 0.96f)
            GLES20.glVertexAttribPointer(linePosHandle, 3, GLES20.GL_FLOAT, false, 0, dynamicFloatBuffer)
            GLES20.glDrawArrays(GLES20.GL_POINTS, 0, 1)

            // Starboard Green Navigation Light
            dynamicFloatBuffer.clear()
            dynamicFloatBuffer.put(nav[3]); dynamicFloatBuffer.put(nav[4]); dynamicFloatBuffer.put(nav[5])
            dynamicFloatBuffer.position(0)
            GLES20.glUniform4f(lineColorHandle, 0.12f, 1.0f, 0.42f, 0.96f)
            GLES20.glVertexAttribPointer(linePosHandle, 3, GLES20.GL_FLOAT, false, 0, dynamicFloatBuffer)
            GLES20.glDrawArrays(GLES20.GL_POINTS, 0, 1)

            // Tail White Strobe Light + Nose Velocity Vector Line (if selected)
            dynamicFloatBuffer.clear()
            dynamicFloatBuffer.put(nav[6]); dynamicFloatBuffer.put(nav[7]); dynamicFloatBuffer.put(nav[8])
            dynamicFloatBuffer.position(0)
            GLES20.glUniform4f(lineColorHandle, 0.96f, 0.98f, 1.0f, 0.95f)
            GLES20.glVertexAttribPointer(linePosHandle, 3, GLES20.GL_FLOAT, false, 0, dynamicFloatBuffer)
            GLES20.glDrawArrays(GLES20.GL_POINTS, 0, 1)
        }

        if (isSelected) {
            // 3D Tactical Attitude Ring + Forward Heading Vector + G-Load Vertical Vector
            val segs = 24
            ensureDynamicBufferCapacity((segs + 8) * 3)
            dynamicFloatBuffer.clear()
            val ringR = mesh.wingtipSpanHalf * 1.15f
            for (i in 0..segs) {
                val ang = (i.toDouble() / segs.toDouble()) * Math.PI * 2.0
                dynamicFloatBuffer.put((cos(ang) * ringR).toFloat())
                dynamicFloatBuffer.put(0f)
                dynamicFloatBuffer.put((sin(ang) * ringR).toFloat())
            }
            dynamicFloatBuffer.position(0)
            GLES20.glLineWidth(1.5f)
            GLES20.glUniform4f(lineColorHandle, 0.0f, 0.90f, 1.0f, 0.55f)
            GLES20.glVertexAttribPointer(linePosHandle, 3, GLES20.GL_FLOAT, false, 0, dynamicFloatBuffer)
            GLES20.glDrawArrays(GLES20.GL_LINE_STRIP, 0, segs + 1)

            // Forward nose vector & G-load lift vector
            dynamicFloatBuffer.clear()
            dynamicFloatBuffer.put(0f); dynamicFloatBuffer.put(0f); dynamicFloatBuffer.put(1.35f)
            dynamicFloatBuffer.put(0f); dynamicFloatBuffer.put(0f); dynamicFloatBuffer.put(2.25f)
            val gHeight = (sample.gLoad.toFloat().coerceIn(-3f, 9f) * 0.18f)
            dynamicFloatBuffer.put(0f); dynamicFloatBuffer.put(0.15f); dynamicFloatBuffer.put(0f)
            dynamicFloatBuffer.put(0f); dynamicFloatBuffer.put(0.15f + gHeight); dynamicFloatBuffer.put(0f)
            dynamicFloatBuffer.position(0)
            GLES20.glLineWidth(2.2f)
            GLES20.glUniform4f(lineColorHandle, 1.0f, 0.78f, 0.14f, 0.85f)
            GLES20.glVertexAttribPointer(linePosHandle, 3, GLES20.GL_FLOAT, false, 0, dynamicFloatBuffer)
            GLES20.glDrawArrays(GLES20.GL_LINES, 0, 4)
        }

        GLES20.glDisableVertexAttribArray(linePosHandle)
    }

    private fun buildProjectedGeoTicks(
        refLat: Double,
        refLon: Double,
        vp: FloatArray
    ): List<ProjectedGeoTickLabel> {
        val ticks = ArrayList<ProjectedGeoTickLabel>(8)
        val axisColor = Color(0f, 0.85f, 1f, 0.85f)
        val gridTickColor = Color(0.58f, 0.68f, 0.82f, 0.78f)

        val northAxisPos = Vec3(0f, 0.05f, -20f)
        projectToScreen(northAxisPos, vp)?.let { screen ->
            val latAt20KmN = refLat + (20.0 / 111.132)
            ticks.add(
                ProjectedGeoTickLabel(
                    text = String.format(java.util.Locale.US, "N %.2f°", latAt20KmN),
                    screenPos = screen,
                    color = axisColor
                )
            )
        }

        val eastAxisPos = Vec3(20f, 0.05f, 0f)
        projectToScreen(eastAxisPos, vp)?.let { screen ->
            val lonScale = max(0.1, cos(Math.toRadians(refLat))) * 111.320
            val lonAt20KmE = refLon + (20.0 / lonScale)
            ticks.add(
                ProjectedGeoTickLabel(
                    text = String.format(java.util.Locale.US, "E %.2f°", lonAt20KmE),
                    screenPos = screen,
                    color = axisColor
                )
            )
        }

        val originPos = Vec3(0f, 0.05f, 0f)
        projectToScreen(originPos, vp)?.let { screen ->
            ticks.add(
                ProjectedGeoTickLabel(
                    text = String.format(java.util.Locale.US, "REF %.2f°,%.2f°", refLat, refLon),
                    screenPos = screen,
                    color = gridTickColor
                )
            )
        }

        return ticks
    }

    private fun projectToScreen(world: Vec3, vp: FloatArray): Offset? {
        val inVec = floatArrayOf(world.x, world.y, world.z, 1.0f)
        val clip = FloatArray(4)
        Matrix.multiplyMV(clip, 0, vp, 0, inVec, 0)
        val w = clip[3]
        if (w <= 0.05f) return null

        val ndcX = clip[0] / w
        val ndcY = clip[1] / w
        val ndcZ = clip[2] / w
        if (ndcZ < -1.0f || ndcZ > 1.0f) return null
        if (ndcX < -1.1f || ndcX > 1.1f || ndcY < -1.1f || ndcY > 1.1f) return null

        val sx = (ndcX + 1.0f) * 0.5f * surfaceWidth
        val sy = (1.0f - ndcY) * 0.5f * surfaceHeight
        return Offset(sx, sy)
    }

    private fun ensureDynamicBufferCapacity(minFloats: Int) {
        if (minFloats <= dynamicBufferCapacityFloats) return
        dynamicBufferCapacityFloats = max(minFloats, dynamicBufferCapacityFloats * 2)
        dynamicFloatBuffer = allocateDirectFloats(dynamicBufferCapacityFloats)
    }

    private fun allocateDirectFloats(floatCount: Int): FloatBuffer {
        return ByteBuffer
            .allocateDirect(floatCount * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
    }

    private fun createShaderProgram(vertSrc: String, fragSrc: String): Int {
        val vShader = compileShader(GLES20.GL_VERTEX_SHADER, vertSrc)
        val fShader = compileShader(GLES20.GL_FRAGMENT_SHADER, fragSrc)
        val prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, vShader)
        GLES20.glAttachShader(prog, fShader)
        GLES20.glLinkProgram(prog)
        return prog
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val info = GLES20.glGetShaderInfoLog(shader)
            recordGpuError("Shader compile error: $info")
        }
        return shader
    }

    private fun checkGlError(stage: String) {
        var err: Int
        while (GLES20.glGetError().also { err = it } != GLES20.GL_NO_ERROR) {
            recordGpuError("$stage: GL error 0x${Integer.toHexString(err)}")
        }
    }

    private fun recordGpuError(msg: String) {
        if (recentGpuErrors.size >= 8) {
            recentGpuErrors.removeFirst()
        }
        recentGpuErrors.addLast(msg)
    }

    private fun reportDiagnosticsIfNeeded(
        activeAcmiCount: Int,
        activeGpxPoints: Int,
        activeGpxName: String,
        preset: CameraPreset,
        camDistKm: Float,
        focus: Vec3,
        hasData: Boolean,
        reliefScale: Float
    ) {
        val nowMs = System.currentTimeMillis()
        if (nowMs - lastDiagCallbackMs < 400L) return
        lastDiagCallbackMs = nowMs

        val acmiVerts = cachedFullTrackVertices.size / 3
        val gpxVerts = cachedGpxVertices.size / 3
        val wptVerts = (activeGpxRecording?.waypoints?.size ?: 0) * 6
        val tileVerts = uploadedGroundTiles.values.sumOf { it.vertexCount }
        val totalVerts = acmiVerts + gpxVerts + wptVerts + tileVerts + gridVertexCount

        onDiagnosticsUpdated(
            RendererDiagnosticsSnapshot(
                isInitialized = litProgram != 0 && lineProgram != 0 && texProgram != 0,
                glVersion = glVersionString,
                glRenderer = glRendererString,
                skyShaderCompiled = texProgram != 0,
                unlitShaderCompiled = lineProgram != 0,
                litShaderCompiled = litProgram != 0,
                programsLinked = litProgram != 0 && lineProgram != 0 && texProgram != 0,
                acmiVertexCount = acmiVerts,
                gpxVertexCount = gpxVerts,
                waypointVertexCount = wptVerts,
                totalSceneVertexCount = totalVerts,
                frameCount = totalFramesRendered,
                fps = smoothedFps,
                lastFrameTimeMs = lastFrameDurationMs,
                viewportWidth = surfaceWidth,
                viewportHeight = surfaceHeight,
                totalFramesRendered = totalFramesRendered,
                activeAcmiTrackCount = activeAcmiCount,
                activeGpxPointCount = activeGpxPoints,
                activeGpxTrackName = activeGpxName,
                activeCameraMode = preset.label,
                cameraDistanceKm = camDistKm,
                cameraFocusEnuKm = String.format(
                    java.util.Locale.US,
                    "(%.2f, %.2f, %.2f)",
                    focus.x,
                    focus.y,
                    focus.z
                ),
                sceneHasData = hasData,
                terrainTileCount = uploadedGroundTiles.size,
                terrainReliefScale = reliefScale,
                gpuErrors = recentGpuErrors.toList()
            )
        )
    }

    companion object {
        // Upgraded Blinn-Phong + Hemisphere Ambient + Fresnel Rim 3D Shader
        private const val LIT_VERT_SHADER = """
            uniform mat4 uMVP;
            uniform mat4 uModel;
            attribute vec3 aPosition;
            attribute vec3 aNormal;
            varying vec3 vWorldNormal;
            varying vec3 vViewPos;
            void main() {
                gl_Position = uMVP * vec4(aPosition, 1.0);
                vWorldNormal = normalize((uModel * vec4(aNormal, 0.0)).xyz);
                vViewPos = aPosition;
            }
        """

        private const val LIT_FRAG_SHADER = """
            precision mediump float;
            uniform vec4 uColor;
            uniform vec3 uLightDir;
            uniform float uSpecPower;
            varying vec3 vWorldNormal;
            varying vec3 vViewPos;
            void main() {
                vec3 N = normalize(vWorldNormal);
                vec3 L = normalize(uLightDir);
                vec3 V = normalize(vec3(0.25, 0.65, 0.72));
                vec3 H = normalize(L + V);

                // Hemisphere sky/ground ambient lighting
                float skyWeight = 0.5 * (N.y + 1.0);
                vec3 ambient = mix(vec3(0.18, 0.22, 0.28), vec3(0.46, 0.54, 0.66), skyWeight);

                // Directional sun diffuse
                float diff = max(dot(N, L), 0.0);

                // Blinn-Phong metallic/canopy specular highlight
                float spec = pow(max(dot(N, H), 0.0), max(uSpecPower, 1.0)) * (uSpecPower > 8.0 ? 0.42 : 0.08);

                // Subtle Fresnel rim lighting for 3D silhouette clarity
                float rim = pow(1.0 - max(abs(dot(N, V)), 0.0), 2.5) * 0.22;

                vec3 litRgb = uColor.rgb * (ambient + diff * 0.68) + vec3(spec + rim * 0.65);
                gl_FragColor = vec4(clamp(litRgb, 0.0, 1.0), uColor.a);
            }
        """

        private const val LINE_VERT_SHADER = """
            uniform mat4 uMVP;
            uniform float uPointSize;
            attribute vec3 aPosition;
            void main() {
                gl_Position = uMVP * vec4(aPosition, 1.0);
                gl_PointSize = uPointSize;
            }
        """

        private const val LINE_FRAG_SHADER = """
            precision mediump float;
            uniform vec4 uColor;
            void main() {
                gl_FragColor = uColor;
            }
        """

        // 3D Topographic Terrain Texture Shader with Directional Hillshading & Hypsometric Contour Accent
        private const val TEX_VERT_SHADER = """
            uniform mat4 uMVP;
            attribute vec3 aPosition;
            attribute vec3 aNormal;
            attribute vec2 aTexCoord;
            varying vec2 vTexCoord;
            varying vec3 vNormal;
            varying float vElevKm;
            void main() {
                gl_Position = uMVP * vec4(aPosition, 1.0);
                vTexCoord = aTexCoord;
                vNormal = aNormal;
                vElevKm = aPosition.y;
            }
        """

        private const val TEX_FRAG_SHADER = """
            precision mediump float;
            varying vec2 vTexCoord;
            varying vec3 vNormal;
            varying float vElevKm;
            uniform sampler2D uTexture;
            uniform float uAlpha;
            uniform vec3 uLightDir;
            uniform float uReliefActive;
            void main() {
                vec4 tex = texture2D(uTexture, vTexCoord);
                if (uReliefActive > 0.5) {
                    vec3 N = normalize(vNormal);
                    vec3 L = normalize(uLightDir);
                    float hillshade = clamp(0.62 + 0.52 * max(dot(N, L), 0.0), 0.52, 1.16);
                    // Subtle topographic elevation contour bands every ~65m of scaled height
                    float contourPhase = fract(vElevKm * 14.0);
                    float contourLine = smoothstep(0.0, 0.06, contourPhase) * (1.0 - smoothstep(0.94, 1.0, contourPhase));
                    float contourFactor = mix(0.88, 1.0, contourLine);
                    vec3 shaded = tex.rgb * hillshade * contourFactor;
                    gl_FragColor = vec4(clamp(shaded, 0.0, 1.0), tex.a * uAlpha);
                } else {
                    gl_FragColor = vec4(tex.rgb, tex.a * uAlpha);
                }
            }
        """
    }
}
