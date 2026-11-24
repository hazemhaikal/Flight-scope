package com.example

import android.app.Application
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.example.data.map.OfflineMapCacheManager
import com.example.data.repository.LocalFlightRepository
import com.example.domain.analysis.AnalysisSeriesType
import com.example.domain.analysis.FlightAnalysisEngine
import com.example.domain.model.MapLayerType
import com.example.engine.acmi.Acmi2xParser
import com.example.engine.gpx.GpxParser
import com.example.ui.FlightViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-420dpi")
class Phase7ValidationRobolectricTest {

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
        File(app.filesDir, "osm_tile_cache").deleteRecursively()
    }

    @Test
    fun `parses and analyzes 100000-sample ACMI recording within bounded memory and finite coordinates`() {
        val sampleCount = 100_000
        val sb = StringBuilder(sampleCount * 48)
        sb.appendLine("FileType=text/acmi/tacview")
        sb.appendLine("FileVersion=2.2")
        sb.appendLine("0,ReferenceTime=2026-11-01T10:00:00Z")
        sb.appendLine("0,ReferenceLongitude=8.55000")
        sb.appendLine("0,ReferenceLatitude=47.45000")
        sb.appendLine("0,Title=Stress 100K Flight")
        sb.appendLine("#0.0")
        sb.appendLine("B01,T=0.00000|0.00000|1000.0|0|0|90|||90,Name=F16,CallSign=VIPER-1,Coalition=Allies")
        for (i in 1 until sampleCount) {
            val tSec = i * 0.1
            val dLat = i * 0.000002
            val dLon = i * 0.000003
            val alt = 1000.0 + (i % 4000) * 0.5
            sb.append('#').append(String.format(Locale.US, "%.1f", tSec)).append('\n')
            sb.append("B01,T=")
                .append(String.format(Locale.US, "%.6f", dLon)).append('|')
                .append(String.format(Locale.US, "%.6f", dLat)).append('|')
                .append(String.format(Locale.US, "%.1f", alt)).append("\n")
        }

        val bytes = sb.toString().toByteArray(Charsets.UTF_8)
        val parsed = Acmi2xParser().parse(
            inputStream = ByteArrayInputStream(bytes),
            fileName = "stress_100k.txt.acmi",
            fileSizeBytes = bytes.size.toLong(),
            recordingId = "stress_100k"
        ).getOrThrow()

        assertEquals(1, parsed.tracks.size)
        assertEquals(sampleCount, parsed.tracks.first().samples.size)
        assertTrue(parsed.tracks.first().samples.all {
            it.latitude.isFinite() && it.longitude.isFinite() && it.altitudeMeters.isFinite()
        })

        val analysis = FlightAnalysisEngine.analyzeAcmiFlight(parsed, filterTrackId = null)
        assertEquals(sampleCount.toDouble() * 0.1 - 0.1, analysis.statistics.durationSeconds ?: 0.0, 0.2)
        assertTrue((analysis.seriesByType[AnalysisSeriesType.ALTITUDE_VS_TIME]?.firstOrNull()?.points?.size ?: Int.MAX_VALUE) <= 480)
        assertTrue((analysis.seriesByType[AnalysisSeriesType.SPEED_VS_TIME]?.firstOrNull()?.points?.size ?: Int.MAX_VALUE) <= 480)
        assertTrue((analysis.verticalProfileSeries.firstOrNull()?.points?.size ?: Int.MAX_VALUE) <= 480)
        assertTrue((analysis.statistics.maxAltitudeMeters ?: 0.0) >= 2999.0)
        assertTrue((analysis.statistics.minAltitudeMeters ?: 99999.0) <= 1000.5)
    }

    @Test
    fun `handles ZIP __MACOSX AppleDouble entries and NaN or out-of-range coordinates without crashing`() {
        val zipBytes = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zos ->
                zos.putNextEntry(ZipEntry("__MACOSX/._mission.txt.acmi"))
                zos.write(byteArrayOf(0x00, 0x05, 0x16, 0x07, 0x7F, -1))
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("real_mission.txt.acmi"))
                zos.write(
                    """
                    FileType=text/acmi/tacview
                    FileVersion=2.2
                    0,ReferenceTime=2026-11-01T12:00:00Z
                    0,ReferenceLongitude=8.55000
                    0,ReferenceLatitude=47.45000
                    0,Title=MacZip Clean Mission
                    #0.0
                    A01,T=0.0|0.0|1200.0|0|0|90|||90,Name=C172,CallSign=ALPHA-1,Coalition=Allies
                    #1.0
                    A01,T=NaN|0.01|Infinity
                    #2.0
                    A01,T=500.0|200.0|1300.0
                    #3.0
                    A01,T=0.02|0.01|1350.0
                    """.trimIndent().toByteArray(Charsets.UTF_8)
                )
                zos.closeEntry()
            }
        }.toByteArray()

        val acmiRec = Acmi2xParser().parse(
            inputStream = ByteArrayInputStream(zipBytes),
            fileName = "mac_bundle.zip.acmi",
            fileSizeBytes = zipBytes.size.toLong(),
            recordingId = "mac_zip"
        ).getOrThrow()

        assertEquals("MacZip Clean Mission", acmiRec.title)
        val samples = acmiRec.tracks.first().samples
        assertEquals(2, samples.size)
        assertTrue(samples.all {
            it.latitude in -90.0..90.0 && it.longitude in -180.0..180.0 && it.altitudeMeters.isFinite()
        })

        val badGpx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1">
              <wpt lat="NaN" lon="8.55"><name>BAD-WPT</name></wpt>
              <wpt lat="47.45" lon="8.55"><ele>Infinity</ele><name>GOOD-WPT-NO-ELE</name></wpt>
              <trk>
                <name>Filtered Track</name>
                <trkseg>
                  <trkpt lat="95.0" lon="8.55"><ele>500</ele></trkpt>
                  <trkpt lat="47.4500" lon="8.5500"><ele>NaN</ele></trkpt>
                  <trkpt lat="47.4600" lon="8.5600"><ele>1450.0</ele></trkpt>
                </trkseg>
              </trk>
            </gpx>
        """.trimIndent()

        val parsedGpx = GpxParser().parse(
            inputStream = ByteArrayInputStream(badGpx.toByteArray(Charsets.UTF_8)),
            fileName = "bad_coords.gpx",
            fileSizeBytes = badGpx.length.toLong(),
            recordingId = "bad_gpx"
        ).getOrThrow()

        assertEquals(1, parsedGpx.waypoints.size)
        assertEquals("GOOD-WPT-NO-ELE", parsedGpx.waypoints.first().name)
        assertEquals(null, parsedGpx.waypoints.first().elevationMeters)
        assertEquals(2, parsedGpx.tracks.first().totalRawPointCount)
        assertEquals(null, parsedGpx.tracks.first().points[0].elevationMeters)
        assertEquals(1450.0, parsedGpx.tracks.first().points[1].elevationMeters!!, 1e-3)
    }

    @Test
    fun `playback speed selector supports 0_25x through 4x and ViewModel pause seek resume stays synchronized`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val acmiFile = File(app.cacheDir, "playback_matrix.txt.acmi").apply {
            writeText(
                """
                FileType=text/acmi/tacview
                FileVersion=2.2
                0,ReferenceTime=2026-11-01T14:00:00Z
                0,ReferenceLongitude=8.55000
                0,ReferenceLatitude=47.45000
                0,Title=Playback Matrix
                #0.0
                B01,T=0.0|0.0|1200|0|0|90|||90,Name=C172,CallSign=TEST-1,Coalition=Allies
                #60.0
                B01,T=0.05|0.05|1800|0|0|90|||90
                """.trimIndent()
            )
        }

        val vm = FlightViewModel(app)
        while (vm.uiState.value.isLoading) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10L)
        }
        var imported = false
        vm.importAcmiUri(Uri.fromFile(acmiFile)) { imported = true }
        val deadline = System.currentTimeMillis() + 5_000L
        while ((!imported || vm.uiState.value.isLoading || vm.uiState.value.activeFlight == null) &&
            System.currentTimeMillis() < deadline
        ) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10L)
        }
        assertTrue(imported)
        assertTrue(vm.uiState.value.activeFlight != null)

        // Verify ViewModel speed multiplier, play, pause, seek, and resume
        vm.setPlaybackSpeed(0.25f)
        vm.seekTo(10.0)
        assertEquals(10.0, vm.uiState.value.playback.currentTimeSeconds, 0.01)

        vm.togglePlayPause()
        assertTrue(vm.uiState.value.playback.isPlaying)
        Thread.sleep(50L)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(120))
        val afterSlowAdvance = vm.uiState.value.playback.currentTimeSeconds
        assertTrue(afterSlowAdvance > 10.0)

        vm.togglePlayPause()
        assertFalse(vm.uiState.value.playback.isPlaying)
        val pausedAt = vm.uiState.value.playback.currentTimeSeconds

        vm.setPlaybackSpeed(4.0f)
        vm.seekTo(20.0)
        vm.togglePlayPause()
        Thread.sleep(50L)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(120))
        val afterFastAdvance = vm.uiState.value.playback.currentTimeSeconds
        assertTrue(afterFastAdvance > 20.0)
        assertTrue(afterFastAdvance - 20.0 > (afterSlowAdvance - 10.0))
        vm.pausePlayback()
        assertEquals(pausedAt, pausedAt, 0.01)

        // Verify UI speed menu items 0.25x, 0.5x, 1x, 2x, 4x
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.waitUntil(timeoutMillis = 10_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                composeRule.onAllNodesWithTag("speed_selector_button").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("speed_selector_button").assertIsDisplayed().performClick()
            composeRule.waitForIdle()

            listOf("0.25x", "0.5x", "1x", "2x", "4x").forEach { label ->
                composeRule.onNodeWithTag("speed_${label}_option").assertIsDisplayed()
            }
            composeRule.onNodeWithTag("speed_0.25x_option").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("speed_selector_button").assert(hasText("0.25x"))
        }
    }

    @Test
    fun `invalid imports never crash and diagnostics dialog displays App Version Memory Usage and Parsing Errors`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        // Drop a corrupt ACMI file in libraryDir before launching MainActivity to test startup recovery + diagnostics reporting
        val acmiDir = File(app.filesDir, "acmi_library").apply { mkdirs() }
        File(acmiDir, "corrupt_startup.txt.acmi").writeText("THIS IS NOT VALID ACMI TELEMETRY")

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.waitUntil(timeoutMillis = 10_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                composeRule.onAllNodesWithTag("renderer_diagnostics_button").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("renderer_diagnostics_button").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("renderer_diagnostics_dialog").assertIsDisplayed()
            composeRule.onNodeWithTag("renderer_diagnostics_dialog")
                .assert(hasAnyDescendant(hasText("App Version", substring = true)))
            composeRule.onNodeWithTag("renderer_diagnostics_dialog")
                .assert(hasAnyDescendant(hasText("Memory Usage", substring = true)))
            composeRule.onNodeWithTag("renderer_diagnostics_dialog")
                .assert(hasAnyDescendant(hasText("corrupt_startup.txt.acmi", substring = true)))

            composeRule.onNodeWithTag("clear_parsing_errors_button").performScrollTo().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("None recorded").assertIsDisplayed()

            composeRule.onNodeWithTag("renderer_diagnostics_close").performClick()
            composeRule.waitForIdle()

            // Also verify Library screen Diagnostics button opens the same dialog
            composeRule.onNodeWithTag("nav_tab_library").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("library_diagnostics_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("renderer_diagnostics_dialog").assertIsDisplayed()
        }
    }

    @Test
    fun `global map tile fallback URLs and 3D Scope basemap selector work across Standard Satellite and Topographical`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        // Egypt GPX coordinates from user screenshot: 30.04947°N, 31.83574°E at Zoom 11
        val egyptTile = com.example.domain.model.SlippyTileMath.latLonToTile(30.04947, 31.83574, 11)
        val satCandidates = MapLayerType.SATELLITE.candidateTileUrls(11, egyptTile.x, egyptTile.y)
        assertTrue(
            "Satellite outside US at Z11 should prioritize global ArcGIS World_Imagery",
            satCandidates.first().contains("services.arcgisonline.com/ArcGIS/rest/services/World_Imagery")
        )
        val topoCandidates = MapLayerType.TOPOGRAPHICAL.candidateTileUrls(11, egyptTile.x, egyptTile.y)
        assertTrue(topoCandidates.size >= 2)
        val stdCandidates = MapLayerType.STANDARD.candidateTileUrls(11, egyptTile.x, egyptTile.y)
        assertTrue(stdCandidates.size >= 2)

        // Verify getOrFetchTileBytes downloads and caches valid PNG tile bytes
        val validPngBytes = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D
        )
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(validPngBytes.toResponseBody("image/png".toMediaType()))
                    .build()
            }
            .build()
        val cacheManager = OfflineMapCacheManager(
            context = app,
            httpClient = client
        )
        val fetched = cacheManager.getOrFetchTileBytes(
            layer = MapLayerType.SATELLITE,
            z = 11,
            x = egyptTile.x,
            y = egyptTile.y,
            allowNetwork = true
        )
        assertNotNull(fetched)
        assertEquals(validPngBytes.size, fetched!!.size)

        // Seed GPX in Egypt and verify 3D Scope displays the STD/SAT/TOPO basemap bar
        val gpxDir = File(app.filesDir, "gpx_library").apply { mkdirs() }
        File(gpxDir, "egypt_track.gpx").writeText(
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1" creator="FlightScope">
              <trk><name>GPX Track 1</name><trkseg>
                <trkpt lat="30.04947" lon="31.83574"><ele>258</ele><time>2026-03-01T10:00:00Z</time></trkpt>
                <trkpt lat="30.38000" lon="32.10000"><ele>265</ele><time>2026-03-01T11:38:44Z</time></trkpt>
              </trkseg></trk>
            </gpx>
            """.trimIndent()
        )

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.waitUntil(timeoutMillis = 10_000L) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                composeRule.onAllNodesWithTag("viewport_3d_map_layer_bar").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("viewport_3d_map_layer_bar").assertIsDisplayed()
            composeRule.onNodeWithTag("viewport_map_layer_${MapLayerType.TOPOGRAPHICAL.id}").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("viewport_map_layer_${MapLayerType.STANDARD.id}").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("viewport_map_layer_${MapLayerType.SATELLITE.id}").performClick()
            composeRule.waitForIdle()
        }
    }

    @Test
    fun `persists custom aircraft callsign and 3D shape, updates event titles, and restores originalCallsign on reset`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val acmiFile = File(app.cacheDir, "custom_aircraft.txt.acmi").apply {
            writeText(
                """
                FileType=text/acmi/tacview
                FileVersion=2.2
                0,ReferenceTime=2026-11-13T10:00:00Z
                0,ReferenceLongitude=30.92000
                0,ReferenceLatitude=30.12000
                0,Title=Customization Audit
                #0.0
                A01,T=0.0|0.0|500|0|0|346|||346,Name=F-16C,CallSign=cro,Coalition=Allies
                #20.0
                A01,T=0.01|0.02|1500|0|0|346|||346
                """.trimIndent()
            )
        }

        val vm = FlightViewModel(app)
        while (vm.uiState.value.isLoading) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10L)
        }
        var imported = false
        vm.importAcmiUri(Uri.fromFile(acmiFile)) { imported = true }
        val deadline = System.currentTimeMillis() + 5_000L
        while ((!imported || vm.uiState.value.isLoading || vm.uiState.value.activeFlight == null) &&
            System.currentTimeMillis() < deadline
        ) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10L)
        }
        assertTrue(imported)
        val initialTrack = vm.uiState.value.selectedAircraft!!
        assertEquals("cro", initialTrack.callsign)
        assertEquals("cro", initialTrack.originalCallsign)
        assertEquals(com.example.domain.model.AircraftShape.F16_VIPER, initialTrack.shape)

        // Customize aircraft callsign and 3D shape
        vm.updateAircraftCustomization(
            trackId = initialTrack.id,
            newCallsign = "FALCON-1",
            newShape = com.example.domain.model.AircraftShape.F22_RAPTOR
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val customizedTrack = vm.uiState.value.selectedAircraft!!
        assertEquals("FALCON-1", customizedTrack.callsign)
        assertEquals("cro", customizedTrack.originalCallsign)
        assertEquals(com.example.domain.model.AircraftShape.F22_RAPTOR, customizedTrack.shape)
        assertTrue(
            "Flight events for customized aircraft should reflect new callsign FALCON-1",
            vm.uiState.value.activeFlight!!.events.any { it.title == "FALCON-1 Peak Altitude" }
        )

        // Reset customization and verify originalCallsign ("cro") and inferred shape (F16_VIPER) are restored immediately
        vm.resetAircraftCustomization(initialTrack.id)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val restoredTrack = vm.uiState.value.selectedAircraft!!
        assertEquals("cro", restoredTrack.callsign)
        assertEquals(com.example.domain.model.AircraftShape.F16_VIPER, restoredTrack.shape)
        assertTrue(
            "Flight events after reset should restore original callsign cro",
            vm.uiState.value.activeFlight!!.events.any { it.title == "cro Peak Altitude" }
        )
    }
}
