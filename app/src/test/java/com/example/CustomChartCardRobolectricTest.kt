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
@Config(sdk = [36], qualifiers = "w411dp-h1500dp-xxhdpi")
class CustomChartCardRobolectricTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun track(): AircraftTrack {
        val samples = (0..120).map { i ->
            val t = i * 5.0
            TelemetrySample(
                timestampSeconds = t, latitude = 30.0 + i * 0.001, longitude = -31.0 - i * 0.001,
                altitudeMeters = 1000.0 + 400 * Math.sin(i / 15.0), radarAltMeters = null,
                tasKnots = 300.0, iasKnots = Double.NaN, mach = Double.NaN, headingDeg = 90.0,
                pitchDeg = 8 * Math.sin(i / 10.0), rollDeg = 30 * Math.sin(i / 8.0),
                verticalSpeedFpm = 100.0, gLoad = 1.0 + (i % 20) / 20.0, fuelPercent = if (i in 50..60) null else 90.0 - i * 0.3,
                recordedTasKnots = if (i in 50..60) null else 280.0 + 40 * Math.sin(i / 12.0),
                hasRecordedPitch = true, hasRecordedRoll = true,
                groundSpeedKnots = 250.0 + i, hasRecordedGs = i >= 60
            )
        }
        return AircraftTrack("a", "VIPER-1", "F-16C", "", Coalition.BLUE, TrackColorRole.entries.first(), samples)
    }

    @Test
    fun cardOffersOnlyRecordedPropertiesAndRendersPanels() = runCard("custom_chart_card.png")

    @Test
    @Config(sdk = [36], qualifiers = "w320dp-h1900dp-xxhdpi")
    fun narrowPhoneWidthRendersAllChipsAndAxes() = runCard("custom_chart_card_narrow.png")

    private fun runCard(shotName: String) {
        val selected = mutableStateOf(listOf(ChartChannel.ALTITUDE, ChartChannel.TAS, ChartChannel.G_LOAD, ChartChannel.GROUND_SPEED))
        val x = mutableStateOf(ChartXAxis.TIME)
        composeRule.setContent {
            FlightScopeTheme {
                CustomChartCard(
                    source = com.example.domain.analysis.ChartChannelCatalog.sourceFor(track()), selected = selected.value, xAxis = x.value, currentTimeSeconds = 120.0,
                    onToggleChannel = { ch -> selected.value = if (ch in selected.value) selected.value - ch else selected.value + ch },
                    onSelectXAxis = { x.value = it }, onSeekToTime = {}
                )
            }
        }
        composeRule.mainClock.advanceTimeBy(300)
        composeRule.onNodeWithTag("custom_chart_panel_ALTITUDE").assertIsDisplayed()
        composeRule.onNodeWithTag("custom_chart_panel_TAS").assertIsDisplayed()
        composeRule.onNodeWithTag("custom_chart_panel_G_LOAD").assertIsDisplayed()
        composeRule.onNodeWithTag("custom_chart_chip_PITCH").assertIsDisplayed()
        composeRule.onNodeWithTag("custom_chart_chip_MACH".also { }).let {
            try { it.assertIsDisplayed(); throw AssertionError("MACH must not be offered") } catch (e: AssertionError) {
                if (e.message == "MACH must not be offered") throw e
            }
        }
        composeRule.onNodeWithTag("custom_chart_chip_TAS").performClick()
        composeRule.mainClock.advanceTimeBy(300)
        assertEquals(listOf(ChartChannel.ALTITUDE, ChartChannel.G_LOAD, ChartChannel.GROUND_SPEED), selected.value)
        composeRule.onNodeWithTag("custom_chart_chip_PITCH").performClick()
        composeRule.onNodeWithTag("custom_chart_chip_TAS").performClick()
        composeRule.mainClock.advanceTimeBy(300)
        composeRule.onNodeWithTag("custom_chart_cursor_TAS").assertIsDisplayed()
        composeRule.onNodeWithTag("custom_chart_chip_FUEL").assertIsDisplayed()

        val view = composeRule.activity.window.decorView
        val dm = composeRule.activity.resources.displayMetrics
        val w = dm.widthPixels; val h = dm.heightPixels
        view.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, w, h)
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        c.drawColor(android.graphics.Color.rgb(8, 12, 18))
        view.draw(c)
        val dir = File("build/ui-shots").apply { mkdirs() }
        FileOutputStream(File(dir, shotName)).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }
}
