package com.expenses.app.update

import java.time.Duration
import java.time.Instant

/**
 * This build's update settings (`app/build.gradle.kts`).
 *
 * @param releasesUrl where releases are read from, without a trailing slash: the GitHub releases of the repository in
 * release builds, a local folder served on the Mac in debug builds (docs/releasing.md, "Trying it in a debug build").
 * Blank turns the whole feature off (no check, no row, no banner), for a build that updates elsewhere.
 * @param certSha256 the SHA-256 of the certificate releases are signed with, lower-case hex: an installed app signed
 * with another key (a build from source) is never offered an update it could not install. Blank skips this check
 * (debug builds, signed with the debug key; the downloaded APK must still be signed like the installed app).
 */
data class UpdateConfig(val releasesUrl: String, val certSha256: String) {
    /** True when this build checks for updates at all. */
    val enabled: Boolean get() = releasesUrl.isNotBlank()

    /** `latest.json` on the newest release. */
    val latestUrl: String get() = "$releasesUrl/latest/download/${LatestJson.FILE}"

    /** `SHA256SUMS` on the newest release. */
    val sumsUrl: String get() = "$releasesUrl/latest/download/${Sha256Sums.FILE}"

    /** The APK of the newest release. */
    val apkUrl: String get() = "$releasesUrl/latest/download/${Sha256Sums.APK}"
}

/**
 * The installed app as the update check sees it.
 *
 * @param packageName its app id, for example "com.baanto.app" (or "com.baanto.app.debug").
 * @param versionCode its version code.
 * @param versionName its version name, for example "0.3.3".
 * @param certSha256 SHA-256 of the certificates it is signed with, lower-case hex, or empty when they cannot be read.
 * @param installer the package that installed it (Android's installer of record), or null when not known.
 */
data class InstalledApp(
    val packageName: String,
    val versionCode: Int,
    val versionName: String,
    val certSha256: Set<String>,
    val installer: String?,
)

/** The rules of the update check (v0.3.3, App update), kept apart from Android so they can be tested. */
object UpdateRules {
    /** At most one check a day: the next waits until this long after the last try. */
    val CHECK_INTERVAL: Duration = Duration.ofHours(24)

    /** Installers that mean "a file was opened": the person installed the APK by hand. */
    private const val SHELL = "com.android.shell"
    private const val PACKAGE_INSTALLER_SUFFIX = ".packageinstaller"

    /** True when version code [remote] is newer than the installed [installed]. Equal or older is never offered. */
    fun isNewer(remote: Int, installed: Int): Boolean = remote > installed

    /**
     * True when the daily check may run at [now]: never tried, or [CHECK_INTERVAL] or more since [lastTry]. A last try
     * in the future (the phone's clock was moved back) counts as due, so the check is never stuck.
     */
    fun isCheckDue(lastTry: Instant?, now: Instant): Boolean {
        if (lastTry == null || lastTry.isAfter(now)) return true
        return !Duration.between(lastTry, now).minus(CHECK_INTERVAL).isNegative
    }

    /**
     * Whether "Check for updates" starts on: true when the APK was installed by hand (Android's package installer, of
     * any phone maker, `adb`, or not known) or by this app itself (an earlier in-app update); false when another app
     * installed it, which is an app store (Obtainium, Orion, F-Droid and the like) that already brings updates. Until
     * the person flips the switch this default holds.
     *
     * @param installer the installer of record, or null when not known.
     * @param ownPackage this app's id.
     */
    fun checksOnByDefault(installer: String?, ownPackage: String): Boolean {
        val by = installer?.trim().orEmpty()
        return by.isEmpty() || by == ownPackage || by == SHELL || by.endsWith(PACKAGE_INSTALLER_SUFFIX)
    }

    /**
     * True when [release] is offered to [app] in a build set up with [config]: the same app id (so a debug build is never
     * offered the release app, which would install beside it), a newer version code, and the installed app signed with
     * the release certificate when [config] names one (a build from source signed with another key could never take
     * the update).
     */
    fun offers(release: ReleaseInfo, app: InstalledApp, config: UpdateConfig): Boolean {
        if (!config.enabled) return false
        if (release.applicationId != app.packageName) return false
        if (!isNewer(release.versionCode, app.versionCode)) return false
        val cert = config.certSha256.trim().lowercase()
        return cert.isEmpty() || app.certSha256 == setOf(cert)
    }

    /**
     * True when the downloaded APK may be handed to Android's installer: it installs as [app] ([archivePackage]), is the
     * version that was offered ([archiveVersion] equals [release]'s code, newer than the installed one), and, when its
     * certificates could be read ([archiveCerts] not empty), is signed exactly as the installed app. Android refuses an
     * update signed with another key in any case; this stops it before the person is asked.
     */
    fun archiveFits(
        release: ReleaseInfo,
        app: InstalledApp,
        archivePackage: String?,
        archiveVersion: Long?,
        archiveCerts: Set<String>,
    ): Boolean {
        if (archivePackage != app.packageName || archivePackage != release.applicationId) return false
        if (archiveVersion != release.versionCode.toLong() || !isNewer(release.versionCode, app.versionCode)) return false
        return archiveCerts.isEmpty() || app.certSha256.isEmpty() || archiveCerts == app.certSha256
    }
}
