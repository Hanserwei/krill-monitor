package com.hanserwei.krill_monitor.feature.overview

import com.hanserwei.krill_monitor.core.network.asObject
import com.hanserwei.krill_monitor.core.network.decimal
import com.hanserwei.krill_monitor.core.network.number
import com.hanserwei.krill_monitor.core.network.text
import java.math.BigDecimal
import java.math.MathContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

internal data class Wallet(val cash: BigDecimal?, val gift: BigDecimal?)
internal data class Charges(val plan: BigDecimal?, val balance: BigDecimal?)
internal data class ChannelRate(val name: String?, val ratio: BigDecimal?)
internal data class Today(
    val cost: BigDecimal?,
    val total: Long?,
    val succeeded: Long?,
    val failed: Long?,
    val hitRate: BigDecimal?,
    val channels: List<ChannelRate>,
)

internal fun wallet(data: JsonElement): Wallet = with(data.asObject()) {
    val total = decimal("balance_usd") ?: return Wallet(null, null)
    val welfare = decimal("welfare_balance_usd")?.coerceIn(BigDecimal.ZERO, total.max(BigDecimal.ZERO))
        ?: return Wallet(null, null)
    val cash = total - welfare
    var gift = welfare
    for (credit in (get("channel_credits") as? JsonArray).orEmpty()) {
        val amount = (credit as? JsonObject)?.decimal("balance_usd") ?: return Wallet(cash, null)
        if (amount.signum() > 0) gift += amount
    }
    Wallet(cash, gift)
}

internal fun charges(data: JsonElement) = with(data.asObject()) {
    val today = decimal("same_day_quota_charged_usd")
    val rollover = decimal("carryover_quota_charged_usd")
    Charges(if (today != null && rollover != null) today + rollover else null, decimal("total_credit_cost_usd"))
}

private fun JsonObject.cacheRate(): BigDecimal? {
    var read = decimal("cache_rate_read_tokens")
    var eligible = decimal("cache_rate_eligible_tokens")
    if (read == null || eligible == null) {
        read = decimal("cache_read_input_tokens") ?: return null
        eligible = (decimal("input_tokens") ?: return null) + (decimal("cache_creation_input_tokens") ?: return null) + read
    }
    return if (eligible.signum() > 0) read.divide(eligible, MathContext.DECIMAL64) else null
}

internal fun today(data: JsonElement) = with(data.asObject()) {
    Today(
        decimal("total_cost_usd"), number("total_requests"), number("success_requests"), number("failed_requests"),
        cacheRate(), (get("channel_cache_rates") as? JsonArray).orEmpty().mapNotNull {
            val row = it as? JsonObject ?: return@mapNotNull null
            ChannelRate(row.text("channel_name"), row.decimal("cache_rate"))
        },
    )
}
