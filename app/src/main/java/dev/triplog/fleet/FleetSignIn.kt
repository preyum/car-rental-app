package dev.triplog.fleet

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.triplog.UpdateButton
import org.json.JSONObject

@Composable
internal fun FleetSignIn(
    client: FleetClient,
    busy: Boolean,
    onOffline: () -> Unit,
    runRequest: (suspend () -> Unit) -> Unit,
) {
    var phone by rememberSaveable { mutableStateOf("+91") }
    var code by rememberSaveable { mutableStateOf("") }
    var previewCode by rememberSaveable { mutableStateOf("") }
    var sent by rememberSaveable { mutableStateOf(false) }
    var server by rememberSaveable { mutableStateOf(client.serverUrl) }
    var remote by rememberSaveable { mutableStateOf(!client.isDemo) }
    val number = phone.filterNot { it.isWhitespace() || it == '-' }
    val valid = number.matches(Regex("""\+[1-9][0-9]{7,14}"""))
    fun requestCode() {
        runRequest {
            client.configure(if (remote) server else "")
            val response = client.call("requestOtp", JSONObject().put("phone", number))
            previewCode = if (client.isDemo) response.getString("previewCode") else ""
            code = ""
            sent = true
        }
    }
    BackHandler(sent) { if (!busy) sent = false }
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.safeDrawingPadding().imePadding().fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Trip Log Fleet", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
            Surface(shape = MaterialTheme.shapes.extraLarge, color = Color(0xFF174936), contentColor = Color.White) {
                Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (remote) "Fleet server" else "Local demo", style = MaterialTheme.typography.titleLarge)
                    Text(when {
                        remote -> "Sign in with the phone number registered with your fleet."
                        sent -> "Enter this one-time code below. It expires in five minutes."
                        else -> "Try both roles on this phone. Sign in as the owner first, then add a rider using a second test number."
                    })
                    if (sent && !remote) {
                        Text(previewCode, Modifier.testTag("previewCode"), style = MaterialTheme.typography.headlineLarge,
                            letterSpacing = 5.sp, color = Color(0xFFF5CF87))
                    }
                }
            }
            if (!sent) {
                if (remote) {
                    OutlinedTextField(
                        value = server, onValueChange = { server = it }, singleLine = true, enabled = !busy,
                        modifier = Modifier.fillMaxWidth().testTag("serverUrl"),
                        label = { Text("HTTPS server address") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    )
                }
                OutlinedTextField(
                    value = phone, onValueChange = { phone = it }, enabled = !busy,
                    singleLine = true, modifier = Modifier.fillMaxWidth().testTag("fleetPhone"),
                    label = { Text("Mobile number with country code") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    supportingText = { Text(if (remote) "Include your country code." else "Try +919000000001. The code appears here.") },
                )
                Button(
                    onClick = ::requestCode, enabled = valid && !busy && (!remote || server.isNotBlank()),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("requestOtp"),
                ) { Text(if (remote) "Send SMS code" else "Get demo code") }
                TextButton(onClick = { remote = !remote }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text(if (remote) "Use local demo" else "Connect to server")
                }
                HorizontalDivider()
                OutlinedButton(onClick = onOffline, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
                    Text("Offline trip log")
                }
                UpdateButton(Modifier.fillMaxWidth())
            } else {
                Text("Verify $number", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = code, onValueChange = { code = it.filter { digit -> digit in '0'..'9' }.take(6) },
                    enabled = !busy, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("otpCode"),
                    label = { Text("Six-digit code") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                )
                Button(
                    onClick = {
                        runRequest { client.call("verifyOtp", JSONObject().put("phone", number).put("code", code)) }
                    },
                    enabled = !busy && code.length == 6, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("verifyOtp"),
                ) { Text("Verify and sign in") }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { sent = false }, enabled = !busy) { Text("Change number") }
                    TextButton(onClick = ::requestCode, enabled = !busy) { Text("New code") }
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}
