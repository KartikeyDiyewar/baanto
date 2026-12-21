package com.expenses.app.groups.auth

import android.app.Activity
import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.Credential
import androidx.credentials.CredentialManager
import androidx.credentials.CredentialOption
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.expenses.app.groups.api.ApiJson
import com.expenses.app.groups.api.ApiResult
import com.expenses.app.groups.api.AuthResponse
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import java.util.Base64
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** What asking Google for an ID token gave. */
sealed interface GoogleResult {
    /**
     * The person chose an account; [idToken] goes to `/v1/auth/google`. [pictureUrl] is the account's profile picture
     * (an https address, or null when the account has none): it is kept on this phone only and never stored or used by
     * the server (it is a claim in the ID token, which the server ignores) (v0.3.3, 07 Profile picture).
     */
    data class Token(val idToken: String, val pictureUrl: String? = null) : GoogleResult

    /** The person closed the sheet, or (for the automatic sheet) the phone has no account to offer. */
    data object Cancelled : GoogleResult

    /**
     * Credential Manager failed. [detail] is the exception type and message, shown only in debug builds so a
     * misconfigured client id is not swallowed into a generic network error.
     */
    data class Failed(val detail: String? = null) : GoogleResult
}

/** Gets a Google ID token for the app's web client id. [GoogleSignIn] is the real one; tests pass a fake. */
interface GoogleIdTokens {
    /** False while no web client id is set (no Google project yet): sign-in fails at once. */
    val configured: Boolean

    /**
     * Shows Google's account sheet over [activity] and returns the chosen account's ID token, bound to [nonce].
     *
     * @param auto true for the sheet that may appear by itself when Sign in opens; false for the "Continue with
     * Google" button.
     * @param autoSelect for the automatic sheet only: true lets Google sign in with the one account that signed in to
     * the app before, without a tap. False after the person signed out.
     */
    suspend fun idToken(activity: Activity, nonce: String, auto: Boolean, autoSelect: Boolean): GoogleResult

    /**
     * The person signed out or deleted the account: tells every credential provider to forget this app's session, so
     * Google's sheet does not pick the account by itself next time. Never fails; an error is dropped and not logged.
     */
    suspend fun clearState()
}

/** The two Credential Manager calls of [GoogleSignIn]. [AndroidCredentials] is the real one; tests pass a fake. */
interface CredentialCalls {
    /** Shows the sheet for [request] over [activity] and returns the credential chosen. */
    suspend fun get(activity: Activity, request: GetCredentialRequest): Credential

    /** `clearCredentialState`: every provider forgets this app's session. */
    suspend fun clear()
}

/** [CredentialCalls] through Android's Credential Manager. Only the application context is kept. */
class AndroidCredentials(context: Context) : CredentialCalls {
    private val appContext: Context = context.applicationContext

    override suspend fun get(activity: Activity, request: GetCredentialRequest): Credential =
        CredentialManager.create(activity).getCredential(activity, request).credential

    override suspend fun clear() {
        CredentialManager.create(appContext).clearCredentialState(ClearCredentialStateRequest())
    }
}

/**
 * Google sign-in through Android's Credential Manager (docs/server.md 9.2), as Android's guide describes it. The
 * automatic sheet asks twice with [GetGoogleIdOption]: first only for accounts that signed in to the app before (one
 * of them is picked without a tap unless the person signed out), then, when there is none, for every Google account
 * on the phone. The button uses [GetSignInWithGoogleOption], which also works on phones where the automatic sheet has
 * nothing to show.
 *
 * @param webClientId the OAuth web client id (`BuildConfig.GOOGLE_WEB_CLIENT_ID`); blank turns sign-in off.
 */
class GoogleSignIn(private val webClientId: String, private val credentials: CredentialCalls) : GoogleIdTokens {
    override val configured: Boolean get() = webClientId.isNotBlank()

    override suspend fun idToken(activity: Activity, nonce: String, auto: Boolean, autoSelect: Boolean): GoogleResult {
        if (!configured) return GoogleResult.Failed("not_configured")
        if (!auto) return ask(activity, GetSignInWithGoogleOption.Builder(webClientId).setNonce(nonce).build()) ?: GoogleResult.Failed("no_credential")
        // The same nonce for both: the server's nonce is good for 5 minutes and used up only by a sign-in.
        return ask(activity, googleIdOption(nonce, authorisedOnly = true, autoSelect = autoSelect))
            ?: ask(activity, googleIdOption(nonce, authorisedOnly = false, autoSelect = false))
            ?: GoogleResult.Cancelled
    }

    override suspend fun clearState() {
        try {
            withTimeoutOrNull(CLEAR_TIMEOUT_MS) { credentials.clear() }
        } catch (_: ClearCredentialException) {
            // A provider that cannot clear (no Play services, for one) must not stop the sign-out.
        }
    }

    private fun googleIdOption(nonce: String, authorisedOnly: Boolean, autoSelect: Boolean): GetGoogleIdOption =
        GetGoogleIdOption.Builder()
            .setServerClientId(webClientId)
            .setFilterByAuthorizedAccounts(authorisedOnly)
            .setAutoSelectEnabled(autoSelect)
            .setNonce(nonce)
            .build()

    /** One request. Null when the phone has no account to offer for it, so the caller can ask more widely. */
    private suspend fun ask(activity: Activity, option: CredentialOption): GoogleResult? {
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        return try {
            val credential = credentials.get(activity, request)
            if (credential is CustomCredential && credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val google = GoogleIdTokenCredential.createFrom(credential.data)
                val picture = pictureClaim(google.idToken) ?: safePictureUrl(google.profilePictureUri?.toString())
                GoogleResult.Token(google.idToken, picture)
            } else {
                GoogleResult.Failed("unexpected_credential")
            }
        } catch (_: GetCredentialCancellationException) {
            GoogleResult.Cancelled
        } catch (_: NoCredentialException) {
            null
        } catch (e: GetCredentialException) {
            GoogleResult.Failed("${e.javaClass.simpleName}: ${e.message}")
        } catch (e: GoogleIdTokenParsingException) {
            GoogleResult.Failed("${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private companion object {
        /** Sign-out and account deletion wait at most this long for the providers. */
        const val CLEAR_TIMEOUT_MS = 5_000L
    }
}

/**
 * The `picture` claim of a Google ID token: the address of the account's profile picture, or null when the token has
 * none or it is not an https address. The token is not checked here (the server checks it for the sign-in); the address
 * is only used to show the picture on this phone.
 */
internal fun pictureClaim(idToken: String): String? {
    val payload = idToken.split('.').getOrNull(1) ?: return null
    val claims = runCatching {
        ApiJson.parseToJsonElement(String(Base64.getUrlDecoder().decode(payload), Charsets.UTF_8)) as? JsonObject
    }.getOrNull() ?: return null
    val picture = runCatching { claims["picture"]?.jsonPrimitive?.contentOrNull }.getOrNull()
    return safePictureUrl(picture)
}

/** [url] when it is an https address of a sensible length, else null: nothing else is ever asked for. */
internal fun safePictureUrl(url: String?): String? {
    if (url == null || url.length > MAX_PICTURE_URL_CHARS) return null
    val parsed = url.toHttpUrlOrNull() ?: return null
    return if (parsed.isHttps) parsed.toString() else null
}

/** A longer picture address is not taken. Google's are about 100 characters. */
private const val MAX_PICTURE_URL_CHARS = 2_048

/**
 * Sign-in against the local development server without Google (docs/server.md 4.4 `/v1/auth/dev`). The real one
 * lives in `src/debug`; release builds get one that is never [available] and contain no code that calls the route.
 */
interface DevSignIn {
    /** True in debug builds. */
    val available: Boolean

    /**
     * Debug builds: the address of a made-up profile picture that the debug build draws itself (never fetched), so the
     * picture can be tried without Google (v0.3.3, 07). Null in release builds.
     */
    val fakePictureUrl: String?

    /** Signs in as the development user [devUser] (`^[a-z0-9]{1,20}$`), made with [name] the first time. */
    suspend fun signIn(devUser: String, name: String, installationId: String): ApiResult<AuthResponse>
}
