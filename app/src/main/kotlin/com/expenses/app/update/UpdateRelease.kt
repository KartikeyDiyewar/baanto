package com.expenses.app.update

import java.io.InputStream
import java.security.MessageDigest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * A published version of the app, as `latest.json` on the newest GitHub release describes it (written by
 * `scripts/release.sh`, docs/releasing.md "In-app updates").
 *
 * @param applicationId the app id the APK installs as, for example "com.baanto.app". An app with another id (a
 * debug build, `.debug`) is never offered it.
 * @param versionCode the APK's version code; an update is offered only when it is greater than the installed one's.
 * @param versionName the version as people read it, for example "0.3.4".
 * @param size the APK's size in bytes, for "4.2 MB"; 0 when not known.
 * @param notes what is new, one short line each, shown as plain text under WHAT'S NEW (the release notes' bullets).
 */
@Serializable
data class ReleaseInfo(
    val applicationId: String,
    val versionCode: Int,
    val versionName: String,
    val size: Long = 0,
    val notes: List<String> = emptyList(),
)

/** Reading and writing `latest.json`. Anything odd in it makes it unreadable, never a crash. */
object LatestJson {
    /** The file's name on the release. */
    const val FILE: String = "latest.json"

    /** At most this many characters of notes are shown, all lines together (docs/releasing.md). */
    const val MAX_NOTES_CHARS: Int = 500

    /** At most this many lines of notes are shown. */
    const val MAX_NOTES_LINES: Int = 8

    /** The largest APK size taken as real: anything bigger is a broken file, not this app. */
    const val MAX_SIZE_BYTES: Long = 200L * 1_000_000

    private val json = Json { ignoreUnknownKeys = true }
    private val APP_ID = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")
    private val VERSION_NAME = Regex("^[0-9]{1,4}\\.[0-9]{1,4}\\.[0-9]{1,4}$")
    private val CONTROL = Regex("[\\p{Cntrl}\\u2028\\u2029]+")

    /**
     * The release [text] describes, or null when it is not JSON, misses a field, or has a value no release can have (an
     * app id that is not a package name, a version code of 0 or less, a version name not like "1.2.3", a size below 0
     * or above [MAX_SIZE_BYTES]). Notes are trimmed to single lines, blank ones dropped, and cut to [MAX_NOTES_LINES]
     * lines and [MAX_NOTES_CHARS] characters in all.
     */
    fun parse(text: String): ReleaseInfo? {
        val raw = runCatching { json.decodeFromString(ReleaseInfo.serializer(), text) }.getOrNull() ?: return null
        if (!APP_ID.matches(raw.applicationId) || raw.applicationId.length > MAX_APP_ID) return null
        if (raw.versionCode <= 0 || !VERSION_NAME.matches(raw.versionName)) return null
        if (raw.size < 0 || raw.size > MAX_SIZE_BYTES) return null
        return raw.copy(notes = tidyNotes(raw.notes))
    }

    /** [release] as JSON, for keeping it on the phone between checks. */
    fun encode(release: ReleaseInfo): String = json.encodeToString(ReleaseInfo.serializer(), release)

    private fun tidyNotes(notes: List<String>): List<String> {
        val kept = mutableListOf<String>()
        var left = MAX_NOTES_CHARS
        for (note in notes) {
            if (kept.size == MAX_NOTES_LINES || left <= 0) break
            val line = note.replace(CONTROL, " ").trim().removePrefix("* ").removePrefix("- ").trim()
            if (line.isEmpty()) continue
            kept += if (line.length <= left) line else line.take(left).trimEnd() + "…"
            left -= line.length
        }
        return kept
    }

    private const val MAX_APP_ID = 255
}

/** Reading the release's `SHA256SUMS` (the output of `shasum -a 256`). */
object Sha256Sums {
    /** The file's name on the release. */
    const val FILE: String = "SHA256SUMS"

    /** The APK's permanent name on every release, the file the app downloads. */
    const val APK: String = "baanto.apk"

    private val LINE = Regex("^([0-9a-fA-F]{64}) [ *](.+)$")

    /**
     * The SHA-256 of [fileName] in [sums], lower case, or null when no line names it. Lines look like
     * `<64 hex digits>  baanto.apk` (or ` *baanto.apk` for binary mode). Two lines for the same name that disagree
     * give null: the file cannot be trusted.
     */
    fun find(sums: String, fileName: String): String? {
        val found = sums.lineSequence()
            .mapNotNull { LINE.matchEntire(it.trimEnd('\r')) }
            .filter { it.groupValues[2] == fileName }
            .map { it.groupValues[1].lowercase() }
            .toSet()
        return found.singleOrNull()
    }
}

/** SHA-256 of everything [input] holds, lower-case hex. Reads it to the end; does not close it. */
fun sha256Hex(input: InputStream): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(BUFFER_BYTES)
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        digest.update(buffer, 0, read)
    }
    return digest.digest().toHex()
}

/** These bytes as lower-case hex. */
fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

private const val BUFFER_BYTES = 64 * 1024
