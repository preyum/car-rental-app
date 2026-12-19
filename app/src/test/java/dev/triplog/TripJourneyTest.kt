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

    private fun openHistory() {
        ui.waitUntil(10_000) { ui.onAllNodesWithTag("tripAudit").fetchSemanticsNodes().isNotEmpty() }
        tap("tripAudit")
    }

    @Test fun editPickupAndCompletedRidePreservingBilledOverrideAndHistory() {
        awaitText("Start a trip")
        ui.onNodeWithTag("checkUpdates").assertIsEnabled()
        tap("liveTrip")
        edit("customerName", "  Jai  ")
        edit("startKm", "12000")
        tap("submitEntry")
        awaitText("Resume trip")
        ui.onNodeWithText("Jai").assertExists()
        tap("editPickup")
        edit("customerName", "Jay")
        edit("startKm", "12001")
        tap("submitEntry")
        awaitText("Resume trip")
        ui.onNodeWithText("Jay").assertExists()
        tap("liveTrip")
        ui.onNodeWithTag("startKm").assertTextContains("12001")
        edit("endKm", "12083")
        tap("submitEntry")
        edit("distance", "78")
        if (ui.onAllNodesWithText("Yes").fetchSemanticsNodes().isNotEmpty()) tap("night")
        tap("confirmFare")
        awaitText("Trip receipt")
        tap("editTrip")
        ui.onNodeWithTag("customerName").assertTextContains("Jay")
        edit("customerName", "Jaya")
        edit("endKm", "12084")
        tap("submitEntry")
        ui.onNodeWithText(" · 83 km", substring = true).assertExists()
        ui.onNodeWithTag("fareTotal").assertTextEquals("₹1,728")
        edit("distance", "81")
        tap("confirmFare")
        awaitText("Trip receipt")
        ui.onNodeWithTag("savedTotal").assertTextEquals("₹1,776")
        openHistory()
        ui.onNodeWithText("Jai → Jay").assertExists()
        ui.onNodeWithText("Jay → Jaya").assertExists()
        ui.onNodeWithText("78 km → 81 km").assertExists()
        tap("fareBack")
        awaitText("Start a trip")
        ui.onNodeWithText("Jaya").assertExists()
        ui.onNodeWithText("Jay").assertDoesNotExist()
    }

    @Test fun previousReceiptEditPreservesNightChargesAndDraftThroughRotation() {
        awaitText("Add previous trip")
        ui.onNodeWithText("Add previous trip").performClick()
        edit("customerName", "Anita")
        edit("pastHours", "5")
        edit("pastKm", "70")
        tap("submitEntry")
        tap("night")
        ui.onNodeWithText("Add charge").performScrollTo().performClick()
        edit("reason", "Toll")
        edit("amount", "80")
        tap("confirmFare")
        awaitText("Trip receipt")
        tap("editTrip")
        edit("customerName", "Cancelled")
        ui.onNodeWithText("Back").performScrollTo().performClick()
        awaitText("Anita")
        ui.onNodeWithTag("tripAudit").assertDoesNotExist()
        tap("editTrip")
        edit("customerName", "Anitha")
        edit("pastKm", "80")
        ui.activityRule.scenario.recreate()
        awaitText("Edit trip")
        ui.onNodeWithTag("customerName").assertTextContains("Anitha")
        tap("submitEntry")
        ui.onNodeWithTag("fareTotal").assertTextEquals("₹2,040")
        ui.onNodeWithTag("reason").assertTextContains("Toll")
        edit("amount", "50")
        ui.activityRule.scenario.recreate()
        awaitText("Save changes")
        tap("confirmFare")
        awaitText("Trip receipt")
        ui.onNodeWithTag("savedTotal").assertTextEquals("₹2,010")
        ui.activityRule.scenario.recreate()
        awaitText("Anitha")
        openHistory()
        ui.onNodeWithText("Anita → Anitha").assertExists()
        ui.onNodeWithText("₹80.00 → ₹50.00").assertExists()
        ui.onNodeWithText("₹1880.00 → ₹2010.00").assertExists()
    }

    @Test fun onlyExplicitPaymentConfirmationLocksAnExistingReceipt() {
        awaitText("Add previous trip")
        ui.onNodeWithText("Add previous trip").performClick()
        edit("pastHours", "5")
        edit("pastKm", "70")
        tap("submitEntry")
        tap("confirmFare")
        awaitText("Due")
        tap("markPaid")
        ui.onNodeWithText("Mark ₹1,600 as paid?").assertExists()
        ui.onNodeWithText("won’t be able to edit", substring = true).assertExists()
        ui.onNodeWithText("Keep due").performClick()
        ui.onNodeWithTag("editTrip").assertIsEnabled()
        ui.onNodeWithTag("tripAudit").assertDoesNotExist()
        tap("markPaid")
        ui.onNodeWithTag("confirmPaid").performClick()
        awaitText("Paid")
        ui.activityRule.scenario.recreate()
        awaitText("Paid")
        ui.onNodeWithTag("markPaid").assertDoesNotExist()
        ui.onNodeWithTag("editTrip").assertDoesNotExist()
        openHistory()
        ui.onNodeWithText("Due → Paid").assertExists()
        tap("fareBack")
        awaitText("Trip history")
        ui.onNodeWithText("Paid").assertExists()
    }

    @Test fun removingLastSavedChargeSurvivesRotationAndReturningToEntry() {
        awaitText("Add previous trip")
        ui.onNodeWithText("Add previous trip").performClick()
        edit("pastHours", "5")
        edit("pastKm", "70")
        tap("submitEntry")
        ui.onNodeWithText("Add charge").performScrollTo().performClick()
        edit("reason", "Toll")
        edit("amount", "80")
        tap("confirmFare")
        awaitText("Trip receipt")
        tap("editTrip")
        tap("submitEntry")
        ui.onNodeWithText("Remove charge").performScrollTo().performClick()
        ui.activityRule.scenario.recreate()
        awaitText("Save changes")
        tap("fareBack")
        tap("submitEntry")
        ui.onNodeWithText("Remove charge").assertDoesNotExist()
        tap("confirmFare")
        awaitText("Trip receipt")
        ui.onNodeWithTag("savedTotal").assertTextEquals("₹1,600")
        openHistory()
        ui.onNodeWithText("Toll → —").assertExists()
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
