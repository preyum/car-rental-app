package dev.triplog

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun PaymentBadge(paid: Boolean) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (paid) Color(0xFFD8EEDD) else Color(0xFFFFE9BE),
        contentColor = if (paid) Color(0xFF174936) else Color(0xFF704308),
    ) {
        Text(if (paid) "Paid" else "Due", Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun ReceiptPayment(
    id: String, revision: Int, amount: String, paid: Boolean, busy: Boolean, onPaid: () -> Unit,
) {
    // Never carry an open confirmation over to a different receipt or a revised amount.
    var confirming by remember(id, revision, amount, paid) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PaymentBadge(paid)
        if (paid) {
            Text("This trip can’t be edited.", style = MaterialTheme.typography.bodyMedium)
        } else {
            Spacer(Modifier.weight(1f))
            Button(onClick = { confirming = true }, enabled = !busy, modifier = Modifier.testTag("markPaid")) {
                Text("Mark as paid")
            }
        }
    }
    if (confirming && !paid) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("Mark $amount as paid?") },
            text = { Text("Confirm only if you’ve received the full amount. You won’t be able to edit this trip or change it back to Due.") },
            dismissButton = {
                TextButton(onClick = { confirming = false }) { Text("Keep due") }
            },
            confirmButton = {
                Button(
                    onClick = { confirming = false; onPaid() }, enabled = !busy,
                    modifier = Modifier.testTag("confirmPaid"),
                ) { Text("Confirm paid") }
            },
        )
    }
}
