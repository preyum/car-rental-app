package dev.triplog.fleet

import android.app.Application
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.OffsetDateTime
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FleetClientTest {
    private val owner = "+919000000001"
    private val rider = "+919000000002"
    private val context: Application get() = RuntimeEnvironment.getApplication()

    private fun fields(vararg fields: Pair<String, Any>) = JSONObject(mapOf(*fields))

    private suspend fun login(client: FleetClient, phone: String): String {
        val code = client.call("requestOtp", fields("phone" to phone)).getString("previewCode")
        client.call("verifyOtp", fields("phone" to phone, "code" to code))
        return code
    }

    @Test fun ownerAndRiderSeeSameFareAcrossLoginAndRestart() = runBlocking {
        val client = FleetClient(context)
        val code = login(client, owner)
        assertFalse(client.call("state").getBoolean("active"))
        assertTrue(runCatching { client.call("verifyOtp", fields("phone" to owner, "code" to code)) }.isFailure)
        val newRider = fields("name" to "Asha", "phone" to rider)
        assertTrue(runCatching { client.call("addRider", newRider) }.isFailure)
        client.call("subscribe", fields("months" to 3))
        client.call("addRider", newRider)
        val riderId = client.call("state").getJSONArray("riders").getJSONObject(0).getString("id")
        val pickup = "2026-12-17T21:00:00+05:30"
        val assignment = fields(
            "riderId" to riderId, "pickup" to "Office", "destination" to "Station",
            "customerName" to "  Anu  ",
            "scheduledAt" to pickup, "requestId" to UUID.randomUUID().toString(),
        )
        client.call("assign", assignment)
        client.call("assign", assignment)
        client.call("setShare", fields("shareBps" to 2000))
        client.signOut()
        login(client, rider)
        assertTrue(runCatching { client.call("addRider", newRider) }.isFailure)
        val state = client.call("state")
        assertEquals("rider", state.getString("role"))
        assertEquals(0, state.getJSONArray("riders").length())
        val assignments = state.getJSONArray("trips")
        assertEquals(1, assignments.length())
        assertEquals("Anu", assignments.getJSONObject(0).getString("customerName"))
        val id = assignments.getJSONObject(0).getString("id")
        assertTrue(runCatching { client.call("deleteTrip", fields("tripId" to id, "revision" to 1)) }.isFailure)
        val ride = fields("tripId" to id, "start" to pickup, "startKm" to "1200")
        client.call("start", ride)
        val charge = fields("label" to "Toll", "paise" to 8005)
        ride.put("end", "2026-12-18T04:15:00+05:30").put("endKm", "1282")
            .put("minutes", 435).put("km", "80").put("night", true)
            .put("charges", JSONArray().put(charge))
        client.call("complete", ride)
        client.call("complete", ride.put("km", "200"))
        val restored = FleetClient(context)
        assertTrue(restored.signedIn)
        val receipt = restored.call("state").getJSONArray("trips").getJSONObject(0)
        assertEquals(204005L, receipt.getLong("totalPaise"))
        assertEquals(20401L, receipt.getLong("ownerPaise"))
        assertEquals(183604L, receipt.getLong("riderPaise"))
        assertEquals("Anu", receipt.getString("customerName"))
        assertEquals(3, receipt.getInt("revision"))
        restored.signOut()
        login(restored, owner)
        val history = restored.call("state").getJSONArray("trips").getJSONObject(0)
        assertEquals(receipt.toString(), history.toString())
        assertTrue(runCatching { restored.call("deleteTrip", fields("tripId" to id, "revision" to 2)) }.isFailure)
        restored.call("deleteTrip", fields("tripId" to id, "revision" to 3))
        restored.call("assign", assignment)
        assertEquals(0, restored.call("state").getJSONArray("trips").length())
        restored.signOut()
        login(restored, rider)
        assertEquals(0, restored.call("state").getJSONArray("trips").length())
        assertTrue(runCatching { restored.call("complete", ride) }.isFailure)
    }

    @Test fun editsRequirePermissionAndPreserveFareSplitAndHistory() = runBlocking {
        val client = FleetClient(context)
        suspend fun trip() = client.call("state").getJSONArray("trips").getJSONObject(0)
        login(client, owner)
        client.call("subscribe", fields("months" to 1))
        client.call("addRider", fields("name" to "Asha", "phone" to rider))
        val riderId = client.call("state").getJSONArray("riders").getJSONObject(0).getString("id")
        val pickup = "2026-12-17T11:15:00+05:30"
        val assignment = fields(
            "riderId" to riderId, "pickup" to "Office", "destination" to "Station",
            "scheduledAt" to pickup, "requestId" to "ride-1",
        )
        client.call("assign", assignment)
        client.call("setShare", fields("shareBps" to 2500))
        val id = trip().getString("id")
        assignment.put("tripId", id).put("requestId", "assignment-edit").put("revision", 1)
            .put("pickup", "Gate B").put("customerName", "Meera")
        repeat(2) { client.call("editTrip", assignment) }
        assertEquals(2, trip().getInt("revision"))
        assertFalse(trip().has("editRequests"))
        client.call("editTrip", assignment.put("revision", 2).put("requestId", "unchanged"))
        assertEquals(2, trip().getInt("revision"))
        client.signOut()
        login(client, rider)
        assertEquals("Meera", trip().getString("customerName"))
        assertTrue(runCatching { client.call("editTrip", assignment) }.isFailure)
        val ride = fields("tripId" to id, "start" to pickup, "startKm" to "700", "revision" to 1)
        assertTrue(runCatching { client.call("start", ride) }.isFailure)
        client.call("start", ride.put("revision", 2))
        ride.put("revision", 3).put("startKm", "703").put("requestId", "pickup-edit")
        client.call("editTrip", ride)
        ride.put("end", "2026-12-17T17:15:00+05:30").put("endKm", "783")
            .put("minutes", 360).put("km", "80").put("night", false).put("charges", JSONArray())
        assertTrue(runCatching { client.call("complete", ride) }.isFailure)
        client.call("complete", ride.put("revision", 4))
        val stale = JSONObject(ride.toString())
        client.signOut()
        login(client, owner)
        assertEquals(176000L, trip().getLong("totalPaise"))
        ride.put("revision", 5).put("requestId", "receipt-edit").put("km", "90")
            .put("customerName", "Meera Rao").put("shareBps", 9000).put("totalPaise", 1)
        repeat(2) { client.call("editTrip", ride) }
        assertTrue(runCatching { client.call("editTrip", ride.put("km", "95")) }.isFailure)
        val corrected = trip()
        assertEquals(6, corrected.getInt("revision"))
        assertEquals("Meera Rao", corrected.getString("customerName"))
        assertEquals(192000L, corrected.getLong("totalPaise"))
        assertEquals(19200L, corrected.getLong("ownerPaise"))
        assertEquals(172800L, corrected.getLong("riderPaise"))
        val audit = corrected.getJSONArray("audit")
        val event = audit.getJSONObject(5)
        assertEquals("owner", event.getString("role"))
        assertEquals("editTrip", event.getString("action"))
        assertEquals("Meera", event.getJSONObject("before").getString("customerName"))
        assertEquals(176000L, event.getJSONObject("before").getLong("totalPaise"))
        assertEquals(192000L, event.getJSONObject("after").getLong("totalPaise"))
        assertFalse(event.getJSONObject("after").has("charges"))
        assertEquals("Asha", audit.getJSONObject(3).getString("actor"))
        assertEquals("700", audit.getJSONObject(3).getJSONObject("before").getString("startKm"))
        client.signOut()
        login(client, rider)
        assertTrue(runCatching { client.call("editTrip", stale.put("requestId", "stale")) }.isFailure)
        assertEquals(corrected.toString(), trip().toString())
        ride.put("revision", 6).put("requestId", "customer-edit").put("customerName", "x".repeat(161))
        assertTrue(runCatching { client.call("editTrip", ride) }.isFailure)
        client.call("editTrip", ride.put("customerName", ""))
        assertEquals("", trip().getString("customerName"))
        assertEquals(7, trip().getInt("revision"))
        val payment = fields("tripId" to id, "revision" to 7)
        repeat(2) { client.call("markPaid", payment) }
        assertTrue(trip().getBoolean("paid"))
        assertEquals(8, trip().getInt("revision"))
        val rejected = runCatching { client.call("editTrip", ride.put("revision", 8).put("requestId", "late")) }
        assertEquals("Paid trips cannot be edited.", rejected.exceptionOrNull()?.message)
        val deletion = runCatching { client.call("deleteTrip", payment.put("revision", 8).put("paid", false)) }
        assertEquals("Paid trips cannot be deleted.", deletion.exceptionOrNull()?.message)
    }

    @Test fun subscriptionRetrySurvivesRestartAndRejectsChangedTerms() = runBlocking {
        val client = FleetClient(context)
        login(client, owner)
        val renewal = fields("months" to 3, "requestId" to "first")
        client.call("subscribe", renewal)
        val firstExpiry = client.call("state").getString("expiresAt")
        val reopened = FleetClient(context)
        reopened.call("subscribe", renewal)
        assertEquals(firstExpiry, reopened.call("state").getString("expiresAt"))
        assertTrue(runCatching { reopened.call("subscribe", renewal.put("months", 12)) }.isFailure)
        assertEquals(firstExpiry, reopened.call("state").getString("expiresAt"))
        reopened.call("subscribe", fields("months" to 1, "requestId" to "second"))
        val secondExpiry = reopened.call("state").getString("expiresAt")
        assertEquals(OffsetDateTime.parse(firstExpiry).plusMonths(1), OffsetDateTime.parse(secondExpiry))
    }

    @Test fun changingServersSignsOutAndKeepsReviewDataLocal() = runBlocking {
        val client = FleetClient(context)
        login(client, owner)
        assertThrows(IllegalArgumentException::class.java) { client.configure("http://example.org") }
        client.configure("https://example.org/")
        assertFalse(client.isDemo)
        assertFalse(client.signedIn)
        client.configure("")
        assertTrue(client.isDemo)
        assertFalse(client.signedIn)
    }

    @Test fun previewVerificationCodeExpiresAfterFiveMinutes() {
        var clock = OffsetDateTime.parse("2026-12-17T00:00:00Z")
        val preview = PreviewFleet(context) { clock }
        val request = fields("action" to "requestOtp", "phone" to owner)
        val code = preview.respond(request, null).getString("previewCode")
        clock = clock.plusMinutes(5)
        assertThrows(IllegalStateException::class.java) {
            preview.respond(request.put("action", "verifyOtp").put("code", code), null)
        }
    }
}
