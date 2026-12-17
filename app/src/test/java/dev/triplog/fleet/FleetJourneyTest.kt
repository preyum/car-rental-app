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

    private fun verifyReceipt() {
        openDashboardItem("tripDetail")
        ui.onNodeWithText("Customer fare").assertExists()
        ui.onNodeWithText("₹1,792").assertExists()
        ui.onNodeWithText("Owner share · 10%").assertExists()
        ui.onNodeWithText("₹179.20").assertExists()
        ui.onNodeWithText("Rider share · 90%").assertExists()
        ui.onNodeWithText("₹1,612.80").assertExists()
        find("dashboardBack").performClick()
    }

    @Test fun ownerAndRiderSeeTheSameFareAndOriginalAssignmentSplit() {
        val owner = "+919100000001"
        val rider = "+919100000002"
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
        find("pickup").performTextReplacement("Station")
        find("destination").performTextReplacement("Airport")
        find("saveAssignment").performClick()
        find("manageShare").performClick()
        find("sharePercent").performTextReplacement("12.5")
        find("saveShare").performClick()
        find("dashboardSignOut").performClick()

        login(rider)
        ui.onNodeWithText("My rides").assertExists()
        openDashboardItem("startRide")
        find("startKm").performTextReplacement("12000")
        find("submitEntry").performClick()
        find("dashboardSignOut")
        openDashboardItem("finishRide")
        find("endKm").performTextReplacement("12082")
        find("submitEntry").performClick()
        find("hours").performTextReplacement("7")
        find("minutes").performTextReplacement("0")
        val night = find("night")
        if (isOn().matches(night.fetchSemanticsNode())) night.performClick()
        ui.onNodeWithTag("fareTotal").assertTextEquals("₹1,792")
        find("confirmFare").performClick()
        find("dashboardSignOut")
        verifyReceipt()
        find("dashboardSignOut").performClick()

        login(owner)
        ui.onNodeWithText("Share · 12.5%").assertExists()
        verifyReceipt()
    }
}
