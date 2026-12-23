package com.expenses.app.groups.api

import com.expenses.app.groups.auth.AuthInterceptor
import com.expenses.app.groups.auth.SessionProvider
import com.expenses.app.groups.auth.TokenAuthenticator
import com.expenses.app.groups.auth.TokenResult
import java.io.IOException
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/** The JSON settings of the API: unknown fields ignored, nulls written out as the contract's examples show. */
val ApiJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = true
}

/**
 * The phone's client of the splitting backend: one function per operation, each main-safe.
 * Production talks to Supabase Auth (`/auth/v1`) and PostgREST RPCs (`/rest/v1/rpc`). Unit tests pass a blank
 * [publishableKey] and a MockWebServer, which still speaks the previous `/v1` paths so the existing group tests
 * keep working.
 *
 * Signed-in routes go through a client with [AuthInterceptor] and [TokenAuthenticator]; the sign-in routes go
 * through the plain client. Nothing is logged: no bodies, headers, ids or tokens.
 */
class GroupsApi(
    baseUrl: String,
    client: OkHttpClient,
    session: () -> SessionProvider,
    private val json: Json = ApiJson,
    private val publishableKey: String = "",
    private val linkHost: String = "",
) {
    private val base: HttpUrl = baseUrl.trimEnd('/').toHttpUrl()
    private val sessionProvider by lazy(session)
    private val plain: OkHttpClient = client
    private val signedIn: OkHttpClient by lazy {
        client.newBuilder()
            .addInterceptor(AuthInterceptor(sessionProvider))
            .authenticator(TokenAuthenticator(sessionProvider))
            .build()
    }
    private val sockets: OkHttpClient by lazy {
        signedIn.newBuilder().pingInterval(PING_SECONDS, TimeUnit.SECONDS).readTimeout(0, TimeUnit.SECONDS).build()
    }

    /** True when this client talks to Supabase rather than a MockWebServer. */
    val usesSupabase: Boolean get() = publishableKey.isNotBlank()

    // ---- Auth ----

    /** A fresh nonce for Google sign-in. Supabase does not issue one: the phone makes it. */
    suspend fun nonce(): ApiResult<NonceResponse> {
        if (!usesSupabase) {
            return call(plain, "POST", "/v1/auth/nonce", JsonObject(emptyMap()), NonceResponse.serializer())
        }
        val nonce = UUID.randomUUID().toString() + UUID.randomUUID().toString()
        return ApiResult.Ok(NonceResponse(nonce, System.currentTimeMillis() + 5 * 60_000L), 200)
    }

    /** Signs in with a Google ID token. */
    suspend fun signInWithGoogle(request: GoogleSignInRequest): ApiResult<AuthResponse> {
        if (!usesSupabase) {
            return call(plain, "POST", "/v1/auth/google", json.encodeToJsonElement(GoogleSignInRequest.serializer(), request), AuthResponse.serializer())
        }
        val body = buildJsonObject {
            put("provider", "google")
            put("id_token", request.idToken)
            put("nonce", request.nonce)
        }
        return authSession("POST", "/auth/v1/token?grant_type=id_token", body)
    }

    /** Email and password sign-in. */
    suspend fun signInWithEmail(email: String, password: String): ApiResult<AuthResponse> {
        val body = buildJsonObject {
            put("email", email)
            put("password", password)
        }
        return authSession("POST", "/auth/v1/token?grant_type=password", body)
    }

    /** Creates an account. When email confirmation is on, the answer has no session. */
    suspend fun signUpWithEmail(email: String, password: String): ApiResult<AuthResponse> {
        val body = buildJsonObject {
            put("email", email)
            put("password", password)
        }
        return authSession("POST", "/auth/v1/signup", body)
    }

    /** Swaps the refresh token for a new pair. */
    suspend fun refresh(refreshToken: String): ApiResult<TokenPair> {
        if (!usesSupabase) {
            return call(plain, "POST", "/v1/auth/refresh", json.encodeToJsonElement(RefreshRequest.serializer(), RefreshRequest(refreshToken)), TokenPair.serializer())
        }
        val body = buildJsonObject { put("refresh_token", refreshToken) }
        return when (val session = authSession("POST", "/auth/v1/token?grant_type=refresh_token", body)) {
            is ApiResult.Ok -> ApiResult.Ok(
                TokenPair(session.value.accessToken, session.value.accessExpiresAt, session.value.refreshToken, session.value.refreshExpiresAt),
                session.status,
            )
            is ApiResult.Error -> session
        }
    }

    /** Ends the session. */
    suspend fun signOut(): ApiResult<Unit> {
        if (!usesSupabase) return authed("POST", "/v1/auth/signout", JsonObject(emptyMap()), null)
        return authed("POST", "/auth/v1/logout", JsonObject(emptyMap()), null)
    }

    suspend fun <T> postPublic(path: String, body: JsonElement, answer: KSerializer<T>): ApiResult<T> =
        call(plain, "POST", path, body, answer)

    // ---- Me and devices ----

    suspend fun me(): ApiResult<UserDto> {
        if (!usesSupabase) return authed("GET", "/v1/me", null, UserDto.serializer())
        return rpc("get_me", JsonObject(emptyMap()), UserDto.serializer())
    }

    suspend fun updateMe(
        name: Patch<String> = Unchanged,
        phone: Patch<String?> = Unchanged,
        upiId: Patch<String?> = Unchanged,
        idempotencyKey: String,
    ): ApiResult<UserDto> {
        if (!usesSupabase) {
            val body = buildJsonObject {
                if (name is SetTo) put("name", name.value)
                if (phone is SetTo) put("phone", phone.value?.let(::JsonPrimitive) ?: JsonNull)
                if (upiId is SetTo) put("upiId", upiId.value?.let(::JsonPrimitive) ?: JsonNull)
            }
            return authed("PATCH", "/v1/me", body, UserDto.serializer(), idempotencyKey)
        }
        val body = buildJsonObject {
            put("p_name", (name as? SetTo)?.value)
            put("p_phone", (phone as? SetTo)?.value)
            put("p_upi_id", (upiId as? SetTo)?.value)
            put("p_set_phone", phone is SetTo)
            put("p_set_upi", upiId is SetTo)
        }
        return rpc("update_me", body, UserDto.serializer(), idempotencyKey)
    }

    suspend fun deleteMe(idempotencyKey: String): ApiResult<Unit> {
        if (!usesSupabase) return authed("DELETE", "/v1/me", null, null, idempotencyKey)
        return rpc("delete_own_account", JsonObject(emptyMap()), null, idempotencyKey)
    }

    suspend fun meGroups(): ApiResult<MeGroupsResponse> {
        if (!usesSupabase) return authed("GET", "/v1/me/groups", null, MeGroupsResponse.serializer())
        return rpc("me_groups", JsonObject(emptyMap()), MeGroupsResponse.serializer())
    }

    suspend fun putDevice(installationId: String, fcmToken: String): ApiResult<Unit> {
        if (!usesSupabase) {
            return authed("PUT", "/v1/devices/$installationId", json.encodeToJsonElement(DeviceRequest.serializer(), DeviceRequest(fcmToken)), null)
        }
        return rpc(
            "put_device",
            buildJsonObject {
                put("p_installation_id", installationId)
                put("p_fcm_token", fcmToken)
            },
            null,
        )
    }

    suspend fun deleteDevice(installationId: String): ApiResult<Unit> {
        if (!usesSupabase) return authed("DELETE", "/v1/devices/$installationId", null, null)
        return rpc("delete_device", buildJsonObject { put("p_installation_id", installationId) }, null)
    }

    // ---- Groups and members ----

    suspend fun createGroup(body: JsonObject, idempotencyKey: String): ApiResult<CreateGroupResponse> {
        if (!usesSupabase) return authed("POST", "/v1/groups", body, CreateGroupResponse.serializer(), idempotencyKey)
        return rpc("create_group", buildJsonObject { put("p_body", body) }, CreateGroupResponse.serializer(), idempotencyKey)
    }

    suspend fun renameGroup(groupId: String, name: String, idempotencyKey: String): ApiResult<GroupDto> {
        if (!usesSupabase) {
            return authed("PATCH", "/v1/groups/$groupId", json.encodeToJsonElement(RenameGroupRequest.serializer(), RenameGroupRequest(name)), GroupDto.serializer(), idempotencyKey)
        }
        return rpc("rename_group", buildJsonObject { put("p_group_id", groupId); put("p_name", name) }, GroupDto.serializer(), idempotencyKey)
    }

    suspend fun deleteGroup(groupId: String, idempotencyKey: String): ApiResult<Unit> {
        if (!usesSupabase) return authed("DELETE", "/v1/groups/$groupId", null, null, idempotencyKey)
        return rpc("delete_group", buildJsonObject { put("p_group_id", groupId) }, null, idempotencyKey)
    }

    suspend fun leaveGroup(groupId: String, idempotencyKey: String): ApiResult<Unit> {
        if (!usesSupabase) return authed("POST", "/v1/groups/$groupId/leave", JsonObject(emptyMap()), null, idempotencyKey)
        return rpc("leave_group", buildJsonObject { put("p_group_id", groupId) }, null, idempotencyKey)
    }

    suspend fun addMember(groupId: String, body: JsonObject, idempotencyKey: String): ApiResult<MemberDto> {
        if (!usesSupabase) return authed("POST", "/v1/groups/$groupId/members", body, MemberDto.serializer(), idempotencyKey)
        return rpc("add_member", buildJsonObject { put("p_group_id", groupId); put("p_body", body) }, MemberDto.serializer(), idempotencyKey)
    }

    suspend fun editMember(groupId: String, memberId: String, body: JsonObject, idempotencyKey: String): ApiResult<MemberDto> {
        if (!usesSupabase) return authed("PATCH", "/v1/groups/$groupId/members/$memberId", body, MemberDto.serializer(), idempotencyKey)
        return rpc(
            "edit_member",
            buildJsonObject { put("p_group_id", groupId); put("p_member_id", memberId); put("p_body", body) },
            MemberDto.serializer(),
            idempotencyKey,
        )
    }

    suspend fun removeMember(groupId: String, memberId: String, idempotencyKey: String): ApiResult<Unit> {
        if (!usesSupabase) return authed("DELETE", "/v1/groups/$groupId/members/$memberId", null, null, idempotencyKey)
        return rpc("remove_member", buildJsonObject { put("p_group_id", groupId); put("p_member_id", memberId) }, null, idempotencyKey)
    }

    suspend fun undoJoin(groupId: String, memberId: String, idempotencyKey: String): ApiResult<MemberDto> {
        if (!usesSupabase) {
            return authed("POST", "/v1/groups/$groupId/members/$memberId/undo-join", JsonObject(emptyMap()), MemberDto.serializer(), idempotencyKey)
        }
        return rpc("undo_join", buildJsonObject { put("p_group_id", groupId); put("p_member_id", memberId) }, MemberDto.serializer(), idempotencyKey)
    }

    suspend fun putExpense(groupId: String, expenseId: String, input: ExpenseInputDto, idempotencyKey: String): ApiResult<ExpenseDto> {
        if (!usesSupabase) {
            return authed("PUT", "/v1/groups/$groupId/expenses/$expenseId", json.encodeToJsonElement(ExpenseInputDto.serializer(), input), ExpenseDto.serializer(), idempotencyKey)
        }
        return rpc(
            "put_expense",
            buildJsonObject {
                put("p_group_id", groupId)
                put("p_expense_id", expenseId)
                put("p_body", json.encodeToJsonElement(ExpenseInputDto.serializer(), input))
            },
            ExpenseDto.serializer(),
            idempotencyKey,
        )
    }

    suspend fun deleteExpense(groupId: String, expenseId: String, idempotencyKey: String): ApiResult<VersionResponse> {
        if (!usesSupabase) return authed("DELETE", "/v1/groups/$groupId/expenses/$expenseId", null, VersionResponse.serializer(), idempotencyKey)
        return rpc("delete_expense", buildJsonObject { put("p_group_id", groupId); put("p_expense_id", expenseId) }, VersionResponse.serializer(), idempotencyKey)
    }

    suspend fun putSettlement(groupId: String, settlementId: String, input: SettlementInputDto, idempotencyKey: String): ApiResult<SettlementDto> {
        if (!usesSupabase) {
            return authed("PUT", "/v1/groups/$groupId/settlements/$settlementId", json.encodeToJsonElement(SettlementInputDto.serializer(), input), SettlementDto.serializer(), idempotencyKey)
        }
        return rpc(
            "put_settlement",
            buildJsonObject {
                put("p_group_id", groupId)
                put("p_settlement_id", settlementId)
                put("p_body", json.encodeToJsonElement(SettlementInputDto.serializer(), input))
            },
            SettlementDto.serializer(),
            idempotencyKey,
        )
    }

    suspend fun confirmSettlement(groupId: String, settlementId: String, idempotencyKey: String): ApiResult<SettlementDto> {
        if (!usesSupabase) {
            return authed("POST", "/v1/groups/$groupId/settlements/$settlementId/confirm", JsonObject(emptyMap()), SettlementDto.serializer(), idempotencyKey)
        }
        return rpc("confirm_settlement", buildJsonObject { put("p_group_id", groupId); put("p_settlement_id", settlementId) }, SettlementDto.serializer(), idempotencyKey)
    }

    suspend fun deleteSettlement(groupId: String, settlementId: String, idempotencyKey: String): ApiResult<VersionResponse> {
        if (!usesSupabase) {
            return authed("DELETE", "/v1/groups/$groupId/settlements/$settlementId", null, VersionResponse.serializer(), idempotencyKey)
        }
        return rpc("delete_settlement", buildJsonObject { put("p_group_id", groupId); put("p_settlement_id", settlementId) }, VersionResponse.serializer(), idempotencyKey)
    }

    /**
     * Sends an outbox entry as it was stored: [method] to [path] with [bodyJson] and [idempotencyKey].
     */
    suspend fun send(method: String, path: String, bodyJson: String?, idempotencyKey: String): ApiResult<JsonElement> {
        if (!usesSupabase) {
            return authed(method, path, bodyJson?.let(json::parseToJsonElement), JsonElement.serializer(), idempotencyKey)
        }
        return sendSupabase(method, path, bodyJson, idempotencyKey)
    }

    /** The group's current version, or null when this client cannot ask (unit tests on `/v1`). */
    suspend fun groupVersion(groupId: String): Long? {
        if (!usesSupabase) return null
        return when (val answer = rpc("group_version", buildJsonObject { put("p_group_id", groupId) }, JsonElement.serializer())) {
            is ApiResult.Ok -> answer.value.jsonPrimitive.longOrNull
                ?: answer.value.jsonPrimitive.contentOrNull?.toLongOrNull()
            is ApiResult.Error -> null
        }
    }

    suspend fun changes(groupId: String, since: Long): ApiResult<ChangesPage> {
        if (!usesSupabase) return authed("GET", "/v1/groups/$groupId/changes?since=$since", null, ChangesPage.serializer())
        return rpc("pull_changes", buildJsonObject { put("p_group_id", groupId); put("p_since", since) }, ChangesPage.serializer())
    }

    suspend fun balances(groupId: String): ApiResult<BalancesResponse> {
        if (!usesSupabase) return authed("GET", "/v1/groups/$groupId/balances", null, BalancesResponse.serializer())
        return rpc("group_balances", buildJsonObject { put("p_group_id", groupId) }, BalancesResponse.serializer())
    }

    suspend fun putLink(groupId: String, memberId: String, linkId: String, token: String): ApiResult<LinkResponse> {
        if (!usesSupabase) {
            return authed("PUT", "/v1/groups/$groupId/members/$memberId/links/$linkId", json.encodeToJsonElement(LinkRequest.serializer(), LinkRequest(token)), LinkResponse.serializer())
        }
        return rpc(
            "put_link",
            buildJsonObject {
                put("p_group_id", groupId)
                put("p_member_id", memberId)
                put("p_link_id", linkId)
                put("p_token", token)
                put("p_link_host", linkHost)
            },
            LinkResponse.serializer(),
        )
    }

    suspend fun deleteLink(groupId: String, linkId: String, idempotencyKey: String): ApiResult<Unit> {
        if (!usesSupabase) return authed("DELETE", "/v1/groups/$groupId/links/$linkId", null, null, idempotencyKey)
        return rpc("revoke_link", buildJsonObject { put("p_group_id", groupId); put("p_link_id", linkId) }, null, idempotencyKey)
    }

    suspend fun deleteMemberLinks(groupId: String, memberId: String, idempotencyKey: String): ApiResult<Unit> {
        if (!usesSupabase) return authed("DELETE", "/v1/groups/$groupId/members/$memberId/links", null, null, idempotencyKey)
        return rpc("revoke_member_links", buildJsonObject { put("p_group_id", groupId); put("p_member_id", memberId) }, null, idempotencyKey)
    }

    suspend fun invite(token: String): ApiResult<InvitePreviewDto> {
        if (!usesSupabase) return authed("GET", "/v1/invites/$token", null, InvitePreviewDto.serializer())
        return rpc("invite_preview", buildJsonObject { put("p_token", token) }, InvitePreviewDto.serializer())
    }

    suspend fun acceptInvite(token: String, idempotencyKey: String): ApiResult<AcceptInviteResponse> {
        if (!usesSupabase) return authed("POST", "/v1/invites/$token/accept", JsonObject(emptyMap()), AcceptInviteResponse.serializer(), idempotencyKey)
        return rpc("accept_invite", buildJsonObject { put("p_token", token) }, AcceptInviteResponse.serializer(), idempotencyKey)
    }

    suspend fun remind(groupId: String, memberIds: List<String>, idempotencyKey: String): ApiResult<RemindResponse> {
        if (!usesSupabase) {
            return authed("POST", "/v1/groups/$groupId/reminders", json.encodeToJsonElement(RemindRequest.serializer(), RemindRequest(memberIds)), RemindResponse.serializer(), idempotencyKey)
        }
        return rpc(
            "remind_members",
            buildJsonObject {
                put("p_group_id", groupId)
                put("p_member_ids", json.encodeToJsonElement(kotlinx.serialization.builtins.ListSerializer(kotlinx.serialization.serializer<String>()), memberIds))
            },
            RemindResponse.serializer(),
            idempotencyKey,
        )
    }

    fun openLive(groupId: String, listener: WebSocketListener): WebSocket {
        val url = base.newBuilder().addPathSegments("v1/groups/$groupId/live").build()
        return sockets.newWebSocket(Request.Builder().url(url).build(), listener)
    }

    suspend fun health(): ApiResult<JsonElement> {
        if (!usesSupabase) return call(plain, "GET", "/v1/health", null, JsonElement.serializer())
        return call(plain, "GET", "/auth/v1/health", null, JsonElement.serializer())
    }

    /** SHA-256 hex of [raw], the nonce Google's ID token must carry. */
    fun hashedNonce(raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    // ---- Plumbing ----

    private suspend fun sendSupabase(
        method: String,
        path: String,
        bodyJson: String?,
        idempotencyKey: String,
    ): ApiResult<JsonElement> {
        val body = bodyJson?.let { json.parseToJsonElement(it) }?.let { it as? JsonObject } ?: JsonObject(emptyMap())
        val parts = path.trim('/').split('/')
        // /v1/groups
        if (method == "POST" && path == "/v1/groups") {
            return rpc("create_group", buildJsonObject { put("p_body", body) }, JsonElement.serializer(), idempotencyKey)
        }
        if (parts.size >= 3 && parts[0] == "v1" && parts[1] == "groups") {
            val gid = parts[2]
            when {
                method == "PATCH" && parts.size == 3 ->
                    return rpc("rename_group", buildJsonObject { put("p_group_id", gid); put("p_name", body["name"] ?: JsonNull) }, JsonElement.serializer(), idempotencyKey)
                method == "DELETE" && parts.size == 3 ->
                    return rpc("delete_group", buildJsonObject { put("p_group_id", gid) }, JsonElement.serializer(), idempotencyKey)
                method == "POST" && parts.size == 4 && parts[3] == "members" ->
                    return rpc("add_member", buildJsonObject { put("p_group_id", gid); put("p_body", body) }, JsonElement.serializer(), idempotencyKey)
                method == "PATCH" && parts.size == 5 && parts[3] == "members" ->
                    return rpc("edit_member", buildJsonObject { put("p_group_id", gid); put("p_member_id", parts[4]); put("p_body", body) }, JsonElement.serializer(), idempotencyKey)
                method == "PUT" && parts.size == 5 && parts[3] == "expenses" ->
                    return rpc("put_expense", buildJsonObject { put("p_group_id", gid); put("p_expense_id", parts[4]); put("p_body", body) }, JsonElement.serializer(), idempotencyKey)
                method == "DELETE" && parts.size == 5 && parts[3] == "expenses" ->
                    return rpc("delete_expense", buildJsonObject { put("p_group_id", gid); put("p_expense_id", parts[4]) }, JsonElement.serializer(), idempotencyKey)
                method == "PUT" && parts.size == 5 && parts[3] == "settlements" ->
                    return rpc("put_settlement", buildJsonObject { put("p_group_id", gid); put("p_settlement_id", parts[4]); put("p_body", body) }, JsonElement.serializer(), idempotencyKey)
                method == "POST" && parts.size == 6 && parts[3] == "settlements" && parts[5] == "confirm" ->
                    return rpc("confirm_settlement", buildJsonObject { put("p_group_id", gid); put("p_settlement_id", parts[4]) }, JsonElement.serializer(), idempotencyKey)
                method == "DELETE" && parts.size == 5 && parts[3] == "settlements" ->
                    return rpc("delete_settlement", buildJsonObject { put("p_group_id", gid); put("p_settlement_id", parts[4]) }, JsonElement.serializer(), idempotencyKey)
                method == "POST" && parts.size == 4 && parts[3] == "import" ->
                    return rpc("import_items", buildJsonObject { put("p_group_id", gid); put("p_items", body["items"] ?: body) }, JsonElement.serializer(), idempotencyKey)
            }
        }
        return ApiResult.Error(ApiError(400, ApiError.INTERNAL, fromServer = false))
    }

    private suspend fun authSession(method: String, path: String, body: JsonObject): ApiResult<AuthResponse> {
        val raw = rawCall(plain, method, path, body, authed = false)
        if (raw.status !in 200..299) return ApiResult.Error(parseError(raw))
        val obj = runCatching { json.parseToJsonElement(raw.body.orEmpty()).jsonObject }.getOrNull()
            ?: return ApiResult.Error(ApiError(raw.status, ApiError.INTERNAL, fromServer = false))
        val access = obj["access_token"]?.jsonPrimitive?.contentOrNull
        val refresh = obj["refresh_token"]?.jsonPrimitive?.contentOrNull
        if (access.isNullOrBlank() || refresh.isNullOrBlank()) {
            // Email confirmation is required: the account exists but there is no session yet.
            return ApiResult.Error(ApiError(raw.status, "confirm_email", fromServer = true))
        }
        val expiresIn = obj["expires_in"]?.jsonPrimitive?.longOrNull ?: 3600L
        val now = System.currentTimeMillis()
        val userId = obj["user"]?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull.orEmpty()
        val email = obj["user"]?.jsonObject?.get("email")?.jsonPrimitive?.contentOrNull
        val metaName = obj["user"]?.jsonObject?.get("user_metadata")?.jsonObject?.get("full_name")?.jsonPrimitive?.contentOrNull
            ?: obj["user"]?.jsonObject?.get("user_metadata")?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull
        val created = obj["user"]?.jsonObject?.get("created_at")?.jsonPrimitive?.contentOrNull
        val lastSignIn = obj["user"]?.jsonObject?.get("last_sign_in_at")?.jsonPrimitive?.contentOrNull
        val isNew = isNewAccount(created, lastSignIn)
        val name = metaName ?: email?.substringBefore('@').orEmpty()
        return ApiResult.Ok(
            AuthResponse(
                user = UserDto(userId, name, null, null),
                isNew = isNew || name.isBlank(),
                accessToken = access,
                accessExpiresAt = now + expiresIn * 1000,
                refreshToken = refresh,
                refreshExpiresAt = now + 60L * 24 * 60 * 60 * 1000,
            ),
            raw.status,
        )
    }

    private suspend fun <T> rpc(
        name: String,
        body: JsonObject,
        answer: DeserializationStrategy<T>?,
        idempotencyKey: String? = null,
    ): ApiResult<T> {
        if (idempotencyKey != null) {
            return authed(
                "POST",
                "/rest/v1/rpc/run_idempotent",
                buildJsonObject {
                    put("p_key", idempotencyKey)
                    put("p_rpc", name)
                    put("p_args", body)
                },
                answer,
            )
        }
        return authed("POST", "/rest/v1/rpc/$name", body, answer)
    }

    /** GoTrue can stamp `created_at` and `last_sign_in_at` a few milliseconds apart on a first Google sign-in. */
    private fun isNewAccount(created: String?, lastSignIn: String?): Boolean {
        if (created.isNullOrBlank() || lastSignIn.isNullOrBlank()) return false
        if (created == lastSignIn) return true
        val createdAt = runCatching { Instant.parse(created) }.getOrNull() ?: return false
        val signedInAt = runCatching { Instant.parse(lastSignIn) }.getOrNull() ?: return false
        return abs(createdAt.toEpochMilli() - signedInAt.toEpochMilli()) <= 5_000
    }

    private suspend fun <T> authed(
        method: String,
        path: String,
        body: JsonElement?,
        answer: DeserializationStrategy<T>?,
        idempotencyKey: String? = null,
    ): ApiResult<T> {
        when (val token = sessionProvider.token()) {
            is TokenResult.Valid -> Unit
            TokenResult.SignedOut -> return ApiResult.Error(ApiError.signedOut)
            is TokenResult.Unavailable -> return ApiResult.Error(token.error)
        }
        return call(signedIn, method, path, body, answer, idempotencyKey)
    }

    private suspend fun <T> call(
        client: OkHttpClient,
        method: String,
        path: String,
        body: JsonElement?,
        answer: DeserializationStrategy<T>?,
        idempotencyKey: String? = null,
    ): ApiResult<T> {
        val raw = rawCall(client, method, path, body, authed = client === signedIn, idempotencyKey)
        return parse(raw, answer)
    }

    private suspend fun rawCall(
        client: OkHttpClient,
        method: String,
        path: String,
        body: JsonElement?,
        authed: Boolean,
        idempotencyKey: String? = null,
    ): RawResponse {
        val url = (base.toString().trimEnd('/') + path).toHttpUrl()
        val requestBody = body?.let { json.encodeToString(JsonElement.serializer(), it).toRequestBody(JSON_TYPE) }
            ?: if (method == "POST" || method == "PUT" || method == "PATCH") ByteArray(0).toRequestBody(JSON_TYPE) else null
        val request = Request.Builder()
            .url(url)
            .method(method, requestBody)
            .header("Accept", "application/json")
            .apply {
                if (idempotencyKey != null) header("Idempotency-Key", idempotencyKey)
                if (usesSupabase) {
                    header("apikey", publishableKey)
                    header("Prefer", "return=representation")
                    if (!authed) header("Authorization", "Bearer $publishableKey")
                }
            }
            .build()
        return try {
            client.newCall(request).await()
        } catch (_: IOException) {
            RawResponse(0, null, false, null)
        }
    }

    private fun <T> parse(raw: RawResponse, answer: DeserializationStrategy<T>?): ApiResult<T> {
        if (raw.status == 0) return ApiResult.Error(ApiError.offline)
        if (raw.status in 200..299) {
            @Suppress("UNCHECKED_CAST")
            val value: T = when {
                answer == null -> Unit as T
                else -> runCatching { json.decodeFromString(answer, raw.body?.takeIf { it.isNotBlank() } ?: "null") }.getOrElse {
                    return ApiResult.Error(ApiError(raw.status, ApiError.INTERNAL, fromServer = false))
                }
            }
            return ApiResult.Ok(value, raw.status, raw.replay)
        }
        return ApiResult.Error(parseError(raw))
    }

    private fun parseError(raw: RawResponse): ApiError {
        val body = raw.body.orEmpty()
        val worker = runCatching { json.decodeFromString(ErrorBody.serializer(), body).error }.getOrNull()
        if (worker != null) {
            return ApiError(raw.status, worker.code, worker.field, fromServer = raw.status < 500, retryAfterSeconds = raw.retryAfter, reason = worker.reason)
        }
        val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
        val gotrueError = obj?.get("error")?.jsonPrimitive?.contentOrNull
        val errorCode = obj?.get("error_code")?.jsonPrimitive?.contentOrNull
        val message = obj?.get("message")?.jsonPrimitive?.contentOrNull
            ?: obj?.get("error_description")?.jsonPrimitive?.contentOrNull
            ?: obj?.get("msg")?.jsonPrimitive?.contentOrNull
            ?: gotrueError
        val code = when {
            gotrueError == "invalid_grant" || errorCode == "invalid_grant" -> "invalid_grant"
            raw.status == 401 -> "unauthorized"
            message != null && message.matches(CODE) -> message
            errorCode != null -> errorCode
            gotrueError != null && gotrueError.matches(CODE) -> gotrueError
            else -> ApiError.INTERNAL
        }
        val status = when (code) {
            "not_member" -> 403
            "group_deleted" -> 410
            "already_in_family", "already_member", "exists_different", "limit_reached", "idempotency_key_reused" -> 409
            "unauthorized", "refresh_invalid", "invalid_grant" -> 401
            "link_not_found", "not_found" -> 404
            else -> raw.status
        }
        return ApiError(status, code, fromServer = message != null, retryAfterSeconds = raw.retryAfter)
    }

    private class RawResponse(val status: Int, val body: String?, val replay: Boolean, val retryAfter: Long?)

    private suspend fun Call.await(): RawResponse = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWith(Result.failure(e))
                }

                override fun onResponse(call: Call, response: Response) {
                    val raw = try {
                        response.use {
                            RawResponse(
                                status = it.code,
                                body = it.body.string().takeIf { text -> text.length <= MAX_BODY_CHARS },
                                replay = it.header("Idempotent-Replay") == "true",
                                retryAfter = it.header("Retry-After")?.toLongOrNull(),
                            )
                        }
                    } catch (e: IOException) {
                        if (continuation.isActive) continuation.resumeWith(Result.failure(e))
                        return
                    }
                    continuation.resume(raw)
                }
            },
        )
    }

    private companion object {
        val JSON_TYPE = "application/json; charset=utf-8".toMediaType()
        const val PING_SECONDS = 30L
        const val MAX_BODY_CHARS = 4_000_000
        val CODE = Regex("^[a-z][a-z0-9_]{1,40}$")
    }
}

/** A field of a PATCH: left as it is, or set to a value. */
sealed interface Patch<out T>

/** The field is not sent, so the server leaves it unchanged. */
data object Unchanged : Patch<Nothing>

/** The field is sent with [value] (null clears it). */
data class SetTo<out T>(val value: T) : Patch<T>
