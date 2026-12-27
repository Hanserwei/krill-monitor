package com.hanserwei.krill_monitor.core.network

import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.core.security.MAX_TOKEN_SIZE
import com.hanserwei.krill_monitor.core.security.Session
import com.hanserwei.krill_monitor.core.security.SessionState
import com.hanserwei.krill_monitor.core.security.SessionStore
import io.ktor.client.HttpClient
import io.ktor.http.HttpMethod
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

private const val TICKET_LIMIT = 8 * 1024 * 1024

internal fun validToken(token: String) =
    token.length in 1..MAX_TOKEN_SIZE && token.all { it.code in 33..126 }

internal class AccountClient(
    private val http: HttpClient,
    private val sessions: SessionStore,
    private val bound: Session? = null,
) {
    /** An old form or a queued query must never be submitted as a later login. */
    fun forCurrentSession() = AccountClient(http, sessions, sessions.current)
    val boundSession get() = requireNotNull(bound)
    val isCurrent get() = sessions.current === bound && bound.user != null

    suspend fun checkIdentity(): KrillResult<Unit> = get("/api/auth/me") { data ->
        require(data is JsonObject && data["tos_accepted"] != JsonPrimitive(false))
        require((data["id"] as? JsonPrimitive)?.longOrNull == requireNotNull(bound?.user).userId)
    }

    suspend fun restore(): KrillResult<Unit> {
        val expected = sessions.current
        val stored = sessions.remembered()
        if (stored is KrillResult.Failure) {
            sessions.clear()
            return stored
        }
        val token = (stored as KrillResult.Success).value ?: return KrillResult.Success(Unit)
        return verifyAndSignIn(expected, token, remember = true)
    }

    suspend fun verifyAndSignIn(expected: Session, token: String, remember: Boolean): KrillResult<Unit> {
        if (!validToken(token)) return KrillResult.Failure(KrillError.InvalidResponse)
        val me = http.requestJson(
            path = "/api/auth/me",
            token = token,
            onUnauthorized = { sessions.clear(expected) },
        ) { data ->
            require(data is JsonObject && data["tos_accepted"] != JsonPrimitive(false))
            val id = requireNotNull((data["id"] as? JsonPrimitive)?.longOrNull)
            SessionState.SignedIn(id, data.text("name") ?: data.text("email") ?: "#$id")
        }
        return when (me) {
            is KrillResult.Failure -> me
            is KrillResult.Success -> sessions.establish(expected, token, me.value, remember)
        }
    }

    suspend fun <T> get(path: String, deviceId: String? = null, decode: (JsonElement) -> T) =
        authenticated(path, HttpMethod.Get, null, deviceId, decode = decode)

    /** Creation and rotation always send a body, including a zero-length body for rotation. */
    suspend fun <T> postOnce(
        path: String,
        body: JsonObject? = null,
        deviceId: String? = null,
        decode: (JsonElement) -> T,
    ) = authenticated(path, HttpMethod.Post, body, deviceId, decode = decode)

    suspend fun put(path: String, body: JsonObject) =
        authenticated(path, HttpMethod.Put, body, null) { Unit }

    suspend fun updateFamilyLimits(familyId: Long, userId: Long, body: JsonObject) =
        authenticated("/api/enterprise/members/$userId", HttpMethod.Put, body, null, familyId) { Unit }

    suspend fun delete(path: String) =
        authenticated(path, HttpMethod.Delete, null, null) { Unit }

    private suspend fun <T> authenticated(
        path: String,
        method: HttpMethod,
        body: JsonObject?,
        deviceId: String?,
        enterpriseId: Long? = null,
        decode: (JsonElement) -> T,
    ): KrillResult<T> {
        val session = sessions.current
        if (bound != null && session !== bound) return KrillResult.Failure(KrillError.Unauthorized)
        val token = session.token ?: return KrillResult.Failure(KrillError.Unauthorized)
        val result = http.requestJson(
            path, token = token, method = method, body = body, deviceId = deviceId,
            // Ticket threads include inline base64 images.
            limit = if (path.startsWith("/api/tickets/") || path == "/api/tickets") TICKET_LIMIT else ACCOUNT_LIMIT,
            enterpriseId = enterpriseId, onUnauthorized = { sessions.clear(session) }, decode = decode,
        )
        return if (sessions.current === session) result else KrillResult.Failure(KrillError.Unauthorized)
    }
}
