package com.hanserwei.krill_monitor.feature.analytics

import com.hanserwei.krill_monitor.core.network.asObject
import com.hanserwei.krill_monitor.core.network.decimal
import com.hanserwei.krill_monitor.core.network.instant
import com.hanserwei.krill_monitor.core.network.number
import com.hanserwei.krill_monitor.core.network.rows
import com.hanserwei.krill_monitor.core.network.text
import java.math.BigDecimal
import java.time.Instant
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

internal data class LogRow(
    val time: Instant?,
    val model: String?,
    val channel: String?,
    val status: String?,
    val cost: BigDecimal?,
)

internal data class LogPage(val page: Int, val total: Long?, val rows: List<LogRow>)

internal fun logPage(data: JsonElement, page: Int): LogPage = with(data.asObject()) {
    require(number("page") == page.toLong())
    val entries = rows().map {
        LogRow(
            it.instant("request_time"), it.text("model"), it.text("channel_name"),
            (it["status"] as? JsonPrimitive)?.takeUnless { status -> status is JsonNull }?.content,
            it.decimal("cost_usd"),
        )
    }
    val total = number("total")
    require(entries.isNotEmpty() || total == 0L)
    LogPage(page, total, entries)
}
