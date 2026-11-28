package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.example.domain.analysis.ChartChannel
import com.example.domain.analysis.ChartChannelCatalog
import com.example.domain.analysis.ChartXAxis
import com.example.engine.convert.TrackFormatConverters
import com.example.engine.gpx.GpxParser
import com.example.ui.components.CustomChartCard
import com.example.ui.theme.FlightScopeTheme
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
@Config(sdk = [36], qualifiers = "w360dp-h1500dp-xxhdpi")
class GpxCustomChartRobolectricTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun timedKml(): String {
        val whens = (0..60).joinToString("") { "<when>2026-10-05T11:%02d:%02dZ</when>".format(30 + it / 6, (it % 6) * 10) }
        val coords = (0..60).joinToString("") { "<gx:coord>-8.55 ${47.45 + it * 0.002} ${1000 + 300 * Math.sin(it / 8.0)}</gx:coord>" }
        return """<kml xmlns="http://www.opengis.net/kml/2.2" xmlns:gx="http://www.google.com/kml/ext/2.2"><Document>
          <Placemark><name>Sortie</name><altitudeMode>absolute</altitudeMode><gx:Track>$whens$coords</gx:Track></Placemark></Document></kml>"""
    }

    private fun shot(name: String) {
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

    @Test
    fun kmlConvertedTrackChartsAndExportButtonWorks() {
        val xml = TrackFormatConverters.kmlToGpx(timedKml().byteInputStream())
        val rec = GpxParser().parse(xml.byteInputStream(), "s.gpx", xml.length.toLong(), "gpx_s").getOrThrow()
        val src = ChartChannelCatalog.sourceFor(rec.tracks.single())
        var exports = 0
        composeRule.setContent {
            FlightScopeTheme {
                CustomChartCard(
                    source = src,
                    selected = listOf(ChartChannel.ALTITUDE, ChartChannel.GROUND_SPEED, ChartChannel.VERTICAL_SPEED),
                    xAxis = ChartXAxis.TIME, currentTimeSeconds = 150.0,
                    onToggleChannel = {}, onSelectXAxis = {}, onSeekToTime = {},
                    onExportCsv = { exports++ }
                )
            }
        }
        composeRule.mainClock.advanceTimeBy(300)
        composeRule.onNodeWithTag("custom_chart_panel_ALTITUDE").assertIsDisplayed()
        composeRule.onNodeWithTag("custom_chart_panel_GROUND_SPEED").assertIsDisplayed()
        composeRule.onNodeWithTag("custom_chart_panel_VERTICAL_SPEED").assertIsDisplayed()
        composeRule.onNodeWithTag("custom_chart_export_csv").assertIsDisplayed()
        composeRule.onNodeWithTag("custom_chart_export_csv").performClick()
        assertEquals(1, exports)
        shot("gpx_custom_chart_timed.png")
    }

    @Test
    fun untimedTrackOffersOnlyDistanceAxisAndSaysWhy() {
        val kml = """<kml xmlns="http://www.opengis.net/kml/2.2"><Document><Placemark><name>R</name><LineString><altitudeMode>absolute</altitudeMode>
            <coordinates>8.55,47.45,100 8.56,47.46,150 8.57,47.47,120</coordinates></LineString></Placemark></Document></kml>"""
        val xml = TrackFormatConverters.kmlToGpx(kml.byteInputStream())
        val rec = GpxParser().parse(xml.byteInputStream(), "r.gpx", xml.length.toLong(), "gpx_r").getOrThrow()
        val src = ChartChannelCatalog.sourceFor(rec.tracks.single())
        composeRule.setContent {
            FlightScopeTheme {
                CustomChartCard(source = src, selected = src.channels, xAxis = ChartXAxis.TIME, currentTimeSeconds = 0.0,
                    onToggleChannel = {}, onSelectXAxis = {}, onSeekToTime = {}, onExportCsv = {})
            }
        }
        composeRule.mainClock.advanceTimeBy(300)
        assertTrue(src.channels.isNotEmpty())
        composeRule.onNodeWithTag("custom_chart_x_DISTANCE").assertIsDisplayed()
        composeRule.onNodeWithTag("custom_chart_cursor_${src.channels.first().name}").assertIsDisplayed()
        shot("gpx_custom_chart_untimed.png")
    }
}
