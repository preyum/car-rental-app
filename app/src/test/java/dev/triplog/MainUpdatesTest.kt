package dev.triplog

import android.content.Intent
import android.content.pm.Signature
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.net.URL
import java.security.MessageDigest
import java.security.cert.Certificate
import javax.net.ssl.HttpsURLConnection

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MainUpdatesTest {
    @get:Rule val directory = TemporaryFolder()

    private val root = "https://raw.githubusercontent.com/preyum/car-rental-app/refs/heads/main/apks/"
    private val installed = AppIdentity("dev.triplog", 2, "1.0", setOf(Signature("0102")))
    private val candidate = installed.copy(code = 4, version = "1.1")
    private val bytes = ByteArray(70_000) { it.toByte() }
    private val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private val filename = "trip-log-v1.1-debug.apk"
    private val entry = JSONObject().put("versionCode", 4).put("versionName", "1.1")
        .put("file", filename).put("sha256", hash)
    private val manifest = JSONObject().put(installed.name, entry)
    private val requests = mutableListOf<String>()

    private fun updater(
        current: AppIdentity = installed,
        inspected: AppIdentity? = candidate,
        apk: ByteArray = bytes,
        length: Long = apk.size.toLong(),
        status: Int = 200,
    ) = MainUpdates(current, directory.root, { inspected }) { url ->
        requests.add(url.toString())
        when (url.toString()) {
            root + "updates.json" -> Response(url, manifest.toString().toByteArray())
            root + filename -> Response(url, apk, length, status)
            else -> error("Unexpected URL $url")
        }
    }

    @Test fun checksMainVerifiesDownloadAndRevalidatesCacheOnRetry() = runBlocking {
        val updater = updater()
        val percentages = mutableListOf<Int>()
        val ready = updater.check { _, percent -> percent?.let(percentages::add) } as UpdateResult.Ready
        assertEquals(listOf(root + "updates.json", root + filename), requests)
        assertEquals("1.1", ready.version)
        assertArrayEquals(bytes, ready.file.readBytes())
        assertEquals(100, percentages.last())
        assertEquals(ready, updater.check())
        assertEquals(root + "updates.json", requests.last())
        assertEquals(3, requests.size)
        ready.file.writeBytes(byteArrayOf(0, 1, 2))
        assertEquals(ready, updater.check())
        assertEquals(5, requests.size)
        assertArrayEquals(bytes, ready.file.readBytes())
        assertEquals(1, directory.root.listFiles()!!.size)
    }

    @Test fun skipsSameVersionDowngradesAndOtherEditions() = runBlocking {
        assertEquals(UpdateResult.Current, updater(candidate).check())
        assertEquals(UpdateResult.Current, updater(installed.copy(code = 7)).check())
        assertEquals(UpdateResult.Unpublished, updater(installed.copy(name = "dev.triplog.fleet")).check())
        assertEquals(List(3) { root + "updates.json" }, requests)
    }

    @Test fun rejectsUntrustedPathsAndMalformedReleasesBeforeDownloading() {
        for (bad in listOf("../preview/fleet.apk", "https://example.org/a.apk", "bad%2fpath.apk", "x.apk?branch=other")) {
            entry.put("file", bad)
            assertThrows(UpdateError::class.java) { runBlocking { updater().check() } }
        }
        entry.put("file", filename).put("versionCode", 5.1)
        assertThrows(UpdateError::class.java) { runBlocking { updater().check() } }
        entry.put("versionCode", 5).put("sha256", "wrong")
        assertThrows(UpdateError::class.java) { runBlocking { updater().check() } }
        assertTrue(requests.all { it == root + "updates.json" })
    }

    @Test fun blocksTamperingWrongPackageVersionAndSigningKey() {
        for (apk in listOf(
            null, candidate.copy(name = "dev.triplog.fleet"), candidate.copy(code = 3),
            candidate.copy(version = "1.2"), candidate.copy(signers = setOf(Signature("ffff"))),
            candidate.copy(signers = emptySet()),
        )) {
            assertThrows(UpdateError::class.java) { runBlocking { updater(inspected = apk).check() } }
        }
        assertThrows(UpdateError::class.java) {
            runBlocking { updater(apk = bytes.copyOf().apply { this[42] = 0 }).check() }
        }
        assertTrue(directory.root.listFiles()!!.isEmpty())
    }

    @Test fun rejectsRedirectsOversizeAndTruncatedTransfersAndCleansUpOnCancel() {
        assertThrows(UpdateError::class.java) { runBlocking { updater(status = 302).check() } }
        assertThrows(UpdateError::class.java) { runBlocking { updater(length = 101L * 1024 * 1024).check() } }
        assertThrows(UpdateError::class.java) { runBlocking { updater(length = bytes.size + 1L).check() } }
        assertThrows(CancellationException::class.java) {
            runBlocking { updater().check { _, percent -> if (percent != null) throw CancellationException() } }
        }
        assertTrue(directory.root.listFiles()!!.isEmpty())
    }

    @Test fun installerGetsReadOnlyAccessToAnApkUnderTheUpdatesCache() {
        val context = RuntimeEnvironment.getApplication()
        val updates = File(context.cacheDir, "updates").apply { mkdirs() }
        val apk = File(updates, filename).apply { writeBytes(bytes) }
        val intent = installIntent(context, apk)
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("application/vnd.android.package-archive", intent.type)
        assertEquals("${context.packageName}.updates", intent.data!!.authority)
        assertEquals("content", intent.data!!.scheme)
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, intent.flags)
        assertThrows(IllegalArgumentException::class.java) {
            installIntent(context, File(context.cacheDir, "private.db"))
        }
    }

    private class Response(
        url: URL, private val bytes: ByteArray, private val length: Long = bytes.size.toLong(),
        private val status: Int = 200,
    ) : HttpsURLConnection(url) {
        override fun getResponseCode(): Int {
            assertFalse(instanceFollowRedirects)
            assertTrue(connectTimeout > 0 && readTimeout > 0)
            return status
        }

        override fun getContentLengthLong() = length
        override fun getInputStream() = bytes.inputStream()
        override fun connect() {}
        override fun disconnect() {}
        override fun usingProxy() = false
        override fun getCipherSuite() = ""
        override fun getLocalCertificates() = emptyArray<Certificate>()
        override fun getServerCertificates() = emptyArray<Certificate>()
    }
}
