package com.example

import android.app.Application
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.example.data.repository.LocalFlightRepository
import com.example.domain.model.AcmiGpxAssociation
import com.example.ui.FlightViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
class Phase4VisualizationRobolectricTest {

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
    }

    @Test
    fun `visualizes real imported ACMI lifecycle, multi-track GPX with routes and waypoints, and 3D diagnostics`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        File(app.filesDir, "acmi_library").deleteRecursively()
        File(app.filesDir, "gpx_library").deleteRecursively()
        File(app.filesDir, "acmi_gpx_associations.json").delete()

        runBlocking(Dispatchers.IO) {
            val repo = LocalFlightRepository(app)
            val acmiFile = File(app.cacheDir, "phase4_real.txt.acmi").apply {
                writeText(
                    """
                    FileType=text/acmi/tacview
                    FileVersion=2.2
                    0,ReferenceTime=2026-10-05T11:30:00Z
                    0,ReferenceLongitude=8.55000
                    0,ReferenceLatitude=47.45000
                    0,Title=Zurich Phase4 Real
                    #0.0
                    B01,T=0.0000|0.0000|1500|0|0|0|||90,Name=C172,CallSign=VIPER-1,Coalition=Allies
                    #10.0
                    B01,T=0.0100|0.0000|1600|0|0|0|||90
                    A01,T=0.0050|0.0050|2200|0|0|180|||180,Name=F5,CallSign=BANDIT-1,Coalition=Enemies
                    #30.0
                    B01,T=0.0300|0.0000|1800|0|0|0|||90
                    A01,T=0.0050|-0.0050|2400|0|0|180|||180
                    #30.5
                    -A01
                    #50.0
                    B01,T=0.0500|0.0000|2000|0|0|0|||90
                    """.trimIndent()
                )
            }
            val acmiRec = repo.importFromUri(Uri.fromFile(acmiFile)).getOrThrow()

            val gpxFile = File(app.cacheDir, "phase4_multi.gpx").apply {
                writeText(
                    """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <gpx version="1.1">
                      <metadata><name>Alpine Multi-Track</name></metadata>
                      <wpt lat="47.4500" lon="8.5500"><ele>430</ele><name>LSZH</name></wpt>
                      <wpt lat="47.4700" lon="8.5600"><name>CHECK-1</name></wpt>
                      <trk>
                        <name>Track Alpha</name>
                        <trkseg>
                          <trkpt lat="47.4500" lon="8.5500"><ele>1500</ele><time>2026-10-05T11:30:00Z</time></trkpt>
                          <trkpt lat="47.4600" lon="8.5500"><ele>1700</ele><time>2026-10-05T11:30:40Z</time></trkpt>
                        </trkseg>
                      </trk>
                      <rte>
                        <name>IFR Corridor</name>
                        <rtept lat="47.4500" lon="8.5500"><ele>2000</ele></rtept>
                        <rtept lat="47.4800" lon="8.5800"><ele>2100</ele></rtept>
                      </rte>
                    </gpx>
                    """.trimIndent()
                )
            }
            val gpxRec = repo.importGpxFromUri(Uri.fromFile(gpxFile)).getOrThrow()
            repo.saveAssociation(
                AcmiGpxAssociation(
                    acmiRecordingId = acmiRec.id,
                    gpxRecordingId = gpxRec.id,
                    syncByTimestamp = true
                )
            )
        }

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.waitUntil(timeoutMillis = 10_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                composeRule.onAllNodesWithTag("aircraft_info_panel").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.waitForIdle()

            // 1. Real recording loaded in 3D Scope (no empty state)
            assertTrue(composeRule.onAllNodesWithTag("viewport_empty_state").fetchSemanticsNodes().isEmpty())
            composeRule.onNodeWithTag("aircraft_info_panel").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("gpx_track_selector_row").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("gpx_track_chip_0").assertIsDisplayed()
            composeRule.onNodeWithTag("gpx_track_chip_1").assertIsDisplayed()

            // Switch GPX track selector from Track Alpha (TRK) -> IFR Corridor (RTE)
            composeRule.onNodeWithTag("gpx_track_chip_1").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("gpx_telemetry_panel").performScrollTo()
            composeRule.onNodeWithText("IFR Corridor").assertIsDisplayed()

            // 2. ACMI object lifecycle UI check: select BANDIT-1 at T+00:00.0 (< #10.0 spawn) -> inactive panel shown
            composeRule.onNodeWithTag("aircraft_chip_BANDIT-1").performScrollTo().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("aircraft_inactive_panel").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("Not yet created", substring = true).assertIsDisplayed()

            // Step +10s forward to T+10s (inside BANDIT-1 active window #10.0..#30.0) -> live telemetry panel appears
            composeRule.onNodeWithTag("timeline_forward_button").performScrollTo().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("aircraft_info_panel").performScrollTo().assertIsDisplayed()

            // Step +30s forward to T+40s (> #30.5 removal) -> inactive removed panel appears (no extrapolated telemetry)
            repeat(3) {
                composeRule.onNodeWithTag("timeline_forward_button").performScrollTo().performClick()
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("aircraft_inactive_panel").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("Removed at", substring = true).assertIsDisplayed()

            // 3. Switch camera preset to TOP DOWN and open 3D Renderer Diagnostics dialog
            composeRule.onNodeWithTag("camera_preset_top").performScrollTo().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("renderer_diagnostics_button").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("renderer_diagnostics_dialog").assertIsDisplayed()
            composeRule.onNodeWithTag("renderer_diagnostics_dialog")
                .assert(hasAnyDescendant(hasText("OpenGL ES Version", substring = true)))
            composeRule.onNodeWithTag("renderer_diagnostics_dialog")
                .assert(hasAnyDescendant(hasText("Loaded Track Vertices", substring = true)))
            // Pre-computed scene vertex counts are populated even without live hardware EGL surface
            assertTrue(composeRule.onAllNodesWithText("Total 0", substring = true).fetchSemanticsNodes().isEmpty())
            composeRule.onNodeWithTag("renderer_diagnostics_dialog")
                .assert(hasAnyDescendant(hasText("TOP DOWN")))
            composeRule.onNodeWithTag("renderer_diagnostics_dialog")
                .assert(hasAnyDescendant(hasText("Rendering Frame Rate", substring = true)))
            composeRule.onNodeWithTag("renderer_diagnostics_dialog")
                .assert(hasAnyDescendant(hasText("GPU Errors", substring = true)))

            composeRule.onNodeWithTag("renderer_diagnostics_close").performClick()
            composeRule.waitForIdle()

            // 4. Open Analysis Dashboard & verify GPX track selector + standalone waypoints card
            composeRule.onNodeWithTag("nav_tab_analysis").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("analysis_lazy_column")
                .performScrollToNode(hasTestTag("associated_gpx_elevation_chart_card"))
            composeRule.onNodeWithTag("analysis_gpx_track_chip_1").assertIsDisplayed()
            composeRule.onNodeWithTag("analysis_lazy_column")
                .performScrollToNode(hasTestTag("gpx_waypoints_card"))
            composeRule.onNodeWithTag("gpx_waypoints_card").assertIsDisplayed()
            composeRule.onNodeWithText("LSZH").assertIsDisplayed()
            composeRule.onNodeWithText("CHECK-1").assertIsDisplayed()
        }
    }

    @Test
    fun `imports large 15000-point GPX via FlightViewModel asynchronously without blocking MainLooper`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        File(app.filesDir, "acmi_library").deleteRecursively()
        File(app.filesDir, "gpx_library").deleteRecursively()
        File(app.filesDir, "acmi_gpx_associations.json").delete()

        val largeGpx = File(app.cacheDir, "async_15k.gpx").apply {
            val sb = StringBuilder(1_050_000)
            sb.append("""<?xml version="1.0" encoding="UTF-8"?><gpx version="1.1"><trk><name>Async 15k</name><trkseg>""")
            for (i in 0 until 15_000) {
                sb.append("""<trkpt lat="47.""").append(10000 + i).append("""" lon="8.5500"><ele>1200</ele></trkpt>""")
            }
            sb.append("</trkseg></trk></gpx>")
            writeText(sb.toString())
        }

        val vm = FlightViewModel(app)
        val settleDeadline = System.currentTimeMillis() + 5_000L
        while (vm.uiState.value.isLoading && System.currentTimeMillis() < settleDeadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10L)
        }

        var callbackFired = false
        vm.importGpxUri(Uri.fromFile(largeGpx)) {
            callbackFired = true
        }

        val importDeadline = System.currentTimeMillis() + 10_000L
        while ((!callbackFired || vm.uiState.value.isLoading) && System.currentTimeMillis() < importDeadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(15L)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertTrue("Async GPX import callback should complete promptly", callbackFired)
        assertFalse(vm.uiState.value.isLoading)
        assertTrue(vm.uiState.value.gpxRecordings.any { it.totalRawPointAllTracks == 15_000 })
    }
}
