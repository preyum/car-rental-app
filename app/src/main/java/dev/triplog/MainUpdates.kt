package dev.triplog

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

class UpdateFileProvider : FileProvider()

internal fun installIntent(context: Context, apk: File): Intent {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
    return Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, "application/vnd.android.package-archive")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
}

internal data class AppIdentity(
    val name: String,
    val code: Long,
    val version: String?,
    val signers: Set<Signature>,
)

@Suppress("DEPRECATION")
private fun PackageInfo.identity(): AppIdentity {
    val currentSigners = if (Build.VERSION.SDK_INT >= 28) signingInfo?.apkContentsSigners else signatures
    return AppIdentity(packageName, PackageInfoCompat.getLongVersionCode(this), versionName,
        currentSigners?.toSet().orEmpty())
}

@Suppress("DEPRECATION")
internal fun mainUpdates(context: Context): MainUpdates {
    val manager = context.packageManager
    val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
        else PackageManager.GET_SIGNATURES
    return MainUpdates(
        manager.getPackageInfo(context.packageName, flags).identity(),
        File(context.cacheDir, "updates"),
        { manager.getPackageArchiveInfo(it.absolutePath, flags)?.identity() },
    )
}

internal sealed interface UpdateResult {
    data object Current : UpdateResult
    data object Unpublished : UpdateResult
    data class Ready(val file: File, val version: String) : UpdateResult
}

internal class UpdateError(message: String) : Exception(message)

private const val MAIN = "https://raw.githubusercontent.com/preyum/car-rental-app/refs/heads/main/apks/"
private const val APK_LIMIT = 100L * 1024 * 1024

private data class Release(val code: Long, val version: String, val file: String, val hash: String)

private fun parseRelease(json: String, packageName: String): Release? {
    val invalid = UpdateError("The update information on GitHub is invalid. Try again later.")
    try {
        val manifest = JSONObject(json)
        if (!manifest.has(packageName)) return null
        val entry = manifest.getJSONObject(packageName)
        val code = when (val number = entry.get("versionCode")) {
            is Int -> number.toLong()
            is Long -> number
            else -> throw invalid
        }
        val version = entry.get("versionName") as? String ?: throw invalid
        val file = entry.get("file") as? String ?: throw invalid
        val hash = entry.get("sha256") as? String ?: throw invalid
        // The manifest supplies a single filename, never a branch, subdirectory or URL.
        if (code <= 0 || version.isBlank() || version.length > 64 ||
            file.length > 128 || !file.matches(Regex("""[A-Za-z0-9_-]+(?:\.[A-Za-z0-9_-]+)*\.apk""")) ||
            !hash.matches(Regex("[0-9a-fA-F]{64}"))
        ) throw invalid
        return Release(code, version, file, hash.lowercase())
    } catch (_: JSONException) {
        throw invalid
    }
}

internal class MainUpdates(
    private val installed: AppIdentity,
    private val directory: File,
    private val inspect: (File) -> AppIdentity?,
    private val open: (URL) -> HttpsURLConnection = { it.openConnection() as HttpsURLConnection },
) {
    // Run on an IO dispatcher. Recheck main and any cached file when returning from Settings.
    suspend fun check(progress: suspend (String, Int?) -> Unit = { _, _ -> }): UpdateResult {
        val json = ByteArrayOutputStream()
        fetch("updates.json", 64 * 1024L) { bytes, count, _ -> json.write(bytes, 0, count) }
        val release = parseRelease(json.toString("UTF-8"), installed.name) ?: return UpdateResult.Unpublished
        if (release.code <= installed.code) return UpdateResult.Current

        if (!directory.isDirectory && !directory.mkdirs()) throw UpdateError("Could not create space for the update.")
        val target = File(directory, "${release.hash}.apk")
        val ready = UpdateResult.Ready(target, release.version)
        val digest = MessageDigest.getInstance("SHA-256")
        if (target.isFile && target.length() in 1..APK_LIMIT) {
            progress("Verifying version ${release.version}…", null)
            target.inputStream().use { stream ->
                stream.consume(APK_LIMIT, target.length()) { bytes, count, _ -> digest.update(bytes, 0, count) }
            }
            if (valid(target, release, digest)) return ready
            digest.reset()
        }

        progress("Downloading version ${release.version}…", null)
        val temp = File.createTempFile("download-", ".apk", directory)
        try {
            temp.outputStream().buffered().use { output ->
                var lastPercent: Int? = null
                fetch(release.file, APK_LIMIT) { bytes, count, percent ->
                    output.write(bytes, 0, count)
                    digest.update(bytes, 0, count)
                    if (percent != lastPercent) {
                        progress("Downloading version ${release.version}…", percent)
                        lastPercent = percent
                    }
                }
            }
            progress("Verifying version ${release.version}…", null)
            if (!valid(temp, release, digest)) {
                throw UpdateError("The download did not match the expected app, version or signature. Installation stopped.")
            }
            currentCoroutineContext().ensureActive()
            if (!temp.renameTo(target)) throw UpdateError("Could not save the update. Check available space and retry.")
            directory.listFiles()?.filter { it != target && it.name.matches(Regex("""[a-f0-9]{64}\.apk""")) }
                ?.forEach { it.delete() }
            return ready
        } finally {
            temp.delete()
        }
    }

    private fun valid(file: File, release: Release, digest: MessageDigest): Boolean {
        val hash = digest.digest().joinToString("") { "%02x".format(it) }
        if (hash != release.hash || installed.signers.isEmpty()) return false
        val apk = inspect(file) ?: return false
        return apk == installed.copy(code = release.code, version = release.version)
    }

    private suspend fun fetch(file: String, limit: Long, consume: suspend (ByteArray, Int, Int?) -> Unit) {
        val connection = open(URL(MAIN + file))
        try {
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = 10_000
            connection.readTimeout = 20_000
            connection.setRequestProperty("Accept-Encoding", "identity")
            if (connection.responseCode != 200) throw UpdateError("GitHub could not provide the update. Try again later.")
            val length = connection.contentLengthLong
            if (length > limit) throw UpdateError("The update exceeds the download limit.")
            connection.inputStream.use { it.consume(limit, length, consume) }
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun InputStream.consume(
        limit: Long, length: Long, consume: suspend (ByteArray, Int, Int?) -> Unit,
    ) {
        val buffer = ByteArray(32 * 1024)
        var total = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = read(buffer)
            if (count < 0) break
            total += count
            if (total > limit || length >= 0 && total > length) throw UpdateError("Unexpected download size.")
            consume(buffer, count, if (length > 0) (total * 100 / length).toInt() else null)
        }
        if (total == 0L || length >= 0 && total != length) throw UpdateError("Incomplete download. Please retry.")
    }
}
