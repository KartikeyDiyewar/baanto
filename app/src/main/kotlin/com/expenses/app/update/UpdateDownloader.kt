package com.expenses.app.update

import java.io.File

/** What Android reads from a downloaded APK before it is installed. */
data class ArchiveFacts(val packageName: String?, val versionCode: Long?, val certSha256: Set<String>)

/** Reads [ArchiveFacts] from an APK file (Android's `PackageManager.getPackageArchiveInfo`). */
fun interface ArchiveInspector {
    /** The facts of the APK at [file], or null when it cannot be read as an APK. */
    fun inspect(file: File): ArchiveFacts?
}

/** Why a download did not give an APK to install. */
enum class DownloadProblem {
    /** No connection. */
    OFFLINE,

    /** The release could not be read, the download broke, or there is no room for it. */
    FAILED,

    /** The file's SHA-256 is not the one in `SHA256SUMS`, or the APK is not this app's update: it was deleted. */
    MISMATCH,
}

/** How a download ended. */
sealed interface DownloadOutcome {
    /** The APK of [release] is in [file], checked. */
    data class Ready(val release: ReleaseInfo, val file: File) : DownloadOutcome

    /** It did not work; nothing is left behind. */
    data class Problem(val problem: DownloadProblem) : DownloadOutcome
}

/**
 * Downloads the newest release's APK and checks it before anything installs it (v0.3.3, App update): it reads
 * `latest.json` and `SHA256SUMS` again (the release the person saw may have been replaced), downloads `baanto.apk`
 * into [dir] as `baanto-<version>.apk` while computing its SHA-256, and keeps it only when the hash equals the
 * `SHA256SUMS` line for `baanto.apk` and the APK is this app's next version signed like this app
 * ([UpdateRules.archiveFits]). Otherwise the file is deleted. Older downloads in [dir] are deleted first.
 *
 * @param source where releases are read from.
 * @param store what the update check keeps ([UpdatePrefs.release], [UpdatePrefs.readyCode]).
 * @param app the installed app.
 * @param config this build's update settings.
 * @param inspector reads the APK's package, version and certificates.
 * @param dir the folder for downloads (`cacheDir/updates`).
 * @param freeBytes the free space in [dir]; a download needs its size plus room to spare.
 */
class UpdateDownloader(
    private val source: UpdateSource,
    private val store: UpdateStore,
    private val app: () -> InstalledApp,
    private val config: UpdateConfig,
    private val inspector: ArchiveInspector,
    private val dir: File,
    private val freeBytes: (File) -> Long = { it.usableSpace },
) {
    /** Downloads and checks; [onProgress] gets bytes done and the total, and the release being fetched. */
    suspend fun run(onProgress: suspend (release: ReleaseInfo, done: Long, total: Long) -> Unit): DownloadOutcome {
        val installed = app()
        val release = when (val latest = source.latest()) {
            Fetched.Offline -> return DownloadOutcome.Problem(DownloadProblem.OFFLINE)
            Fetched.Failed -> return DownloadOutcome.Problem(DownloadProblem.FAILED)
            is Fetched.Ok -> latest.value
        }
        if (!UpdateRules.offers(release, installed, config)) return DownloadOutcome.Problem(DownloadProblem.FAILED)
        val expected = when (val sums = source.checksums()) {
            Fetched.Offline -> return DownloadOutcome.Problem(DownloadProblem.OFFLINE)
            Fetched.Failed -> return DownloadOutcome.Problem(DownloadProblem.FAILED)
            is Fetched.Ok -> Sha256Sums.find(sums.value, Sha256Sums.APK) ?: return DownloadOutcome.Problem(DownloadProblem.FAILED)
        }
        dir.mkdirs()
        dir.listFiles().orEmpty().forEach { it.delete() }
        store.setReady(0)
        if (freeBytes(dir) < release.size + SPARE_BYTES) return DownloadOutcome.Problem(DownloadProblem.FAILED)

        val file = fileFor(dir, release)
        val hash = when (val got = source.download(file, release.size, maxBytes(release)) { done, total -> onProgress(release, done, total) }) {
            Fetched.Offline -> return DownloadOutcome.Problem(DownloadProblem.OFFLINE)
            Fetched.Failed -> return DownloadOutcome.Problem(DownloadProblem.FAILED)
            is Fetched.Ok -> got.value
        }
        val facts = if (hash == expected) inspector.inspect(file) else null
        if (facts == null || !UpdateRules.archiveFits(release, installed, facts.packageName, facts.versionCode, facts.certSha256)) {
            file.delete()
            return DownloadOutcome.Problem(DownloadProblem.MISMATCH)
        }
        // The release fetched now may be newer than the one the screen showed: it is the one waiting to install.
        store.setReady(release, release.versionCode)
        return DownloadOutcome.Ready(release, file)
    }

    /** Constants and the file name. */
    companion object {
        /** Room left free besides the APK itself. */
        const val SPARE_BYTES: Long = 20L * 1_000_000

        /** The file the APK of [release] is kept in. */
        fun fileFor(dir: File, release: ReleaseInfo): File = File(dir, "baanto-${release.versionName}.apk")

        /** The most a download may grow to: twice the stated size, or [LatestJson.MAX_SIZE_BYTES] when it is not known. */
        fun maxBytes(release: ReleaseInfo): Long =
            if (release.size > 0) minOf(release.size * 2, LatestJson.MAX_SIZE_BYTES) else LatestJson.MAX_SIZE_BYTES
    }
}
