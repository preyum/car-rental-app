package dev.triplog.fleet

import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.triplog.MainActivity
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp")
class InvitationTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun account() = JSONObject()
        .put("role", "owner").put("phone", "+919000000002").put("name", "Priya")
        .put("active", false).put("months", 0).put("shareBps", 1000)
        .put("riders", JSONArray()).put("trips", JSONArray())

    @Test fun respondWithTheRightInvitationAndSwitchToRiderDashboard() {
        val invite = JSONObject().put("id", "join").put("name", "Priya").put("ownerPhone", "+919000000001")
        val state = mutableStateOf(account().put("invitations", JSONArray().put(invite)))
        val actions = mutableListOf<Pair<String, String>>()
        ui.runOnUiThread {
            ui.activity.setContent {
                FleetDashboard(state.value, false, false, { action, fields ->
                    actions.add(action to fields.getString("invitationId"))
                }, {}, {}, {}, {}, dev.triplog.HistoryFilter(), {})
            }
        }
        ui.onNodeWithText("Fleet invitations").assertIsDisplayed()
        ui.onNodeWithText("Decline").performClick()
        ui.onNodeWithText("Join fleet").performClick()
        ui.runOnIdle {
            assertEquals(listOf("declineInvitation" to "join", "acceptInvitation" to "join"), actions)
            state.value = account().put("role", "rider")
        }
        ui.onNodeWithText("My rides").assertExists()
        ui.onNodeWithText("Join fleet").assertDoesNotExist()
        val pending = JSONObject().put("id", "withdraw").put("name", "Sam").put("phone", "+919000000003")
        ui.runOnIdle {
            state.value = account().put("active", true).put("expiresAt", "2026-05-31T00:00:00Z")
                .put("pendingRiders", JSONArray().put(pending))
        }
        ui.onNodeWithTag("assignTrip").assertDoesNotExist()
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Cancel invitation"))
        ui.onNodeWithText("Cancel invitation").performClick()
        ui.runOnIdle { assertEquals("cancelInvitation" to "withdraw", actions.last()) }
    }
}
