package com.example

import android.app.Application
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.example.data.map.OfflineMapCacheManager
import com.example.data.repository.LocalFlightRepository
import com.example.domain.model.AcmiGpxAssociation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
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
class Phase5MapRobolectricTest {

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
    fun `shows empty state on Map tab when no flight or GPX files are imported`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        cleanupStorage()

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("viewport_empty_state").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("nav_tab_map").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("map_empty_state").assertIsDisplayed()
            composeRule.onNodeWithText("No flight recordings imported yet.").assertIsDisplayed()
            composeRule.onNodeWithTag("map_import_acmi_button").assertIsDisplayed()
            composeRule.onNodeWithTag("map_import_gpx_button").assertIsDisplayed()
        }
    }

    @Test
    fun `renders geographic map with layers, multi-track GPX and ACMI sync, offline indicator, and separate 3D scope`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        cleanupStorage()

        runBlocking(Dispatchers.IO) {
            val repo = LocalFlightRepository(app)
            val acmiFile = File(app.cacheDir, "map_phase5.txt.acmi").apply {
                writeText(
                    """
                    FileType=text/acmi/tacview
                    FileVersion=2.2
                    0,ReferenceTime=2026-10-05T11:30:00Z
                    0,ReferenceLongitude=8.55000
                    0,ReferenceLatitude=47.45000
                    0,Title=Zurich Map Ops
                    #0.0
                    B01,T=0.0000|0.0000|1500|0|0|0|||90,Name=C172,CallSign=VIPER-1,Coalition=Allies
                    #10.0
                    B01,T=0.0100|0.0000|1750|0|0|0|||90
                    A01,T=0.0050|0.0050|2200|0|0|180|||180,Name=F5,CallSign=BANDIT-1,Coalition=Enemies
                    #30.0
                    B01,T=0.0200|0.0100|2000|0|0|0|||90
                    A01,T=0.0050|-0.0050|2400|0|0|180|||180
                    """.trimIndent()
                )
            }
            val acmiRec = repo.importFromUri(Uri.fromFile(acmiFile)).getOrThrow()

            val gpxFile = File(app.cacheDir, "map_phase5.gpx").apply {
                writeText(
                    """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <gpx version="1.1">
                      <metadata><name>Alpine Vector Track</name></metadata>
                      <wpt lat="47.4500" lon="8.5500"><ele>430</ele><name>LSZH</name></wpt>
                      <trk>
                        <name>Track Alpha</name>
                        <trkseg>
                          <trkpt lat="47.4500" lon="8.5500"><ele>1500</ele><time>2026-10-05T11:30:00Z</time></trkpt>
                          <trkpt lat="47.4600" lon="8.5500"><ele>1800</ele><time>2026-10-05T11:30:30Z</time></trkpt>
                        </trkseg>
                      </trk>
                      <rte>
                        <name>Route Sierra</name>
                        <rtept lat="47.4500" lon="8.5500"><ele>1900</ele></rtept>
                        <rtept lat="47.4800" lon="8.5700"><ele>2100</ele></rtept>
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
            // Ensure cache directory starts completely empty so offline mode reports unavailable
            OfflineMapCacheManager(app).clearAllTiles()
        }

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.waitUntil(timeoutMillis = 10_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                composeRule.onAllNodesWithTag("aircraft_info_panel").fetchSemanticsNodes().isNotEmpty()
            }

            // Switch to dedicated Map tab
            composeRule.onNodeWithTag("nav_tab_map").performClick()
            composeRule.waitUntil(timeoutMillis = 10_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                composeRule.onAllNodesWithTag("geographic_map_view").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.waitForIdle()

            // Verify map engine, controls, real recorded position/elevation HUD, and timeline controls
            composeRule.onNodeWithTag("geographic_map_view").assertIsDisplayed()
            composeRule.onNodeWithTag("map_attribution_bar").assertIsDisplayed()
            composeRule.onNodeWithText("OpenStreetMap", substring = true).assertIsDisplayed()
            composeRule.onNodeWithTag("map_zoom_in_button").assertIsDisplayed()
            composeRule.onNodeWithTag("map_zoom_out_button").assertIsDisplayed()
            composeRule.onNodeWithTag("map_fit_bounds_button").assertIsDisplayed()
            composeRule.onNodeWithTag("map_follow_cursor_button").assertIsDisplayed()
            composeRule.onNodeWithTag("map_reset_north_button").assertIsDisplayed()
            composeRule.onNodeWithTag("map_telemetry_strip").assertIsDisplayed()
            composeRule.onNodeWithText("47°27'00.0\"N 8°33'00.0\"E", substring = true).assertIsDisplayed()
            composeRule.onNodeWithText("4,921 ft", substring = true).assertIsDisplayed()

            // On-map Satellite <-> Topographical quick toggle switches osmdroid tile layer & attribution cleanly during playback
            composeRule.onNodeWithTag("map_sat_topo_toggle").assertIsDisplayed()
            composeRule.onNodeWithTag("map_toggle_topographical").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("OpenTopoMap", substring = true).assertIsDisplayed()

            composeRule.onNodeWithTag("map_toggle_satellite").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("USGS The National Map", substring = true).assertIsDisplayed()

            // Synchronized top bar Topographical chip matches the on-map toggle
            composeRule.onNodeWithTag("map_layer_topographical").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("OpenTopoMap", substring = true).assertIsDisplayed()

            // Switch to Satellite layer via top chip -> verify USGS Imagery attribution
            composeRule.onNodeWithTag("map_layer_satellite").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("USGS The National Map", substring = true).assertIsDisplayed()

            // Switch to Elevation layer -> verify Elevation legend displays actual min-max range
            composeRule.onNodeWithTag("map_layer_elevation").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("map_elevation_legend").assertIsDisplayed()
            composeRule.onNodeWithText("1500m – 2400m MSL", substring = true).assertIsDisplayed()

            // Synchronized timeline step updates cursor telemetry (+10s -> 1750 m altitude)
            composeRule.onNodeWithTag("timeline_forward_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("5,741 ft", substring = true).assertIsDisplayed()

            // Flip quickly to Topographical while cursor is advanced during playback
            composeRule.onNodeWithTag("map_toggle_topographical").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("OpenTopoMap", substring = true).assertIsDisplayed()
            composeRule.onNodeWithText("5,741 ft", substring = true).assertIsDisplayed()

            // Multi-track selectors work on Map tab (switch GPX track/route chip)
            composeRule.onNodeWithTag("map_gpx_track_chip_1").performClick()
            composeRule.waitForIdle()

            // Open Offline Map Cache dialog -> verify Force Offline mode & policy controls
            composeRule.onNodeWithTag("map_layer_standard").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("map_offline_cache_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("offline_cache_dialog").assertIsDisplayed()
            // Standard (OSM) blocks bulk offline downloads per OSM policy
            composeRule.onNodeWithTag("map_download_corridor_button").assertIsNotEnabled()
            composeRule.onNodeWithTag("force_offline_switch").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("offline_cache_close_button").performClick()
            composeRule.waitForIdle()

            // With Force Offline active and no cached tiles in region, clear offline unavailability indicator shows
            composeRule.waitUntil(timeoutMillis = 6_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                composeRule.onAllNodesWithTag("map_offline_banner").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("map_offline_banner").assertIsDisplayed()
            composeRule.onNodeWithText("OFFLINE — MAP DATA UNAVAILABLE", substring = true).assertIsDisplayed()

            // Switch to Satellite (USGS Public Domain) and verify Download button is enabled
            composeRule.onNodeWithTag("map_layer_satellite").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("map_offline_cache_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("map_download_corridor_button").assertIsEnabled()
            composeRule.onNodeWithTag("offline_cache_close_button").performClick()
            composeRule.waitForIdle()

            // Switch back to 3D Scope view -> remains separate and synchronized at T+ 00:10.0
            composeRule.onNodeWithTag("map_open_3d_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("flight_viewport_3d").assertIsDisplayed()
            assertTrue(composeRule.onAllNodesWithTag("geographic_map_view").fetchSemanticsNodes().isEmpty())
        }
    }
}
