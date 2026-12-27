package com.hanserwei.krill_monitor.feature.analytics

import com.hanserwei.krill_monitor.core.model.AmountPrecision
import com.hanserwei.krill_monitor.core.model.formatUsd
import com.hanserwei.krill_monitor.core.network.asObject
import com.hanserwei.krill_monitor.core.network.decimal
import com.hanserwei.krill_monitor.core.network.id
import com.hanserwei.krill_monitor.core.network.instant
import com.hanserwei.krill_monitor.core.network.number
import com.hanserwei.krill_monitor.core.network.rows
import com.hanserwei.krill_monitor.core.network.text
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.longOrNull

internal data class LogRow(
    val id: Long?,
    val time: Instant?,
    val traceId: String?,
    val model: String?,
    val effort: Long?,
    val channel: String?,
    val host: String?,
    val provider: String?,
    val method: Long?,
    val transport: Long?,
    val status: Long?,
    val cost: BigDecimal?,
    val planCost: BigDecimal?,
    val creditCost: BigDecimal?,
    val source: String?,
    val credits: BigDecimal?,
    val multiplier: BigDecimal?,
    val dedicated: Boolean?,
    val subscriptions: List<Long>,
    val tokenId: Long?,
    val tokens: TokenCounts,
    val write5m: Long?,
    val write1h: Long?,
    val ttft: Long?,
    val duration: Long?,
    val upload: Long?,
    val bodyBytes: Long?,
    val decodedBytes: Long?,
    val tps: Throughput?,
) {
    val isWs = transport == 2L || host?.startsWith("wss://", true) == true || host?.startsWith("ws://", true) == true
}

internal data class Throughput(val value: BigDecimal, val approximate: Boolean = false)
internal data class LogPage(val page: Int, val total: Long, val rows: List<LogRow>) {
    val hasNext get() = page.toLong() * LOG_PAGE_SIZE < total
}

internal fun formatRequestCost(cost: BigDecimal?): String {
    if (cost != null && cost.signum() > 0 && cost < BigDecimal("0.000001")) return "<$0.000001"
    val value = formatUsd(cost, AmountPrecision.Request)
    return if (value.contains('.')) value.trimEnd('0').padEnd(value.indexOf('.') + 3, '0') else value
}

internal fun formatRate(value: BigDecimal?) =
    value?.setScale(2, RoundingMode.HALF_UP)?.stripTrailingZeros()?.toPlainString() ?: "—"

// Mirror the site's per-request estimate. Overall TPS is reported separately by /stats.
private fun JsonObject.throughput(): Throughput? {
    decimal("tps")?.takeIf { it.signum() >= 0 }?.let { return Throughput(it) }
    val status = number("status")
    if (status != 200L && status != 201L) return null
    val output = number("output_tokens")?.takeIf { it > 0 } ?: return null
    val total = number("total_time_ms")?.takeIf { it > 0 } ?: return null
    val first = number("first_token_time_ms")
    val threshold = if (number("transport") in 2L..3L) 1 else 500
    fun rate(tokens: Long, ms: Long) = ratio(tokens.toBigDecimal().movePointRight(3), ms.toBigDecimal())
        ?.takeIf { it <= BigDecimal(1000) }
    if (first != null && total - first >= threshold) {
        val visible = if (text("provider").equals("grok", true)) output - (number("reasoning_tokens") ?: 0) else output
        if (visible > 0) rate(visible, total - first)?.let { return Throughput(it) }
    }
    return rate(output, total)?.let { Throughput(it, approximate = true) }
}

// Retain only display fields, never the JSON tree, request body, API secret or raw error text.
private fun JsonObject.logRow() = LogRow(
    id = id(), time = instant("request_time"), model = text("model"), effort = number("reasoning_effort"),
    traceId = text("trace_id"),
    channel = text("channel_name"), host = text("host"), provider = text("provider"),
    method = number("method"), transport = number("transport"), status = number("status"),
    cost = decimal("cost_usd"), planCost = decimal("plan_cost_usd"), creditCost = decimal("credit_cost_usd"),
    source = text("charge_source_summary"), credits = decimal("cost_credits"), multiplier = decimal("applied_credit_multiplier"),
    dedicated = (get("dedicated_pricing") as? JsonPrimitive)?.booleanOrNull,
    subscriptions = (get("subscription_ids") as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.longOrNull },
    tokenId = id("token_id"), tokens = tokenCounts(),
    write5m = number("cache_creation_5m_input_tokens"), write1h = number("cache_creation_1h_input_tokens"),
    ttft = number("first_token_time_ms"), duration = number("total_time_ms"), upload = number("upload_time_ms"),
    bodyBytes = number("request_body_bytes"), decodedBytes = number("request_decoded_bytes"),
    tps = throughput(),
)

internal fun logPage(data: JsonElement, page: Int): LogPage = with(data.asObject()) {
    require(number("page") == page.toLong() && page > 0)
    val total = requireNotNull(number("total"))
    val entries = rows()
    require(entries.size <= LOG_PAGE_SIZE)
    require(if (entries.isEmpty()) total == 0L else total >= entries.size)
    LogPage(page, total, entries.map { it.logRow() })
}
