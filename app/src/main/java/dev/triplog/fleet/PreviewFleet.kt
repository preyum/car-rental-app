package dev.triplog.fleet

import android.content.Context
import androidx.core.content.edit
import dev.triplog.fare.ExtraCharge
import dev.triplog.fare.FareCalculator
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.Base64
import java.util.UUID

/** A self-contained workspace for trying both roles without sending SMS or making network requests. */
internal class PreviewFleet(
    context: Context,
    private val now: () -> OffsetDateTime = { OffsetDateTime.now(ZoneOffset.UTC) },
) {
    private val preferences = context.getSharedPreferences("fleet-preview", Context.MODE_PRIVATE)
    private val random = SecureRandom()

    fun clearSession() {
        preferences.edit {
            remove("token")
            remove("phone")
        }
    }

    // FleetClient serializes these operations across activities and workers.
    fun respond(request: JSONObject, token: String?): JSONObject {
        val action = request.getString("action")
        val current = now()
        if (action == "requestOtp") {
            val code = (100000 + random.nextInt(900000)).toString()
            preferences.edit {
                putString("requestedPhone", request.phone())
                putString("code", code)
                putInt("attempts", 5)
                putLong("expires", current.plusMinutes(5).toEpochSecond())
            }
            return JSONObject().put("previewCode", code)
        }

        val accounts = JSONObject(preferences.getString("accounts", "{}")!!)
        if (action == "verifyOtp") return verify(request, accounts, current)
        check(!token.isNullOrEmpty() && token == preferences.getString("token", null)) { "Please sign in again." }
        val phone = preferences.getString("phone", null) ?: error("Please sign in again.")
        val account = accounts.getJSONObject(phone)
        val ownerPhone = account.getString("ownerPhone")
        val isOwner = ownerPhone == phone
        val owner = accounts.getJSONObject(ownerPhone)
        val expiry = if (owner.isNull("expiresAt")) null else OffsetDateTime.parse(owner.getString("expiresAt"))
        val active = expiry?.isAfter(current) == true
        if (action == "state") return state(accounts, account, owner, active)
        when (action) {
            "subscribe", "setShare", "addRider", "assign" -> {
                check(isOwner) { "Only the owner can manage the fleet." }
                when (action) {
                    "subscribe" -> {
                        val months = request.getInt("months")
                        require(months in listOf(1, 3, 12)) { "Select monthly, quarterly or yearly." }
                        if (request.has("requestId")) {
                            val requestId = request.required("requestId")
                            val renewals = owner.optJSONObject("renewals") ?: JSONObject()
                            if (renewals.has(requestId)) {
                                check(renewals.getInt(requestId) == months) {
                                    "This request ID was used for a different plan."
                                }
                                return JSONObject()
                            }
                            owner.put("renewals", renewals.put(requestId, months))
                        }
                        val until = (if (active) requireNotNull(expiry) else current).plusMonths(months.toLong())
                        owner.put("months", months).put("expiresAt", until.toString())
                    }
                    "setShare" -> {
                        val bps = request.getInt("shareBps")
                        require(bps in 0..10000) { "The owner share must be between 0% and 100%." }
                        owner.put("shareBps", bps)
                    }
                    "addRider" -> {
                        check(active) { "Choose an active subscription before adding a rider." }
                        val number = request.phone()
                        require(!accounts.has(number)) { "That phone already belongs to an account." }
                        accounts.put(number, account(number, request.required("name"), ownerPhone))
                    }
                    "assign" -> assign(accounts, owner, request, active, current)
                }
            }
            "start", "complete", "editTrip", "markPaid", "deleteTrip" -> {
                if (!updateTrip(account, owner, request, active, current)) return JSONObject()
            }
            else -> error("Unknown fleet action.")
        }
        // Android KTX edit(commit = true) discards the result. Confirm a ride only on a successful write.
        @android.annotation.SuppressLint("UseKtx")
        val saved = preferences.edit().putString("accounts", accounts.toString()).commit()
        check(saved) { "Could not save changes on the phone." }
        return JSONObject()
    }

    private fun state(accounts: JSONObject, account: JSONObject, owner: JSONObject, active: Boolean): JSONObject {
        val ownerPhone = owner.getString("phone")
        val isOwner = account == owner
        val trips = owner.getJSONArray("trips")
        val riders = JSONArray()
        if (isOwner) {
            accounts.keys().forEach { number ->
                val rider = accounts.getJSONObject(number)
                if (number != ownerPhone && rider.getString("ownerPhone") == ownerPhone) {
                    riders.put(JSONObject(rider, arrayOf("id", "name", "phone")))
                }
            }
        }
        val visible = JSONArray()
        for (index in trips.length() - 1 downTo 0) {
            val trip = trips.getJSONObject(index)
            if (trip.getString("status") == "deleted") continue
            if (isOwner || trip.getString("riderId") == account.getString("id")) {
                // Older demo trips have neither customer names nor events.
                val events = trip.optJSONArray("audit") ?: JSONArray()
                trip.remove("editRequests")
                visible.put(trip.put("customerName", trip.optString("customerName"))
                    .put("paid", trip.optBoolean("paid"))
                    .put("revision", events.length()).put("audit", events))
            }
        }
        return JSONObject(account, arrayOf("name", "phone"))
            .put("role", if (isOwner) "owner" else "rider")
            .put("shareBps", owner.getInt("shareBps"))
            .put("months", owner.getInt("months"))
            .put("expiresAt", owner.get("expiresAt"))
            .put("active", active)
            .put("riders", riders)
            .put("trips", visible)
    }

    private fun assign(
        accounts: JSONObject, owner: JSONObject, request: JSONObject, active: Boolean, current: OffsetDateTime,
    ) {
        val trips = owner.getJSONArray("trips")
        val phone = owner.getString("phone")
        val id = request.required("requestId")
        if (trips.objects().none { it.optString("requestId") == id }) {
            check(active) { "Renew your subscription before assigning a trip." }
            val rider = accounts.keys().asSequence().map { accounts.getJSONObject(it) }.find {
                it.getString("id") == request.getString("riderId") &&
                    it.getString("ownerPhone") == phone && it.getString("phone") != phone
            } ?: error("Choose a rider in your fleet.")
            val trip = JSONObject().put("id", UUID.randomUUID().toString())
                .put("riderId", rider.getString("id"))
                .put("riderName", rider.getString("name"))
                .put("requestId", id)
                .put("customerName", request.optionalText("customerName", 160))
                .put("status", "assigned")
                .put("shareBps", owner.getInt("shareBps"))
            trip.setAssignment(request)
            trip.recordChange("assign", owner, current, JSONObject())
            trips.put(trip)
        }
    }

    private fun updateTrip(
        account: JSONObject, owner: JSONObject, request: JSONObject, active: Boolean, current: OffsetDateTime,
    ): Boolean {
        val trips = owner.getJSONArray("trips")
        val action = request.getString("action")
        val accountId = account.getString("id")
        val trip = trips.objects().find {
            it.getString("id") == request.getString("tripId") &&
                it.getString("status") != "deleted" &&
                (it.getString("riderId") == accountId ||
                    (account == owner && action in listOf("editTrip", "markPaid", "deleteTrip")))
        } ?: error("This trip is unavailable.")
        val status = trip.getString("status")
        if (action == "complete" && status == "completed") return false
        if (trip.optBoolean("paid")) {
            if (action == "deleteTrip") error("Paid trips cannot be deleted.")
            if (action == "markPaid") return false
            error("Paid trips cannot be edited.")
        }
        if (action == "editTrip" || action == "deleteTrip") {
            check(status != "assigned" || account == owner) { "Only the owner can change an assignment." }
        }
        if (action == "editTrip") {
            if (trip.seenEdit(accountId, request)) return false
            check(status == "active" || active) { "An active owner subscription is required." }
        }
        if (action in listOf("editTrip", "markPaid", "deleteTrip") || request.has("revision")) {
            val revision = request.opt("revision")
            check(revision is Int && revision == (trip.optJSONArray("audit")?.length() ?: 0)) {
                "Trip changed. Refresh and try again."
            }
        }
        if (!trip.has("customerName")) trip.put("customerName", "")
        if (action == "markPaid") {
            check(status == "completed") { "Complete the trip before recording payment." }
            trip.put("paid", false)
            val unpaid = JSONObject(trip, auditedFields)
            trip.put("paid", true)
            return trip.recordChange(action, account, current, unpaid)
        }
        val before = JSONObject(trip, auditedFields)
        if (action == "deleteTrip") {
            trip.put("status", "deleted")
            return trip.recordChange(action, account, current, before)
        }
        if (action == "start") {
            if (status == "active") return false
            check(status == "assigned") { "This trip is already complete." }
            check(active) { "Ask the owner to renew the subscription before starting." }
            check(trips.objects().none { it.getString("riderId") == accountId && it.getString("status") == "active" }) {
                "Finish your current trip before starting another."
            }
            trip.put("status", "active")
        } else if (action == "complete") {
            check(status == "active") { "Start this trip before confirming the fare." }
            trip.put("status", "completed")
        }
        if (request.has("customerName")) trip.put("customerName", request.optionalText("customerName", 160))
        when (trip.getString("status")) {
            "assigned" -> trip.setAssignment(request)
            "active" -> trip.put("start", request.timestamp("start").toString())
                .put("startKm", request.km("startKm").toPlainString())
            "completed" -> complete(trip, request)
        }
        return trip.recordChange(action, account, current, before)
    }

    private fun verify(request: JSONObject, accounts: JSONObject, current: OffsetDateTime): JSONObject {
        val phone = request.phone()
        val attempts = preferences.getInt("attempts", 0)
        check(
            attempts > 0 && phone == preferences.getString("requestedPhone", null) &&
                current.toEpochSecond() < preferences.getLong("expires", 0)
        ) { "Request a new code for this number." }
        if (request.optString("code") != preferences.getString("code", null)) {
            preferences.edit { putInt("attempts", attempts - 1) }
            error("Incorrect code. Check the code and try again.")
        }
        if (!accounts.has(phone)) {
            accounts.put(phone, account(phone, "Fleet owner", phone)
                .put("trips", JSONArray())
                .put("shareBps", 1000)
                .put("months", 0)
                .put("expiresAt", JSONObject.NULL))
        }
        val token = UUID.randomUUID().toString()
        val saved = preferences.edit().remove("code").remove("attempts").remove("requestedPhone").remove("expires")
            .putString("accounts", accounts.toString()).putString("token", token).putString("phone", phone).commit()
        check(saved) { "Could not save your sign-in on the phone." }
        return JSONObject().put("token", token)
    }

    private fun account(phone: String, name: String, ownerPhone: String) =
        JSONObject().put("id", UUID.randomUUID().toString()).put("phone", phone)
            .put("name", name).put("ownerPhone", ownerPhone)

    private fun complete(trip: JSONObject, request: JSONObject) {
        val start = request.timestamp("start")
        val end = request.timestamp("end")
        val startKm = request.km("startKm")
        val endKm = request.km("endKm")
        require(!end.isBefore(start)) { "Drop-off cannot precede pickup." }
        require(endKm >= startKm) { "Check the ending odometer." }
        val minutes = request.getLong("minutes")
        require(minutes >= 0) { "Enter a valid duration." }
        val km = request.km("km")
        val night = request.getBoolean("night")
        val charges = JSONArray()
        val lines = request.getJSONArray("charges").objects().map {
            val paise = it.getLong("paise")
            require(paise >= 0) { "Enter a valid amount." }
            val charge = ExtraCharge(BigDecimal.valueOf(paise, 2), it.optionalText("label", 1024))
            charges.put(JSONObject().put("label", charge.label).put("paise", paise))
            charge
        }.toList()
        val fare = FareCalculator.calculate(minutes, km, night, lines)
        val total = fare.total.movePointRight(2)
        require(total <= Long.MAX_VALUE.toBigDecimal()) { "Fare exceeds the supported range." }
        val owner = total.multiply(trip.getInt("shareBps").toBigDecimal())
            .movePointLeft(4).setScale(0, RoundingMode.HALF_UP)
        trip.put("status", "completed")
            .put("start", start.toString()).put("startKm", startKm.toPlainString())
            .put("end", end.toString()).put("endKm", endKm.toPlainString())
            .put("minutes", minutes).put("km", km.toPlainString()).put("night", night)
            .put("charges", charges).put("totalPaise", total.longValueExact())
            .put("ownerPaise", owner.longValueExact()).put("riderPaise", (total - owner).longValueExact())
    }
}

private fun JSONArray.objects() = (0 until length()).asSequence().map { getJSONObject(it) }
private fun JSONObject.phone() = getString("phone").trim().also {
    require(it.matches(Regex("""\+[1-9][0-9]{6,14}"""))) { "Enter a phone number with its country code." }
}
private fun JSONObject.required(key: String, limit: Int = 160) =
    optionalText(key, limit).also { require(it.isNotBlank()) { "Complete all required fields." } }

private fun JSONObject.optionalText(key: String, limit: Int): String {
    if (!has(key)) return ""
    val value = get(key)
    require(value is String && value.length <= limit) { "Check the $key field. Limit it to $limit characters." }
    return value.trim()
}

private fun JSONObject.setAssignment(request: JSONObject) {
    put("pickup", request.required("pickup", 512))
    put("destination", request.required("destination", 512))
    put("scheduledAt", request.timestamp("scheduledAt").toString())
    put("notes", request.optionalText("notes", 4096))
}

// The request map and the resulting trip are persisted together only after all validation succeeds.
private fun JSONObject.seenEdit(accountId: String, request: JSONObject): Boolean {
    val edits = optJSONObject("editRequests") ?: JSONObject()
    val key = accountId + "/" + request.required("requestId")
    val digest = MessageDigest.getInstance("SHA-256").digest(request.toString().toByteArray())
    val hash = Base64.getEncoder().encodeToString(digest)
    if (edits.has(key)) {
        check(edits.getString(key) == hash) { "This request ID was used for a different edit." }
        return true
    }
    put("editRequests", edits.put(key, hash))
    return false
}

private val auditedFields = arrayOf(
    "paid",
    "status", "riderName", "shareBps", "customerName", "pickup", "destination", "scheduledAt", "notes",
    "start", "startKm", "end", "endKm", "minutes", "km", "night", "charges", "totalPaise", "ownerPaise", "riderPaise",
)

private fun JSONObject.recordChange(
    action: String, account: JSONObject, current: OffsetDateTime, before: JSONObject,
): Boolean {
    val changed = auditedFields.filter { has(it) && get(it).toString() != before.opt(it)?.toString() }.toTypedArray()
    if (changed.isEmpty()) return false
    val events = optJSONArray("audit") ?: JSONArray()
    val owner = account.getString("phone") == account.getString("ownerPhone")
    val entry = JSONObject().put("action", action).put("at", current.toString())
        .put("actor", account.getString("name")).put("role", if (owner) "owner" else "rider")
        .put("before", JSONObject(before, changed)).put("after", JSONObject(this, changed))
    put("audit", events.put(entry))
    return true
}

private fun JSONObject.timestamp(key: String) = runCatching {
    OffsetDateTime.parse(getString(key))
}.getOrElse { error("Choose a valid date and time.") }

private fun JSONObject.km(key: String): BigDecimal {
    val digits = required(key)
    require(digits.length <= 48 && digits.matches(Regex("""(?:[0-9]+(?:\.[0-9]*)?|\.[0-9]+)"""))) {
        "Enter a valid distance or odometer."
    }
    return digits.toBigDecimal()
}
