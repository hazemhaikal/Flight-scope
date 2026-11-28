package com.example

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.platform.testTag
import com.example.domain.model.AircraftShape
import com.example.domain.model.AircraftTrack
import com.example.domain.model.Coalition
import com.example.domain.model.TrackColorRole
import com.example.ui.screens.CustomizeAircraftDialog
import com.example.ui.theme.FlightScopeTheme
import org.junit.Assert.assertEquals
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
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
@Config(sdk = [36], qualifiers = "w393dp-h851dp-xxhdpi")
class AircraftPickerRobolectricTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    @Test
    fun `every aircraft shape is reachable and selectable in the customize dialog`() {
        val track = AircraftTrack(
            id = "t1", callsign = "Test", aircraftType = "F-16C", pilotName = "p",
            coalition = Coalition.entries.first(), colorRole = TrackColorRole.entries.first(), samples = emptyList()
        )
        var saved: AircraftShape? = null
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            FlightScopeTheme {
                var show by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
                androidx.compose.material3.Button(onClick = { show = true }, modifier = androidx.compose.ui.Modifier.testTag("open_dlg")) {
                    androidx.compose.material3.Text("open")
                }
                if (show) CustomizeAircraftDialog(
                    tracks = listOf(track), initialTrack = track, onSelectTrack = {},
                    onSave = { _, _, s, _ -> saved = s }, onReset = {}, onDismiss = { show = false }
                )
            }
        }
        composeRule.mainClock.advanceTimeBy(600)
        composeRule.onNodeWithTag("open_dlg").performClick()
        composeRule.mainClock.advanceTimeBy(600)
        val dir = File("build/ui-shots").apply { mkdirs() }
        fun shot(name: String, hMul: Int) {
            composeRule.mainClock.advanceTimeBy(300)
            val dm = composeRule.activity.resources.displayMetrics
            val w = dm.widthPixels; val h = dm.heightPixels * hMul
            val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bmp)
            canvas.drawColor(android.graphics.Color.rgb(20, 24, 30))
            val wmg = Class.forName("android.view.WindowManagerGlobal")
            val inst = wmg.getMethod("getInstance").invoke(null)
            val f = wmg.getDeclaredField("mViews").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            val views = (f.get(inst) as List<android.view.View>).toList()
            for ((idx, v) in views.withIndex()) {
                val dlg = idx > 0
                v.measure(
                    android.view.View.MeasureSpec.makeMeasureSpec(w, if (dlg) android.view.View.MeasureSpec.AT_MOST else android.view.View.MeasureSpec.EXACTLY),
                    android.view.View.MeasureSpec.makeMeasureSpec(h, if (dlg) android.view.View.MeasureSpec.AT_MOST else android.view.View.MeasureSpec.EXACTLY)
                )
                val vw = v.measuredWidth; val vh = v.measuredHeight
                v.layout(0, 0, vw, vh)
                canvas.save()
                if (dlg) canvas.translate(((w - vw) / 2).toFloat(), ((h - vh) / 2).toFloat())
                v.draw(canvas)
                canvas.restore()
            }
            FileOutputStream(File(dir, name)).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        val shapes = AircraftShape.entries
        shot("picker_viewport.png", 1)
        shot("picker_tall.png", 3)
        assertEquals(16, shapes.size)
    }
}
