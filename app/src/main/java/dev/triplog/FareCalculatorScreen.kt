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
import java.util.Locale
import java.util.UUID

private data class ChargeInput(
    val id: String = UUID.randomUUID().toString(),
    val reason: String = "",
    val amount: String = "",
)

private val chargeSaver = listSaver<List<ChargeInput>, String>(
    save = { charges -> charges.flatMap { listOf(it.id, it.reason, it.amount) } },
    restore = { values -> values.chunked(3).map { ChargeInput(it[0], it[1], it[2]) } },
)

private val decimalPattern = Regex("""(?:[0-9]+(?:\.[0-9]*)?|\.[0-9]+)""")
private fun String.decimal(): BigDecimal? = takeIf { decimalPattern.matches(it) }?.toBigDecimalOrNull()
private fun String.rupeeAmount(): BigDecimal? = decimal()?.takeIf { it.scale() <= 2 }
private fun BigDecimal.rupees(): String {
    val number = NumberFormat.getNumberInstance(Locale.forLanguageTag("en-IN")).apply {
        minimumFractionDigits = if (stripTrailingZeros().scale() > 0) 2 else 0
        maximumFractionDigits = 2
    }
    return "₹" + number.format(this)
}

@Composable
fun FareCalculatorScreen() {
    var hours by rememberSaveable { mutableStateOf(FareCalculator.INCLUDED_HOURS.toString()) }
    var minutes by rememberSaveable { mutableStateOf("0") }
    var distance by rememberSaveable { mutableStateOf(FareCalculator.INCLUDED_KM.toString()) }
    var night by rememberSaveable { mutableStateOf(false) }
    var charges by rememberSaveable(stateSaver = chargeSaver) { mutableStateOf(emptyList<ChargeInput>()) }

    val h = hours.toIntOrNull()?.takeIf { it >= 0 }
    val m = minutes.toIntOrNull()?.takeIf { it in 0..59 }
    val km = distance.decimal()
    val lines = charges.mapNotNull { charge ->
        charge.amount.rupeeAmount()?.let { ExtraCharge(it, charge.reason) }
    }
    val fare = if (h != null && m != null && km != null && lines.size == charges.size) {
        FareCalculator.calculate(h * 60L + m, km, night, lines)
    } else null

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.safeDrawingPadding().imePadding().fillMaxSize()
                .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Fare calculator", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            Column(
                modifier = Modifier.fillMaxWidth().background(Color(0xFF174936), RoundedCornerShape(20.dp)).padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("Estimated fare", color = Color(0xFFE4EDE1))
                Text(
                    fare?.total?.rupees() ?: "—",
                    modifier = Modifier.testTag("fareTotal"),
                    color = Color.White, fontFamily = FontFamily.Serif, fontSize = 44.sp, lineHeight = 48.sp,
                )
                Text(
                    if (fare == null) "Check the highlighted fields"
                    else "${FareCalculator.base.rupees()} includes ${FareCalculator.INCLUDED_HOURS} hours and ${FareCalculator.INCLUDED_KM} km",
                    color = Color(0xFFE4EDE1), style = MaterialTheme.typography.bodyMedium,
                )
            }

            SectionTitle("Trip details")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                NumberField(hours, { hours = it }, "Hours", "hours", h == null, "Enter whole hours",
                    modifier = Modifier.weight(1f))
                NumberField(minutes, { minutes = it }, "Minutes", "minutes", m == null, "Enter 0 to 59",
                    modifier = Modifier.weight(1f))
            }
            NumberField(distance, { distance = it }, "Billable distance (km)", "distance", km == null,
                "Enter a distance of zero or more", KeyboardType.Decimal, Modifier.fillMaxWidth())
            Row(
                modifier = Modifier.fillMaxWidth().toggleable(value = night, role = Role.Switch, onValueChange = { night = it })
                    .testTag("night").heightIn(min = 48.dp).padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Night charge · ${FareCalculator.nightAmount.rupees()}", modifier = Modifier.weight(1f))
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
            if (fare != null) Breakdown(fare)
            else Text("Complete the fields above to see the breakdown.")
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
private fun Breakdown(fare: FareBreakdown) {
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
                "${fare.extraHours} extra h × ${FareCalculator.perHour.rupees()} = ${fare.timeExtra.rupees()}\n" +
                    "${fare.extraKm.stripTrailingZeros().toPlainString()} extra km × ${FareCalculator.perKm.rupees()} = ${fare.distanceExtra.rupees()}",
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
