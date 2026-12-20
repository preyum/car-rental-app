package dev.triplog

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.triplog.fare.AppliedExtra
import dev.triplog.fare.ExtraCharge
import dev.triplog.fare.FareBreakdown
import dev.triplog.fare.FareCalculator
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

private data class ChargeInput(
    val id: String = UUID.randomUUID().toString(),
    val reason: String = "",
    val amount: String = "",
)

private val chargeSaver = listSaver<List<ChargeInput>, String>(
    // listSaver treats an empty list as absent. Keep a marker when the last charge was removed.
    save = { charges -> listOf("charges") + charges.flatMap { listOf(it.id, it.reason, it.amount) } },
    restore = { values -> values.drop(1).chunked(3).map { ChargeInput(it[0], it[1], it[2]) } },
)

private val decimalPattern = Regex("""(?:[0-9]+(?:\.[0-9]*)?|\.[0-9]+)""")
private fun String.decimal(): BigDecimal? = takeIf { decimalPattern.matches(it) }?.toBigDecimalOrNull()
private fun String.rupeeAmount(): BigDecimal? = decimal()?.takeIf { it.scale() <= 2 }
internal fun BigDecimal.rupees(): String {
    val number = NumberFormat.getNumberInstance(Locale.forLanguageTag("en-IN")).apply {
        minimumFractionDigits = if (stripTrailingZeros().scale() > 0) 2 else 0
        maximumFractionDigits = 2
    }
    return "₹" + number.format(this)
}

@Composable
fun FareCalculatorScreen(onBack: (() -> Unit)? = null) {
    FareEditor(trip = null, onBack = onBack, busy = false, onConfirm = null)
}

@Composable
fun FareReview(trip: Trip, onBack: () -> Unit, onConfirm: (Trip) -> Unit, busy: Boolean) {
    key(trip.id) {
        FareEditor(trip, onBack, busy, onConfirm)
    }
}

@Composable
private fun FareEditor(trip: Trip?, onBack: (() -> Unit)?, busy: Boolean, onConfirm: ((Trip) -> Unit)?) {
    val rates = trip?.rates ?: Tariff()
    val initialMinutes = trip?.minutes ?: (rates.includedHours * 60L)
    // A corrected measurement refreshes its own default. Other edits survive returning from entry.
    var hours by key(initialMinutes) { rememberSaveable { mutableStateOf((initialMinutes / 60).toString()) } }
    var minutes by key(initialMinutes) { rememberSaveable { mutableStateOf((initialMinutes % 60).toString()) } }
    var distance by key(trip?.km) {
        rememberSaveable { mutableStateOf(trip?.km?.toPlainString() ?: rates.includedKm.toString()) }
    }
    var nightChoice by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val night = nightChoice ?: trip?.night ?: false
    var charges by rememberSaveable(stateSaver = chargeSaver) {
        mutableStateOf(trip?.fare?.charges.orEmpty().map {
            ChargeInput(reason = it.reason, amount = it.amount.toPlainString())
        })
    }

    val h = hours.toIntOrNull()?.takeIf { it >= 0 }
    val m = minutes.toIntOrNull()?.takeIf { it in 0..59 }
    val km = distance.decimal()
    val lines = charges.mapNotNull { charge ->
        charge.amount.rupeeAmount()?.let { ExtraCharge(it, charge.reason) }
    }
    val duration = if (h != null && m != null) h * 60L + m else null
    val fare = if (duration != null && km != null && lines.size == charges.size) {
        FareCalculator.calculate(duration, km, night, lines, rates = rates)
    } else null

    FarePage(if (trip == null) "Fare calculator" else "Review fare", onBack, busy) {
        TotalPanel(
            title = "Estimated fare",
            amount = fare?.total,
            caption = if (fare == null) "Check the highlighted fields"
                else "${rates.base.rupees()} includes ${rates.includedHours} hours and ${rates.includedKm} km",
            tag = "fareTotal",
        )

        if (trip != null) RecordedTrip(trip)
        SectionTitle(if (trip == null) "Trip details" else "Billable time and distance")
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NumberField(hours, { hours = it }, "Hours", "hours", h == null, "Enter whole hours",
                modifier = Modifier.weight(1f))
            NumberField(minutes, { minutes = it }, "Minutes", "minutes", m == null, "Enter 0 to 59",
                modifier = Modifier.weight(1f))
        }
        NumberField(distance, { distance = it }, "Billable distance (km)", "distance", km == null,
            "Enter a distance of zero or more", KeyboardType.Decimal, Modifier.fillMaxWidth())
        Row(
            modifier = Modifier.fillMaxWidth().toggleable(
                value = night, role = Role.Switch, onValueChange = { nightChoice = it },
            ).testTag("night").heightIn(min = 48.dp).padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Night charge · ${rates.nightAmount.rupees()}", modifier = Modifier.weight(1f))
            Text(if (night) "Yes" else "No", style = MaterialTheme.typography.labelLarge)
            Switch(checked = night, onCheckedChange = null)
        }

        HorizontalDivider()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { SectionTitle("Additional charges") }
            TextButton(onClick = { charges = charges + ChargeInput() }) { Text("Add charge") }
        }
        charges.forEach { row ->
            key(row.id) {
                ChargeEditor(
                    row,
                    update = { changed -> charges = charges.map { if (it.id == row.id) changed else it } },
                    remove = { charges = charges.filterNot { it.id == row.id } },
                )
            }
        }
        HorizontalDivider()
        SectionTitle("Fare breakdown")
        if (fare != null) Breakdown(fare, rates)
        else Text("Complete the fields above to see the breakdown.")

        if (trip != null && onConfirm != null) {
            Button(
                onClick = {
                    if (fare != null && !busy) {
                        onConfirm(trip.copy(minutes = duration, km = km, night = night, fare = fare))
                    }
                },
                enabled = fare != null && !busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp).testTag("confirmFare"),
                shape = RoundedCornerShape(16.dp),
            ) {
                Text(when {
                    busy -> "Saving…"
                    trip.fare != null -> "Save changes"
                    else -> "Confirm fare"
                })
            }
        }
    }
}

@Composable
fun FareDetail(
    trip: Trip, onBack: () -> Unit, onEdit: () -> Unit, history: List<TripAuditEntry>,
    busy: Boolean, onPaid: () -> Unit, onDelete: () -> Unit,
) {
    val fare = requireNotNull(trip.fare)
    FarePage("Trip receipt", onBack, busy) {
        TotalPanel(
            title = "Confirmed fare",
            amount = fare.total,
            caption = "Billed for ${durationText(requireNotNull(trip.minutes))} · ${requireNotNull(trip.km).kmText()} km",
            tag = "savedTotal",
        )
        RecordedTrip(trip)
        ReceiptPayment(trip.id, trip.revision, fare.total.rupees(), trip.paid, busy, onPaid)
        if (!trip.paid) {
            OutlinedButton(onClick = onEdit, enabled = !busy, modifier = Modifier.fillMaxWidth().testTag("editTrip")) {
                Text("Edit trip")
            }
        }
        SectionTitle("Fare breakdown")
        Breakdown(fare, trip.rates)
        TripAuditLog(history)
        DeleteLocalTrip(trip, busy, onDelete)
    }
}

@Composable
private fun FarePage(
    title: String,
    onBack: (() -> Unit)?,
    busy: Boolean,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.safeDrawingPadding().imePadding().fillMaxSize()
                .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold)
                if (onBack != null) {
                    TextButton(onClick = onBack, enabled = !busy, modifier = Modifier.testTag("fareBack")) {
                        Text("Back")
                    }
                }
            }
            content()
        }
    }
}

@Composable
private fun TotalPanel(title: String, amount: BigDecimal?, caption: String, tag: String) {
    Column(
        modifier = Modifier.fillMaxWidth().background(Color(0xFF174936), RoundedCornerShape(20.dp)).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(title, color = Color(0xFFE4EDE1))
        Text(
            amount?.rupees() ?: "—", modifier = Modifier.testTag(tag),
            color = Color.White, fontFamily = FontFamily.Serif, fontSize = 44.sp, lineHeight = 48.sp,
        )
        Text(caption, color = Color(0xFFE4EDE1), style = MaterialTheme.typography.bodyMedium)
    }
}

private val dateFormat = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
private val timestampFormat = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.ENGLISH)
private fun durationText(minutes: Long) = "${minutes / 60}h ${minutes % 60}m"
private fun BigDecimal.kmText() = stripTrailingZeros().toPlainString()

@Composable
private fun RecordedTrip(trip: Trip) {
    val start = trip.start
    val end = trip.end
    val startKm = trip.startKm
    val endKm = trip.endKm
    val measurements = buildList {
        trip.measuredMinutes?.let { add(durationText(it)) }
        trip.measuredKm?.let { add("${it.kmText()} km") }
    }
    Column(
        modifier = Modifier.fillMaxWidth().testTag("recordedTrip"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val source = if (trip.isPast) "Previous trip" else "Live trip"
        if (trip.customerName.isNotBlank()) Text(trip.customerName, fontWeight = FontWeight.Bold)
        Text("$source · ${trip.date.format(dateFormat)}", style = MaterialTheme.typography.titleMedium)
        if (measurements.isNotEmpty()) {
            Text("Recorded ${measurements.joinToString(" · ")}", fontWeight = FontWeight.Medium)
        }
        if (start != null && end != null) {
            Text("Pickup · ${start.format(timestampFormat)}", style = MaterialTheme.typography.bodyMedium)
            Text("Drop-off · ${end.format(timestampFormat)}", style = MaterialTheme.typography.bodyMedium)
        }
        if (startKm != null && endKm != null) {
            Text("Odometer · ${startKm.kmText()} → ${endKm.kmText()} km", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
}

@Composable
private fun NumberField(
    value: String,
    change: (String) -> Unit,
    label: String,
    tag: String,
    invalid: Boolean,
    error: String,
    keyboard: KeyboardType = KeyboardType.Number,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value, onValueChange = change, modifier = modifier.testTag(tag),
        label = { Text(label) }, singleLine = true, isError = invalid,
        supportingText = if (invalid) ({ Text(error) }) else null,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
    )
}

@Composable
private fun ChargeEditor(row: ChargeInput, update: (ChargeInput) -> Unit, remove: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(12.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = row.reason, onValueChange = { update(row.copy(reason = it)) },
            label = { Text("Reason (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("reason"),
        )
        NumberField(row.amount, { update(row.copy(amount = it)) }, "Amount (₹)", "amount",
            row.amount.rupeeAmount() == null, "Enter an amount with up to two decimal places",
            KeyboardType.Decimal, Modifier.fillMaxWidth())
        TextButton(onClick = remove, modifier = Modifier.align(Alignment.End)) { Text("Remove charge") }
    }
}

@Composable
private fun Breakdown(fare: FareBreakdown, rates: Tariff) {
    val extraLabel = when (fare.appliedExtra) {
        AppliedExtra.NONE -> "Trip extra"
        AppliedExtra.TIME -> "Time extra"
        AppliedExtra.DISTANCE -> "Distance extra"
        AppliedExtra.TIE -> "Equal extras · charged once"
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FareLine("Base fare", fare.base)
        FareLine(extraLabel, fare.appliedAmount)
        if (fare.appliedExtra != AppliedExtra.NONE) {
            Text(
                "${fare.extraHours} extra h × ${rates.perHour.rupees()} = ${fare.timeExtra.rupees()}\n" +
                    "${fare.extraKm.stripTrailingZeros().toPlainString()} extra km × ${rates.perKm.rupees()} = ${fare.distanceExtra.rupees()}",
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
            )
        }
        FareLine("Night charge", fare.night)
        fare.charges.forEach { FareLine(it.label, it.amount) }
        HorizontalDivider()
        FareLine("Total fare", fare.total, emphasis = true)
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun FareLine(label: String, amount: BigDecimal, emphasis: Boolean = false) {
    val weight = if (emphasis) FontWeight.Bold else FontWeight.Normal
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, modifier = Modifier.weight(1f), fontWeight = weight)
        Text(amount.rupees(), textAlign = TextAlign.End, fontWeight = weight)
    }
}
