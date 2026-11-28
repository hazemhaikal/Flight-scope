package com.example

import android.app.Application
import android.net.Uri
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.domain.analysis.ChartChannel
import com.example.ui.FlightViewModel
import com.example.ui.LibraryStatusMessage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ChartCsvExportViewModelRobolectricTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()

    @After
    fun cleanup() {
        File(app.filesDir, "acmi_library").deleteRecursively()
        File(app.filesDir, "gpx_library").deleteRecursively()
        File(app.filesDir, "acmi_gpx_associations.json").delete()
    }

    private fun idleUntil(timeoutMs: Long = 8000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!cond() && System.currentTimeMillis() < end) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private val gpx = """<?xml version="1.0"?><gpx version="1.1" creator="t" xmlns="http://www.topografix.com/GPX/1/1"><trk><name>Test Run</name><trkseg>
        <trkpt lat="30.000" lon="31.000"><ele>100</ele><time>2026-01-01T00:00:00Z</time></trkpt>
        <trkpt lat="30.001" lon="31.000"><ele>110</ele><time>2026-01-01T00:00:10Z</time></trkpt>
        <trkpt lat="30.002" lon="31.000"><ele>105</ele><time>2026-01-01T00:00:20Z</time></trkpt></trkseg></trk></gpx>"""

    private fun loadedVm(): FlightViewModel {
        val vm = FlightViewModel(app)
        idleUntil { !vm.uiState.value.isLoading }
        val f = File(app.cacheDir, "vm_chart.gpx").apply { writeText(gpx) }
        vm.importGpxUri(Uri.fromFile(f)) {}
        idleUntil { vm.uiState.value.activeStandaloneGpx != null }
        assertTrue("GPX should be active", vm.uiState.value.activeStandaloneGpx != null)
        vm.clearStatusMessage()
        return vm
    }

    @Test
    fun exportWritesSelectedPropertiesToTheChosenFile() {
        val vm = loadedVm()
        vm.toggleCustomChartChannel(ChartChannel.GROUND_SPEED)
        app.cacheDir.mkdirs()
        val out = File(app.cacheDir, "chart_out.csv").apply { delete() }
        vm.exportChartCsv(Uri.fromFile(out))
        idleUntil { vm.uiState.value.statusMessage != null }
        val msg = vm.uiState.value.statusMessage
        assertTrue("expected success, got $msg", msg is LibraryStatusMessage.Success)
        val lines = out.readText().trim().lines()
        assertEquals(4, lines.size)
        assertEquals("sample,time_s,distance_km,Elevation (datum not stated) (m) [RECORDED],Ground speed (kt) [FROM POSITION]", lines[0])
        assertTrue(lines[1].startsWith("1,0.000,0.0000,100.00,"))
        assertEquals("", lines[1].split(",")[4])
        assertTrue(lines[2].split(",")[4].toDouble() > 0.0)
        assertEquals("Test_Run_chart_data.csv", vm.suggestedChartExportName())
    }

    @Test
    fun unwritableDestinationReportsAnErrorAndLeavesNoFile() {
        val vm = loadedVm()
        val bad = File(app.cacheDir, "no_such_dir/deeper/out.csv")
        vm.exportChartCsv(Uri.fromFile(bad))
        idleUntil { vm.uiState.value.statusMessage != null }
        val msg = vm.uiState.value.statusMessage
        assertTrue("expected error, got $msg", msg is LibraryStatusMessage.Error)
        assertFalse(bad.exists())
    }

    @Test
    fun exportWithNothingLoadedReportsAnError() {
        val vm = FlightViewModel(app)
        idleUntil { !vm.uiState.value.isLoading }
        vm.exportChartCsv(Uri.fromFile(File(app.cacheDir, "never.csv")))
        idleUntil { vm.uiState.value.statusMessage != null }
        assertTrue(vm.uiState.value.statusMessage is LibraryStatusMessage.Error)
        assertFalse(File(app.cacheDir, "never.csv").exists())
    }

    @Test
    fun measurePointsFlowThroughViewModelAndMeasureOnRealGpxSource() {
        val vm = loadedVm()
        vm.setMeasurePointA(0)
        vm.setMeasurePointB(2)
        val st = vm.uiState.value
        assertEquals(0, st.measureIndexA)
        assertEquals(2, st.measureIndexB)
        val src = com.example.ui.chartSourceFor(st)!!
        val m = com.example.domain.analysis.MeasurementEngine.measure(src, st.measureIndexA!!, st.measureIndexB!!)!!
        assertEquals(0.2224, m.distanceKm, 0.001)
        assertEquals(0.0, m.bearingDeg!!, 0.01)
        assertEquals(5.0, m.altitudeDiffM!!, 0.001)
        assertEquals(20.0, m.elapsedSeconds!!, 0.001)
        // an out-of-range index from stale state must not crash the engine
        assertEquals(null, com.example.domain.analysis.MeasurementEngine.measure(src, 0, 99))
    }

    @Test
    fun aircraftSizeAndGroundModeCycleThroughViewModel() {
        val vm = FlightViewModel(app)
        idleUntil { !vm.uiState.value.isLoading }
        assertEquals(1.0f, vm.uiState.value.playback.aircraftScaleMultiplier, 0f)
        vm.cycleAircraftScaleMultiplier()
        assertEquals(com.example.engine.render3d.AircraftScale.MODE_TRUE, vm.uiState.value.playback.aircraftScaleMultiplier, 0f)
        assertEquals(com.example.domain.model.GroundCalibrationMode.AUTO_AGL, vm.uiState.value.playback.groundCalibrationMode)
        vm.cycleGroundCalibrationMode(); vm.cycleGroundCalibrationMode()
        assertEquals("RAW ALT, FLAT GND", vm.uiState.value.playback.groundCalibrationMode.shortLabel)
    }
}
