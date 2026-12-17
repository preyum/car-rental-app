package dev.triplog

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp")
class FareScreenTest {
    @get:Rule val screen = createAndroidComposeRule<MainActivity>()

    @Before fun openCalculator() {
        screen.onNodeWithText("Offline trip log").performScrollTo().performClick()
        screen.waitUntil(10_000) {
            screen.onAllNodesWithText("Fare calculator").fetchSemanticsNodes().isNotEmpty()
        }
        screen.onNodeWithText("Fare calculator").performClick()
    }

    private fun field(tag: String, value: String) {
        screen.onNodeWithTag(tag).performScrollTo().performTextReplacement(value)
    }

    private fun tap(text: String) {
        screen.onNodeWithText(text).performScrollTo().performClick()
    }

    @Test fun itemisedQuoteUpdatesAndSurvivesActivityRecreation() {
        field("minutes", "15")
        field("distance", "80")
        screen.onNodeWithTag("night").performScrollTo().performClick()
        tap("Add charge")
        field("reason", "Toll")
        field("amount", "80")
        tap("Add charge")
        screen.onAllNodesWithTag("amount")[1].performScrollTo().performTextReplacement("50")
        screen.onNodeWithTag("fareTotal").assertTextEquals("₹2,090")
        screen.onNodeWithText("Equal extras · charged once").assertExists()
        screen.onNodeWithText("Extra charge").assertExists()

        screen.activityRule.scenario.recreate()
        screen.onNodeWithTag("fareTotal").assertTextEquals("₹2,090")
        screen.onAllNodesWithText("Remove charge")[1].performScrollTo().performClick()
        screen.onNodeWithTag("fareTotal").assertTextEquals("₹2,040")
        field("amount", "82.50")
        screen.onNodeWithTag("night").performScrollTo().performClick()
        screen.onNodeWithTag("fareTotal").assertTextEquals("₹1,842.50")
    }

    @Test fun invalidInputClearsStaleTotalAndCanBeCorrected() {
        field("minutes", "60")
        screen.onNodeWithTag("fareTotal").assertTextEquals("—")
        screen.onNodeWithText("Enter 0 to 59").assertExists()
        field("minutes", "0")
        field("distance", "70.1")
        screen.onNodeWithTag("fareTotal").assertTextEquals("₹1,601.60")
    }
}
