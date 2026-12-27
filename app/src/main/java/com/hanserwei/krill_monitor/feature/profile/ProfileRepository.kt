package com.hanserwei.krill_monitor.feature.profile

import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.core.network.AccountClient
import com.hanserwei.krill_monitor.core.network.RequestCache
import com.hanserwei.krill_monitor.core.network.asObject
import com.hanserwei.krill_monitor.core.network.decimal
import com.hanserwei.krill_monitor.core.network.flag
import com.hanserwei.krill_monitor.core.network.id
import com.hanserwei.krill_monitor.core.network.number
import com.hanserwei.krill_monitor.core.network.requestJson
import com.hanserwei.krill_monitor.core.network.text
import com.hanserwei.krill_monitor.feature.auth.validEmail
import com.hanserwei.krill_monitor.feature.auth.validTotp
import io.ktor.client.HttpClient
import java.math.BigDecimal
import java.net.URI
import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal class AccountInfo(val email: String?, val linuxEmail: String?, val totp: Boolean?, val name: String? = null) {
    val relay get() = email?.endsWith("@privaterelay.linux.do", ignoreCase = true) == true
}

internal enum class AlertMethod(val wire: Int) {
    Off(0), Email(1), Lark(2), WeCom(3), DingTalk(4)
}

internal class BalanceAlert(
    val method: AlertMethod,
    val amount: String,
    val destination: String,
    val paused: Boolean = false,
    val failures: Long? = null,
) {
    fun body() = buildJsonObject {
        put("method", method.wire)
        put("amount", if (method == AlertMethod.Off) "0" else amount.trim())
        put("url", destination.trim().takeIf { method != AlertMethod.Off && it.isNotEmpty() })
    }

    fun valid(): Boolean {
        if (method == AlertMethod.Off) return true
        if (amount.money() == null) return false
        val url = destination.trim()
        if (method == AlertMethod.Email) return url.isEmpty() || validEmail(url) && '.' in url.substringAfter('@')
        return runCatching {
            val uri = URI(url)
            uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.rawUserInfo == null
        }.getOrDefault(false)
    }
}

private val moneyPattern = Regex("""(?:[0-9]+(?:\.[0-9]+)?|\.[0-9]+)""")
internal fun String.money(): BigDecimal? = trim().takeIf { it.length <= 64 && moneyPattern.matches(it) }
    ?.toBigDecimalOrNull()?.takeIf { it.scale() <= 32 }

internal val invalid = KrillResult.Failure(KrillError.InvalidInput)
internal val website = KrillResult.Failure(KrillError.WebsiteRequired)
internal class Verification(val required: Boolean, val browser: Boolean)
internal class TotpSetup(val secret: String)

private const val EMAIL = "/api/auth/change-email"
private const val PASSWORD = "/api/auth/change-password"
private const val ALERT = "/api/balance-alert"

/** One instance per verified session. No form values or responses with secrets are cached. */
internal class ProfileRepository(
    private val account: AccountClient,
    private val anonymous: HttpClient,
    private val clock: TimeSource = TimeSource.Monotonic,
    now: () -> Instant = Instant::now,
) {
    val tickets = TicketRepository(account, clock, now)
    val shop = ShopRepository(account, clock)
    val benefits = BenefitsRepository(account, clock)
    val tutorial = TutorialRepository(account, clock)
    private val me = RequestCache<AccountInfo>(Duration.ZERO, clock)
    private val alert = RequestCache<BalanceAlert>(Duration.ZERO, clock)
    private val setup = RequestCache<TotpSetup>(Duration.ZERO, clock)
    private val policy = RequestCache<Verification>(60.seconds, clock)
    private val updates = listOf(EMAIL, PASSWORD, ALERT, "/api/auth/totp/enable")
        .associateWith { RequestCache<Unit>(Duration.ZERO, clock) }
    private val sendLimits = listOf(EMAIL, PASSWORD).associateWith { RequestCache<Unit>(Duration.ZERO, clock) }
    private val nextSend = mutableMapOf<String, kotlin.time.TimeMark>()
    private val sending = Mutex()

    suspend fun info() = me.get {
        account.get("/api/auth/me") {
            with(it.asObject()) {
                require(id() == account.boundSession.user?.userId && flag("tos_accepted") != false)
                AccountInfo(text("email"), text("linux_do_email"), flag("totp_enabled"), text("name"))
            }
        }
    }

    suspend fun verification() = policy.get {
        anonymous.requestJson("/api/public/auth-settings") {
            val data = it.asObject()
            Verification(
                required = requireNotNull(data.flag("email_verification_required")),
                browser = data["turnstile_enforced"] != JsonPrimitive(false) ||
                    data["turnstile_site_key"] !in listOf(null, JsonNull, JsonPrimitive("")),
            )
        }
    }

    // A null address selects password change, whose code is sent to the existing email.
    suspend fun sendCode(address: String?): KrillResult<Unit> {
        if (address != null && !validEmail(address)) return invalid
        if (!sending.tryLock()) return KrillResult.Failure(KrillError.SendingCode)
        try {
            val path = if (address == null) PASSWORD else EMAIL
            val settings = (verification() as? KrillResult.Success)?.value ?: return website
            if (settings.browser || !settings.required) return website
            if (nextSend[path]?.hasNotPassedNow() == true) return KrillResult.Failure(KrillError.CodeAlreadyRequested)
            return sendLimits.getValue(path).get {
                val body = buildJsonObject { if (address != null) put("email", address.trim()) }
                account.postOnce("$path/send-code", body) {
                    val seconds = it.asObject().id("resend_after_seconds") ?: 60L
                    nextSend[path] = clock.markNow() + seconds.seconds
                }
            }
        } finally {
            sending.unlock()
        }
    }

    suspend fun changeEmail(current: AccountInfo, address: String, code: String): KrillResult<Unit> {
        if (!validEmail(address) || address.trim().equals(current.email, true)) return invalid
        val settings = (verification() as? KrillResult.Success)?.value ?: return website
        if (settings.required && !validTotp(code)) return invalid
        return updates.getValue(EMAIL).get {
            account.postOnce(EMAIL, buildJsonObject {
                put("email", address.trim())
                put("verification_code", if (settings.required) code else "")
            }) { }
        }
    }

    suspend fun changePassword(
        current: AccountInfo, byEmail: Boolean, proof: String, password: String,
    ): KrillResult<Unit> {
        if (current.relay || password.length < 6 || proof.isBlank() || byEmail && !validTotp(proof)) return invalid
        if (byEmail && (verification() as? KrillResult.Success)?.value?.required != true) return website
        return updates.getValue(PASSWORD).get {
            account.postOnce(PASSWORD, buildJsonObject {
                put(if (byEmail) "verification_code" else "old_password", proof)
                put("new_password", password)
            }) { }
        }
    }

    suspend fun startTotp() = setup.get {
        account.postOnce("/api/auth/totp/setup") { TotpSetup(requireNotNull(it.asObject().text("secret"))) }
    }

    suspend fun enableTotp(code: String): KrillResult<Unit> {
        if (!validTotp(code)) return invalid
        return updates.getValue("/api/auth/totp/enable").get {
            account.postOnce("/api/auth/totp/enable", buildJsonObject { put("totp_code", code) }) { }
        }
    }

    suspend fun balanceAlert() = alert.get {
        account.get(ALERT) {
            with(it.asObject()) {
                val method = AlertMethod.entries.singleOrNull { m -> m.wire.toLong() == number("method") }
                BalanceAlert(
                    requireNotNull(method), decimal("amount")?.stripTrailingZeros()?.toPlainString().orEmpty(),
                    text("url").orEmpty(), flag("webhook_paused") == true, number("webhook_fail_count"),
                )
            }
        }
    }

    suspend fun saveAlert(value: BalanceAlert): KrillResult<Unit> {
        if (!value.valid()) return invalid
        return updates.getValue(ALERT).get { account.put(ALERT, value.body()) }
    }
}
