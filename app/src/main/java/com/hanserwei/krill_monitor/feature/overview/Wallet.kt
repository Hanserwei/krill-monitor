package com.hanserwei.krill_monitor.feature.overview

import com.hanserwei.krill_monitor.core.network.asObject
import com.hanserwei.krill_monitor.core.network.decimal
import java.math.BigDecimal
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

internal data class Wallet(val cash: BigDecimal?, val gift: BigDecimal?)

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
