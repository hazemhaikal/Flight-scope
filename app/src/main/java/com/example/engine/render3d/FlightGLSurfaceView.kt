package com.example.engine.render3d

import android.content.Context
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Lifecycle-aware OpenGL ES 2.0 surface hosting [FlightWorldRenderer].
 * Uses RENDERMODE_WHEN_DIRTY so mid-range phones consume minimal GPU/battery when paused,
 * while driving smooth 60fps updates during playback and camera gestures.
 *
 * All callbacks arriving from GLThread are coalesced and marshaled cleanly onto the main looper.
 */
class FlightGLSurfaceView(
    context: Context,
    onHudProjectionUpdated: (HudProjectionSnapshot) -> Unit,
    onDiagnosticsUpdated: (RendererDiagnosticsSnapshot) -> Unit = {}
) : GLSurfaceView(context) {

    private val isRobolectricHost: Boolean =
        Build.FINGERPRINT.contains("robolectric", ignoreCase = true)

    private val mainHandler = Handler(Looper.getMainLooper())
    private val pendingHud = AtomicReference<HudProjectionSnapshot?>(null)
    private val hudDrainScheduled = AtomicBoolean(false)
    private val pendingDiagnostics = AtomicReference<RendererDiagnosticsSnapshot?>(null)
    private val diagnosticsDrainScheduled = AtomicBoolean(false)

    private val worldRenderer = FlightWorldRenderer(
        onHudProjectionUpdated = { projected ->
            if (isRobolectricHost || Looper.myLooper() == Looper.getMainLooper()) {
                onHudProjectionUpdated(projected)
            } else {
                pendingHud.set(projected)
                if (hudDrainScheduled.compareAndSet(false, true)) {
                    mainHandler.post {
                        hudDrainScheduled.set(false)
                        pendingHud.getAndSet(null)?.let(onHudProjectionUpdated)
                    }
                }
            }
        },
        onDiagnosticsUpdated = { diag ->
            if (isRobolectricHost || Looper.myLooper() == Looper.getMainLooper()) {
                onDiagnosticsUpdated(diag)
            } else {
                pendingDiagnostics.set(diag)
                if (diagnosticsDrainScheduled.compareAndSet(false, true)) {
                    mainHandler.post {
                        diagnosticsDrainScheduled.set(false)
                        pendingDiagnostics.getAndSet(null)?.let(onDiagnosticsUpdated)
                    }
                }
            }
        }
    )

    init {
        if (!isRobolectricHost) {
            setEGLContextClientVersion(2)
            setEGLConfigChooser(8, 8, 8, 0, 16, 8) // stencil so the ground shadow paints each pixel once
            preserveEGLContextOnPause = true
            setRenderer(worldRenderer)
            renderMode = RENDERMODE_WHEN_DIRTY
        }
    }

    fun updateScene(
        recording: com.example.domain.model.FlightRecording?,
        gpxRecording: com.example.domain.model.GpxRecording?,
        gpxCurrentPoint: com.example.domain.model.GpxTrackPoint?,
        selectedGpxTrackIndex: Int,
        gpxOverlayAllowed: Boolean,
        playback: com.example.domain.model.PlaybackUiState
    ) {
        worldRenderer.updateSnapshot(
            WorldRenderSnapshot(
                recording = recording,
                gpxRecording = gpxRecording,
                gpxCurrentPoint = gpxCurrentPoint,
                selectedGpxTrackIndex = selectedGpxTrackIndex,
                gpxOverlayAllowed = gpxOverlayAllowed,
                playback = playback
            )
        )
        if (!isRobolectricHost) {
            requestRender()
        }
    }

    /** Saves the current 3D view as a PNG in Pictures/FlightScope. [onResult] runs on the main thread. */
    fun takeSnapshot(onResult: (location: String?, error: String?) -> Unit) {
        if (isRobolectricHost) { onResult(null, "Capture is not available here"); return }
        val appContext = context.applicationContext
        worldRenderer.requestSnapshot { bmp ->
            if (bmp == null) {
                mainHandler.post { onResult(null, "Could not read the 3D view") }
            } else {
                Thread {
                    val result = try { CaptureStorage.savePng(appContext, bmp) to null } catch (t: Throwable) { null to (t.message ?: "Save failed") }
                    mainHandler.post { onResult(result.first, result.second) }
                }.start()
            }
        }
        requestRender()
    }

    @Volatile var isRecording: Boolean = false
        private set
    private var recorder: ScreenRecorder? = null

    /** Flight-data lines burned into recorded video; set from the UI thread, read by the recorder thread. */
    @Volatile var overlayLines: List<String> = emptyList()
    private var pendingTmp: java.io.File? = null

    /** Starts an MP4 recording of the 3D view (scene only, no HUD). All encoder work runs off the UI and GL threads. */
    fun startRecording(onStarted: (error: String?) -> Unit) {
        if (isRecording) { onStarted(null); return }
        if (isRobolectricHost) { onStarted("Capture is not available here"); return }
        val tmp = java.io.File(context.cacheDir, "fs_rec_${System.currentTimeMillis()}.mp4")
        val rec = ScreenRecorder(tmp, this) { overlayLines }
        isRecording = true   // blocks double taps while the encoder starts
        Thread {
            val err = try { rec.start(); null } catch (t: Throwable) { t.message ?: "Encoder not available" }
            if (err == null) {
                recorder = rec; pendingTmp = tmp
            } else {
                isRecording = false; tmp.delete()
            }
            mainHandler.post { onStarted(err) }
        }.start()
    }

    /** Stops the recording and saves it to Movies/FlightScope. [onResult] runs on the main thread. */
    fun stopRecording(onResult: (location: String?, error: String?) -> Unit) {
        val rec = recorder; val tmp = pendingTmp
        if (rec == null || tmp == null) { onResult(null, null); return }
        recorder = null; pendingTmp = null; isRecording = false
        val appContext = context.applicationContext
        Thread {
            val ok = try { rec.stop() } catch (_: Throwable) { false }
            val result = if (ok) {
                try { CaptureStorage.saveMp4(appContext, tmp) to null } catch (t: Throwable) { null to (t.message ?: "Save failed") }
            } else { tmp.delete(); null to "Recording was empty or failed" }
            mainHandler.post { onResult(result.first, result.second) }
        }.start()
    }

    fun recordingSeconds(): Int = recorder?.elapsedSeconds ?: 0

    fun updateGroundTiles(tiles: List<GroundTileSpec>) {
        worldRenderer.updateGroundTiles(tiles)
        if (!isRobolectricHost) {
            requestRender()
        }
    }

    override fun onResume() {
        if (!isRobolectricHost) {
            super.onResume()
        }
    }

    override fun onPause() {
        if (!isRobolectricHost) {
            if (isRecording) stopRecording { _, _ -> }
            super.onPause()
        }
    }

    override fun onAttachedToWindow() {
        if (!isRobolectricHost) {
            super.onAttachedToWindow()
        }
    }

    override fun onDetachedFromWindow() {
        mainHandler.removeCallbacksAndMessages(null)
        hudDrainScheduled.set(false)
        diagnosticsDrainScheduled.set(false)
        if (!isRobolectricHost) {
            super.onDetachedFromWindow()
        }
    }
}
