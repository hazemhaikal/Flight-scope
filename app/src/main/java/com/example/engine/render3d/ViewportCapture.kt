package com.example.engine.render3d

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Saves captures to the phone gallery (Pictures/FlightScope, Movies/FlightScope). Returns a user-readable location. */
object CaptureStorage {
    private fun stamp(): String = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    fun pngName(): String = "FlightScope_${stamp()}.png"
    fun mp4Name(): String = "FlightScope_${stamp()}.mp4"

    fun savePng(context: Context, bitmap: Bitmap): String {
        val name = pngName()
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/FlightScope")
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Gallery insert failed")
            context.contentResolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                ?: throw IllegalStateException("Gallery stream failed")
            return "Pictures/FlightScope/$name"
        }
        val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "FlightScope").apply { mkdirs() }
        FileOutputStream(File(dir, name)).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return "${dir.absolutePath}/$name"
    }

    fun saveMp4(context: Context, tmp: File): String {
        val name = mp4Name()
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/FlightScope")
            }
            val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Gallery insert failed")
            context.contentResolver.openOutputStream(uri)?.use { out -> tmp.inputStream().use { it.copyTo(out) } }
                ?: throw IllegalStateException("Gallery stream failed")
            tmp.delete()
            return "Movies/FlightScope/$name"
        }
        val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "FlightScope").apply { mkdirs() }
        val dest = File(dir, name)
        tmp.copyTo(dest, overwrite = true); tmp.delete()
        return dest.absolutePath
    }
}

/** Size helper: scale to a long side of at most [maxLong] px, both sides rounded down to a multiple of 16 (encoder friendly). */
object CaptureSize {
    fun fit(w: Int, h: Int, maxLong: Int = 1280): Pair<Int, Int> {
        val scale = minOf(1f, maxLong.toFloat() / maxOf(w, h).coerceAtLeast(1))
        val ew = ((w * scale).toInt() / 16 * 16).coerceAtLeast(16)
        val eh = ((h * scale).toInt() / 16 * 16).coerceAtLeast(16)
        return ew to eh
    }
}

/**
 * MP4 recorder that never touches the GL thread. A background thread copies the live 3D view with PixelCopy
 * (about 15 fps, scaled to the encoder size) and draws each copy onto the H.264 encoder's input surface; a second
 * thread drains the encoder into the muxer. Records the 3D scene only (no Compose HUD).
 * start() and stop() are blocking: call them from a background thread, never the UI or GL thread.
 */
class ScreenRecorder(
    private val outFile: File,
    private val view: android.view.SurfaceView,
    private val overlayProvider: () -> List<String> = { emptyList() }
) {
    private var codec: MediaCodec? = null
    private var muxer: MediaMuxer? = null
    private var inputSurface: android.view.Surface? = null
    private var captureThread: android.os.HandlerThread? = null
    private var drainThread: Thread? = null
    @Volatile private var running = false
    @Volatile private var failed: String? = null
    private var trackIndex = -1
    @Volatile private var muxerStarted = false
    private var startNs = 0L
    private var bitmap: Bitmap? = null
    private var width = 0
    private var height = 0
    @Volatile var framesWritten = 0
        private set
    private var consecutiveErrors = 0

    val elapsedSeconds: Int get() = if (startNs == 0L) 0 else ((System.nanoTime() - startNs) / 1_000_000_000L).toInt()

    fun start() {
        if (Build.VERSION.SDK_INT < 24) throw IllegalStateException("Android 7.0 or newer is needed to record")
        if (view.width <= 0 || view.height <= 0 || !view.holder.surface.isValid) throw IllegalStateException("3D view is not ready")
        val (w, h) = CaptureSize.fit(view.width, view.height, 1280)
        width = w; height = h
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 6_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, 15)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        try {
            val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            codec = c
            c.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = c.createInputSurface()
            c.start()
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        } catch (t: Throwable) {
            release()
            throw t
        }
        running = true
        startNs = System.nanoTime()
        drainThread = Thread({ drainLoop() }, "fs-rec-drain").also { it.start() }
        captureThread = android.os.HandlerThread("fs-rec-capture").also { it.start() }
        val handler = android.os.Handler(captureThread!!.looper)
        handler.post(object : Runnable {
            override fun run() { if (running) captureOne(handler, this) }
        })
    }

    private fun captureOne(handler: android.os.Handler, next: Runnable) {
        val began = System.nanoTime()
        val bmp = bitmap ?: return
        fun schedule() {
            if (!running) return
            val spent = (System.nanoTime() - began) / 1_000_000L
            handler.postDelayed(next, (66L - spent).coerceAtLeast(5L))
        }
        try {
            android.view.PixelCopy.request(view, bmp, { result ->
                if (result == android.view.PixelCopy.SUCCESS) {
                    consecutiveErrors = 0
                    postToEncoder(bmp)
                } else if (++consecutiveErrors > 60) {
                    failed = "Screen copy failed"; running = false
                }
                schedule()
            }, handler)
        } catch (t: Throwable) {
            if (++consecutiveErrors > 60) { failed = t.message ?: "Screen copy failed"; running = false }
            schedule()
        }
    }

    private fun postToEncoder(bmp: Bitmap) {
        val surf = inputSurface ?: return
        try {
            val canvas = surf.lockCanvas(null)
            try {
                canvas.drawBitmap(bmp, 0f, 0f, null)
                OverlayPainter.draw(canvas, width, height, overlayProvider())
            } finally { surf.unlockCanvasAndPost(canvas) }
            framesWritten++
        } catch (_: Throwable) {
            // dropped frame, keep going
        }
    }

    private fun drainLoop() {
        val c = codec ?: return
        val info = MediaCodec.BufferInfo()
        try {
            while (true) {
                val idx = c.dequeueOutputBuffer(info, 20_000L)
                when {
                    idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        trackIndex = muxer!!.addTrack(c.outputFormat)
                        muxer!!.start(); muxerStarted = true
                    }
                    idx >= 0 -> {
                        val buf = c.getOutputBuffer(idx)
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                        if (info.size > 0 && muxerStarted && buf != null) {
                            buf.position(info.offset); buf.limit(info.offset + info.size)
                            muxer!!.writeSampleData(trackIndex, buf, info)
                        }
                        c.releaseOutputBuffer(idx, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    }
                    else -> if (!running && endRequested) return // timeout while stopping and no more data
                }
            }
        } catch (_: Throwable) {
        }
    }

    @Volatile private var endRequested = false

    /** Finishes the file; returns true when a playable MP4 was written. Blocking, background thread only. */
    fun stop(): Boolean {
        running = false
        try { captureThread?.quitSafely(); captureThread?.join(1500) } catch (_: Throwable) {}
        try { if (framesWritten > 0) codec?.signalEndOfInputStream() } catch (_: Throwable) {}
        endRequested = true
        try { drainThread?.join(3000) } catch (_: Throwable) {}
        val ok = framesWritten > 0 && muxerStarted && failed == null
        release()
        return ok
    }

    private fun release() {
        try { codec?.stop() } catch (_: Throwable) {}
        try { codec?.release() } catch (_: Throwable) {}
        try { if (muxerStarted) muxer?.stop() } catch (_: Throwable) {}
        try { muxer?.release() } catch (_: Throwable) {}
        try { inputSurface?.release() } catch (_: Throwable) {}
        try { bitmap?.recycle() } catch (_: Throwable) {}
        codec = null; muxer = null; inputSurface = null; bitmap = null; muxerStarted = false
    }
}


/** Draws the flight-data panel (bottom-left) onto a video frame. Text size scales with frame width (about 26 px at 1280). */
object OverlayPainter {
    fun textSizeFor(width: Int): Float = (width * 0.0205f).coerceAtLeast(12f)

    fun draw(canvas: Canvas, width: Int, height: Int, lines: List<String>) {
        if (lines.isEmpty()) return
        val size = textSizeFor(width)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = size
            color = Color.WHITE
        }
        val pad = size * 0.55f
        val lineH = size * 1.28f
        var maxW = 0f
        for (l in lines) maxW = maxOf(maxW, text.measureText(l))
        val boxW = minOf(maxW + pad * 2, width - pad * 2)
        val boxH = lineH * lines.size + pad * 1.2f
        val left = pad
        val top = height - boxH - pad
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(170, 8, 12, 18) }
        canvas.drawRoundRect(RectF(left, top, left + boxW, top + boxH), size * 0.4f, size * 0.4f, bg)
        val accent = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(64, 224, 255) }
        canvas.drawRect(RectF(left, top + size * 0.3f, left + size * 0.14f, top + boxH - size * 0.3f), accent)
        var y = top + pad * 0.6f + size
        lines.forEachIndexed { i, l ->
            text.color = if (i == 0) Color.rgb(255, 214, 90) else Color.WHITE
            canvas.drawText(l, left + pad, y, text)
            y += lineH
        }
    }
}
