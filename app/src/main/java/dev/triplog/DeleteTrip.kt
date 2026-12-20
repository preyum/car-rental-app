package dev.triplog

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun DeleteLocalTrip(trip: Trip, busy: Boolean, onDelete: () -> Unit) {
    if (trip.paid && !BuildConfig.ALLOW_PAID_TRIP_DELETION) return
    val date = trip.date.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH))
    val status = when {
        trip.paid -> "Paid"
        trip.fare != null -> "Due"
        else -> "In progress"
    }
    val description = listOfNotNull(trip.customerName.ifBlank { null }, date, status, trip.fare?.total?.rupees())
        .joinToString(" · ")
    DeleteTripButton(
        trip.id, trip.revision, description, busy,
        warning = "This permanently removes the trip and its change history from this phone. You can’t undo this.",
        color = if (trip.fare == null) Color(0xFFFFC9BF) else MaterialTheme.colorScheme.error,
        onDelete = onDelete,
    )
}

@Composable
internal fun DeleteTripButton(
    id: String, revision: Int, description: String, busy: Boolean, warning: String,
    color: Color = MaterialTheme.colorScheme.error, onDelete: () -> Unit,
) {
    var confirming by remember(id, revision, description) { mutableStateOf(false) }
    TextButton(
        onClick = { confirming = true }, enabled = !busy,
        modifier = Modifier.fillMaxWidth().testTag("deleteTrip"),
        colors = ButtonDefaults.textButtonColors(contentColor = color),
    ) { Text("Delete trip") }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("Delete this trip?") },
            text = { Text("$description\n\n$warning") },
            dismissButton = {
                TextButton(onClick = { confirming = false }) { Text("Cancel") }
            },
            confirmButton = {
                Button(
                    onClick = { confirming = false; onDelete() }, enabled = !busy,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirmDeleteTrip"),
                ) { Text("Delete trip") }
            },
        )
    }
}
