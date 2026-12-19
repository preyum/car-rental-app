package dev.triplog.fleet

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.UUID
import org.json.JSONObject

private typealias Action = (String, JSONObject) -> Unit

@Composable
private fun Form(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp), content = content,
    )
}

@Composable
private fun Submit(label: String, tag: String, enabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick, enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag(tag),
    ) { Text(label) }
}

@Composable
private fun Field(
    label: String,
    tag: String,
    value: String,
    keyboard: KeyboardType = KeyboardType.Text,
    change: (String) -> Unit,
) {
    OutlinedTextField(
        label = { Text(label) }, modifier = Modifier.fillMaxWidth().testTag(tag),
        value = value, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        onValueChange = change,
    )
}

@Composable
private fun Choice(text: String, tag: String, selected: Boolean, select: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected, role = Role.RadioButton, onClick = select)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RadioButton(selected, onClick = null)
        Text(text)
    }
}

@Composable
internal fun SubscriptionForm(state: JSONObject, busy: Boolean, action: Action, done: () -> Unit) {
    val expiry = state.optString("expiresAt")
    val current = state.getInt("months")
    var months by rememberSaveable { mutableIntStateOf(current.takeIf { it > 0 } ?: 1) }
    val requestId = rememberSaveable { UUID.randomUUID().toString() }
    var priorExpiry by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(expiry, priorExpiry) {
        if (priorExpiry != null && priorExpiry != expiry) done()
    }
    Form {
        if (!state.isNull("expiresAt")) {
            Text(if (state.getBoolean("active")) "Active until ${localStamp(expiry)}"
                else "Expired ${localStamp(expiry)}")
        }
        Text("Choose how long the fleet can add riders and dispatch trips. No payment will be taken.")
        if ((state.optJSONArray("invitations")?.length() ?: 0) > 0) {
            Text("Activating your own plan declines all rider invitations. Go back to join a fleet instead.",
                color = MaterialTheme.colorScheme.error)
        }
        Choice("Monthly", "months1", months == 1) { months = 1 }
        Choice("Quarterly", "months3", months == 3) { months = 3 }
        Choice("Yearly", "months12", months == 12) { months = 12 }
        Submit(if (current == 0) "Activate plan" else "Renew plan", "activatePlan", !busy) {
            priorExpiry = expiry
            action("subscribe", JSONObject().put("months", months).put("requestId", requestId))
        }
    }
}

@Composable
internal fun RiderForm(riders: List<JSONObject>, demo: Boolean, busy: Boolean, action: Action, done: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("+91") }
    var submittedPhone by rememberSaveable { mutableStateOf("") }
    val normalized = phone.filterNot { it.isWhitespace() || it == '-' }
    val valid = Regex("""\+[1-9][0-9]{7,14}""").matches(normalized)
    val exists = riders.any { it.getString("phone") == normalized }
    val added = riders.any { it.getString("phone") == submittedPhone }
    LaunchedEffect(added) { if (added) done() }
    Form {
        Text(if (demo) "The rider will use this number to sign in with a one-time code."
            else "The rider must sign in with this number and accept your invitation in the app before you can assign trips.")
        Field("Rider name", "riderName", name) { name = it }
        Field("Mobile with country code", "riderPhone", phone, KeyboardType.Phone) { phone = it }
        if (exists) Text("You already added this number.", color = MaterialTheme.colorScheme.error)
        else if (!valid) Text("Include the country code, for example +919000000001.")
        Submit(if (demo) "Add rider" else "Invite rider", "saveRider", !busy && !exists && name.isNotBlank() && valid) {
            submittedPhone = normalized
            action("addRider", JSONObject().put("name", name.trim()).put("phone", normalized))
        }
    }
}

@Composable
internal fun ShareForm(current: Int, busy: Boolean, action: Action, done: () -> Unit) {
    var input by rememberSaveable { mutableStateOf(percentage(current)) }
    var submitted by rememberSaveable { mutableIntStateOf(-1) }
    LaunchedEffect(current, submitted) { if (submitted == current) done() }
    val share = input.takeIf { Regex("""[0-9]{1,3}(?:\.[0-9]{0,2})?""").matches(it) }
        ?.toBigDecimalOrNull()?.movePointRight(2)?.toInt()?.takeIf { it in 0..10000 }
    Form {
        Text("The owner percentage applies to new assignments. Existing trips keep their original split.")
        Field("Owner share (%)", "sharePercent", input, KeyboardType.Decimal) { input = it }
        if (share != null) Text("Rider share · ${percentage(10000 - share)}%")
        else Text("Enter 0–100 with up to two decimal places.", color = MaterialTheme.colorScheme.error)
        Submit("Save share", "saveShare", !busy && share != null) {
            submitted = requireNotNull(share)
            if (share == current) done() else action("setShare", JSONObject().put("shareBps", share))
        }
    }
}

@Composable
internal fun AssignmentForm(
    riders: List<JSONObject>, trips: List<JSONObject>, share: Int, busy: Boolean, action: Action, done: () -> Unit,
    original: JSONObject? = null,
) {
    var selected by rememberSaveable { mutableStateOf(original?.getString("riderId") ?: riders.firstOrNull()?.getString("id")) }
    var customerName by rememberSaveable { mutableStateOf(original?.optString("customerName").orEmpty()) }
    var pickup by rememberSaveable { mutableStateOf(original?.getString("pickup").orEmpty()) }
    var destination by rememberSaveable { mutableStateOf(original?.getString("destination").orEmpty()) }
    var notes by rememberSaveable { mutableStateOf(original?.optString("notes").orEmpty()) }
    var time by rememberSaveable {
        mutableStateOf(original?.let {
            OffsetDateTime.parse(it.getString("scheduledAt")).atZoneSameInstant(ZoneId.systemDefault())
        } ?: ZonedDateTime.now().plusMinutes(15).truncatedTo(ChronoUnit.MINUTES))
    }
    val requestId = rememberSaveable { UUID.randomUUID().toString() }
    var submitted by rememberSaveable { mutableStateOf(false) }
    val initialIds = rememberSaveable { ArrayList(trips.map { it.getString("id") }) }
    val added = submitted && trips.any {
        it.getString("id") !in initialIds && it.getString("riderId") == selected &&
            it.getString("pickup") == pickup.trim() && it.getString("destination") == destination.trim()
    }
    LaunchedEffect(added) { if (added) done() }
    val context = LocalContext.current
    Form {
        Text("Rider", style = MaterialTheme.typography.titleMedium)
        if (original != null) Text(original.getString("riderName"))
        else riders.forEach { rider ->
            val id = rider.getString("id")
            Choice("${rider.getString("name")} · ${rider.getString("phone")}", "rider-$id", selected == id) {
                selected = id
            }
        }
        Field("Customer name (optional)", "customerName", customerName) { customerName = it }
        if (customerName.length > 160) Text("Use up to 160 characters.", color = MaterialTheme.colorScheme.error)
        Field("Pickup location", "pickup", pickup) { pickup = it }
        Field("Destination", "destination", destination) { destination = it }
        Text("Scheduled pickup", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    DatePickerDialog(context, { _, year, month, day ->
                        time = time.with(java.time.LocalDate.of(year, month + 1, day))
                    }, time.year, time.monthValue - 1, time.dayOfMonth).show()
                },
                modifier = Modifier.weight(1.3f).testTag("scheduleDate"),
                contentPadding = PaddingValues(8.dp),
            ) { Text(time.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH))) }
            OutlinedButton(
                onClick = {
                    TimePickerDialog(context, { _, hour, minute ->
                        time = time.withHour(hour).withMinute(minute)
                    }, time.hour, time.minute, android.text.format.DateFormat.is24HourFormat(context)).show()
                },
                modifier = Modifier.weight(1f).testTag("scheduleTime"),
                contentPadding = PaddingValues(8.dp),
            ) { Text(time.format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH))) }
        }
        Field("Notes (optional)", "notes", notes) { notes = it }
        Text("Owner ${percentage(share)}% · Rider ${percentage(10000 - share)}%")
        Submit(if (original == null) "Assign trip" else "Save changes", "saveAssignment",
            !busy && customerName.length <= 160 && pickup.isNotBlank() && destination.isNotBlank() &&
                riders.any { it.getString("id") == selected },
        ) {
            submitted = true
            val previousTime = original?.getString("scheduledAt")
            val scheduledAt = if (previousTime != null && OffsetDateTime.parse(previousTime).toInstant() == time.toInstant()) {
                previousTime
            } else time.toOffsetDateTime().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
            val fields = JSONObject()
                .put("customerName", customerName.trim())
                .put("pickup", pickup.trim())
                .put("destination", destination.trim())
                .put("scheduledAt", scheduledAt)
                .put("notes", notes.trim())
            if (original == null) action("assign", fields.put("riderId", selected).put("requestId", requestId))
            else action("editTrip", fields)
        }
    }
}
