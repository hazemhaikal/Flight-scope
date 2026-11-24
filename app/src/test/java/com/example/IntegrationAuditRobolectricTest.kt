package com.example

import android.app.Application
import android.net.Uri
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.data.repository.LocalFlightRepository
import com.example.domain.model.AcmiGpxAssociation
import com.example.domain.model.CompatibilityStatus
import com.example.ui.FlightViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class IntegrationAuditRobolectricTest {

    @Test
    fun `persists real ACMI and GPX files offline, rejects invalid files, and manages manual associations`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val acmiDir = File(app.filesDir, "acmi_library")
        val gpxDir = File(app.filesDir, "gpx_library")
        val assocFile = File(app.filesDir, "acmi_gpx_associations.json")
        acmiDir.deleteRecursively()
        gpxDir.deleteRecursively()
        assocFile.delete()

        val repo = LocalFlightRepository(app)

        val (importedAcmi, importedGpx) = runBlocking(Dispatchers.IO) {
            // 1. Offline initial state must be strictly empty (zero preloaded demo missions)
            assertTrue(repo.loadAllFlights().isEmpty())
            assertTrue(repo.loadAllGpx().isEmpty())
            assertTrue(repo.loadAssociations().isEmpty())

            // 2. Import valid ACMI from URI & preserve original bytes offline
            val tempAcmi = File(app.cacheDir, "audit_flight.txt.acmi").apply {
                writeText(
                    """
                    FileType=text/acmi/tacview
                    FileVersion=2.2
                    0,ReferenceTime=2026-10-05T11:30:00Z
                    0,ReferenceLongitude=8.55000
                    0,ReferenceLatitude=47.45000
                    0,Title=Audit Real Sortie
                    #0.0
                    A01,T=0.0000|0.0000|1500|0|0|0|||0,Name=C172,CallSign=HB-AUD
                    #40.0
                    A01,T=0.0100|0.0100|1700|0|0|0|||45
                    """.trimIndent()
                )
            }
            val acmiRec = repo.importFromUri(Uri.fromFile(tempAcmi)).getOrThrow()
            assertEquals("Audit Real Sortie", acmiRec.title)
            assertTrue(File(acmiDir, acmiRec.fileName).exists())

            // 3. Import valid GPX 1.1 from URI & preserve original bytes offline
            val tempGpx = File(app.cacheDir, "audit_track.gpx").apply {
                writeText(
                    """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <gpx version="1.1">
                      <metadata><name>Audit GPS Track</name></metadata>
                      <trk><trkseg>
                        <trkpt lat="47.4500" lon="8.5500"><ele>1500</ele><time>2026-10-05T11:30:10Z</time></trkpt>
                        <trkpt lat="47.4550" lon="8.5550"><ele>1600</ele><time>2026-10-05T11:30:30Z</time></trkpt>
                      </trkseg></trk>
                    </gpx>
                    """.trimIndent()
                )
            }
            val gpxRec = repo.importGpxFromUri(Uri.fromFile(tempGpx)).getOrThrow()
            assertEquals("Audit GPS Track", gpxRec.title)
            assertTrue(File(gpxDir, gpxRec.fileName).exists())

            // 4. Reject invalid ACMI & GPX files without writing junk to library directories
            val badFile = File(app.cacheDir, "corrupt_input.dat").apply {
                writeText("NOT_VALID_TELEMETRY_CONTENT")
            }
            assertTrue(repo.importFromUri(Uri.fromFile(badFile)).isFailure)
            assertTrue(repo.importGpxFromUri(Uri.fromFile(badFile)).isFailure)
            assertEquals(1, acmiDir.listFiles()?.size ?: 0)
            assertEquals(1, gpxDir.listFiles()?.size ?: 0)

            // 5. Fresh repository instance loads persisted offline data + manual associations
            val repoReloaded = LocalFlightRepository(app)
            assertEquals(1, repoReloaded.loadAllFlights().size)
            assertEquals(1, repoReloaded.loadAllGpx().size)

            repoReloaded.saveAssociation(
                AcmiGpxAssociation(
                    acmiRecordingId = acmiRec.id,
                    gpxRecordingId = gpxRec.id,
                    syncByTimestamp = true
                )
            )
            val loadedAssoc = repoReloaded.loadAssociations()
            assertEquals(gpxRec.id, loadedAssoc[acmiRec.id]?.gpxRecordingId)

            acmiRec to gpxRec
        }

        // 6. Verify FlightViewModel synchronized UTC playback + seek (idling Android MainLooper properly)
        val vm = FlightViewModel(app)
        val deadline = System.currentTimeMillis() + 5_000L
        while (vm.uiState.value.isLoading && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(15L)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val stateAtStart = vm.uiState.value
        assertFalse(stateAtStart.isLoading)
        assertEquals(importedAcmi.id, stateAtStart.activeFlight?.id)
        assertEquals(CompatibilityStatus.SYNC_COMPATIBLE, stateAtStart.compatibilityReport?.status)
        assertTrue(stateAtStart.canOverlayGpxInScene)
        // At t=0 (11:30:00Z), GPX starts at 11:30:10Z -> currentGpxPoint must be null
        assertNull(stateAtStart.currentGpxPoint)

        // Seek to t=20s (11:30:20Z -> midpoint of GPX 1500m..1600m)
        vm.seekTo(20.0)
        val midPoint = vm.uiState.value.currentGpxPoint
        assertNotNull(midPoint)
        assertEquals(1550.0, midPoint!!.elevationMeters!!, 1.0)

        // Deleting local ACMI cleans up both file and its association
        runBlocking(Dispatchers.IO) {
            val repoCleanup = LocalFlightRepository(app)
            assertTrue(repoCleanup.deleteLocalFlight(importedAcmi.id))
            assertFalse(File(acmiDir, importedAcmi.fileName).exists())
            assertTrue(repoCleanup.loadAssociations().isEmpty())
            assertTrue(repoCleanup.deleteLocalGpx(importedGpx.id))
            assertFalse(File(gpxDir, importedGpx.fileName).exists())
        }
    }
}
