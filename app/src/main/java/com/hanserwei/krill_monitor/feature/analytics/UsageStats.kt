package com.hanserwei.krill_monitor.feature.analytics

import com.hanserwei.krill_monitor.core.model.KrillTime
import com.hanserwei.krill_monitor.core.network.asObject
import com.hanserwei.krill_monitor.core.network.decimal
import com.hanserwei.krill_monitor.core.network.id
import com.hanserwei.krill_monitor.core.network.instant
import com.hanserwei.krill_monitor.core.network.number
import com.hanserwei.krill_monitor.core.network.rows
import com.hanserwei.krill_monitor.core.network.text
import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

internal data class TokenCounts(
    val total: Long?,
    val input: Long?,
    val output: Long?,
    val read: Long?,
    val write: Long?,
    val reasoning: Long?,
)

internal fun JsonObject.tokenCounts() = TokenCounts(
    number("total_tokens"), number("input_tokens"), number("output_tokens"),
    number("cache_read_input_tokens"), number("cache_creation_input_tokens"), number("reasoning_tokens"),
)

internal data class Charges(
    val sameDay: BigDecimal?,
    val carryover: BigDecimal?,
    val balance: BigDecimal?,
    private val planTotal: BigDecimal?,
) {
    val plan = if (sameDay != null && carryover != null) sameDay + carryover else null
    val deduction = (planTotal ?: plan)?.let { amount -> balance?.plus(amount) }
}

internal fun charges(data: JsonElement) = with(data.asObject()) {
    Charges(
        decimal("same_day_quota_charged_usd"), decimal("carryover_quota_charged_usd"),
        decimal("total_credit_cost_usd"), decimal("total_plan_cost_usd"),
    )
}

internal data class ChannelRate(val name: String?, val ratio: BigDecimal?)
internal data class UsageStats(
    val cost: BigDecimal?,
    val total: Long?,
    val succeeded: Long?,
    val failed: Long?,
    val hitRate: BigDecimal?,
    val channels: List<ChannelRate>,
    val tokens: TokenCounts,
    val tps: BigDecimal?,
    val trend: List<TrendBucket>?,
    val rpm: BigDecimal?,
    val tpm: BigDecimal?,
)

internal data class UsageWindow(val period: UsagePeriod, val range: TimeRange) {
    fun modelLogs(name: String) = LogQuery(range, model = name)
}

internal data class TrendBucket(
    val range: TimeRange,
    val cost: BigDecimal?,
    val requests: Long?,
    val tokens: Long?,
) {
    fun logs() = LogQuery(range)
}

internal data class ModelUsage(val name: String?, val requests: Long?, val tokens: Long?, val cost: BigDecimal?)
internal data class PlanUsage(val id: Long?, val name: String?, val used: BigDecimal?, val limit: BigDecimal?)

internal fun modelUsage(data: JsonElement) = data.asObject().rows().map {
    ModelUsage(it.text("model"), it.number("request_count"), it.number("total_tokens"), it.decimal("total_cost_usd"))
}.sortedWith(compareByDescending<ModelUsage> { it.requests }.thenByDescending { it.cost })

internal fun planUsage(data: JsonElement) = data.asObject().rows().map {
    PlanUsage(it.id("subscription_id"), it.text("plan_name"), it.decimal("used_usd"), it.decimal("limit_usd"))
}

internal fun ratio(amount: BigDecimal?, limit: BigDecimal?): BigDecimal? =
    if (amount == null || limit == null || limit.signum() <= 0) null else amount.divide(limit, MathContext.DECIMAL64)

private fun JsonObject.cacheRate(): BigDecimal? {
    var read = decimal("cache_rate_read_tokens")
    var eligible = decimal("cache_rate_eligible_tokens")
    if (read == null || eligible == null) {
        read = decimal("cache_read_input_tokens") ?: return null
        eligible = (decimal("input_tokens") ?: return null) + (decimal("cache_creation_input_tokens") ?: return null) + read
    }
    return ratio(read, eligible)
}

internal fun usageStats(data: JsonElement, window: UsageWindow? = null) = with(data.asObject()) {
    UsageStats(
        decimal("total_cost_usd"), number("total_requests"), number("success_requests"), number("failed_requests"),
        cacheRate(), (get("channel_cache_rates") as? JsonArray).orEmpty().mapNotNull {
            val row = it as? JsonObject ?: return@mapNotNull null
            ChannelRate(row.text("channel_name"), row.decimal("cache_rate"))
        },
        tokenCounts(), decimal("overall_tps"),
        window?.let { (get("trend") as? JsonArray)?.aggregate(it) },
        decimal("rpm"), decimal("tpm"),
    )
}

private fun List<JsonObject>.sumCount(field: String): Long? {
    var sum = 0L
    for (row in this) {
        val value = row.number(field) ?: return null
        if (Long.MAX_VALUE - sum < value) return null
        sum += value
    }
    return sum
}

private fun List<JsonObject>.sumCost(): BigDecimal? =
    fold(BigDecimal.ZERO) { sum, row -> sum + (row.decimal("total_cost_usd") ?: return null) }

/** Group in UTC+8 before summing. A rolling period may cut through both edge buckets. */
private fun JsonArray.aggregate(window: UsageWindow): List<TrendBucket>? {
    val unit = if (window.period == UsagePeriod.Hours24) ChronoUnit.HOURS else ChronoUnit.DAYS
    val (start, end) = window.range
    val first = start.truncatedTo(unit)
    val groups = mutableMapOf<LocalDateTime, MutableList<JsonObject>>()
    var validTimes = true
    var validCosts = true
    var validCounts = true
    var validTokens = true
    for (element in this) {
        val row = element as? JsonObject
        val time = row?.instant("bucket_start", ZoneOffset.UTC)?.atOffset(KrillTime.offset)?.toLocalDateTime()
        if (time == null) {
            validTimes = false
            continue
        }
        val bucket = time.truncatedTo(unit)
        if (bucket < first || time > end) continue
        groups.getOrPut(bucket) { mutableListOf() }.add(row)
        if (row.decimal("total_cost_usd") == null) validCosts = false
        if (row.number("request_count") == null) validCounts = false
        if (row.number("total_tokens") == null) validTokens = false
    }
    if (groups.isEmpty()) return null
    return generateSequence(first) { it.plus(1, unit) }.takeWhile { it <= end }.map { bucket ->
        val rows = groups[bucket]
        TrendBucket(
            TimeRange(maxOf(start, bucket), minOf(end, bucket.plus(1, unit).minusSeconds(1))),
            rows?.sumCost() ?: BigDecimal.ZERO.takeIf { rows == null && validTimes && validCosts },
            rows?.sumCount("request_count") ?: 0L.takeIf { rows == null && validTimes && validCounts },
            rows?.sumCount("total_tokens") ?: 0L.takeIf { rows == null && validTimes && validTokens },
        )
    }.toList()
}
