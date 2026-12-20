package dev.triplog.fleet

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.triplog.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp")
class FleetJourneyTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun find(tag: String): SemanticsNodeInteraction {
        val target = hasTestTag(tag) and isEnabled()
        ui.waitUntil(10_000) { ui.onAllNodes(target).fetchSemanticsNodes().isNotEmpty() }
        val field = ui.onNode(target)
        if (ui.onAllNodes(target and hasAnyAncestor(hasScrollAction())).fetchSemanticsNodes().isNotEmpty()) {
            field.performScrollTo()
        }
        return field
    }

    private fun login(phone: String) {
        find("fleetPhone").performTextReplacement(phone)
        find("requestOtp").performClick()
        val code = find("previewCode").fetchSemanticsNode().config[SemanticsProperties.Text].single().text
        find("otpCode").performTextReplacement(code)
        find("verifyOtp").performClick()
        find("dashboardSignOut")
    }

    private fun openDashboardItem(tag: String) {
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag(tag))
        find(tag).performClick()
    }

    private fun balances(collected: String, due: String) {
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("collectedTotal"))
        ui.onNodeWithTag("collectedTotal").assertTextEquals(collected)
        ui.onNodeWithTag("dueTotal").assertTextEquals(due)
    }

    private fun verifyReceipt() {
        balances("₹0", "₹1,792")
        openDashboardItem("tripDetail")
        ui.onNodeWithText("Customer fare").assertExists()
        ui.onNodeWithText("₹1,792").assertExists()
        ui.onNodeWithText("Owner share · 10%").assertExists()
        ui.onNodeWithText("₹179.20").assertExists()
        ui.onNodeWithText("Rider share · 90%").assertExists()
        ui.onNodeWithText("₹1,612.80").assertExists()
        find("dashboardBack").performClick()
    }

    private val owner = "+919100000001"
    private val rider = "+919100000002"

    private fun completeDueTrip() {
        login(owner)
        ui.onNodeWithText("Fleet overview").assertExists()
        find("managePlan").performClick()
        find("months3").performClick()
        find("activatePlan").performClick()
        find("addRider").performClick()
        find("riderName").performTextReplacement("Priya")
        find("riderPhone").performTextReplacement(rider)
        find("saveRider").performClick()
        find("assignTrip").performClick()
        find("customerName").performTextReplacement("Ria")
        find("pickup").performTextReplacement("Station")
        find("destination").performTextReplacement("Airport")
        find("saveAssignment").performClick()
        find("dashboardSignOut")
        openDashboardItem("editAssignment")
        find("customerName").assertTextContains("Ria")
        find("customerName").performTextReplacement("Riya")
        find("pickup").performTextReplacement("Central station")
        find("saveAssignment").performClick()
        find("manageShare").performClick()
        find("sharePercent").performTextReplacement("12.5")
        find("saveShare").performClick()
        find("dashboardSignOut").performClick()

        login(rider)
        ui.onNodeWithText("My rides").assertExists()
        openDashboardItem("startRide")
        find("customerName").assertTextContains("Riya")
        find("startKm").performTextReplacement("12000")
        find("submitEntry").performClick()
        find("dashboardSignOut")
        openDashboardItem("editPickup")
        find("startKm").performTextReplacement("12001")
        find("submitEntry").performClick()
        find("dashboardSignOut")
        balances("₹0", "₹0")
        openDashboardItem("finishRide")
        find("startKm").assertTextContains("12001")
        find("endKm").performTextReplacement("12083")
        find("submitEntry").performClick()
        find("hours").performTextReplacement("7")
        find("minutes").performTextReplacement("0")
        val night = find("night")
        if (isOn().matches(night.fetchSemanticsNode())) night.performClick()
        ui.onNodeWithTag("fareTotal").assertTextEquals("₹1,792")
        find("confirmFare").performClick()
        find("dashboardSignOut")
    }

    @Test fun deleteDueTripRemovesItFromBothDashboards() {
        completeDueTrip()
        openDashboardItem("tripDetail")
        openDashboardItem("deleteTrip")
        ui.onNodeWithText("Due ₹1,792", substring = true).assertExists()
        ui.onNodeWithText("Cancel").performClick()
        ui.onNodeWithText("Customer fare").assertExists()
        openDashboardItem("deleteTrip")
        find("confirmDeleteTrip").performClick()
        find("dashboardSignOut")
        balances("₹0", "₹0")
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("All (0)"))
        ui.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        find("dashboardSignOut").performClick()
        login(owner)
        balances("₹0", "₹0")
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("All (0)"))
        ui.onNodeWithTag("tripDetail").assertDoesNotExist()
    }

    @Test fun ownerAndRiderSeeTheSameFareAndOriginalAssignmentSplit() {
        completeDueTrip()
        verifyReceipt()
        find("dashboardSignOut").performClick()

        login(owner)
        ui.onNodeWithText("Share · 12.5%").assertExists()
        verifyReceipt()
        openDashboardItem("tripDetail")
        find("editCompletedTrip").performClick()
        find("customerName").performTextReplacement("Riya Sen")
        find("submitEntry").performClick()
        find("distance").performTextReplacement("90")
        ui.onNodeWithTag("fareTotal").assertTextEquals("₹1,920")
        find("confirmFare").performClick()
        find("dashboardSignOut")
        balances("₹0", "₹1,920")
        ui.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        find("dashboardSignOut").performClick()

        login(rider)
        balances("₹0", "₹1,920")
        openDashboardItem("historyDates")
        ui.onNodeWithText("Today").performClick()
        openDashboardItem("filterPaid")
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("No trips match these filters."))
        ui.onNodeWithTag("tripDetail").assertDoesNotExist()
        openDashboardItem("filterDue")
        openDashboardItem("tripDetail")
        ui.onNodeWithText("Customer · Riya Sen").assertExists()
        ui.onNodeWithText("₹1,920").assertExists()
        ui.onNodeWithText("₹192").assertExists()
        ui.onNodeWithText("₹1,728").assertExists()
        openDashboardItem("tripAudit")
        ui.onNodeWithText("Riya → Riya Sen").assertExists()
        ui.onNodeWithText("₹1,792 → ₹1,920").assertExists()
        openDashboardItem("markPaid")
        ui.onNodeWithText("Mark ₹1,920 as paid?").assertExists()
        find("confirmPaid").performClick()
        find("dashboardBack").performClick()
        balances("₹1,920", "₹0")
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("filterDue"))
        ui.onNodeWithTag("filterDue").assertIsSelected()
        ui.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        find("dashboardSignOut").performClick()
        login(owner)
        balances("₹1,920", "₹0")
        ui.onNodeWithTag("dateFilter").assertTextContains("All dates")
        openDashboardItem("filterPaid")
        openDashboardItem("tripDetail")
        ui.onNodeWithText("Paid").assertExists()
        ui.onNodeWithTag("editCompletedTrip").assertDoesNotExist()
        ui.onNodeWithTag("markPaid").assertDoesNotExist()
        openDashboardItem("tripAudit")
        ui.onNodeWithText("Due → Paid").assertExists()
        ui.onAllNodesWithTag("deleteTrip").assertCountEquals(0)
    }
}
