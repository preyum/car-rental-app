package dev.triplog.fleet

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.triplog.DeleteTripButton
import dev.triplog.EmptyHistory
import dev.triplog.FareSummary
import dev.triplog.HistoryControls
import dev.triplog.HistoryFilter
import dev.triplog.TripAuditLog
import dev.triplog.PaymentBadge
import dev.triplog.ReceiptPayment
import dev.triplog.UpdateButton
import dev.triplog.fare.AppliedExtra
import dev.triplog.fare.FareCalculator
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

internal fun JSONArray.records(): List<JSONObject> = List(length()) { getJSONObject(it) }

internal fun percentage(bps: Int): String = BigDecimal.valueOf(bps.toLong(), 2).stripTrailingZeros().toPlainString()

internal fun money(paise: Long): String {
    val format = NumberFormat.getNumberInstance(Locale.forLanguageTag("en-IN"))
    format.minimumFractionDigits = if (paise % 100L == 0L) 0 else 2
    return "₹" + format.format(BigDecimal.valueOf(paise, 2))
}

private val tripStamp = DateTimeFormatter.ofPattern("d MMM yyyy · h:mm a", Locale.ENGLISH)

internal fun localStamp(raw: String): String = OffsetDateTime.parse(raw)
    .atZoneSameInstant(ZoneId.systemDefault()).format(tripStamp)

private enum class FleetPage(val title: String) {
    HOME(""), SUBSCRIPTION("Subscription"), RIDER("Add rider"),
    SHARE("Owner share"), ASSIGN("Assign trip"), DETAIL("Fare details"),
}

@Composable
internal fun FleetDashboard(
    state: JSONObject,
    demo: Boolean,
    busy: Boolean,
    onAction: (String, JSONObject) -> Unit,
    onRide: (JSONObject) -> Unit,
    onRefresh: () -> Unit,
    onSignOut: () -> Unit,
    onCalculator: () -> Unit,
    filter: HistoryFilter,
    onFilter: (HistoryFilter) -> Unit,
    onEdit: (JSONObject) -> Unit = {},
) {
    val owner = state.getString("role") == "owner"
    val riders = state.getJSONArray("riders").records()
    val invitations = state.optJSONArray("invitations")?.records().orEmpty()
    val sent = state.optJSONArray("pendingRiders")?.records().orEmpty()
    val trips = state.getJSONArray("trips").records()
    val active = state.getBoolean("active")
    val phone = state.getString("phone")
    var page by rememberSaveable(phone, owner) { mutableStateOf(FleetPage.HOME) }
    var detailId by rememberSaveable(phone, owner) { mutableStateOf("") }
    val detail = trips.find { it.getString("id") == detailId }
    fun home() { page = FleetPage.HOME }
    fun delete(trip: JSONObject) {
        onAction("deleteTrip", JSONObject().put("tripId", trip.getString("id"))
            .put("revision", trip.getInt("revision")))
    }
    BackHandler(page != FleetPage.HOME) { if (!busy) home() }

    Surface(modifier = Modifier.fillMaxSize()) {
        val area = Modifier.safeDrawingPadding().imePadding().fillMaxSize()
        if (page != FleetPage.HOME) {
            Column(area) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = ::home, enabled = !busy, modifier = Modifier.testTag("dashboardBack")) {
                        Text("Back")
                    }
                    Text(page.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                }
                when (page) {
                    FleetPage.SUBSCRIPTION -> SubscriptionForm(state, busy, onAction, ::home)
                    FleetPage.RIDER -> RiderForm(riders + sent, demo, busy, onAction, ::home)
                    FleetPage.SHARE -> ShareForm(state.getInt("shareBps"), busy, onAction, ::home)
                    FleetPage.ASSIGN -> AssignmentForm(riders, trips, state.getInt("shareBps"), busy, onAction, ::home)
                    FleetPage.DETAIL -> if (detail != null) {
                        CompletedFare(detail, active, busy, onDelete = { delete(detail) }, onPaid = {
                            onAction("markPaid", JSONObject().put("tripId", detailId)
                                .put("revision", detail.optInt("revision")))
                        }) { onEdit(detail) }
                    } else LaunchedEffect(Unit) { home() }
                    FleetPage.HOME -> Unit
                }
            }
        } else {
            val pending = trips.filter { it.getString("status") != "completed" }
                .sortedWith(compareBy<JSONObject> { it.getString("status") != "active" }
                    .thenBy { OffsetDateTime.parse(it.getString("scheduledAt")).toInstant() })
            val completed = trips.filter { it.getString("status") == "completed" }
                .sortedByDescending { OffsetDateTime.parse(it.getString("end")).toInstant() }
            val earningKey = if (owner) "ownerPaise" else "riderPaise"
            val earnings = completed.sumOf { it.getLong(earningKey) }
            val history = filter.summarize(
                completed,
                date = { OffsetDateTime.parse(it.getString("start")).toLocalDate() },
                paid = { it.optBoolean("paid") },
                amount = { BigDecimal.valueOf(it.getLong("totalPaise"), 2) },
            )
            val riding = pending.any { it.getString("status") == "active" }
            LazyColumn(
                modifier = area,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (demo) "Trip Log · Local demo" else "Trip Log",
                            Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        TextButton(onClick = onRefresh, enabled = !busy, modifier = Modifier.testTag("dashboardRefresh")) {
                            Text("Refresh")
                        }
                        TextButton(onClick = onSignOut, enabled = !busy, modifier = Modifier.testTag("dashboardSignOut")) {
                            Text("Sign out")
                        }
                    }
                    Text(if (owner) "Fleet overview" else "My rides", style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold)
                    Text(if (owner) "Owner · $phone" else "${state.getString("name")} · Rider · $phone",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (owner) {
                    if (invitations.isNotEmpty()) {
                        item { Heading("Fleet invitations") }
                        items(invitations) { invite ->
                            Invitation(invite, incoming = true, busy, onAction)
                        }
                    }
                    item {
                        OwnerSummary(
                            state, riders.size, pending.size, earnings, busy,
                            onPlan = { page = FleetPage.SUBSCRIPTION },
                            onAssign = { page = FleetPage.ASSIGN },
                            onRider = { page = FleetPage.RIDER },
                            onShare = { page = FleetPage.SHARE },
                        )
                    }
                    if (sent.isNotEmpty()) {
                        item { Heading("Pending invitations") }
                        items(sent) { invite ->
                            Invitation(invite, incoming = false, busy, onAction)
                        }
                    }
                } else {
                    item {
                        Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(20.dp)) {
                            Column(Modifier.fillMaxWidth().padding(18.dp)) {
                                Text("My earnings · all time", style = MaterialTheme.typography.labelLarge)
                                Text(money(earnings), style = MaterialTheme.typography.headlineLarge,
                                    fontWeight = FontWeight.Bold)
                                Text("${completed.size} completed · ${pending.size} open")
                            }
                        }
                    }
                    if (!active) item {
                        Text("Ask the owner to renew the plan to start new rides. You can finish a ride in progress.")
                    }
                }
                item { FareSummary(history, filter, onFilter) }
                item { Heading(if (owner) "Dispatch" else "My assignments") }
                if (pending.isEmpty()) item {
                    Text(if (owner) "No open trips." else "No open rides. New assignments will appear here.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(pending, key = { it.getString("id") }) { trip ->
                    val inProgress = trip.getString("status") == "active"
                    Surface(shape = RoundedCornerShape(16.dp), color = Color.White) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(if (inProgress) "In progress" else "Assigned", color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold)
                            Route(trip)
                            if (inProgress) Text("Started ${localStamp(trip.getString("start"))} · ${trip.getString("startKm")} km")
                            if (!owner) {
                                Button(
                                    onClick = { onRide(trip) }, enabled = !busy && (inProgress || active && !riding),
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                        .testTag(if (inProgress) "finishRide" else "startRide"),
                                ) { Text(if (inProgress) "Finish ride" else "Start ride") }
                                if (riding && !inProgress) Text("Finish your active ride first.")
                            }
                            if (inProgress || (owner && active)) {
                                OutlinedButton(
                                    onClick = { onEdit(trip) }, enabled = !busy,
                                    modifier = Modifier.fillMaxWidth().testTag(if (inProgress) "editPickup" else "editAssignment"),
                                ) { Text(if (inProgress) "Edit pickup" else "Edit assignment") }
                            }
                            TripAuditLog(trip.auditEntries())
                            if (owner || inProgress) DeleteFleetTrip(trip, busy) { delete(trip) }
                        }
                    }
                }
                if (owner && riders.isNotEmpty()) {
                    item { Heading("Riders · ${riders.size}") }
                    items(riders) { rider ->
                        LabeledValue(rider.getString("name"), rider.getString("phone"))
                    }
                }
                item { HistoryControls("Completed trips", history, filter, onFilter, repeatDates = true) }
                if (history.visible.isEmpty()) item { EmptyHistory(filter, onFilter) }
                items(history.visible, key = { it.getString("id") }) { trip ->
                    Column(
                        Modifier.fillMaxWidth().testTag("tripDetail").clickable {
                            detailId = trip.getString("id")
                            page = FleetPage.DETAIL
                        }.padding(vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        LabeledValue(trip.getString("riderName"), money(trip.getLong("totalPaise")))
                        Customer(trip)
                        Text("${trip.getString("pickup")} → ${trip.getString("destination")}")
                        val pickup = OffsetDateTime.parse(trip.getString("start")).format(tripStamp)
                        Text("Pickup · $pickup", style = MaterialTheme.typography.bodyMedium)
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("My share · ${money(trip.getLong(earningKey))}", Modifier.weight(1f),
                                color = MaterialTheme.colorScheme.primary)
                            PaymentBadge(trip.optBoolean("paid"))
                        }
                        HorizontalDivider(Modifier.padding(top = 8.dp))
                    }
                }
                item { OutlinedButton(onClick = onCalculator, modifier = Modifier.fillMaxWidth()) { Text("Fare calculator") } }
                item { UpdateButton(Modifier.fillMaxWidth()) }
            }
        }
    }
}

@Composable
private fun Invitation(
    invite: JSONObject, incoming: Boolean, busy: Boolean, onAction: (String, JSONObject) -> Unit,
) {
    val id = invite.getString("id")
    fun respond(action: String) = onAction(action, JSONObject().put("invitationId", id))
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.primaryContainer) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (incoming) {
                Text("Owner · ${invite.getString("ownerPhone")}", fontWeight = FontWeight.Bold)
                Text("Join as ${invite.getString("name")} to receive rides from this owner. You can belong to one fleet.")
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { respond("acceptInvitation") }, enabled = !busy) { Text("Join fleet") }
                    TextButton(onClick = { respond("declineInvitation") }, enabled = !busy) { Text("Decline") }
                }
            } else {
                LabeledValue(invite.getString("name"), invite.getString("phone"))
                Text("The rider can accept in Trip Log Fleet after signing in.")
                TextButton(onClick = { respond("cancelInvitation") }, enabled = !busy) { Text("Cancel invitation") }
            }
        }
    }
}

@Composable
private fun OwnerSummary(
    state: JSONObject, riderCount: Int, tripCount: Int, earnings: Long, busy: Boolean,
    onPlan: () -> Unit, onAssign: () -> Unit, onRider: () -> Unit, onShare: () -> Unit,
) {
    val active = state.getBoolean("active")
    Surface(shape = RoundedCornerShape(20.dp), color = Color(0xFF174936), contentColor = Color.White) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Owner earnings · all time", style = MaterialTheme.typography.labelLarge)
            Text(money(earnings), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
            val riders = if (riderCount == 1) "1 rider" else "$riderCount riders"
            val trips = if (tripCount == 1) "1 open trip" else "$tripCount open trips"
            Text("$riders · $trips")
            if (active) {
                Text("Plan ends ${localStamp(state.getString("expiresAt"))}", style = MaterialTheme.typography.bodyMedium)
            } else {
                Text("Activate a plan to add riders and assign trips.")
            }
            Button(
                onClick = when {
                    !active -> onPlan
                    riderCount == 0 -> onRider
                    else -> onAssign
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(min = 50.dp).testTag(
                    when {
                        !active -> "managePlan"
                        riderCount == 0 -> "addRider"
                        else -> "assignTrip"
                    },
                ),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF5CF87), contentColor = Color(0xFF183D2F)),
            ) {
                Text(when {
                    !active -> "Choose a plan"
                    riderCount == 0 -> "Add rider"
                    else -> "Assign trip"
                }, fontWeight = FontWeight.Bold)
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        if (active && riderCount > 0) {
            TextButton(onClick = onRider, enabled = !busy, modifier = Modifier.testTag("addRider")) { Text("Add rider") }
        }
        TextButton(onClick = onShare, enabled = !busy, modifier = Modifier.testTag("manageShare")) {
            Text("Share · ${percentage(state.getInt("shareBps"))}%")
        }
        if (active) {
            TextButton(onClick = onPlan, enabled = !busy, modifier = Modifier.testTag("managePlan")) { Text("Plan") }
        }
    }
}

@Composable
private fun Customer(trip: JSONObject) {
    trip.optString("customerName").takeIf { it.isNotBlank() }?.let {
        Text("Customer · $it", fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun Route(trip: JSONObject) {
    Text("${trip.getString("pickup")} → ${trip.getString("destination")}",
        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    Customer(trip)
    Text("Scheduled ${localStamp(trip.getString("scheduledAt"))}")
    Text("Rider · ${trip.getString("riderName")}")
    trip.optString("notes").takeIf { it.isNotBlank() }?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

@Composable
private fun DeleteFleetTrip(trip: JSONObject, busy: Boolean, onDelete: () -> Unit) {
    if (trip.optBoolean("paid")) return
    val description = buildString {
        trip.optString("customerName").takeIf { it.isNotBlank() }?.let { appendLine(it) }
        appendLine("${trip.getString("pickup")} → ${trip.getString("destination")}")
        append(localStamp(trip.optString("start", trip.getString("scheduledAt"))))
        when (trip.getString("status")) {
            "completed" -> append(" · Due ${money(trip.getLong("totalPaise"))}")
            "active" -> append(" · In progress")
            else -> append(" · Assigned")
        }
    }
    DeleteTripButton(
        trip.getString("id"), trip.getInt("revision"), description, busy,
        warning = "This removes the trip for both the owner and rider. The fleet keeps an audit record. You can’t undo this.",
        onDelete = onDelete,
    )
}

@Composable
private fun CompletedFare(
    trip: JSONObject, active: Boolean, busy: Boolean, onDelete: () -> Unit, onPaid: () -> Unit, onEdit: () -> Unit,
) {
    val paid = trip.optBoolean("paid")
    val minutes = trip.getLong("minutes")
    val km = trip.getString("km").toBigDecimal()
    val fare = FareCalculator.calculate(minutes, km, trip.getBoolean("night"))
    val share = trip.getInt("shareBps")
    LazyColumn(
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Route(trip) }
        item {
            Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LabeledValue("Customer fare", money(trip.getLong("totalPaise")))
                    HorizontalDivider()
                    LabeledValue("Owner share · ${percentage(share)}%", money(trip.getLong("ownerPaise")))
                    LabeledValue("Rider share · ${percentage(10000 - share)}%", money(trip.getLong("riderPaise")))
                }
            }
        }
        item {
            ReceiptPayment(trip.getString("id"), trip.optInt("revision"), money(trip.getLong("totalPaise")),
                paid, busy, onPaid)
        }
        if (!paid) item {
            if (active) {
                OutlinedButton(
                    onClick = onEdit, enabled = !busy,
                    modifier = Modifier.fillMaxWidth().testTag("editCompletedTrip"),
                ) { Text("Edit trip") }
            } else Text("Renew the owner plan to edit this receipt.")
        }
        item {
            Heading("Trip record")
            Text("Pickup · ${localStamp(trip.getString("start"))}")
            Text("Drop-off · ${localStamp(trip.getString("end"))}")
            Text("Odometer · ${trip.getString("startKm")} → ${trip.getString("endKm")} km")
            Text("Billed · ${minutes / 60}h ${minutes % 60}m · ${km.toPlainString()} km")
        }
        item {
            Heading("Fare breakdown")
            LabeledValue("Base fare", money(fare.base.movePointRight(2).longValueExact()))
        }
        if (fare.appliedExtra != AppliedExtra.NONE) item {
            val label = when (fare.appliedExtra) {
                AppliedExtra.TIME -> "Time extra"
                AppliedExtra.DISTANCE -> "Distance extra"
                else -> "Equal extras · charged once"
            }
            LabeledValue(label, money(fare.appliedAmount.movePointRight(2).longValueExact()))
        }
        item { LabeledValue("Night charge", money(fare.night.movePointRight(2).longValueExact())) }
        items(trip.getJSONArray("charges").records()) { line ->
            LabeledValue(line.optString("label").ifBlank { "Extra charge" }, money(line.getLong("paise")))
        }
        item { TripAuditLog(trip.auditEntries()) }
        if (!paid) item { DeleteFleetTrip(trip, busy, onDelete) }
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, Modifier.padding(top = 8.dp, bottom = 4.dp), style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold)
}

@Composable
private fun LabeledValue(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f))
        Text(value, fontWeight = FontWeight.SemiBold)
    }
}
