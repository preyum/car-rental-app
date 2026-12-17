package dev.triplog.fleet

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.URI
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** Blank server addresses select an isolated on-device workspace. */
class FleetClient(context: Context) {
    private val settings = context.applicationContext.getSharedPreferences("fleet-client", Context.MODE_PRIVATE)
    private val preview = PreviewFleet(context.applicationContext)

    val serverUrl: String get() = settings.getString("server", "").orEmpty()
    val isDemo: Boolean get() = serverUrl.isEmpty()
    internal val accountPhone: String? get() = settings.getString("phone", null)
    val signedIn: Boolean get() = !settings.getString("session", null).isNullOrEmpty()

    fun configure(serverUrl: String) {
        val address = serverUrl.trim().trimEnd('/')
        if (address.isNotEmpty()) {
            val uri = runCatching { URI(address) }.getOrNull()
            require(uri != null && uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() &&
                uri.rawUserInfo == null && uri.query == null && uri.fragment == null
            ) { "Enter an HTTPS address for your fleet server." }
        }
        synchronized(lock) {
            if (address != this.serverUrl) {
                settings.edit {
                    putString("server", address)
                    remove("session")
                    remove("phone")
                }
            }
        }
    }

    // Forget the token before contacting the server. Losing connectivity must never
    // leave the previous account visible on a shared phone.
    suspend fun signOut(): Boolean {
        val (address, token) = synchronized(lock) {
            val session = settings.getString("session", null)
            clearSession()
            serverUrl to session
        }
        if (token == null || address.isEmpty()) return true
        return withContext(NonCancellable + Dispatchers.IO) {
            try {
                !requestServer(address, JSONObject().put("action", "signOut"), token).has("error")
            } catch (_: Exception) {
                false
            }
        }
    }

    private fun clearSession() {
        if (isDemo) preview.clearSession()
        settings.edit {
            remove("session")
            remove("phone")
        }
    }

    suspend fun call(action: String, params: JSONObject = JSONObject()): JSONObject = withContext(Dispatchers.IO) {
        val (address, token) = synchronized(lock) { serverUrl to settings.getString("session", null) }
        val request = JSONObject(params.toString()).put("action", action)
        val result = try {
            if (address.isEmpty()) {
                synchronized(lock) {
                    checkSession(address, token)
                    preview.respond(request, token)
                }
            } else {
                requestServer(address, request, token)
            }
        } catch (error: IOException) {
            throw IllegalStateException("Could not reach your fleet server. Check your connection and retry.", error)
        } catch (error: JSONException) {
            throw IllegalStateException("Fleet data is incomplete. Refresh and try again.", error)
        }

        synchronized(lock) {
            checkSession(address, token)
            if (result.has("error")) error(result.optString("error"))
            if (action == "verifyOtp") {
                val session = result.optString("token")
                check(session.isNotBlank()) { "The server did not return a session. Sign in again." }
                settings.edit {
                    putString("session", session)
                    putString("phone", request.getString("phone").trim())
                }
            }
        }
        result
    }

    private fun checkSession(address: String, token: String?) {
        check(address == serverUrl && settings.getString("session", null) == token) {
            "Your account has changed. Refresh and try again."
        }
    }

    private fun requestServer(address: String, request: JSONObject, token: String?): JSONObject {
        val connection = URL("$address/rpc").openConnection() as HttpsURLConnection
        try {
            connection.requestMethod = "POST"
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10_000
            connection.readTimeout = 20_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
            connection.outputStream.use { it.write(request.toString().toByteArray()) }
            val status = connection.responseCode
            val data = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = data?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                if (status == 401 && token != null) {
                    synchronized(lock) {
                        if (serverUrl == address && settings.getString("session", null) == token) clearSession()
                    }
                    if (request.optString("action") == "signOut") return JSONObject()
                }
                val fallback = if (status == 401) "Please sign in again." else "The server returned an error ($status). Retry."
                error(runCatching { JSONObject(body).getString("error") }.getOrDefault(fallback))
            }
            return JSONObject(body)
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        // All activities and notification workers share the same account and demo store.
        val lock = Any()
    }
}
