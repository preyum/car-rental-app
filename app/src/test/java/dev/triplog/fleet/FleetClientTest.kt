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

    @Test fun ownerAndRiderSeeSameImmutableFareAcrossLoginAndRestart() = runBlocking {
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
        val id = assignments.getJSONObject(0).getString("id")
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
        restored.signOut()
        login(restored, owner)
        val history = restored.call("state").getJSONArray("trips").getJSONObject(0)
        assertEquals(receipt.toString(), history.toString())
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
