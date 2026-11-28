package com.example

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class IncomingKind { GPX, ACMI }

/** A file handed to the app from outside (share sheet, "open with"), waiting for the UI to import it. */
class PendingIncoming(val uri: Uri, val displayName: String?, val kind: IncomingKind)

object IncomingShare {
    var pending by mutableStateOf<PendingIncoming?>(null)

    /** Decide what a shared file is from its name, MIME type and first bytes. Anything unclear is treated as a track (GPX). */
    fun classify(name: String?, mime: String?, head: String?): IncomingKind {
        val n = name?.lowercase().orEmpty()
        val m = mime?.lowercase().orEmpty()
        val h = head.orEmpty()
        if (n.endsWith(".acmi") || n.endsWith(".txt.acmi") || n.endsWith(".zip.acmi")) return IncomingKind.ACMI
        if (n.endsWith(".gpx") || n.endsWith(".kml") || n.endsWith(".csv") || n.endsWith(".tcx")) return IncomingKind.GPX
        if (h.contains("FileType=text/acmi", ignoreCase = true)) return IncomingKind.ACMI
        if (h.contains("<gpx", ignoreCase = true) || m.contains("gpx")) return IncomingKind.GPX
        return IncomingKind.GPX
    }

    /** The shared file's URI from a VIEW or SEND intent, or null when the intent carries none. */
    @Suppress("DEPRECATION")
    fun uriFrom(intent: Intent?): Uri? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
            Intent.ACTION_SEND_MULTIPLE -> intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.firstOrNull()
            else -> null
        }
    }

    fun handle(intent: Intent?, resolver: ContentResolver) {
        val uri = uriFrom(intent) ?: return
        val name = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
        val mime = intent?.type ?: runCatching { resolver.getType(uri) }.getOrNull()
        val head = runCatching {
            resolver.openInputStream(uri)?.use { s ->
                val b = ByteArray(600); val k = s.read(b); if (k > 0) String(b, 0, k, Charsets.ISO_8859_1) else null
            }
        }.getOrNull()
        pending = PendingIncoming(uri, name, classify(name, mime, head))
    }
}
