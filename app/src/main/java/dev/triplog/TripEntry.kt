package dev.triplog

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private val tripDateFormat = DateTimeFormatter.ofPattern("d MMM uuuu", Locale.ENGLISH)
private val tripTimeFormat = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
private val readingPattern = Regex("""(?:[0-9]+(?:\.[0-9]*)?|\.[0-9]+)""")

private fun String.reading() = takeIf { readingPattern.matches(it) }?.toBigDecimalOrNull()

@Composable
fun TripEntry(trip: Trip, onBack: () -> Unit, onSubmit: (Trip) -> Unit, busy: Boolean) {
    val pickup = !trip.isPast && trip.start == null
    val title = when {
        trip.isPast -> "Add previous trip"
        pickup -> "Start trip"
        else -> "Finish trip"
    }

    val now = remember(trip.id, pickup) { ZonedDateTime.now().truncatedTo(ChronoUnit.MINUTES) }
    var start by rememberSaveable(trip.id, pickup) {
        mutableStateOf(trip.start ?: now.with(trip.date))
    }
    var end by rememberSaveable(trip.id, pickup) { mutableStateOf(trip.end ?: now) }
    var useTimes by rememberSaveable(trip.id, pickup) {
        mutableStateOf(!trip.isPast || trip.start != null)
    }
    var useOdometers by rememberSaveable(trip.id, pickup) {
        mutableStateOf(!trip.isPast || trip.startKm != null)
    }
    var startKm by rememberSaveable(trip.id, pickup) { mutableStateOf(trip.startKm?.toPlainString().orEmpty()) }
    var endKm by rememberSaveable(trip.id, pickup) { mutableStateOf(trip.endKm?.toPlainString().orEmpty()) }
    var pastKm by rememberSaveable(trip.id) { mutableStateOf(trip.km?.toPlainString().orEmpty()) }
    var hours by rememberSaveable(trip.id) { mutableStateOf(trip.minutes?.div(60)?.toString().orEmpty()) }
    var minutes by rememberSaveable(trip.id) { mutableStateOf(trip.minutes?.rem(60)?.toString() ?: "0") }
    var attempted by rememberSaveable(trip.id, pickup) { mutableStateOf(false) }

    val initial = if (useOdometers) startKm.reading() else null
    val final = if (useOdometers && !pickup) endKm.reading() else null
    val distance = when {
        !useOdometers -> pastKm.reading()
        initial == null || final == null -> null
        else -> final - initial
    }
    val h = hours.toIntOrNull()?.takeIf { it >= 0 }
    val m = minutes.toIntOrNull()?.takeIf { it in 0..59 }
    val duration = when {
        pickup -> null
        useTimes -> Duration.between(start, end).toMinutes()
        h != null && m != null -> h * 60L + m
        else -> null
    }
    val backwardsTime = duration != null && duration < 0
    val backwardsReading = distance != null && distance.signum() < 0
    val valid = if (pickup) initial != null
        else duration != null && distance != null && !backwardsTime && !backwardsReading

    fun changeStart(value: ZonedDateTime) {
        if (trip.isPast && end.toLocalDate() == start.toLocalDate()) {
            end = end.with(value.toLocalDate())
        }
        start = value
    }

    fun submit() {
        attempted = true
        if (!valid || busy) return
        val entry = trip.copy(
            date = start.toLocalDate(),
            start = if (useTimes) start else null,
            end = if (useTimes && !pickup) end else null,
            startKm = initial,
            endKm = final,
            minutes = duration,
            km = distance,
        )
        onSubmit(entry.copy(night = entry.suggestNight()))
    }

    Surface(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.safeDrawingPadding().imePadding().fillMaxSize()
                .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            TextButton(onClick = onBack, enabled = !busy, contentPadding = PaddingValues(0.dp)) {
                Text("Back")
            }
            Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            if (pickup) {
                Text(
                    "Already on the road? Enter the original pickup time and odometer reading.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (trip.isPast) {
                EntryOption("Use pickup and drop-off times", "useTimes", useTimes) { useTimes = it }
            }
            DateAndTime(
                label = if (useTimes) "Pickup" else "Trip date",
                value = start, showTime = useTimes, tag = "start", onChange = ::changeStart,
            )
            if (!pickup) {
                if (useTimes) {
                    DateAndTime("Drop-off", end, true, "end") { end = it }
                    if (backwardsTime) {
                        Text("Choose a drop-off after pickup. Check the date for overnight trips.",
                            color = MaterialTheme.colorScheme.error)
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        EntryNumber("Hours", "pastHours", hours, { hours = it },
                            error = if (h == null && (attempted || hours.isNotBlank())) "Enter whole hours" else null,
                            modifier = Modifier.weight(1f), whole = true)
                        EntryNumber("Minutes", "pastMinutes", minutes, { minutes = it },
                            error = if (m == null && (attempted || minutes.isNotBlank())) "Enter 0 to 59" else null,
                            modifier = Modifier.weight(1f), whole = true)
                    }
                }
            }
            HorizontalDivider()
            if (trip.isPast) {
                EntryOption("Use odometer readings", "useOdometers", useOdometers) { useOdometers = it }
            }
            if (useOdometers) {
                EntryNumber("Starting odometer (km)", "startKm", startKm, { startKm = it },
                    error = if (initial == null && (attempted || startKm.isNotBlank())) "Enter the starting reading" else null)
                if (!pickup) {
                    EntryNumber("Ending odometer (km)", "endKm", endKm, { endKm = it },
                        error = when {
                            backwardsReading -> "Ending reading must be at least the starting reading"
                            final == null && (attempted || endKm.isNotBlank()) -> "Enter the ending reading"
                            else -> null
                        })
                }
            } else {
                EntryNumber("Distance (km)", "pastKm", pastKm, { pastKm = it },
                    error = if (distance == null && (attempted || pastKm.isNotBlank())) "Enter the distance travelled" else null)
            }
            if (!pickup) {
                val elapsed = duration?.takeIf { it >= 0 }?.let { "${it / 60}h ${it % 60}m" } ?: "—"
                val travelled = distance?.takeIf { it.signum() >= 0 }?.let {
                    "${it.stripTrailingZeros().toPlainString()} km"
                } ?: "—"
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer) {
                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Trip totals", style = MaterialTheme.typography.labelLarge)
                        Text("$elapsed  ·  $travelled", style = MaterialTheme.typography.titleLarge)
                    }
                }
            }
            Button(
                onClick = ::submit,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp).testTag("submitEntry"),
            ) {
                Text(if (pickup) "Start trip" else "Review fare")
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun EntryOption(label: String, tag: String, selected: Boolean, change: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(tag)
            .toggleable(value = selected, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Switch(checked = selected, onCheckedChange = null)
    }
}

@Composable
private fun DateAndTime(
    label: String,
    value: ZonedDateTime,
    showTime: Boolean,
    tag: String,
    onChange: (ZonedDateTime) -> Unit,
) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                modifier = Modifier.weight(1.3f).heightIn(min = 48.dp).testTag(tag + "Date"),
                shape = MaterialTheme.shapes.medium,
                contentPadding = PaddingValues(8.dp),
                onClick = {
                    DatePickerDialog(context, { _, year, month, day ->
                        onChange(value.with(LocalDate.of(year, month + 1, day)))
                    }, value.year, value.monthValue - 1, value.dayOfMonth).show()
                },
            ) { Text(value.format(tripDateFormat)) }
            if (showTime) {
                OutlinedButton(
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag(tag + "Time"),
                    shape = MaterialTheme.shapes.medium,
                    contentPadding = PaddingValues(8.dp),
                    onClick = {
                        TimePickerDialog(context, { _, hour, minute ->
                            onChange(value.withHour(hour).withMinute(minute).truncatedTo(ChronoUnit.MINUTES))
                        }, value.hour, value.minute, DateFormat.is24HourFormat(context)).show()
                    },
                ) { Text(value.format(tripTimeFormat)) }
            }
        }
    }
}

@Composable
private fun EntryNumber(
    label: String,
    tag: String,
    value: String,
    onChange: (String) -> Unit,
    error: String?,
    modifier: Modifier = Modifier,
    whole: Boolean = false,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier.fillMaxWidth().testTag(tag),
        label = { Text(label) },
        singleLine = true,
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = if (whole) KeyboardType.Number else KeyboardType.Decimal),
    )
}
