package dev.triplog

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class Page { HOME, ENTRY, REVIEW, DETAIL, CALCULATOR }

@Composable
fun TripLog() {
    val context = LocalContext.current
    val store = remember { TripStore.get(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var page by rememberSaveable { mutableStateOf(Page.HOME) }
    var form by rememberSaveable { mutableStateOf<Trip?>(null) }
    var preview by rememberSaveable { mutableStateOf<Trip?>(null) }
    var receiptId by rememberSaveable { mutableStateOf<String?>(null) }
    var editPickup by rememberSaveable { mutableStateOf(false) }
    var trips by remember { mutableStateOf<List<Trip>?>(null) }
    var history by remember { mutableStateOf<List<TripAuditEntry>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val entries = rememberSaveableStateHolder()

    fun exitForm() {
        form?.let {
            entries.removeState(it.id)
            entries.removeState("review-" + it.id)
        }
        form = null
        preview = null
        editPickup = false
        receiptId = null
        page = Page.HOME
    }

    fun openReceipt(id: String) {
        receiptId = id
        page = Page.DETAIL
    }

    fun cancelEntry() {
        val original = form?.takeIf { it.fare != null }
        exitForm()
        if (original != null) openReceipt(original.id)
    }

    fun refresh() {
        scope.launch(Dispatchers.Main.immediate) {
            try {
                trips = store.all()
                // An existing receipt is normal while editing. Only discard a draft
                // after the save committed or another editor replaced this version.
                val saved = trips?.find { it.id == form?.id }
                if (saved != null && (saved.revision != form?.revision ||
                    (saved.fare != null && form?.fare == null) || (saved.fare == null && form?.start == null))) {
                    exitForm()
                    if (saved.fare != null) openReceipt(saved.id)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = "Could not load the trip log. Try again."
            }
        }
    }

    fun save(trip: Trip, payment: Boolean = false) {
        if (busy) return
        busy = true
        scope.launch(Dispatchers.Main.immediate) {
            try {
                when {
                    payment -> store.markPaid(trip.id, trip.revision)
                    editPickup || form?.fare != null -> store.edit(trip)
                    trip.fare == null -> store.start(trip)
                    else -> store.confirm(trip)
                }
                trips = store.all()
                exitForm()
                if (trip.fare != null) openReceipt(trip.id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = if (payment) "Could not confirm payment. Check the latest receipt before trying again."
                    else "Could not save the trip. Check your details and try again."
                refresh()
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(Unit) { refresh() }
    LaunchedEffect(receiptId, page, trips) {
        history = emptyList()
        if (page == Page.DETAIL) {
            val id = receiptId ?: return@LaunchedEffect
            try {
                history = store.history(id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = "Could not load change history. Reopen this receipt to try again."
            }
        }
    }
    BackHandler(enabled = page != Page.HOME) {
        if (!busy) {
            when (page) {
                Page.REVIEW -> page = Page.ENTRY
                Page.ENTRY -> cancelEntry()
                else -> exitForm()
            }
        }
    }

    val records = trips
    if (records == null) {
        Surface(Modifier.fillMaxSize()) {
            Box(contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
    } else {
        when (page) {
            Page.HOME -> TripHome(records, onEdit = {
                form = it
                page = Page.ENTRY
            }, onEditPickup = {
                form = it
                editPickup = true
                page = Page.ENTRY
            }, onOpen = { openReceipt(it.id) }, onCalculator = { page = Page.CALCULATOR })
            Page.ENTRY -> {
                val current = requireNotNull(form)
                entries.SaveableStateProvider(current.id) {
                    TripEntry(current, ::cancelEntry, { trip ->
                        if (!trip.isPast && trip.end == null) save(trip)
                        else {
                            preview = trip
                            page = Page.REVIEW
                        }
                    }, busy, editPickup)
                }
            }
            Page.REVIEW -> {
                val current = requireNotNull(preview)
                entries.SaveableStateProvider("review-" + current.id) {
                    FareReview(current, { page = Page.ENTRY }, { save(it) }, busy)
                }
            }
            Page.DETAIL -> {
                val receipt = records.firstOrNull { it.id == receiptId && it.fare != null }
                if (receipt == null) LaunchedEffect(Unit) { exitForm() }
                else FareDetail(receipt, ::exitForm, onEdit = {
                    form = receipt
                    page = Page.ENTRY
                }, history = history, busy = busy, onPaid = { save(receipt, payment = true) })
            }
            Page.CALCULATOR -> FareCalculatorScreen(onBack = ::exitForm)
        }
    }
    error?.let { message ->
        AlertDialog(
            onDismissRequest = { if (trips != null) error = null },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = {
                    error = null
                    if (trips == null) refresh()
                }) { Text(if (trips == null) "Retry" else "OK") }
            },
        )
    }
}

private val dateFormat = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
private val timeFormat = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)

@Composable
private fun TripHome(
    trips: List<Trip>,
    onEdit: (Trip) -> Unit,
    onEditPickup: (Trip) -> Unit,
    onOpen: (Trip) -> Unit,
    onCalculator: () -> Unit,
) {
    val active = trips.firstOrNull { it.fare == null }
    val confirmed = trips.filter { it.fare != null }
    Surface(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.safeDrawingPadding().fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Trip Log", Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold)
                    UpdateButton()
                }
            }
            item {
                Column(
                    Modifier.fillMaxWidth().background(Color(0xFF174936), RoundedCornerShape(22.dp)).padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(if (active == null) "New trip" else "Trip in progress", color = Color.White,
                        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    if (!active?.customerName.isNullOrBlank()) {
                        Text(active.customerName, color = Color.White, fontWeight = FontWeight.Medium)
                    }
                    Text(
                        if (active == null) "Enter the pickup time and starting odometer."
                        else "Picked up ${active.date.format(dateFormat)} at ${active.start?.format(timeFormat)}\n" +
                            "Starting odometer · ${active.startKm?.toPlainString()} km",
                        color = Color(0xFFE4EDE1),
                    )
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = { onEdit(active ?: Trip()) },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF5CF87), contentColor = Color(0xFF183D2F)),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("liveTrip"),
                    ) { Text(if (active == null) "Start a trip" else "Resume trip", fontWeight = FontWeight.Bold) }
                    if (active != null) {
                        TextButton(
                            onClick = { onEditPickup(active) },
                            modifier = Modifier.fillMaxWidth().testTag("editPickup"),
                        ) { Text("Edit pickup", color = Color.White) }
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { onEdit(Trip(isPast = true)) },
                        modifier = Modifier.weight(1f).heightIn(min = 50.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                    ) { Text("Add previous trip") }
                    OutlinedButton(
                        onClick = onCalculator, modifier = Modifier.weight(1f).heightIn(min = 50.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                    ) { Text("Fare calculator") }
                }
            }
            item {
                Text("Trip history", Modifier.padding(top = 14.dp), style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold)
            }
            if (confirmed.isEmpty()) {
                item { Text("Your confirmed fares will appear here.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            items(confirmed, key = { it.id }) { trip ->
                Column(Modifier.fillMaxWidth().clickable { onOpen(trip) }.testTag("receipt-${trip.id}")) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (trip.customerName.isNotBlank()) Text(trip.customerName, fontWeight = FontWeight.Bold)
                            Text(trip.date.format(dateFormat), fontWeight = FontWeight.SemiBold)
                            val duration = requireNotNull(trip.minutes)
                            Text("${trip.km?.stripTrailingZeros()?.toPlainString()} km · ${duration / 60}h ${duration % 60}m",
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        val amount = requireNotNull(trip.fare).total
                        val format = NumberFormat.getNumberInstance(Locale.forLanguageTag("en-IN"))
                        if (amount.stripTrailingZeros().scale() > 0) format.minimumFractionDigits = 2
                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("₹${format.format(amount)}", style = MaterialTheme.typography.titleLarge)
                            PaymentBadge(trip.paid)
                        }
                    }
                    HorizontalDivider(Modifier.padding(top = 16.dp))
                }
            }
        }
    }
}
