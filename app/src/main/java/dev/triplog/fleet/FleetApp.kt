package dev.triplog.fleet

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.triplog.FareCalculatorScreen
import dev.triplog.FareReview
import dev.triplog.HistoryFilter
import dev.triplog.Trip
import dev.triplog.TripEntry
import dev.triplog.TripLog
import dev.triplog.fare.ExtraCharge
import dev.triplog.fare.FareCalculator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

@Composable
fun FleetApp() {
    val context = LocalContext.current
    val client = remember { FleetClient(context) }
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var state by remember { mutableStateOf<JSONObject?>(null) }
    var busy by remember { mutableStateOf(false) }
    var signedIn by remember { mutableStateOf(client.signedIn) }
    var offline by rememberSaveable { mutableStateOf(false) }
    var calculator by rememberSaveable { mutableStateOf(false) }
    var historyFilter by rememberSaveable { mutableStateOf(HistoryFilter()) }
    var ride by rememberSaveable { mutableStateOf<Trip?>(null) }
    var review by rememberSaveable { mutableStateOf<Trip?>(null) }
    var editRequestId by rememberSaveable { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val editor = rememberSaveableStateHolder()

    fun closeRide() {
        ride?.let {
            editor.removeState("entry-" + it.id)
            editor.removeState("review-" + it.id)
        }
        ride = null
        review = null
        editRequestId = null
    }

    fun clearAccount() {
        FleetNotifications.clear(context)
        state = null
        signedIn = false
        historyFilter = HistoryFilter()
        calculator = false
        closeRide()
    }

    fun signOut() {
        if (busy) return
        busy = true
        clearAccount()
        scope.launch(Dispatchers.Main.immediate) {
            try {
                if (!client.signOut()) {
                    error = "Signed out on this phone. The server could not confirm that the session ended."
                }
            } finally {
                busy = false
            }
        }
    }

    val allowAlerts = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) state?.let { FleetNotifications.sync(context, it, client.isDemo) }
    }
    LaunchedEffect(state?.optString("role")) {
        if (state?.optString("role") == "rider" && Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) allowAlerts.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    fun request(action: suspend () -> Unit) {
        if (busy) return
        val editing = ride != null
        busy = true
        scope.launch(Dispatchers.Main.immediate) {
            try {
                action()
                signedIn = client.signedIn
                if (signedIn) {
                    val response = client.call("state")
                    val open = ride
                    if (open != null) {
                        val expected = when {
                            open.fare != null -> "completed"
                            open.start != null -> "active"
                            else -> "assigned"
                        }
                        val current = response.getJSONArray("trips").records().find { it.optString("id") == open.id }
                        if (current?.optString("status") != expected || current.optInt("revision") != open.revision) {
                            closeRide()
                        }
                    }
                    state = response
                    FleetNotifications.sync(context, response, client.isDemo)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (signedIn && !client.signedIn) clearAccount()
                // If the write succeeded but the refresh failed, offer a reload instead of another submission.
                if (editing && ride == null) state = null
                error = e.message ?: "Could not save changes. Check your connection and try again."
            } finally {
                busy = false
            }
        }
    }

    fun saveRide(action: String, payload: () -> JSONObject) {
        val original = ride ?: return
        val editId = editRequestId
        request {
            val data = payload().put("tripId", original.id).put("revision", original.revision)
            if (editId != null) data.put("requestId", editId)
            client.call(if (editId == null) action else "editTrip", data)
            closeRide()
        }
    }

    LaunchedEffect(signedIn) {
        if (signedIn && state == null) request {}
    }
    // Only a visible server-backed dashboard needs foreground refreshes.
    LaunchedEffect(signedIn, ride?.id, calculator) {
        if (signedIn && !client.isDemo && ride == null && !calculator) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    delay(30_000)
                    if (!busy && error == null && state != null) request {}
                }
            }
        }
    }
    val account = state
    val current = ride
    val draft = review
    BackHandler(offline || calculator || current != null) {
        if (!busy) when {
            offline -> offline = false
            calculator -> calculator = false
            draft != null -> review = null
            else -> closeRide()
        }
    }
    when {
        offline -> TripLog()
        !signedIn -> FleetSignIn(client, busy, { offline = true }, ::request)
        account == null -> Surface(Modifier.fillMaxSize()) {
            Column(
                Modifier.safeDrawingPadding().fillMaxSize(), verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (busy) CircularProgressIndicator()
                else {
                    Button(onClick = { request {} }) { Text("Retry connection") }
                    TextButton(onClick = ::signOut) { Text("Sign out") }
                }
            }
        }
        calculator -> FareCalculatorScreen { calculator = false }
        draft != null -> editor.SaveableStateProvider("review-" + draft.id) {
            FareReview(draft, { review = null }, { confirmed ->
                saveRide("complete") { confirmed.completionRequest() }
            }, busy)
        }
        current != null && editRequestId != null && current.start == null -> {
            val original = account.getJSONArray("trips").records().first { it.getString("id") == current.id }
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.safeDrawingPadding().imePadding()) {
                    TextButton(onClick = ::closeRide, enabled = !busy) { Text("Back") }
                    Text("Edit assignment", Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.headlineSmall)
                    AssignmentForm(
                        account.getJSONArray("riders").records(), emptyList(), original.getInt("shareBps"), busy,
                        action = { _, fields -> saveRide("editTrip") { fields } },
                        done = ::closeRide, original = original,
                    )
                }
            }
        }
        current != null -> editor.SaveableStateProvider("entry-" + current.id) {
            TripEntry(current, ::closeRide, { trip ->
                if (trip.end == null) saveRide("start") { trip.pickupRequest() }
                else review = trip
            }, busy, editPickup = editRequestId != null && current.fare == null)
        }
        else -> FleetDashboard(
            state = account,
            filter = historyFilter,
            onFilter = { historyFilter = it },
            demo = client.isDemo,
            busy = busy,
            onAction = { action, params -> request { client.call(action, params) } },
            onRide = { item -> ride = item.asTrip() },
            onEdit = { item ->
                ride = item.asTrip()
                editRequestId = UUID.randomUUID().toString()
            },
            onRefresh = { request {} },
            onSignOut = ::signOut,
            onCalculator = { calculator = true },
        )
    }
    error?.let { message ->
        AlertDialog(
            onDismissRequest = { error = null },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { error = null }) { Text("OK") } },
        )
    }
}

internal fun JSONObject.asTrip(): Trip {
    val assignment = Trip(
        id = getString("id"), customerName = optString("customerName"), revision = optInt("revision"),
    )
    if (getString("status") == "assigned") return assignment
    val start = OffsetDateTime.parse(getString("start")).toZonedDateTime()
    val pickup = assignment.copy(date = start.toLocalDate(), start = start, startKm = getString("startKm").toBigDecimal())
    if (getString("status") == "active") return pickup
    val minutes = getLong("minutes")
    val km = getString("km").toBigDecimal()
    val night = getBoolean("night")
    val charges = getJSONArray("charges").records().map { line ->
        ExtraCharge(BigDecimal.valueOf(line.getLong("paise"), 2), line.optString("label"))
    }
    return pickup.copy(
        end = OffsetDateTime.parse(getString("end")).toZonedDateTime(),
        endKm = getString("endKm").toBigDecimal(), minutes = minutes, km = km, night = night,
        fare = FareCalculator.calculate(minutes, km, night, charges),
    )
}

private fun Trip.pickupRequest(): JSONObject = JSONObject()
    .put("customerName", customerName)
    .put("start", requireNotNull(start).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))
    .put("startKm", requireNotNull(startKm).toPlainString())

private fun Trip.completionRequest(): JSONObject {
    val lines = JSONArray()
    for (charge in requireNotNull(fare).charges) {
        val amount = charge.amount.movePointRight(2)
        require(amount <= Long.MAX_VALUE.toBigDecimal()) { "Enter a smaller charge amount." }
        lines.put(JSONObject().put("label", charge.label).put("paise", amount.longValueExact()))
    }
    return pickupRequest()
        .put("end", requireNotNull(end).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))
        .put("endKm", requireNotNull(endKm).toPlainString())
        .put("minutes", requireNotNull(minutes))
        .put("km", requireNotNull(km).toPlainString())
        .put("night", night)
        .put("charges", lines)
}
