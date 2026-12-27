package com.hanserwei.krill_monitor.feature.keys

import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.network.asObject
import com.hanserwei.krill_monitor.core.network.decimal
import com.hanserwei.krill_monitor.core.network.id
import com.hanserwei.krill_monitor.core.network.instant
import com.hanserwei.krill_monitor.core.network.number
import com.hanserwei.krill_monitor.core.network.rows
import com.hanserwei.krill_monitor.core.network.text
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeParseException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

internal enum class KeyWindow(val wire: String, val label: Int) {
    All("all", R.string.all), Month("30d", R.string.keys_month),
    Week("7d", R.string.keys_week), Today("today", R.string.period_today),
}

internal data class ApiKey(
    val id: Long,
    val name: String?,
    val prefix: String?,
    val revoked: Boolean,
    val lastUsed: Instant?,
    val fallback: Boolean,
    val whitelist: String,
    val grey: Boolean,
    val disabled: Boolean,
    val personal: Boolean,
    val dailyLimit: BigDecimal?,
    val monthlyLimit: BigDecimal?,
    val dailySpent: BigDecimal?,
    val monthlySpent: BigDecimal?,
) {
    val canLimit get() = personal && !revoked
    fun matches(query: String): Boolean {
        val term = query.trim()
        return name.orEmpty().contains(term, ignoreCase = true) || prefix.orEmpty().contains(term, ignoreCase = true)
    }
}

internal fun JsonObject.flag(field: String) = (get(field) as? JsonPrimitive)?.booleanOrNull

// Never keep the API response or read "token" as part of list metadata.
internal fun JsonObject.apiKey() = ApiKey(
    id = requireNotNull(id()), name = text("name"), prefix = text("token_prefix"),
    revoked = text("revoked_at") != null, lastUsed = instant("last_used_at"),
    fallback = flag("allow_balance_fallback") ?: true, whitelist = text("ip_whitelist").orEmpty(),
    grey = flag("ip_whitelist_grey") == true, disabled = flag("ip_whitelist_disabled") == true,
    personal = id("enterprise_id") == null,
    dailyLimit = decimal("daily_limit_usd"), monthlyLimit = decimal("monthly_limit_usd"),
    dailySpent = decimal("daily_spend_usd"), monthlySpent = decimal("monthly_spend_usd"),
)

internal fun keyList(data: JsonElement): List<ApiKey> {
    require(data is JsonArray)
    val items = data.map { it.asObject().apiKey() }
    require(items.distinctBy { it.id }.size == items.size)
    return items
}

internal data class KeyUsage(val cost: BigDecimal?, val requests: Long?, val tokens: Long?) {
    companion object {
        val zero = KeyUsage(BigDecimal.ZERO, 0, 0)
    }
}

internal fun keyUsage(data: JsonElement) = data.asObject().rows().associate {
    requireNotNull(it.id("token_id")) to KeyUsage(it.decimal("cost_usd"), it.number("request_count"), it.number("total_tokens"))
}

private fun Long?.plusCount(other: Long?) =
    if (this == null || other == null || this > Long.MAX_VALUE - other) null else this + other

internal fun Map<Long, KeyUsage>.totals(keys: List<ApiKey>) = keys.fold(KeyUsage.zero) { total, key ->
    val row = get(key.id) ?: return@fold total
    KeyUsage(
        total.cost?.let { row.cost?.plus(it) },
        total.requests.plusCount(row.requests), total.tokens.plusCount(row.tokens),
    )
}

internal data class SubscriptionDay(val date: LocalDate, val id: Long, val plan: String?, val used: BigDecimal?)

internal fun subscriptionDays(data: JsonElement): List<SubscriptionDay> =
    data.asObject().rows("subscriptions").flatMap { plan ->
        val id = requireNotNull(plan.id("subscription_id"))
        plan.rows().map { day ->
            val date = try {
                LocalDate.parse(requireNotNull(day.text("date")))
            } catch (_: DateTimeParseException) {
                throw IllegalArgumentException("Invalid quota date")
            }
            val carry = when (day["forwarded_used_usd"]) {
                null, JsonNull -> BigDecimal.ZERO
                else -> day.decimal("forwarded_used_usd")
            }
            val used = day.decimal("used_usd")?.let { carry?.plus(it) }
            SubscriptionDay(date, id, plan.text("plan_name"), used)
        }
    }.sortedByDescending { it.date }
