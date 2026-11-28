package com.example

import android.app.Application
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.data.repository.LocalFlightRepository
import com.example.engine.gpx.GpxParser
import com.example.ui.ExportFormat
import com.example.ui.ExportRequest
import com.example.ui.FlightScopeUiState
import com.example.ui.screens.AcmiLibraryScreen
import com.example.ui.theme.FlightScopeTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class ExportFlowRobolectricTest {

    @get:Rule
    val composeRule = androidx.compose.ui.test.junit4.createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private val kml = """<kml xmlns:gx="http://www.google.com/kml/ext/2.2"><Document><Placemark><name>Cairo Sortie</name>
        <altitudeMode>absolute</altitudeMode><gx:Track>
        <when>2026-10-05T11:30:00Z</when><when>2026-10-05T11:30:30Z</when>
        <gx:coord>31.40 30.12 900</gx:coord><gx:coord>31.45 30.18 1500</gx:coord></gx:Track></Placemark></Document></kml>"""

    @Test
    fun `KML and CSV import through the repository, then export dialog renders and exports`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        File(app.filesDir, "gpx_library").deleteRecursively()
        val repo = LocalFlightRepository(app)

        val kmlFile = File(app.cacheDir, "Cairo_Sortie.kml").apply { writeText(kml) }
        val csvFile = File(app.cacheDir, "log.csv").apply {
            writeText("time,lat,lon,alt_ft\n2026-10-05T12:00:00Z,30.0,31.0,1000\n2026-10-05T12:00:10Z,30.01,31.0,1100\n")
        }
        val badFile = File(app.cacheDir, "bad.csv").apply { writeText("a,b\n1,2\n") }

        val (kmlRec, csvRec, badResult) = runBlocking(Dispatchers.IO) {
            Triple(
                repo.importGpxFromUri(Uri.fromFile(kmlFile)).getOrThrow(),
                repo.importGpxFromUri(Uri.fromFile(csvFile)).getOrThrow(),
                repo.importGpxFromUri(Uri.fromFile(badFile))
            )
        }
        assertEquals(2, kmlRec.tracks.single().points.size)
        assertTrue(kmlRec.hasAnyElevation && kmlRec.hasAnyTimestamps)
        assertEquals(304.8, csvRec.tracks.single().points[0].elevationMeters!!, 0.01)
        assertTrue(badResult.isFailure)
        // Stored library files are .gpx, and a reload reads them back
        assertEquals(2, runBlocking(Dispatchers.IO) { repo.loadAllGpx() }.size)

        val state = FlightScopeUiState(isLoading = false, gpxRecordings = listOf(kmlRec, csvRec))
        var requested: ExportRequest? = null
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            FlightScopeTheme {
                AcmiLibraryScreen(
                    uiState = state,
                    onSelectAndOpenFlight = {},
                    onSelectAndOpenGpx = {},
                    onRequestImportAcmi = {},
                    onRequestImportGpx = {},
                    onDeleteLocalFlight = {},
                    onDeleteLocalGpx = {},
                    onAssociateGpx = { _, _, _ -> },
                    onRemoveAssociation = {},
                    onDismissStatus = {},
                    onRequestExport = { requested = it }
                )
            }
        }
        composeRule.mainClock.advanceTimeBy(600)
        val shotDir = File("build/ui-shots").apply { mkdirs() }
        fun shot(name: String) {
            composeRule.mainClock.advanceTimeBy(300)
            val view = composeRule.activity.window.decorView
            val dm = composeRule.activity.resources.displayMetrics
            val w = dm.widthPixels
            val h = dm.heightPixels
            view.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY)
            )
            view.layout(0, 0, w, h)
            val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bmp))
            FileOutputStream(File(shotDir, name)).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        shot("1_library.png")
        fun shotWithDialog(name: String) {
            composeRule.mainClock.advanceTimeBy(300)
            val dm = composeRule.activity.resources.displayMetrics
            val w = dm.widthPixels
            val h = dm.heightPixels
            val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bmp)
            val wmg = Class.forName("android.view.WindowManagerGlobal")
            val inst = wmg.getMethod("getInstance").invoke(null)
            val f = wmg.getDeclaredField("mViews").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            val views = (f.get(inst) as List<android.view.View>).toList()
            println("WINDOW_COUNT=" + views.size)
            for ((idx, v) in views.withIndex()) {
                val isDialogWindow = idx > 0
                if (isDialogWindow) canvas.drawColor(android.graphics.Color.argb(150, 0, 0, 0))
                v.measure(
                    android.view.View.MeasureSpec.makeMeasureSpec(w, if (isDialogWindow) android.view.View.MeasureSpec.AT_MOST else android.view.View.MeasureSpec.EXACTLY),
                    android.view.View.MeasureSpec.makeMeasureSpec(h, if (isDialogWindow) android.view.View.MeasureSpec.AT_MOST else android.view.View.MeasureSpec.EXACTLY)
                )
                val vw = v.measuredWidth
                val vh = v.measuredHeight
                v.layout(0, 0, vw, vh)
                canvas.save()
                if (isDialogWindow) canvas.translate(((w - vw) / 2).toFloat(), ((h - vh) / 2).toFloat())
                v.draw(canvas)
                canvas.restore()
            }
            FileOutputStream(File(shotDir, name)).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        composeRule.onNodeWithTag("export_gpx_${kmlRec.id}").assertIsDisplayed()
        composeRule.onNodeWithTag("export_gpx_${kmlRec.id}").performClick()
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.onNodeWithTag("export_format_gpx").assertIsDisplayed()
        composeRule.onNodeWithTag("export_format_csv").assertIsDisplayed()
        shotWithDialog("2_export_dialog.png")
        composeRule.onNodeWithTag("export_format_csv").performClick()
        composeRule.mainClock.advanceTimeBy(600)
        assertEquals(ExportRequest(kmlRec.id, true, ExportFormat.CSV), requested)
    }
}
