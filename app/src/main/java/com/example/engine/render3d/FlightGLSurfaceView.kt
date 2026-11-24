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
