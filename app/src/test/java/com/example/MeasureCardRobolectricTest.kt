package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.example.domain.analysis.ChartChannelCatalog
import com.example.engine.convert.TrackFormatConverters
import com.example.engine.gpx.GpxParser
import com.example.ui.components.MeasureCard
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

open class MeasureCardBase {
    @get:Rule
    val composeRule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    protected fun src(): com.example.domain.analysis.ChartSource {
        val whens = (0..60).joinToString("") { "<when>2026-10-05T11:%02d:%02dZ</when>".format(30 + it / 6, (it % 6) * 10) }
        val coords = (0..60).joinToString("") { "<gx:coord>-8.55 ${47.45 + it * 0.002} ${1000 + 300 * Math.sin(it / 8.0)}</gx:coord>" }
        val kml = """<kml xmlns="http://www.opengis.net/kml/2.2" xmlns:gx="http://www.google.com/kml/ext/2.2"><Document>
          <Placemark><name>Sortie</name><altitudeMode>absolute</altitudeMode><gx:Track>$whens$coords</gx:Track></Placemark></Document></kml>"""
        val xml = TrackFormatConverters.kmlToGpx(kml.byteInputStream())
        val rec = GpxParser().parse(xml.byteInputStream(), "s.gpx", xml.length.toLong(), "gpx_s").getOrThrow()
        return ChartChannelCatalog.sourceFor(rec.tracks.single())
    }

    protected fun shot(name: String) {
        val view = composeRule.activity.window.decorView
        val dm = composeRule.activity.resources.displayMetrics
        val w = dm.widthPixels; val h = dm.heightPixels
        view.measure(android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY))
        view.layout(0, 0, w, h)
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        c.drawColor(android.graphics.Color.rgb(8, 12, 18))
        view.draw(c)
        val dir = File("build/ui-shots").apply { mkdirs() }
        FileOutputStream(File(dir, name)).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    protected fun render(name: String) {
        val s = src()
        var a = 5; var b = 50; var seek = -1.0
        composeRule.setContent {
            FlightScopeTheme {
                MeasureCard(source = s, indexA = a, indexB = b, currentTimeSeconds = 300.0,
                    onSetA = { a = it }, onSetB = { b = it }, onSeekToTime = { seek = it })
            }
        }
        composeRule.mainClock.advanceTimeBy(300)
        composeRule.onNodeWithTag("measure_card").assertIsDisplayed()
        composeRule.onNodeWithTag("measure_slider_a").assertIsDisplayed()
        composeRule.onNodeWithTag("measure_a_from_cursor").performClick()
        assertEquals(30, a) // cursor at 300 s = sample 30 (10 s spacing)
        composeRule.onNodeWithTag("measure_go_b").performClick()
        assertEquals(500.0, seek, 0.001)
        shot(name)
    }

}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h900dp-xxhdpi")
class MeasureCardRobolectricTest : MeasureCardBase() {
    @Test fun rendersAtPhoneWidth() = render("measure_card_411.png")
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w320dp-h900dp-xxhdpi")
class MeasureCardNarrowRobolectricTest : MeasureCardBase() {
    @Test fun rendersAtNarrowWidth() = render("measure_card_320.png")

    @Test fun tinyTrackShowsMessage() {
        composeRule.setContent {
            FlightScopeTheme { MeasureCard(source = null, indexA = null, indexB = null, currentTimeSeconds = 0.0, onSetA = {}, onSetB = {}, onSeekToTime = {}) }
        }
        composeRule.mainClock.advanceTimeBy(300)
        composeRule.onNodeWithTag("measure_card").assertIsDisplayed()
    }
}
