package com.hanserwei.krill_monitor.feature.overview

import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.core.network.AccountClient
import com.hanserwei.krill_monitor.core.network.RequestCache
import com.hanserwei.krill_monitor.core.network.asObject
import com.hanserwei.krill_monitor.core.network.decimal
import com.hanserwei.krill_monitor.core.network.requestJson
import com.hanserwei.krill_monitor.core.network.text
import io.ktor.client.HttpClient
import java.math.BigDecimal
import kotlin.time.Duration
import kotlin.time.TimeSource
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private const val RESETS = "/api/reset-cards"
private const val VOUCHERS = "/api/gift-trial/vouchers"
private val invalid = KrillResult.Failure(KrillError.InvalidInput)

/** Writes have no success TTL. A 429 still blocks the corresponding operation across sheet changes. */
internal class AssetRepository(
    private val account: AccountClient,
    private val anonymous: HttpClient,
    private val deviceId: suspend () -> String?,
    clock: TimeSource,
) {
    private val redemption = RequestCache<Redemption>(Duration.ZERO, clock)
    private val preview = RequestCache<ResetPreview>(Duration.ZERO, clock)
    private val application = RequestCache<BigDecimal?>(Duration.ZERO, clock)
    private val verification = RequestCache<Boolean>(Duration.ZERO, clock)
    private val assignment = RequestCache<Voucher>(Duration.ZERO, clock)
    private val withdrawal = RequestCache<Voucher>(Duration.ZERO, clock)

    suspend fun redeem(code: String): KrillResult<Redemption> {
        val value = code.trim()
        if (value.isEmpty() || value.any(Char::isISOControl)) return invalid
        return redemption.get {
            account.postOnce("/api/redeem", buildJsonObject { put("code", value) }) {
                when (it.asObject().text("code_type")) {
                    "plan" -> Redemption.Plan
                    null -> Redemption.Other
                    else -> Redemption.Credit
                }
            }
        }
    }

    suspend fun cards() = account.get(RESETS, decode = ::resetCards)

    suspend fun preview(card: ResetCard, target: Long): KrillResult<ResetPreview> {
        val id = card.id ?: return invalid
        if (card.status != CardStatus.Unused || card.targets.none { it.id == target }) return invalid
        return preview.get {
            account.get("$RESETS/$id/preview?subscription_id=$target") {
                with(it.asObject()) {
                    ResetPreview(id, target, decimal("used_before"), decimal("grant_usd"), decimal("remaining_after"))
                }
            }
        }
    }

    suspend fun apply(preview: ResetPreview): KrillResult<BigDecimal?> {
        if (!preview.canConfirm || preview.cardId <= 0 || preview.subscriptionId <= 0) return invalid
        return application.get {
            val body = buildJsonObject { put("subscription_id", preview.subscriptionId) }
            account.postOnce("$RESETS/${preview.cardId}/apply", body) { it.asObject().decimal("grant_usd") }
        }
    }

    suspend fun vouchers(): KrillResult<Gifts> {
        val device = deviceId() ?: return KrillResult.Failure(KrillError.WebsiteRequired)
        return account.get(VOUCHERS, device, ::gifts)
    }

    // The website also requires a challenge when a site key is configured but enforcement is off.
    suspend fun canAssign(): KrillResult<Boolean> = verification.get {
        anonymous.requestJson("/api/public/auth-settings") {
            val settings = it.asObject()
            settings["turnstile_enforced"] == JsonPrimitive(false) &&
                settings["turnstile_site_key"] in listOf(null, JsonNull, JsonPrimitive(""))
        }
    }

    suspend fun assign(item: Voucher, email: String): KrillResult<Voucher> {
        if ((!item.pending && !item.available) || !validRecipient(email)) return invalid
        return assignment.get {
            val allowed = canAssign()
            if (allowed is KrillResult.Failure) return@get allowed
            if (allowed != KrillResult.Success(true)) return@get KrillResult.Failure(KrillError.WebsiteRequired)
            val device = deviceId() ?: return@get KrillResult.Failure(KrillError.WebsiteRequired)
            val body = buildJsonObject { put("email", email.trim()) }
            account.postOnce("$VOUCHERS/${item.id}/assign", body, device) {
                voucher(it.asObject()).also { result -> require(result.id == item.id && result.status == "pending") }
            }
        }
    }

    suspend fun revoke(item: Voucher): KrillResult<Voucher> {
        if (!item.pending) return invalid
        return withdrawal.get {
            val device = deviceId() ?: return@get KrillResult.Failure(KrillError.WebsiteRequired)
            account.postOnce("$VOUCHERS/${item.id}/unassign", buildJsonObject {}, device) {
                voucher(it.asObject()).also { result -> require(result.id == item.id && result.available) }
            }
        }
    }
}
