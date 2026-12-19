package dev.triplog

import android.app.DatePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.Serializable
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

internal enum class PaymentFilter(val label: String) { ALL("All"), PAID("Paid"), DUE("Due") }

internal data class TripDates(val from: LocalDate, val to: LocalDate) : Serializable {
    init { require(from <= to) }
    operator fun contains(day: LocalDate) = day >= from && day <= to
}

internal data class HistorySummary<T>(
    val visible: List<T>, val collected: BigDecimal, val due: BigDecimal,
    val paidCount: Int, val dueCount: Int,
)

internal data class HistoryFilter(
    val payment: PaymentFilter = PaymentFilter.ALL,
    val dates: TripDates? = null,
) : Serializable {
    // Only the date range narrows the totals. Compare both balances even when viewing one status.
    fun <T> summarize(
        receipts: List<T>, date: (T) -> LocalDate, paid: (T) -> Boolean, amount: (T) -> BigDecimal,
    ): HistorySummary<T> {
        val visible = mutableListOf<T>()
        var collected = BigDecimal.ZERO
        var due = BigDecimal.ZERO
        var paidCount = 0
        var dueCount = 0
        for (receipt in receipts) {
            if (dates != null && date(receipt) !in dates) continue
            if (paid(receipt)) {
                collected += amount(receipt)
                paidCount++
                if (payment != PaymentFilter.DUE) visible.add(receipt)
            } else {
                due += amount(receipt)
                dueCount++
                if (payment != PaymentFilter.PAID) visible.add(receipt)
            }
        }
        return HistorySummary(visible, collected, due, paidCount, dueCount)
    }
}

private val dayFormat = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

@Composable
internal fun FareSummary(summary: HistorySummary<*>, filter: HistoryFilter, onFilter: (HistoryFilter) -> Unit) {
    Surface(color = Color.White, shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Customer fares", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                DateFilter(filter, onFilter, "dateFilter")
            }
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Balance("Total collected", summary.collected, "collectedTotal", Color(0xFF174936), Color(0xFFE1F1E6))
                Balance("Total due", summary.due, "dueTotal", Color(0xFF754309), Color(0xFFFFEFD2))
            }
        }
    }
}

@Composable
private fun RowScope.Balance(label: String, total: BigDecimal, tag: String, ink: Color, tint: Color) {
    Surface(Modifier.weight(1f), color = tint, contentColor = ink, shape = RoundedCornerShape(14.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            val value = total.rupees()
            Text(value, Modifier.testTag(tag), fontWeight = FontWeight.Bold,
                style = if (value.length > 9) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
internal fun HistoryControls(
    title: String, summary: HistorySummary<*>, filter: HistoryFilter, onFilter: (HistoryFilter) -> Unit,
    repeatDates: Boolean = false,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            if (repeatDates) DateFilter(filter, onFilter, "historyDates")
        }
        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (option in PaymentFilter.entries) {
                val selected = option == filter.payment
                val count = when (option) {
                    PaymentFilter.ALL -> summary.paidCount + summary.dueCount
                    PaymentFilter.PAID -> summary.paidCount
                    PaymentFilter.DUE -> summary.dueCount
                }
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(24.dp),
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Box(
                        Modifier.testTag("filter${option.label}").selectable(selected, role = Role.RadioButton) {
                            onFilter(filter.copy(payment = option))
                        }.heightIn(min = 48.dp).padding(4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("${option.label} ($count)", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
internal fun EmptyHistory(filter: HistoryFilter, onFilter: (HistoryFilter) -> Unit) {
    if (filter == HistoryFilter()) {
        Text("Your confirmed fares will appear here.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else {
        Column {
            Text("No trips match these filters.")
            TextButton(onClick = { onFilter(HistoryFilter()) }) { Text("Clear filters") }
        }
    }
}

@Composable
private fun DateFilter(filter: HistoryFilter, onFilter: (HistoryFilter) -> Unit, tag: String) {
    var open by rememberSaveable { mutableStateOf(false) }
    val dates = filter.dates
    val label = when {
        dates == null -> "All dates"
        dates.from == dates.to -> dates.from.format(dayFormat)
        else -> "${dates.from.format(dayFormat)} –\n${dates.to.format(dayFormat)}"
    }
    TextButton(onClick = { open = true }, modifier = Modifier.testTag(tag)) {
        Text(label)
        Text(" ▾")
    }
    if (!open) return

    val today = LocalDate.now()
    var from by rememberSaveable { mutableStateOf(dates?.from ?: today) }
    var to by rememberSaveable { mutableStateOf(dates?.to ?: today) }
    fun select(range: TripDates?) {
        onFilter(filter.copy(dates = range))
        open = false
    }
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("Filter by trip date") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Uses the pickup date or the date entered for a previous trip. Both dates are included.")
                TextButton(onClick = { select(null) }, modifier = Modifier.testTag("allDates")) { Text("All dates") }
                TextButton(onClick = { select(TripDates(today, today)) }) { Text("Today") }
                TextButton(onClick = { select(TripDates(today.withDayOfMonth(1), today.withDayOfMonth(today.lengthOfMonth()))) }) {
                    Text("This month")
                }
                HorizontalDivider()
                Text("Custom range", Modifier.padding(vertical = 12.dp), fontWeight = FontWeight.SemiBold)
                DateField("From", from) { from = it }
                DateField("To", to) { to = it }
                if (from > to) Text("Choose an end date on or after the start date.", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } },
        confirmButton = {
            Button(onClick = { select(TripDates(from, to)) }, enabled = from <= to) { Text("Apply range") }
        },
    )
}

@Composable
private fun DateField(label: String, value: LocalDate, onChange: (LocalDate) -> Unit) {
    val context = LocalContext.current
    OutlinedButton(
        onClick = {
            DatePickerDialog(context, { _, year, month, day ->
                onChange(LocalDate.of(year, month + 1, day))
            }, value.year, value.monthValue - 1, value.dayOfMonth).show()
        },
        modifier = Modifier.fillMaxWidth().testTag("date$label"),
    ) {
        Text(label, Modifier.weight(1f))
        Text(value.format(dayFormat))
    }
}
