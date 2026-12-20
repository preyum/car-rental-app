package dev.triplog.fleet

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.net.URL
import java.security.KeyStore
import java.security.cert.CertificateFactory
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LocalHttpsFleetTest {
    private val directory = File(checkNotNull(System.getenv("TRIPLOG_HTTPS_TEMP")))
    private val endpoint = directory.resolve("endpoint").readText()
    private val ownerPhone = "+919100000001"
    private val riderPhone = "+919100000002"

    // Each device keeps its own account, server and session across client restarts.
    private fun device(prefix: String): Context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            super.getSharedPreferences(prefix + name, mode)
    }

    private fun localTls(): SSLSocketFactory {
        val cert = directory.resolve("local.pem").inputStream().use {
            CertificateFactory.getInstance("X.509").generateCertificate(it)
        }
        val keys = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setCertificateEntry("localhost", cert)
        }
        val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        trust.init(keys)
        return SSLContext.getInstance("TLS").apply { init(null, trust.trustManagers, null) }.socketFactory
    }

    private fun fields(vararg pairs: Pair<String, Any>) = JSONObject(mapOf(*pairs))

    private suspend fun signIn(context: Context, number: String): Pair<FleetClient, String> {
        val client = FleetClient(context)
        client.configure(endpoint)
        assertFalse(client.isDemo)
        assertEquals(0, client.call("requestOtp", fields("phone" to number)).length())
        val code = directory.resolve("sms$number").readText()
        val wrongCode = if (code == "000000") "123456" else "000000"
        val failure = runCatching {
            client.call("verifyOtp", fields("phone" to number, "code" to wrongCode))
        }.exceptionOrNull()
        assertEquals("Incorrect sign-in code.", failure?.message)
        assertFalse(client.signedIn)
        val response = client.call("verifyOtp", fields("phone" to number, "code" to code))
        assertTrue(client.signedIn)
        assertEquals(number, client.accountPhone)
        return client to response.getString("token")
    }

    private suspend fun inviteRider(owner: FleetClient): String {
        assertEquals("owner", owner.call("state").getString("role"))
        assertFalse(owner.call("state").getBoolean("active"))
        val plan = fields("months" to 3, "requestId" to "quarter")
        owner.call("subscribe", plan)
        val expiresAt = owner.call("state").getString("expiresAt")
        owner.call("subscribe", plan)
        assertEquals(expiresAt, owner.call("state").getString("expiresAt"))
        owner.call("addRider", fields("phone" to riderPhone, "name" to "Kiran"))
        val pending = owner.call("state")
        assertEquals(0, pending.getJSONArray("riders").length())
        assertEquals(1, pending.getJSONArray("pendingRiders").length())
        val invite = pending.getJSONArray("pendingRiders").getJSONObject(0)
        assertEquals("Kiran", invite.getString("name"))
        assertEquals(riderPhone, invite.getString("phone"))
        return invite.getString("id")
    }

    private suspend fun joinFleet(rider: FleetClient, invitationId: String) {
        val invited = rider.call("state")
        assertEquals("owner", invited.getString("role"))
        assertEquals(1, invited.getJSONArray("invitations").length())
        val invitation = invited.getJSONArray("invitations").getJSONObject(0)
        assertEquals(ownerPhone, invitation.getString("ownerPhone"))
        assertEquals("Kiran", invitation.getString("name"))
        assertEquals(invitationId, invitation.getString("id"))
        rider.call("acceptInvitation", fields("invitationId" to invitationId))
        assertEquals("rider", rider.call("state").getString("role"))
        val forbidden = runCatching {
            rider.call("setShare", fields("shareBps" to 3000))
        }.exceptionOrNull()
        assertEquals("Only an owner can manage this fleet.", forbidden?.message)
        assertTrue(rider.signedIn)
    }

    private suspend fun FleetClient.onlyTrip(): JSONObject {
        val trips = call("state").getJSONArray("trips")
        assertEquals(1, trips.length())
        return trips.getJSONObject(0)
    }

    private suspend fun runTrip(owner: FleetClient, rider: FleetClient) {
        val accepted = owner.call("state")
        assertEquals(0, accepted.getJSONArray("pendingRiders").length())
        assertEquals(1, accepted.getJSONArray("riders").length())
        val riderId = accepted.getJSONArray("riders").getJSONObject(0).getString("id")
        val pickup = "2026-12-17T21:00:00+05:30"
        val assignment = fields(
            "riderId" to riderId, "pickup" to "Office", "destination" to "Station",
            "scheduledAt" to pickup, "notes" to "Gate A", "requestId" to "ride1",
            "customerName" to "Maya",
        )
        repeat(2) { owner.call("assign", assignment) }
        assertEquals(listOf(riderPhone), directory.resolve("alert").readLines())
        owner.call("setShare", fields("shareBps" to 2050))
        val trip = rider.onlyTrip()
        assertEquals("assigned", trip.getString("status"))
        assertEquals("Maya", trip.getString("customerName"))
        val ride = fields("tripId" to trip.getString("id"), "start" to pickup, "startKm" to "5000")
        repeat(2) { rider.call("start", ride) }
        assertEquals("active", owner.onlyTrip().getString("status"))
        val charges = JSONArray()
            .put(fields("label" to "Toll", "paise" to 8000))
            .put(fields("label" to "", "paise" to 5000))
        ride.put("end", "2026-12-18T04:15:00+05:30").put("endKm", "5082")
            .put("minutes", 435).put("km", "80").put("night", true).put("charges", charges)
        rider.call("complete", ride)
        // A duplicate completion with different inputs must preserve the saved fare.
        rider.call("complete", ride.put("km", "200"))
    }

    private suspend fun checkCorrection(owner: FleetClient, rider: FleetClient, receipt: JSONObject) {
        val correction = JSONObject(receipt, arrayOf(
            "start", "end", "startKm", "endKm", "minutes", "night", "charges", "revision",
        )).put("tripId", receipt.getString("id")).put("requestId", "correction")
            .put("customerName", "Maya Shah").put("km", "90")
        repeat(2) { owner.call("editTrip", correction) }
        val stale = runCatching { rider.call("editTrip", correction.put("requestId", "stale")) }
        assertEquals("Trip changed. Refresh and try again.", stale.exceptionOrNull()?.message)
        val corrected = rider.onlyTrip()
        assertEquals(owner.onlyTrip().toString(), corrected.toString())
        assertEquals("Maya Shah", corrected.getString("customerName"))
        assertEquals(225000L, corrected.getLong("totalPaise"))
        assertEquals(22500L, corrected.getLong("ownerPaise"))
        assertEquals(202500L, corrected.getLong("riderPaise"))
        assertEquals(4, corrected.getInt("revision"))
        val event = corrected.getJSONArray("audit").getJSONObject(3)
        assertEquals("editTrip", event.getString("action"))
        assertEquals("owner", event.getString("role"))
        assertEquals("Maya", event.getJSONObject("before").getString("customerName"))
        assertEquals(209000L, event.getJSONObject("before").getLong("totalPaise"))
        assertEquals(225000L, event.getJSONObject("after").getLong("totalPaise"))
        val payment = fields("tripId" to receipt.getString("id"), "revision" to 4)
        repeat(2) { owner.call("markPaid", payment) }
        val locked = rider.onlyTrip()
        assertTrue(locked.getBoolean("paid"))
        assertEquals(5, locked.getInt("revision"))
        assertEquals("owner", locked.getJSONArray("audit").getJSONObject(4).getString("role"))
        val attempt = runCatching { rider.call("editTrip", correction.put("revision", 5).put("km", "100")) }
        assertEquals("Paid trips cannot be edited.", attempt.exceptionOrNull()?.message)
        val blocked = runCatching { rider.call("deleteTrip", payment.put("revision", 5).put("paid", false)) }
        assertEquals("Paid trips cannot be deleted.", blocked.exceptionOrNull()?.message)
        owner.call("assign", fields(
            "requestId" to "ride2", "riderId" to receipt.getString("riderId"),
            "pickup" to "Office", "destination" to "Station", "scheduledAt" to receipt.getString("start"),
        ))
        val other = rider.call("state").getJSONArray("trips").getJSONObject(0)
        val ride = JSONObject(receipt, arrayOf("start", "end", "startKm", "endKm", "minutes", "night", "charges", "km"))
            .put("tripId", other.getString("id"))
        rider.call("start", ride)
        rider.call("complete", ride)
        owner.call("deleteTrip", fields("tripId" to other.getString("id"), "revision" to 3))
        assertEquals(locked.toString(), owner.onlyTrip().toString())
        assertEquals(locked.toString(), rider.onlyTrip().toString())
    }

    // Probe the server directly so clearing local preferences alone cannot pass this check.
    private fun stateStatus(token: String): Int {
        val connection = URL("$endpoint/rpc").openConnection() as HttpsURLConnection
        try {
            connection.connectTimeout = 3000
            connection.readTimeout = 3000
            connection.instanceFollowRedirects = false
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.outputStream.use { it.write(fields("action" to "state").toString().toByteArray()) }
            return connection.responseCode
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun checkSignOut(ownerToken: String, riderToken: String) {
        directory.resolve("offset").writeText("61") // Advance past the OTP cooldown.
        val (other, otherToken) = signIn(device("owner2"), ownerPhone)
        assertTrue(ownerToken != otherToken)
        assertEquals(200, stateStatus(ownerToken))
        assertEquals(200, stateStatus(otherToken))
        assertTrue(other.signOut())
        assertFalse(other.signedIn)
        assertEquals(401, stateStatus(otherToken))
        assertEquals(200, stateStatus(ownerToken))
        assertEquals(200, stateStatus(riderToken))
    }

    @Test fun ownerAndRiderShareOneReceiptAndSignOutIndependently() = runBlocking {
        val original = HttpsURLConnection.getDefaultSSLSocketFactory()
        try {
            HttpsURLConnection.setDefaultSSLSocketFactory(localTls())
            val ownerContext = device("owner")
            val riderContext = device("rider")
            val (owner, ownerToken) = signIn(ownerContext, ownerPhone)
            val invitation = inviteRider(owner)
            val (rider, riderToken) = signIn(riderContext, riderPhone)
            joinFleet(rider, invitation)
            runTrip(owner, rider)

            val receipt = FleetClient(ownerContext).onlyTrip()
            assertEquals(receipt.toString(), FleetClient(riderContext).onlyTrip().toString())
            assertEquals("completed", receipt.getString("status"))
            assertEquals(209000L, receipt.getLong("totalPaise"))
            assertEquals(20900L, receipt.getLong("ownerPaise"))
            assertEquals(188100L, receipt.getLong("riderPaise"))
            checkCorrection(owner, rider, receipt)

            checkSignOut(ownerToken, riderToken)
            assertEquals("owner", owner.call("state").getString("role"))
            assertEquals("rider", rider.call("state").getString("role"))
            directory.resolve("offset").writeText((31 * 86400).toString())
            val expired = runCatching { owner.call("state") }.exceptionOrNull()
            assertEquals("Please sign in again.", expired?.message)
            assertFalse(owner.signedIn)
        } finally {
            HttpsURLConnection.setDefaultSSLSocketFactory(original)
        }
    }
}
