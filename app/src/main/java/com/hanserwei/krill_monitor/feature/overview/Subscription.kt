package com.hanserwei.krill_monitor.feature.overview

import com.hanserwei.krill_monitor.core.network.asObject
import com.hanserwei.krill_monitor.core.network.decimal
import com.hanserwei.krill_monitor.core.network.id
import com.hanserwei.krill_monitor.core.network.instant
import com.hanserwei.krill_monitor.core.network.number
import com.hanserwei.krill_monitor.core.network.rows
import com.hanserwei.krill_monitor.core.network.text
import java.math.BigDecimal
import java.math.MathContext
import java.time.Instant
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal data class Subscription(
    val id: Long?,
    val name: String?,
    val start: Instant?,
    val end: Instant?,
    val frozen: Boolean,
    val routes: List<String>,
    val quotas: List<Quota>,
)

internal enum class QuotaPeriod { Total, Week, Month, Carryover, FiveHours }
internal enum class QuotaUnit { Usd, Credits, Requests }

internal data class WeeklyWindow(val start: Instant?, val endInclusive: Instant?)

internal data class Quota(
    val period: QuotaPeriod,
    val unit: QuotaUnit,
    val amount: BigDecimal?,
    val limit: BigDecimal?,
    val window: WeeklyWindow? = null,
) {
    val progress: Float? = if (amount != null && limit != null && limit.signum() > 0) {
        amount.divide(limit, MathContext.DECIMAL64).coerceIn(BigDecimal.ZERO, BigDecimal.ONE).toFloat()
    } else null
}

private fun remaining(limit: BigDecimal?, used: BigDecimal?) =
    if (limit == null || used == null) null else (limit - used).max(BigDecimal.ZERO)

internal fun subscriptions(data: JsonElement): List<Subscription> {
    val root = data.asObject()
    val counts = root["request_count_quota"] as? JsonObject
    return root.rows("subscriptions").map { item ->
        val plan = item["plan"] as? JsonObject ?: JsonObject(emptyMap())
        val quota = item["quota"] as? JsonObject ?: JsonObject(emptyMap())
        val end = item.instant("subscription_end_at")
        val keys = (plan["entry_route_keys"] as? JsonArray)?.mapNotNull {
            (it as? JsonPrimitive)?.takeIf { key -> key.isString }?.content?.takeIf(String::isNotBlank)
        }
        Subscription(
            item.id("subscription_id"), plan.text("name"), item.instant("subscription_start_at"), end,
            item.text("status") == "frozen" || item["refund_hold"] == JsonPrimitive(true),
            keys.orEmpty().distinct(), item.quotas(plan, quota, counts, end),
        )
    }
}

private fun JsonObject.quotas(
    plan: JsonObject,
    quota: JsonObject,
    counts: JsonObject?,
    end: Instant?,
): List<Quota> = buildList {
    val type = plan.text("billing_type")
    val credits = quota.decimal("limit_credits") ?: plan.decimal("total_credits")
    val limit = quota.decimal("daily_limit_usd")
    when {
        type == "request_count" -> {
            for ((period, field) in listOf(
                QuotaPeriod.FiveHours to "5h", QuotaPeriod.Week to "weekly", QuotaPeriod.Month to "monthly",
            )) {
                add(Quota(period, QuotaUnit.Requests, counts?.decimal("used_$field"),
                    counts?.decimal("limit_$field") ?: plan.decimal("rate_limit_$field")))
            }
        }
        type == "credits" || credits != null ->
            add(Quota(QuotaPeriod.Total, QuotaUnit.Credits, quota.decimal("remaining_credits"), credits))
        type == "usd_weekly" -> {
            quota.decimal("forwarded_limit_usd")?.takeIf { it.signum() > 0 }?.let {
                add(Quota(QuotaPeriod.Carryover, QuotaUnit.Usd, remaining(it, quota.decimal("forwarded_used_usd")), it))
            }
            val reset = quota.instant("window_reset_at")
            val window = WeeklyWindow(
                quota.instant("window_start_at"), if (reset == end) reset else reset?.minusSeconds(1),
            )
            add(Quota(QuotaPeriod.Week, QuotaUnit.Usd, remaining(limit, quota.decimal("used_usd")), limit, window))
            if ((plan.number("duration_days") ?: return@buildList) >= 14) {
                // A reset or rollover can make this differ from total_limit_usd - total_used_usd.
                add(Quota(QuotaPeriod.Month, QuotaUnit.Usd, decimal("total_remaining_usd"), decimal("total_limit_usd")))
            }
        }
        type == "usd_daily" -> {
            val total = decimal("total_limit_usd")
            add(Quota(QuotaPeriod.Total, QuotaUnit.Usd, remaining(total, decimal("total_used_usd")), total))
        }
        type == "usd_monthly" ->
            add(Quota(QuotaPeriod.Total, QuotaUnit.Usd, remaining(limit, quota.decimal("used_usd")), limit))
    }
}

internal fun routeNames(data: JsonElement) = buildMap {
    for (row in data.asObject().rows("routes")) {
        val key = row.text("key") ?: continue
        val name = row.text("name") ?: continue
        put(key, name.replace("海外线路", "全球线路").replace(Regex("""三网(?:优化)?\s*cdn""", RegexOption.IGNORE_CASE), "优化 CDN"))
    }
}
