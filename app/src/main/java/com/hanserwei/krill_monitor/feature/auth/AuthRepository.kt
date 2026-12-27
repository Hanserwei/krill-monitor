package com.hanserwei.krill_monitor.feature.auth

import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.core.network.AccountClient
import com.hanserwei.krill_monitor.core.network.requestJson
import com.hanserwei.krill_monitor.core.network.text
import com.hanserwei.krill_monitor.core.network.validToken
import com.hanserwei.krill_monitor.core.security.Session
import com.hanserwei.krill_monitor.core.security.SessionStore
import io.ktor.client.HttpClient
import io.ktor.http.HttpMethod
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

internal enum class LoginMethod { Email, Password }

internal sealed interface LoginStep {
    data object SignedIn : LoginStep
    class Totp(internal val pending: String, internal val session: Session) : LoginStep
}

internal sealed interface SendStatus {
    data object Ready : SendStatus
    data object UnknownInterval : SendStatus
    data class Waiting(val remaining: Duration) : SendStatus
}

internal fun validEmail(value: String): Boolean {
    val email = value.trim()
    return email.length in 3..254 && email.count { it == '@' } == 1 &&
        !email.startsWith('@') && !email.endsWith('@') && email.none { it.isWhitespace() || it.isISOControl() }
}

internal fun validCode(value: String) =
    value.trim().let { code -> code.length in 1..6 && code.none { it.isWhitespace() || it.isISOControl() } }

internal fun validTotp(value: String) = value.length == 6 && value.all { it in '0'..'9' }

private const val PASSWORD = "/api/auth/login"
private const val SEND = "$PASSWORD/send-code"
private const val VERIFY = "$PASSWORD/verify"
private const val TOTP = "$PASSWORD/totp"

/** Application-session lifetime: navigation, recomposition and editing the address never reset a limit. */
internal class AuthRepository(
    private val http: HttpClient,
    private val sessions: SessionStore,
    private val account: AccountClient,
    private val clock: TimeSource = TimeSource.Monotonic,
) {
    private val sendLock = Mutex()
    private val unknown = mutableSetOf<String>()
    private var resendAt: TimeMark? = null
    private val limits = mutableMapOf<String, Pair<TimeMark, KrillError.RateLimited>>()

    init {
        sessions.onReset {
            synchronized(this) {
                unknown.clear()
                resendAt = null
                limits.clear()
            }
        }
    }

    @Synchronized
    fun sendStatus(email: String): SendStatus {
        if (email.trim().lowercase() in unknown) return SendStatus.UnknownInterval
        val remaining = resendAt?.let { -it.elapsedNow() }
        return if (remaining != null && remaining.isPositive()) SendStatus.Waiting(remaining) else SendStatus.Ready
    }

    suspend fun sendCode(email: String): KrillResult<Unit> {
        if (!validEmail(email)) return KrillResult.Failure(KrillError.InvalidInput)
        if (!sendLock.tryLock()) return KrillResult.Failure(KrillError.SendingCode)
        val session = sessions.current
        try {
            if (sendStatus(email) != SendStatus.Ready) return KrillResult.Failure(KrillError.CodeAlreadyRequested)
            limit(SEND)?.let { return it }
            val settings = http.requestJson("/api/public/auth-settings") { data ->
                // Only a literal JSON false permits sending. Missing, null and "false" fail closed.
                data is JsonObject && data["turnstile_enforced"] == JsonPrimitive(false)
            }
            if (settings !is KrillResult.Success || !settings.value) {
                return KrillResult.Failure(KrillError.WebsiteRequired)
            }
            if (session !== sessions.current) return KrillResult.Failure(KrillError.Unauthorized)
            val result = post(SEND, session, buildJsonObject { put("email", email.trim()) }) { data ->
                val value = (data as? JsonObject)?.get("resend_after_seconds") as? JsonPrimitive
                value?.longOrNull?.takeIf { it >= 0 }?.seconds?.takeIf { it.isFinite() }
            }
            if (result is KrillResult.Failure) return result
            val interval = (result as KrillResult.Success).value
            synchronized(this) {
                if (session === sessions.current) {
                    if (interval == null) unknown.add(email.trim().lowercase())
                    else resendAt = clock.markNow() + interval
                }
            }
            return KrillResult.Success(Unit)
        } finally {
            sendLock.unlock()
        }
    }

    suspend fun login(
        method: LoginMethod,
        email: String,
        secret: String,
        remember: Boolean,
    ): KrillResult<LoginStep> {
        if (!validEmail(email) || secret.isEmpty() || method == LoginMethod.Email && !validCode(secret)) {
            return KrillResult.Failure(KrillError.InvalidInput)
        }
        val password = method == LoginMethod.Password
        val body = buildJsonObject {
            put("email", email.trim())
            if (password) put("password", secret) else put("verification_code", secret.trim())
        }
        return exchange(if (password) PASSWORD else VERIFY, sessions.current, body, remember)
    }

    suspend fun verifyTotp(challenge: LoginStep.Totp, code: String, remember: Boolean): KrillResult<LoginStep> {
        if (!validTotp(code) || challenge.session !== sessions.current) {
            return KrillResult.Failure(KrillError.InvalidInput)
        }
        return exchange(TOTP, challenge.session, buildJsonObject {
            put("pending_token", challenge.pending)
            put("totp_code", code)
        }, remember)
    }

    private class Credential(val value: String, val requiresTotp: Boolean)

    private suspend fun exchange(
        path: String,
        session: Session,
        body: JsonObject,
        remember: Boolean,
    ): KrillResult<LoginStep> {
        val result = post(path, session, body) { data ->
            require(data is JsonObject)
            val requiresTotp = data["requires_totp"] == JsonPrimitive(true)
            require(data["requires_totp"] == null || requiresTotp || data["requires_totp"] == JsonPrimitive(false))
            require(!requiresTotp || path != TOTP)
            val field = if (requiresTotp) "pending_token" else "token"
            Credential(requireNotNull(data.text(field)?.takeIf(::validToken)), requiresTotp)
        }
        if (result is KrillResult.Failure) return result
        val credential = (result as KrillResult.Success).value
        if (session !== sessions.current) return KrillResult.Failure(KrillError.Unauthorized)
        if (credential.requiresTotp) return KrillResult.Success(LoginStep.Totp(credential.value, session))
        return when (val verified = account.verifyAndSignIn(session, credential.value, remember)) {
            is KrillResult.Failure -> verified
            is KrillResult.Success -> KrillResult.Success(LoginStep.SignedIn)
        }
    }

    @Synchronized
    private fun limit(path: String): KrillResult.Failure? {
        val (until, error) = limits[path] ?: return null
        val remaining = -until.elapsedNow()
        if (!remaining.isPositive()) return null
        return KrillResult.Failure(error.copy(retryAfter = error.retryAfter?.let { remaining }))
    }

    private suspend fun <T> post(
        path: String,
        session: Session,
        body: JsonObject,
        decode: (JsonElement) -> T,
    ): KrillResult<T> {
        limit(path)?.let { return it }
        // Unauthenticated challenges carry no JWT: a rejected password/code is a form error.
        val result = http.requestJson(
            path, method = HttpMethod.Post, body = body,
            onUnauthorized = { if (session.token != null) sessions.clear(session) },
            decode = decode,
        )
        if (result is KrillResult.Failure && result.error is KrillError.RateLimited) {
            synchronized(this) {
                if (session === sessions.current) limits[path] = clock.markNow() + result.error.cooldown to result.error
            }
        }
        return result
    }
}
