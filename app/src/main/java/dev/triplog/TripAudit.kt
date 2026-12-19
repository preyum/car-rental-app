package dev.triplog

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class TripChange(val field: String, val before: String, val after: String)

data class TripAuditEntry(val editedAt: String, val actor: String, val changes: List<TripChange>)

private val eventTime = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm:ss a", Locale.ENGLISH)
private val tripTime = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a XXX", Locale.ENGLISH)

fun tripChanges(before: Trip, after: Trip): List<TripChange> = buildList {
    fun compare(field: String, from: String?, to: String?) {
        if (from != to) add(TripChange(field, from.orEmpty(), to.orEmpty()))
    }
    fun BigDecimal.distance() = "${stripTrailingZeros().toPlainString()} km"
    fun BigDecimal.money() = "₹${setScale(2).toPlainString()}"
    fun Long.duration() = "${this / 60}h ${this % 60}m"

    compare("Customer name", before.customerName, after.customerName)
    compare("Trip date", before.date.toString(), after.date.toString())
    compare("Pickup", before.start?.format(tripTime), after.start?.format(tripTime))
    compare("Drop-off", before.end?.format(tripTime), after.end?.format(tripTime))
    compare("Starting odometer", before.startKm?.distance(), after.startKm?.distance())
    compare("Ending odometer", before.endKm?.distance(), after.endKm?.distance())
    compare("Billable time", before.minutes?.duration(), after.minutes?.duration())
    compare("Billable distance", before.km?.distance(), after.km?.distance())
    compare("Night charge", if (before.night) "Yes" else "No", if (after.night) "Yes" else "No")
    val original = before.fare?.charges.orEmpty()
    val updated = after.fare?.charges.orEmpty()
    for (index in 0 until maxOf(original.size, updated.size)) {
        compare("Charge ${index + 1}", original.getOrNull(index)?.amount?.money(), updated.getOrNull(index)?.amount?.money())
        compare("Reason ${index + 1}", original.getOrNull(index)?.reason.orEmpty(), updated.getOrNull(index)?.reason.orEmpty())
    }
    compare("Total fare", before.fare?.total?.money(), after.fare?.total?.money())
}

@Composable
fun TripAuditLog(entries: List<TripAuditEntry>) {
    if (entries.isEmpty()) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(
            onClick = { expanded = !expanded },
            modifier = Modifier.fillMaxWidth().testTag("tripAudit"),
        ) { Text(if (expanded) "Hide change history" else "Change history · ${entries.size}") }
        if (expanded) entries.forEach { entry ->
            val editedAt = runCatching {
                OffsetDateTime.parse(entry.editedAt).atZoneSameInstant(ZoneId.systemDefault()).format(eventTime)
            }.getOrDefault(entry.editedAt)
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.primaryContainer) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(editedAt, fontWeight = FontWeight.Bold)
                    Text(entry.actor, style = MaterialTheme.typography.bodyMedium)
                    entry.changes.forEach { change ->
                        HorizontalDivider()
                        Text(change.field, style = MaterialTheme.typography.labelLarge)
                        Text("${change.before.ifBlank { "—" }} → ${change.after.ifBlank { "—" }}")
                    }
                }
            }
        }
    }
}
