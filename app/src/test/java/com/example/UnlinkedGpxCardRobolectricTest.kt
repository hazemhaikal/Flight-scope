package com.example

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.example.domain.analysis.ChartChannel
import com.example.domain.analysis.ChartXAxis
import com.example.domain.model.AircraftTrack
import com.example.domain.model.Coalition
import com.example.domain.model.TelemetrySample
import com.example.domain.model.TrackColorRole
import com.example.ui.components.CustomChartCard
import com.example.ui.theme.FlightScopeTheme
import org.junit.Assert.assertEquals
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
@Config(sdk = [36], qualifiers = "w411dp-h500dp-xxhdpi")
class UnlinkedGpxCardRobolectricTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    @Test
    fun listsUnlinkedGpxAndLinkIsExplicit() {
        val gpx = com.example.domain.model.GpxRecording("g1", "Morning sortie.gpx", "1.1", "morning.gpx", 1000L, emptyList(), emptyList(), 30.0, 31.0)
        val gpx2 = gpx.copy(id = "g2", title = "Range run.gpx")
        var linked: String? = null
        composeRule.setContent {
            FlightScopeTheme {
                com.example.ui.components.UnlinkedGpxCard(listOf(gpx, gpx2), onLink = { linked = it.id })
            }
        }
        composeRule.mainClock.advanceTimeBy(300)
        assertEquals(null, linked)
        composeRule.onNodeWithTag("unlinked_gpx_card").assertIsDisplayed()
        composeRule.onNodeWithTag("link_gpx_g2").performClick()
        assertEquals("g2", linked)
        val view = composeRule.activity.window.decorView
        val dm = composeRule.activity.resources.displayMetrics
        val w = dm.widthPixels; val h = dm.heightPixels
        view.measure(android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY))
        view.layout(0, 0, w, h)
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        c.drawColor(android.graphics.Color.rgb(8, 12, 18))
        view.draw(c)
        val dir = File("build/ui-shots").apply { mkdirs() }
        FileOutputStream(File(dir, "unlinked_gpx_card.png")).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }
}
