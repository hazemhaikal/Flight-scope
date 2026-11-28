package com.example

import android.content.Intent
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class IncomingShareTest {
    @Test fun classifiesByNameMimeAndContent() {
        assertEquals(IncomingKind.GPX, IncomingShare.classify("track.gpx", null, null))
        assertEquals(IncomingKind.GPX, IncomingShare.classify("Flight 1", "application/gpx+xml", null))
        assertEquals(IncomingKind.GPX, IncomingShare.classify("share", "application/octet-stream", "<?xml version=\"1.0\"?><gpx version=\"1.1\">"))
        assertEquals(IncomingKind.ACMI, IncomingShare.classify("f.txt.acmi", null, null))
        assertEquals(IncomingKind.ACMI, IncomingShare.classify("blob", "text/plain", "FileType=text/acmi/tacview\nFileVersion=2.2"))
        assertEquals(IncomingKind.GPX, IncomingShare.classify(null, null, null))
    }

    @Test fun extractsUriFromSendAndView() {
        val u = Uri.parse("content://org.alpinequest/tracks/1.gpx")
        val send = Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, u).setType("application/gpx+xml")
        assertEquals(u, IncomingShare.uriFrom(send))
        val view = Intent(Intent.ACTION_VIEW, u)
        assertEquals(u, IncomingShare.uriFrom(view))
        assertNull(IncomingShare.uriFrom(Intent(Intent.ACTION_MAIN)))
        assertNull(IncomingShare.uriFrom(null))
    }

    @Test fun manifestOffersFlightScopeForGpxShareAndOpen() {
        val ctx = RuntimeEnvironment.getApplication()
        val pm = ctx.packageManager
        fun resolves(i: Intent) = pm.queryIntentActivities(i, 0).any { it.activityInfo.packageName == ctx.packageName }
        val u = Uri.parse("content://org.alpinequest/tracks/1.gpx")
        for (mime in listOf("application/gpx+xml", "application/octet-stream", "text/xml", "application/xml", "text/plain")) {
            val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, u)
            assertTrue("SEND $mime", resolves(send))
        }
        assertTrue(resolves(Intent(Intent.ACTION_VIEW).setDataAndType(u, "application/gpx+xml")))
    }
}
