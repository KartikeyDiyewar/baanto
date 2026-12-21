package com.expenses.app.update

import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.3.3 App update: the release files over HTTP, as GitHub serves them (redirects, missing files). */
class HttpUpdateSourceTest {
    private val server = MockWebServer()
    private val folder: File = Files.createTempDirectory("update-http").toFile()

    @After fun tearDown() {
        server.shutdown()
        folder.deleteRecursively()
    }

    private fun source(): HttpUpdateSource =
        HttpUpdateSource(OkHttpClient(), UpdateConfig(server.url("/releases").toString().trimEnd('/'), ""), Dispatchers.IO)

    @Test fun readsLatestJsonThroughARedirect() = runTest {
        // GitHub answers releases/latest/download/... with a 302 to its file host.
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", server.url("/assets/latest.json")))
        server.enqueue(
            MockResponse().setBody("""{"applicationId":"com.baanto.app","versionCode":7,"versionName":"0.3.4","size":42,"notes":["Faster"]}"""),
        )
        assertEquals(Fetched.Ok(ReleaseInfo("com.baanto.app", 7, "0.3.4", 42, listOf("Faster"))), source().latest())
        assertEquals("/releases/latest/download/latest.json", server.takeRequest().path)
        val asset = server.takeRequest()
        assertEquals("/assets/latest.json", asset.path)
        // Nothing about the person: no sign-in header, no cookie.
        assertEquals(null, asset.getHeader("Authorization"))
        assertEquals(null, asset.getHeader("Cookie"))
    }

    @Test fun aMissingOrBrokenFileFailsQuietly() = runTest {
        server.enqueue(MockResponse().setResponseCode(404))
        assertEquals(Fetched.Failed, source().latest())
        server.enqueue(MockResponse().setResponseCode(403))
        assertEquals(Fetched.Failed, source().checksums())
        server.enqueue(MockResponse().setBody("<html>not json</html>"))
        assertEquals(Fetched.Failed, source().latest())
        server.enqueue(MockResponse().setBody("x".repeat(70_000)))
        assertEquals(Fetched.Failed, source().checksums())
    }

    @Test fun noServerIsOffline() = runTest {
        val goneServer = MockWebServer().apply { start() }
        val goneUrl = goneServer.url("/releases").toString().trimEnd('/')
        goneServer.shutdown()
        val gone = HttpUpdateSource(OkHttpClient(), UpdateConfig(goneUrl, ""), Dispatchers.IO)
        assertEquals(Fetched.Offline, gone.latest())
    }

    @Test fun downloadsTheApkWithItsHashAndProgress() = runTest {
        val bytes = ByteArray(300_000) { (it % 251).toByte() }
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", server.url("/assets/baanto.apk")))
        server.enqueue(MockResponse().setBody(Buffer().write(bytes)))
        val file = File(folder, "updates/baanto-0.3.4.apk")
        val seen = mutableListOf<Pair<Long, Long>>()

        val got = source().download(file, expectedSize = 300_000, maxBytes = 600_000) { done, total -> seen += done to total }

        assertEquals(Fetched.Ok(MessageDigest.getInstance("SHA-256").digest(bytes).toHex()), got)
        assertTrue(file.readBytes().contentEquals(bytes))
        assertEquals(0L to 300_000L, seen.first())
        assertEquals(300_000L to 300_000L, seen.last())
        assertTrue(seen.size > 2)
        assertEquals("/releases/latest/download/baanto.apk", server.takeRequest().path)
    }

    @Test fun aDownloadTooBigOrCutShortLeavesNothing() = runTest {
        server.enqueue(MockResponse().setBody(Buffer().write(ByteArray(2_000))))
        val file = File(folder, "updates/baanto-0.3.4.apk")
        assertEquals(Fetched.Failed, source().download(file, expectedSize = 1_000, maxBytes = 1_500) { _, _ -> })
        assertFalse(file.exists())

        server.enqueue(MockResponse().setResponseCode(404))
        assertEquals(Fetched.Failed, source().download(file, expectedSize = 1_000, maxBytes = 1_500) { _, _ -> })
        assertFalse(file.exists())
    }

    @Test fun aRedirectFromHttpsToHttpIsNotFollowed() = runTest {
        // The small client never switches between https and http on a redirect (OkHttp's followSslRedirects off).
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "https://127.0.0.1:1/latest.json"))
        assertEquals(Fetched.Failed, source().latest())
        assertEquals(1, server.requestCount)
    }
}
