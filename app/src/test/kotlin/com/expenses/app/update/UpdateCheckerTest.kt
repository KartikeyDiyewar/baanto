package com.expenses.app.update

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** A clock the test moves by hand. */
private class HandClock(var now: Instant) : Clock() {
    override fun getZone(): ZoneId = ZoneId.of("Asia/Kolkata")

    override fun withZone(zone: ZoneId?): Clock = this

    override fun instant(): Instant = now
}

/** A source that answers what the test sets and counts what it was asked; with a [gate], answers once it opens. */
private class FakeSource(
    var latest: Fetched<ReleaseInfo> = Fetched.Failed,
    var sums: Fetched<String> = Fetched.Failed,
    var apk: ByteArray? = null,
    val gate: CompletableDeferred<Unit>? = null,
) : UpdateSource {
    var latestAsked = 0
    var downloads = 0

    override suspend fun latest(): Fetched<ReleaseInfo> {
        latestAsked++
        gate?.await()
        return latest
    }

    override suspend fun checksums(): Fetched<String> = sums

    override suspend fun download(
        to: File,
        expectedSize: Long,
        maxBytes: Long,
        onProgress: suspend (done: Long, total: Long) -> Unit,
    ): Fetched<String> {
        downloads++
        val bytes = apk ?: return Fetched.Offline
        to.parentFile?.mkdirs()
        to.writeBytes(bytes)
        onProgress(bytes.size.toLong(), bytes.size.toLong())
        return Fetched.Ok(MessageDigest.getInstance("SHA-256").digest(bytes).toHex())
    }
}

/**
 * v0.3.3 App update: the daily check (once a day, only while on, the store rule, each version announced once, silent
 * failures) and the download's check of the file against SHA256SUMS and the installed app.
 */
@RunWith(RobolectricTestRunner::class)
class UpdateCheckerTest {
    private val folder: File = Files.createTempDirectory("update").toFile()
    private val cert = "11d2e03bb39f17d8545dd77c073bb2c6f63ca898c42cf42878155bec616f9a8b"
    private val config = UpdateConfig("https://github.com/KartikeyDiyewar/baanto/releases", cert)
    private var app = InstalledApp("com.baanto.app", 6, "0.3.3", setOf(cert), installer = "com.google.android.packageinstaller")
    private val release = ReleaseInfo("com.baanto.app", 7, "0.3.4", 9, listOf("Faster"))
    private val clock = HandClock(Instant.parse("2026-11-27T03:42:00Z"))
    private val announced = mutableListOf<ReleaseInfo>()

    @After fun tearDown() {
        folder.deleteRecursively()
    }

    private fun CoroutineScope.store(): UpdateStore =
        UpdateStore(PreferenceDataStoreFactory.create(scope = this) { File(folder, "app_update.preferences_pb") })

    private fun checker(store: UpdateStore, source: UpdateSource) =
        UpdateChecker(store, source, { app }, config, { announced += it }, clock)

    @Test fun aNewVersionIsFoundAndAnnouncedOnce() = runTest {
        val store = backgroundScope.store()
        val source = FakeSource(latest = Fetched.Ok(release))
        val checker = checker(store, source)

        assertEquals(CheckResult.Available(release), checker.checkIfDue())
        assertEquals(listOf(release), announced)
        val kept = store.read()
        assertEquals(release, kept.release)
        assertEquals(clock.now, kept.lastCheckAt)
        assertEquals(7, kept.notifiedCode)

        // A day later the same version is still there: found again, never announced again.
        clock.now = clock.now.plus(Duration.ofDays(1))
        assertEquals(CheckResult.Available(release), checker.checkIfDue())
        assertEquals(1, announced.size)

        // A newer one is announced.
        val next = release.copy(versionCode = 8, versionName = "0.3.5")
        source.latest = Fetched.Ok(next)
        clock.now = clock.now.plus(Duration.ofDays(1))
        checker.checkIfDue()
        assertEquals(listOf(release, next), announced)
    }

    @Test fun atMostOneCheckADay() = runTest {
        val store = backgroundScope.store()
        val source = FakeSource(latest = Fetched.Ok(release))
        val checker = checker(store, source)

        checker.checkIfDue()
        clock.now = clock.now.plus(Duration.ofHours(23))
        assertEquals(CheckResult.Skipped, checker.checkIfDue())
        assertEquals(1, source.latestAsked)

        // A failed try counts too: offline at the next try, then not again until a day after it.
        clock.now = clock.now.plus(Duration.ofHours(1))
        source.latest = Fetched.Offline
        assertEquals(CheckResult.Offline, checker.checkIfDue())
        clock.now = clock.now.plus(Duration.ofHours(2))
        assertEquals(CheckResult.Skipped, checker.checkIfDue())
        assertEquals(2, source.latestAsked)

        // "Check now" is the person's own tap: it asks at once.
        source.latest = Fetched.Ok(release)
        assertEquals(CheckResult.Available(release), checker.checkNow())
        assertEquals(3, source.latestAsked)
    }

    @Test fun twoChecksStartedTogetherAskOnce() = runTest {
        // The periodic job and the start job, queued together after onboarding, run side by side.
        val store = backgroundScope.store()
        val gate = CompletableDeferred<Unit>()
        val source = FakeSource(latest = Fetched.Ok(release), gate = gate)
        val first = checker(store, source)
        val second = checker(store, source)

        val runs = listOf(async { first.checkIfDue() }, async { second.checkIfDue() })
        testScheduler.advanceUntilIdle()
        gate.complete(Unit)
        val results = runs.map { it.await() }

        assertEquals(1, source.latestAsked)
        assertEquals(setOf(CheckResult.Available(release), CheckResult.Skipped), results.toSet())
        assertEquals(listOf(release), announced)
        assertEquals(clock.now, store.read().lastTryAt)
    }

    @Test fun failuresAreSilentAndKeepWhatWasFound() = runTest {
        val store = backgroundScope.store()
        val source = FakeSource(latest = Fetched.Ok(release))
        val checker = checker(store, source)
        checker.checkIfDue()
        val checkedAt = clock.now

        for (failure in listOf<Fetched<ReleaseInfo>>(Fetched.Failed, Fetched.Offline)) {
            clock.now = clock.now.plus(Duration.ofDays(1))
            source.latest = failure
            checker.checkIfDue()
        }
        val kept = store.read()
        assertEquals(release, kept.release)
        assertEquals("the last answer, not the last try", checkedAt, kept.lastCheckAt)
        assertEquals(1, announced.size)
    }

    @Test fun nothingIsAskedWhileTheSwitchIsOff() = runTest {
        val store = backgroundScope.store()
        val source = FakeSource(latest = Fetched.Ok(release))
        val checker = checker(store, source)
        store.setChecksOn(false)

        assertEquals(CheckResult.Skipped, checker.checkIfDue())
        assertEquals(0, source.latestAsked)
        // "Check now" still works, and what it finds is not announced later.
        assertEquals(CheckResult.Available(release), checker.checkNow())
        store.setChecksOn(true)
        clock.now = clock.now.plus(Duration.ofDays(1))
        checker.checkIfDue()
        assertTrue(announced.isEmpty())
    }

    @Test fun anotherStoresInstallStartsWithTheCheckOff() = runTest {
        val store = backgroundScope.store()
        val source = FakeSource(latest = Fetched.Ok(release))
        app = app.copy(installer = "dev.imranr.obtainium")
        val checker = checker(store, source)

        assertFalse(checker.checksOn())
        assertEquals(CheckResult.Skipped, checker.checkIfDue())
        assertEquals(0, source.latestAsked)

        // The person turns it on: their choice wins over the installer's default.
        store.setChecksOn(true)
        assertTrue(checker.checksOn())
        assertEquals(CheckResult.Available(release), checker.checkIfDue())
    }

    @Test fun aReleaseThisAppCannotTakeIsUpToDate() = runTest {
        val store = backgroundScope.store()
        // A debug build reading a release of the release app id (or an older or equal version): nothing offered.
        app = app.copy(packageName = "com.baanto.app.debug")
        val source = FakeSource(latest = Fetched.Ok(release))
        val checker = checker(store, source)
        assertEquals(CheckResult.UpToDate, checker.checkIfDue())
        assertNull(store.read().release)
        assertTrue(announced.isEmpty())
    }

    @Test fun aDownloadIsKeptOnlyWhenItsHashAndPackageMatch() = runTest {
        val store = backgroundScope.store()
        val bytes = "the apk".toByteArray()
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).toHex()
        val source = FakeSource(latest = Fetched.Ok(release), sums = Fetched.Ok("${"0".repeat(64)}  baanto-0.3.4.apk\n$hash  baanto.apk\n"), apk = bytes)
        var facts = ArchiveFacts("com.baanto.app", 7, setOf(cert))
        val dir = File(folder, "updates")
        val downloader = UpdateDownloader(source, store, { app }, config, { facts }, dir, freeBytes = { Long.MAX_VALUE })
        val file = UpdateDownloader.fileFor(dir, release)

        val ready = downloader.run { _, _, _ -> }
        assertEquals(DownloadOutcome.Ready(release, file), ready)
        assertTrue(file.isFile)
        assertEquals(7, store.read().readyCode)

        // The file is not the one SHA256SUMS names: deleted, nothing kept.
        source.sums = Fetched.Ok("${"f".repeat(64)}  baanto.apk\n")
        assertEquals(DownloadOutcome.Problem(DownloadProblem.MISMATCH), downloader.run { _, _, _ -> })
        assertFalse(file.exists())
        assertEquals(0, store.read().readyCode)

        // The hash matches but the APK is another app's (or another version's): deleted too.
        source.sums = Fetched.Ok("$hash  baanto.apk\n")
        facts = ArchiveFacts("com.baanto.app.debug", 7, setOf(cert))
        assertEquals(DownloadOutcome.Problem(DownloadProblem.MISMATCH), downloader.run { _, _, _ -> })
        assertFalse(file.exists())
        facts = ArchiveFacts("com.baanto.app", 7, setOf("ab".repeat(32)))
        assertEquals(DownloadOutcome.Problem(DownloadProblem.MISMATCH), downloader.run { _, _, _ -> })
        assertFalse(file.exists())
    }

    @Test fun aDownloadThatCannotStartSaysWhy() = runTest {
        val store = backgroundScope.store()
        val source = FakeSource(latest = Fetched.Offline)
        val dir = File(folder, "updates")
        val downloader = UpdateDownloader(source, store, { app }, config, { null }, dir, freeBytes = { Long.MAX_VALUE })
        assertEquals(DownloadOutcome.Problem(DownloadProblem.OFFLINE), downloader.run { _, _, _ -> })

        // No line for baanto.apk in SHA256SUMS: nothing is downloaded.
        source.latest = Fetched.Ok(release)
        source.sums = Fetched.Ok("${"a".repeat(64)}  other.apk\n")
        assertEquals(DownloadOutcome.Problem(DownloadProblem.FAILED), downloader.run { _, _, _ -> })
        assertEquals(0, source.downloads)

        // No room for it.
        source.sums = Fetched.Ok("${"a".repeat(64)}  baanto.apk\n")
        val full = UpdateDownloader(source, store, { app }, config, { null }, dir, freeBytes = { 0L })
        assertEquals(DownloadOutcome.Problem(DownloadProblem.FAILED), full.run { _, _, _ -> })
        assertEquals(0, source.downloads)

        // The release is not newer any more (the app was updated meanwhile): nothing is downloaded.
        app = app.copy(versionCode = 7)
        assertEquals(DownloadOutcome.Problem(DownloadProblem.FAILED), downloader.run { _, _, _ -> })
        assertEquals(0, source.downloads)
    }
}
