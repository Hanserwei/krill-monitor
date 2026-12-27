package com.hanserwei.krill_monitor.feature.overview

import com.hanserwei.krill_monitor.core.network.asObject
import com.hanserwei.krill_monitor.core.network.decimal
import com.hanserwei.krill_monitor.core.network.id
import com.hanserwei.krill_monitor.core.network.instant
import com.hanserwei.krill_monitor.core.network.number
import com.hanserwei.krill_monitor.core.network.rows
import com.hanserwei.krill_monitor.core.network.text
import com.hanserwei.krill_monitor.feature.auth.validEmail
import java.math.BigDecimal
import java.time.Instant
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

internal enum class Redemption { Plan, Credit, Other }
internal enum class CardStatus { Unused, Used, Expired, Revoked, Unknown }
internal data class ResetTarget(val id: Long, val plan: String?, val used: BigDecimal?, val limit: BigDecimal?)
internal data class ResetCard(
    val id: Long?,
    val plan: String?,
    val cap: BigDecimal?,
    val status: CardStatus,
    val expires: Instant?,
    val usedAt: Instant?,
    val granted: BigDecimal?,
    val targets: List<ResetTarget>,
) {
    fun available(now: Instant) = status == CardStatus.Unused && expires?.isAfter(now) != false
    fun canUse(now: Instant) = id != null && available(now) && targets.isNotEmpty()
}

internal data class ResetPreview(
    val cardId: Long,
    val subscriptionId: Long,
    val used: BigDecimal?,
    val grant: BigDecimal?,
    val remaining: BigDecimal?,
) {
    val canConfirm get() = grant != null && grant.signum() > 0
}

internal fun resetCards(data: JsonElement) = data.asObject().rows().map { row ->
    val status = when (row.number("status")) {
        1L -> CardStatus.Used
        2L -> CardStatus.Revoked
        0L -> when (row["expired"]) {
            JsonPrimitive(false) -> CardStatus.Unused
            JsonPrimitive(true) -> CardStatus.Expired
            else -> CardStatus.Unknown
        }
        else -> CardStatus.Unknown
    }
    ResetCard(
        row.id(), row.text("plan_name"), row.decimal("cap_usd"), status, row.instant("expires_at"),
        row.instant("used_at"), row.decimal("granted_usd"),
        (row["usable_subscriptions"] as? JsonArray).orEmpty().mapNotNull { item ->
            val sub = item as? JsonObject ?: return@mapNotNull null
            ResetTarget(
                sub.id("subscription_id") ?: return@mapNotNull null,
                sub.text("plan_name"), sub.decimal("window_used_usd"), sub.decimal("window_limit_usd"),
            )
        },
    )
}

internal data class GiftPlan(val name: String?, val amount: BigDecimal?, val type: String?, val days: Long?)
internal data class Voucher(
    val id: Long?,
    val source: Long?,
    val status: String?,
    val recipient: String?,
    val claimedAt: Instant?,
    val emailSent: Boolean?,
) {
    val pending get() = status == "pending" && id != null
    val available get() = status == "unassigned" && id != null
}

internal data class Gifts(val enabled: Boolean?, val plan: GiftPlan?, val items: List<Voucher>) {
    fun forSubscription(id: Long) = items.filter { it.source == id && it.status !in listOf("revoked", "expired") }
}

internal fun validRecipient(value: String) = validEmail(value) && '+' !in value &&
    Regex("""[^\s@]+@[^\s@]+\.[^\s@]+""").matches(value.trim())

private fun maskEmail(value: String?): String? {
    if (value == null) return null
    val domain = value.substringAfter('@', "")
    if (domain.isBlank() || '@' in domain) return "***"
    val prefix = value.substringBefore('@').takeIf { it.length > 1 }?.take(1).orEmpty()
    return "$prefix***@$domain"
}

internal fun voucher(row: JsonObject) = Voucher(
    row.id(), row.id("source_subscription_id"), row.text("status"),
    maskEmail(row.text("recipient_email") ?: row.text("claimed_user_masked")), row.instant("claimed_at"),
    (row["email_sent"] as? JsonPrimitive)?.booleanOrNull,
)

internal fun gifts(data: JsonElement) = with(data.asObject()) {
    val plan = (get("gift_plan") as? JsonObject)?.let {
        GiftPlan(it.text("name"), it.decimal("quota_usd"), it.text("billing_type"), it.number("duration_days"))
    }
    Gifts((get("enabled") as? JsonPrimitive)?.booleanOrNull, plan, rows().map(::voucher))
}
