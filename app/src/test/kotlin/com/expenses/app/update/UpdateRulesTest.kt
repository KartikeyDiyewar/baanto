package com.expenses.app.update

import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.3.3 App update: which version is newer, the once-a-day rule, the store rule and who is offered an update. */
class UpdateRulesTest {
    private val releaseCert = "11d2e03bb39f17d8545dd77c073bb2c6f63ca898c42cf42878155bec616f9a8b"
    private val config = UpdateConfig("https://github.com/KartikeyDiyewar/baanto/releases", releaseCert)
    private val app = InstalledApp("com.baanto.app", 6, "0.3.3", setOf(releaseCert), installer = null)
    private val release = ReleaseInfo("com.baanto.app", 7, "0.3.4", 4_200_000, listOf("Faster"))

    @Test fun onlyAGreaterVersionCodeIsNewer() {
        assertTrue(UpdateRules.isNewer(remote = 7, installed = 6))
        assertFalse(UpdateRules.isNewer(remote = 6, installed = 6))
        assertFalse(UpdateRules.isNewer(remote = 5, installed = 6))
        // The version name plays no part: 0.3.10 (code 12) after 0.3.9 (code 11) is newer, "0.3.10" < "0.3.9" as text.
        assertTrue(UpdateRules.offers(release.copy(versionCode = 12, versionName = "0.3.10"), app.copy(versionCode = 11, versionName = "0.3.9"), config))
    }

    @Test fun theCheckRunsAtMostOnceADay() {
        val last = Instant.parse("2026-11-26T09:12:00Z")
        assertTrue("never tried", UpdateRules.isCheckDue(null, last))
        assertFalse(UpdateRules.isCheckDue(last, last))
        assertFalse(UpdateRules.isCheckDue(last, last.plus(Duration.ofHours(12))))
        assertFalse(UpdateRules.isCheckDue(last, last.plus(Duration.ofHours(24)).minusSeconds(1)))
        assertTrue(UpdateRules.isCheckDue(last, last.plus(Duration.ofHours(24))))
        assertTrue(UpdateRules.isCheckDue(last, last.plus(Duration.ofDays(3))))
        // The clock went back: due, so a wrong clock never stops the check for good.
        assertTrue(UpdateRules.isCheckDue(last, last.minus(Duration.ofHours(1))))
    }

    @Test fun checkingStartsOnUnlessAnotherStoreInstalledTheApp() {
        val own = "com.baanto.app"
        // Installed by hand (any maker's package installer, adb, not known) or by an earlier in-app update: on.
        assertTrue(UpdateRules.checksOnByDefault(null, own))
        assertTrue(UpdateRules.checksOnByDefault("", own))
        assertTrue(UpdateRules.checksOnByDefault("com.google.android.packageinstaller", own))
        assertTrue(UpdateRules.checksOnByDefault("com.android.packageinstaller", own))
        assertTrue(UpdateRules.checksOnByDefault("com.miui.packageinstaller", own))
        assertTrue(UpdateRules.checksOnByDefault("com.samsung.android.packageinstaller", own))
        assertTrue(UpdateRules.checksOnByDefault("com.android.shell", own))
        assertTrue(UpdateRules.checksOnByDefault(own, own))
        // Any other app installed it: an app store that brings updates itself. Off.
        assertFalse(UpdateRules.checksOnByDefault("dev.imranr.obtainium", own))
        assertFalse(UpdateRules.checksOnByDefault("dev.imranr.obtainium.fdroid", own))
        assertFalse(UpdateRules.checksOnByDefault("org.fdroid.fdroid", own))
        assertFalse(UpdateRules.checksOnByDefault("com.looker.droidify", own))
        assertFalse(UpdateRules.checksOnByDefault("com.aurora.store", own))
        assertFalse(UpdateRules.checksOnByDefault("com.android.vending", own))
    }

    @Test fun theReleaseAppIsOfferedOnlyToTheReleaseAppSignedWithTheReleaseKey() {
        assertTrue(UpdateRules.offers(release, app, config))
        // A debug build has its own app id: the release app would install beside it, so it is never offered.
        assertFalse(UpdateRules.offers(release, app.copy(packageName = "com.baanto.app.debug"), config))
        // A build from source, signed with another key, could never install it.
        assertFalse(UpdateRules.offers(release, app.copy(certSha256 = setOf("ab".repeat(32))), config))
        assertFalse(UpdateRules.offers(release, app.copy(certSha256 = emptySet()), config))
        // Not newer.
        assertFalse(UpdateRules.offers(release.copy(versionCode = 6), app, config))
        // A build that does not check.
        assertFalse(UpdateRules.offers(release, app, config.copy(releasesUrl = "")))
        // Debug builds name no certificate and read a release of their own id.
        val debug = app.copy(packageName = "com.baanto.app.debug", certSha256 = setOf("cd".repeat(32)))
        val local = UpdateConfig("http://10.0.2.2:8790/releases", "")
        assertTrue(UpdateRules.offers(release.copy(applicationId = "com.baanto.app.debug"), debug, local))
        assertFalse(UpdateRules.offers(release, debug, local))
    }

    @Test fun theDownloadedApkMustBeTheOfferedVersionOfThisApp() {
        val certs = setOf(releaseCert)
        assertTrue(UpdateRules.archiveFits(release, app, "com.baanto.app", 7, certs))
        assertFalse("another app", UpdateRules.archiveFits(release, app, "com.baanto.app.debug", 7, certs))
        assertFalse("not an APK", UpdateRules.archiveFits(release, app, null, null, emptySet()))
        assertFalse("another version than offered", UpdateRules.archiveFits(release, app, "com.baanto.app", 8, certs))
        assertFalse("signed with another key", UpdateRules.archiveFits(release, app, "com.baanto.app", 7, setOf("ab".repeat(32))))
        // Some Android versions cannot read an archive's signers: Android's own install check still refuses a wrong key.
        assertTrue(UpdateRules.archiveFits(release, app, "com.baanto.app", 7, emptySet()))
    }

    @Test fun theReleaseUrlsAreTheNewestReleasesFiles() {
        assertEquals("https://github.com/KartikeyDiyewar/baanto/releases/latest/download/latest.json", config.latestUrl)
        assertEquals("https://github.com/KartikeyDiyewar/baanto/releases/latest/download/SHA256SUMS", config.sumsUrl)
        assertEquals("https://github.com/KartikeyDiyewar/baanto/releases/latest/download/baanto.apk", config.apkUrl)
    }

    @Test fun latestJsonIsReadAndCheckedField() {
        val read = LatestJson.parse(
            """{"applicationId":"com.baanto.app","versionCode":7,"versionName":"0.3.4","size":4200000,
               "notes":["Reads card bill messages from more banks","  ","* Statistics opens faster"],"extra":true}""",
        )
        assertEquals(ReleaseInfo("com.baanto.app", 7, "0.3.4", 4_200_000, listOf("Reads card bill messages from more banks", "Statistics opens faster")), read)
        assertEquals(read, LatestJson.parse(LatestJson.encode(read!!)))
        assertNull(LatestJson.parse("not json"))
        assertNull(LatestJson.parse("""{"versionCode":7,"versionName":"0.3.4"}"""))
        assertNull(LatestJson.parse("""{"applicationId":"com.baanto.app","versionCode":0,"versionName":"0.3.4"}"""))
        assertNull(LatestJson.parse("""{"applicationId":"com.baanto.app","versionCode":7,"versionName":"0.3.4-beta"}"""))
        assertNull(LatestJson.parse("""{"applicationId":"../evil","versionCode":7,"versionName":"0.3.4"}"""))
        assertNull(LatestJson.parse("""{"applicationId":"com.baanto.app","versionCode":7,"versionName":"0.3.4","size":-1}"""))
    }

    @Test fun notesAreCutToEightLinesAndFiveHundredCharacters() {
        val many = (1..20).map { "Line $it\nwith a break" }
        val read = LatestJson.parse(LatestJson.encode(ReleaseInfo("com.baanto.app", 7, "0.3.4", 0, many)))!!
        assertEquals(LatestJson.MAX_NOTES_LINES, read.notes.size)
        assertEquals("Line 1 with a break", read.notes.first())
        val long = LatestJson.parse(LatestJson.encode(ReleaseInfo("com.baanto.app", 7, "0.3.4", 0, listOf("a".repeat(900)))))!!
        assertEquals(LatestJson.MAX_NOTES_CHARS + 1, long.notes.single().length)
        assertTrue(long.notes.single().endsWith("…"))
    }

    @Test fun sha256SumsGivesTheApksLine() {
        val apk = "a".repeat(64)
        val sums = "${"b".repeat(64)}  baanto-0.3.4.apk\n$apk  baanto.apk\n"
        assertEquals(apk, Sha256Sums.find(sums, "baanto.apk"))
        assertEquals("b".repeat(64), Sha256Sums.find(sums, "baanto-0.3.4.apk"))
        assertEquals(apk, Sha256Sums.find("${"A".repeat(64)} *baanto.apk\r\n", "baanto.apk"))
        assertNull(Sha256Sums.find(sums, "other.apk"))
        assertNull(Sha256Sums.find("$apk  baanto.apk\n${"c".repeat(64)}  baanto.apk\n", "baanto.apk"))
        assertNull(Sha256Sums.find("abc  baanto.apk", "baanto.apk"))
    }

    @Test fun sizesReadInMegabytesWithOneDecimal() {
        assertEquals("4.2", megabytes(4_200_000))
        assertEquals("2.6", megabytes(2_604_000))
        assertEquals("0.0", megabytes(0))
        assertEquals("12.0", megabytes(11_960_000))
    }
}
