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
@Config(sdk = [36], qualifiers = "w411dp-h1100dp-xxhdpi")
class UnitToggleRobolectricTest {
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
    fun togglesSwitchChartAndChipsBetweenAviationAndMetric() {
        com.example.domain.geo.UnitDisplay.system = com.example.domain.geo.UnitSystem.AVIATION
        com.example.domain.geo.CoordinateDisplay.style = com.example.domain.geo.CoordinateStyle.DMS
        val selected = listOf(ChartChannel.ALTITUDE, ChartChannel.GROUND_SPEED)
        composeRule.setContent {
            FlightScopeTheme {
                androidx.compose.foundation.layout.Column {
                    com.example.ui.components.UnitCoordToggles()
                    androidx.compose.material3.Text(com.example.domain.geo.CoordinateDisplay.format(30.0444, 31.2357), color = androidx.compose.ui.graphics.Color.White)
                    CustomChartCard(
                        source = com.example.domain.analysis.ChartChannelCatalog.sourceFor(track()), selected = selected, xAxis = ChartXAxis.DISTANCE, currentTimeSeconds = 120.0,
                        onToggleChannel = {}, onSelectXAxis = {}, onSeekToTime = {}
                    )
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(300)
        shot("units_aviation_dms.png")
        composeRule.onNodeWithTag("toggle_units").performClick()
        composeRule.onNodeWithTag("toggle_coords").performClick()
        composeRule.mainClock.advanceTimeBy(300)
        assertEquals(com.example.domain.geo.UnitSystem.METRIC, com.example.domain.geo.UnitDisplay.system)
        shot("units_metric_utm.png")
        com.example.domain.geo.UnitDisplay.system = com.example.domain.geo.UnitSystem.AVIATION
        com.example.domain.geo.CoordinateDisplay.style = com.example.domain.geo.CoordinateStyle.DMS
    }

    private fun shot(name: String) {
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
        FileOutputStream(File(dir, name)).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }
}
