package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-420dpi")
class ViewportRenderRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `shows empty state across all tabs when no ACMI files are imported`() {
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("viewport_empty_state")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()

        // Empty 3D Scope
        composeRule.onNodeWithTag("flight_viewport_3d").assertIsDisplayed()
        composeRule.onNodeWithTag("viewport_empty_state").assertIsDisplayed()
        composeRule.onNodeWithText("No flight recordings imported yet.").assertIsDisplayed()
        composeRule.onNodeWithTag("viewport_import_acmi_button").assertIsDisplayed()
        composeRule.onNodeWithTag("viewport_import_gpx_button").assertIsDisplayed()

        // Empty Analysis Dashboard
        composeRule.onNodeWithTag("nav_tab_analysis").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("analysis_empty_state").assertIsDisplayed()
        composeRule.onNodeWithText("No flight recordings imported yet.").assertIsDisplayed()
        composeRule.onNodeWithTag("analysis_import_acmi_button").assertIsDisplayed()
        composeRule.onNodeWithTag("analysis_import_gpx_button").assertIsDisplayed()

        // Empty Files Library (ACMI + dedicated GPX section)
        composeRule.onNodeWithTag("nav_tab_library").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("browse_acmi_file_button").assertIsDisplayed()
        composeRule.onNodeWithTag("browse_gpx_file_button").assertIsDisplayed()
        composeRule.onNodeWithTag("library_empty_state").assertIsDisplayed()
        composeRule.onNodeWithText("No flight recordings imported yet.").assertIsDisplayed()
        composeRule.onNodeWithTag("empty_import_acmi_button").assertIsDisplayed()
        composeRule.onNodeWithTag("gpx_recordings_section").assertIsDisplayed()
    }
}
