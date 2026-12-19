package dev.triplog.fleet

import dev.triplog.TripAuditEntry
import dev.triplog.TripChange
import org.json.JSONObject

private val fields = linkedMapOf(
    "paid" to "Payment status",
    "customerName" to "Customer name", "riderName" to "Rider", "pickup" to "Pickup location",
    "destination" to "Destination", "scheduledAt" to "Scheduled pickup", "notes" to "Notes",
    "start" to "Pickup time", "startKm" to "Starting odometer", "end" to "Drop-off time",
    "endKm" to "Ending odometer", "minutes" to "Billable time", "km" to "Billable distance",
    "night" to "Night charge", "charges" to "Additional charges", "shareBps" to "Owner percentage",
    "totalPaise" to "Customer fare", "ownerPaise" to "Owner share", "riderPaise" to "Rider share",
)

private fun JSONObject.displayValue(field: String): String {
    if (isNull(field)) return ""
    return when (field) {
        "paid" -> if (getBoolean(field)) "Paid" else "Due"
        "scheduledAt", "start", "end" -> localStamp(getString(field))
        "startKm", "endKm", "km" -> "${getString(field).toBigDecimal().stripTrailingZeros().toPlainString()} km"
        "minutes" -> getLong(field).let { "${it / 60}h ${it % 60}m" }
        "night" -> if (getBoolean(field)) "Yes" else "No"
        "charges" -> getJSONArray(field).records().joinToString(", ") {
            "${it.optString("label").ifBlank { "Extra charge" }} ${money(it.getLong("paise"))}"
        }
        "shareBps" -> "${percentage(getInt(field))}%"
        "totalPaise", "ownerPaise", "riderPaise" -> money(getLong(field))
        else -> getString(field)
    }
}

internal fun JSONObject.auditEntries(): List<TripAuditEntry> =
    optJSONArray("audit")?.records().orEmpty().asReversed().map { event ->
        val action = when (event.getString("action")) {
            "assign" -> "Assigned"
            "start" -> "Started"
            "complete" -> "Completed"
            "markPaid" -> "Marked paid"
            else -> "Edited"
        }
        val actor = if (event.getString("role") == "owner") "Fleet owner" else "${event.getString("actor")} (rider)"
        val before = event.getJSONObject("before")
        val after = event.getJSONObject("after")
        val changes = fields.mapNotNull { (key, label) ->
            if (!before.has(key) && !after.has(key)) return@mapNotNull null
            val previous = before.displayValue(key)
            val next = after.displayValue(key)
            if (previous == next) null else TripChange(label, previous, next)
        }
        TripAuditEntry(event.getString("at"), "$action · $actor", changes)
    }
