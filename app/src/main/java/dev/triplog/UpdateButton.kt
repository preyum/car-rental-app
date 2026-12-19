package dev.triplog

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import kotlinx.coroutines.*

private enum class Action { WAIT, SETTINGS, RETRY, DONE }
private data class UpdateDialog(val message: String, val action: Action, val percent: Int? = null)

@Composable
fun UpdateButton(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var dialog by remember { mutableStateOf<UpdateDialog?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }

    fun check() {
        if (job?.isActive == true) return
        dialog = UpdateDialog("Checking GitHub for updates…", Action.WAIT)
        job = scope.launch {
            try {
                val result = withTimeout(180_000) {
                    withContext(Dispatchers.IO) {
                        mainUpdates(context).check { text, percent ->
                            withContext(Dispatchers.Main.immediate) {
                                dialog = UpdateDialog(text, Action.WAIT, percent)
                            }
                        }
                    }
                }
                lifecycle.withResumed {
                    dialog = when (result) {
                        UpdateResult.Current -> UpdateDialog("You have the latest version available on main.", Action.DONE)
                        UpdateResult.Unpublished -> UpdateDialog("No release for this edition is published on main.", Action.DONE)
                        is UpdateResult.Ready -> {
                            if (context.packageManager.canRequestPackageInstalls()) {
                                context.startActivity(installIntent(context, result.file))
                                null
                            } else {
                                UpdateDialog(
                                    "Version ${result.version} is ready. To continue, allow installs from this app in " +
                                        "Android settings, then return here to approve the update.",
                                    Action.SETTINGS,
                                )
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                // A blocking network read can fail after Cancel or a newer check.
                ensureActive()
                val message = when (e) {
                    is TimeoutCancellationException -> "The update timed out. Check your connection and retry."
                    is CancellationException -> throw e
                    is UpdateError -> e.message.orEmpty()
                    is java.io.IOException -> "Could not download the update. Check your connection and available space."
                    else -> "Could not prepare the update. Check your Android installation settings."
                }
                dialog = UpdateDialog(message, Action.RETRY)
            }
        }
    }

    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)) check()
        else dialog = UpdateDialog("Installation was not allowed. Your current version is unchanged.", Action.DONE)
    }
    fun close() {
        job?.cancel()
        job = null
        dialog = null
    }

    TextButton(onClick = ::check, enabled = dialog == null, modifier = modifier.testTag("checkUpdates")) {
        Text("Check for updates")
    }
    dialog?.let { state ->
        AlertDialog(
            onDismissRequest = ::close,
            title = { Text("App update") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(state.message)
                    if (state.action == Action.WAIT) {
                        if (state.percent == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                        else LinearProgressIndicator(progress = { state.percent / 100f }, modifier = Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = {
                when (state.action) {
                    Action.WAIT -> TextButton(onClick = ::close) { Text("Cancel") }
                    Action.DONE -> TextButton(onClick = ::close) { Text("OK") }
                    Action.RETRY -> TextButton(onClick = ::check) { Text("Retry") }
                    Action.SETTINGS -> TextButton(onClick = {
                        try {
                            dialog = null
                            settings.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.fromParts("package", context.packageName, null)))
                        } catch (_: Exception) {
                            dialog = UpdateDialog("Open Android settings and allow this app to install unknown apps.", Action.DONE)
                        }
                    }) { Text("Open settings") }
                }
            },
            dismissButton = {
                if (state.action == Action.RETRY || state.action == Action.SETTINGS) {
                    TextButton(onClick = ::close) { Text("Cancel") }
                }
            },
        )
    }
}
