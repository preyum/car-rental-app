package dev.triplog

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp")
class TripJourneyTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Before fun openOfflineTrips() {
        ui.onNodeWithText("Offline trip log").performScrollTo().performClick()
    }

    private fun awaitText(text: String) {
        ui.waitUntil(10_000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun edit(tag: String, value: String) {
        ui.onNodeWithTag(tag).performScrollTo().performTextReplacement(value)
    }

    private fun tap(tag: String) {
        ui.onNodeWithTag(tag).performScrollTo().performClick()
    }

    @Test fun liveTripCanResumeCorrectAReadingOverrideConfirmAndReopen() {
        awaitText("Start a trip")
        tap("liveTrip")
        edit("startKm", "12000")
        tap("submitEntry")
        awaitText("Resume trip")
        ui.activityRule.scenario.recreate()
        awaitText("Resume trip")
        tap("liveTrip")
        edit("endKm", "11999")
        tap("submitEntry")
        ui.onNodeWithText("Ending reading must be at least the starting reading").assertExists()
        edit("endKm", "12082")
        tap("submitEntry")
        edit("distance", "78")
        if (ui.onAllNodesWithText("Yes").fetchSemanticsNodes().isNotEmpty()) tap("night")
        tap("confirmFare")
        awaitText("Trip receipt")
        ui.onNodeWithTag("savedTotal").assertTextEquals("₹1,728")
        tap("fareBack")
        awaitText("Start a trip")
        ui.onNodeWithText("78 km · ", substring = true).performClick()
        ui.onNodeWithText(" · 82 km", substring = true).assertExists()
        ui.onNodeWithTag("savedTotal").assertTextEquals("₹1,728")
    }

    @Test fun previousTripWithTotalsAndCharges() {
        awaitText("Add previous trip")
        ui.onNodeWithText("Add previous trip").performClick()
        edit("pastHours", "7")
        edit("pastMinutes", "15")
        edit("pastKm", "80")
        tap("submitEntry")
        tap("night")
        ui.onNodeWithText("Add charge").performScrollTo().performClick()
        edit("reason", "Toll")
        edit("amount", "80")
        tap("fareBack")
        edit("pastKm", "82")
        tap("submitEntry")
        ui.onNodeWithTag("fareTotal").assertTextEquals("₹2,072")
        edit("distance", "80")
        tap("confirmFare")
        awaitText("Trip receipt")
        ui.activityRule.scenario.recreate()
        awaitText("Toll")
        ui.onNodeWithTag("savedTotal").assertTextEquals("₹2,040")
    }

    @Test fun localNightCutoffAndMidnightDuration() {
        val start = ZonedDateTime.parse("2026-12-17T22:30:00+05:30[Asia/Kolkata]")
        val atCutoff = Trip(start = start, end = start.plusMinutes(30))
        assertFalse(atCutoff.suggestNight())
        assertTrue(atCutoff.copy(end = start.plusMinutes(31)).suggestNight())
        val overnight = atCutoff.copy(end = start.plusMinutes(105))
        assertTrue(overnight.suggestNight())
        assertEquals(105L, overnight.measuredMinutes)
        assertFalse(Trip(start = start.plusMinutes(210)).suggestNight())
    }
}
