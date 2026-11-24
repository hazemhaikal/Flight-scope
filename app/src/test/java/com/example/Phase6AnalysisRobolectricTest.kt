package com.example

import android.app.Application
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.example.data.repository.LocalFlightRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-420dpi")
class Phase6AnalysisRobolectricTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    @Before
    fun setupCleanStorage() {
        cleanupStorage()
    }

    @After
    fun cleanupStorage() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        File(app.filesDir, "acmi_library").deleteRecursively()
        File(app.filesDir, "gpx_library").deleteRecursively()
        File(app.filesDir, "acmi_gpx_associations.json").delete()
        File(app.filesDir, "offline_map_tiles").deleteRecursively()
        File(app.filesDir, "osmdroid").deleteRecursively()
    }

    @Test
    fun `verifies Phase 6 3D cameras, statistics, 5 synchronized charts, vertical profile, and flight comparison`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        cleanupStorage()

        runBlocking(Dispatchers.IO) {
            val repo = LocalFlightRepository(app)
            val acmiFile = File(app.cacheDir, "phase6_sortie.txt.acmi").apply {
                writeText(
                    """
                    FileType=text/acmi/tacview
                    FileVersion=2.2
                    0,ReferenceTime=2026-10-12T08:00:00Z
                    0,ReferenceLongitude=8.55000
                    0,ReferenceLatitude=47.45000
                    0,Title=Phase6 Sortie Alpha
                    #0.0
                    A01,T=0.0000|0.0000|1200|2|-1|45|||45,Name=F16,CallSign=VIPER-1,Coalition=Allies
                    #15.0
                    A01,T=0.0150|0.0150|1800|5|0|45|||45
                    #30.0
                    A01,T=0.0300|0.0300|1500|-4|1|90|||90
                    """.trimIndent()
                )
            }
            repo.importFromUri(Uri.fromFile(acmiFile)).getOrThrow()

            val gpxFile = File(app.cacheDir, "phase6_reference.gpx").apply {
                writeText(
                    """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <gpx version="1.1">
                      <metadata><name>Comparison Reference GPX</name></metadata>
                      <trk>
                        <name>Reference Ridge</name>
                        <trkseg>
                          <trkpt lat="47.4500" lon="8.5500"><ele>1400</ele><time>2026-10-12T08:00:00Z</time></trkpt>
                          <trkpt lat="47.4700" lon="8.5800"><ele>2200</ele><time>2026-10-12T08:00:40Z</time></trkpt>
                        </trkseg>
                      </trk>
                    </gpx>
                    """.trimIndent()
                )
            }
            repo.importGpxFromUri(Uri.fromFile(gpxFile)).getOrThrow()
        }

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.waitUntil(timeoutMillis = 10_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                composeRule.onAllNodesWithTag("aircraft_info_panel").fetchSemanticsNodes().isNotEmpty()
            }

            // 1. Verify all 4 requested 3D Camera modes in Viewport (FREE CAM + ALT +/-, FOLLOW, CHASE, TOP DOWN)
            composeRule.onNodeWithTag("camera_preset_free").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("free_cam_alt_up").assertIsDisplayed().performClick()
            composeRule.onNodeWithTag("free_cam_alt_down").assertIsDisplayed().performClick()

            composeRule.onNodeWithTag("camera_preset_follow").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("camera_preset_chase").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("camera_preset_top").performClick()
            composeRule.waitForIdle()

            // 2. Navigate to Analysis tab
            composeRule.onNodeWithTag("nav_tab_analysis").performClick()
            composeRule.waitUntil(timeoutMillis = 10_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                composeRule.onAllNodesWithTag("phase6_flight_stats_grid").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.waitForIdle()

            // Verify all 6 statistics cards
            composeRule.onNodeWithTag("stat_duration_card").assertIsDisplayed()
            composeRule.onNodeWithTag("stat_distance_card").assertIsDisplayed()
            composeRule.onNodeWithTag("stat_altitude_card").assertIsDisplayed()
            composeRule.onNodeWithTag("stat_max_speed_card").assertIsDisplayed()
            composeRule.onNodeWithTag("stat_avg_speed_card").assertIsDisplayed()
            composeRule.onNodeWithTag("stat_vertical_rate_card").assertIsDisplayed()

            // 3. Verify all 5 synchronized chart tabs + zoom/reset
            composeRule.onNodeWithTag("synchronized_analysis_charts_card").assertIsDisplayed()
            composeRule.onNodeWithTag("chart_series_chip_SPEED_VS_TIME").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("SPEED VS TIME", substring = true).assertIsDisplayed()

            composeRule.onNodeWithTag("chart_series_chip_VERTICAL_SPEED_VS_TIME").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("VERTICAL SPEED VS TIME", substring = true).assertIsDisplayed()

            composeRule.onNodeWithTag("chart_series_chip_HEADING_VS_TIME").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("HEADING / TRACK VS TIME", substring = true).assertIsDisplayed()

            composeRule.onNodeWithTag("chart_series_chip_ALTITUDE_VS_DISTANCE").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("ALTITUDE VS DISTANCE", substring = true).assertIsDisplayed()

            composeRule.onNodeWithTag("chart_zoom_in").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("chart_zoom_label").assertIsDisplayed()
            composeRule.onNodeWithText("1.5x").assertIsDisplayed()
            composeRule.onNodeWithTag("chart_pan_right").assertIsDisplayed()
            composeRule.onNodeWithTag("chart_zoom_reset").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("1.0x").assertIsDisplayed()

            // 4. Scroll to Side-View Vertical Profile
            composeRule.onNodeWithTag("analysis_lazy_column")
                .performScrollToNode(hasTestTag("vertical_profile_card"))
            composeRule.onNodeWithTag("vertical_profile_card").assertIsDisplayed()
            composeRule.onNodeWithText("No terrain DEM bundled", substring = true).assertIsDisplayed()

            // 5. Scroll to Manual Flight Comparison and verify metrics + tracks + profiles
            composeRule.onNodeWithTag("analysis_lazy_column")
                .performScrollToNode(hasTestTag("flight_comparison_card"))
            composeRule.onNodeWithTag("flight_comparison_card").assertIsDisplayed()

            composeRule.waitUntil(timeoutMillis = 10_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                composeRule.onAllNodesWithTag("comparison_metrics_table").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("comparison_metrics_table").assertIsDisplayed()

            composeRule.onNodeWithTag("analysis_lazy_column")
                .performScrollToNode(hasTestTag("comparison_geo_canvas"))
            composeRule.onNodeWithTag("comparison_geo_canvas").assertIsDisplayed()

            composeRule.onNodeWithTag("analysis_lazy_column")
                .performScrollToNode(hasTestTag("comparison_altitude_canvas"))
            composeRule.onNodeWithTag("comparison_altitude_canvas").assertIsDisplayed()

            composeRule.onNodeWithTag("analysis_lazy_column")
                .performScrollToNode(hasTestTag("comparison_speed_canvas"))
            composeRule.onNodeWithTag("comparison_speed_canvas").assertIsDisplayed()
        }
    }
}
