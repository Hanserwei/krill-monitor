package com.hanserwei.krill_monitor.feature.status

import com.hanserwei.krill_monitor.core.network.RelayLine
import com.hanserwei.krill_monitor.core.network.asObject
import com.hanserwei.krill_monitor.core.network.decimal
import com.hanserwei.krill_monitor.core.network.number
import com.hanserwei.krill_monitor.core.network.text
import java.math.BigDecimal
import java.math.RoundingMode
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal enum class ModelType { Text, Image, Video, Other }
internal enum class Billing { Token, Request, Duration, Unknown }
internal enum class Speed { Standard, Fast, Ultrafast }

// Public pricing does not expose account provider_ids. These browsing groups never determine price.
internal enum class ModelGroup { OpenAI, Max, Grok, Selected, Visual, Other }

internal enum class Trial(val factor: BigDecimal) {
    Half(BigDecimal("0.50")), Public(BigDecimal.ONE), Higher(BigDecimal("2.083"))
}

@Serializable
internal data class ModelFilter(
    val query: String = "",
    val speed: Speed = Speed.Standard,
    val type: ModelType? = null,
    val line: RelayLine = RelayLine.Overseas,
    val group: ModelGroup? = null,
    val provider: String? = null,
    val trial: Trial = Trial.Public,
)

internal data class ModelResults(val models: List<PricedModel>, val providers: Map<String, Int>)

internal fun List<PricedModel>.filterModels(filter: ModelFilter): ModelResults {
    val term = filter.query.trim()
    val matches = filter {
        it.speed == filter.speed && (filter.type == null || it.type == filter.type) &&
            (filter.group == null || it.group == filter.group) && it.name.contains(term, ignoreCase = true)
    }
    return ModelResults(
        if (filter.provider == null) matches else matches.filter { it.provider == filter.provider },
        matches.groupingBy { it.provider }.eachCount(),
    )
}

internal data class TokenPrices(
    val input: BigDecimal?,
    val output: BigDecimal?,
    val write: BigDecimal?,
    val write5m: BigDecimal?,
    val write1h: BigDecimal?,
    val read: BigDecimal?,
)

internal data class LongContext(val threshold: Long, val prices: TokenPrices)
internal data class TimePrice(val label: String?, val start: Int, val end: Int, val prices: TokenPrices)

internal data class Rate(
    val mode: Billing,
    val unitPrice: BigDecimal?,
    val routes: Map<RelayLine, BigDecimal>,
) {
    fun factor(filter: ModelFilter) = (routes[filter.line] ?: BigDecimal.ONE) * filter.trial.factor
    fun price(filter: ModelFilter): BigDecimal? = unitPrice?.times(factor(filter))
}

internal data class VideoTier(val resolution: String, val reference: Boolean, val rate: Rate)

internal data class PricedModel(
    val name: String,
    val provider: String,
    val type: ModelType,
    val context: Long?,
    val maxOutput: Long?,
    val rate: Rate,
    val tokens: TokenPrices?,
    val longContext: LongContext?,
    val windows: List<TimePrice>,
    val video: List<VideoTier> = emptyList(),
) {
    val speed = when {
        name.endsWith("-ultrafast") -> Speed.Ultrafast
        name.endsWith("-fast") -> Speed.Fast
        else -> Speed.Standard
    }
    val group = when (provider) {
        "OpenAI" -> ModelGroup.OpenAI
        "Claude" -> ModelGroup.Max
        "Grok" -> ModelGroup.Grok
        "DeepSeek", "GLM", "Kimi" -> ModelGroup.Selected
        "Doubao" -> ModelGroup.Visual
        else -> ModelGroup.Other
    }
}

internal fun BigDecimal?.priceLabel(): String {
    if (this == null) return "—"
    val rounded = setScale(8, RoundingMode.HALF_UP)
    return if (signum() > 0 && rounded.signum() == 0) "<$0.00000001"
    else "$" + rounded.stripTrailingZeros().toPlainString()
}

private fun JsonObject.price(name: String) = decimal(name)?.takeIf { it.signum() >= 0 }

private fun JsonObject.tokens() = TokenPrices(
    price("input_token_price"), price("output_token_price"), price("cache_creation_token_price"),
    price("cache_creation_5m_token_price"), price("cache_creation_1h_token_price"),
    price("cache_read_input_token_price"),
)

private fun JsonObject.window(): TimePrice? {
    if (get("enabled") != JsonPrimitive(true)) return null
    val start = number("start_minute")?.takeIf { it < 1440 } ?: return null
    val end = number("end_minute")?.takeIf { it < 1440 } ?: return null
    return TimePrice(text("label"), start.toInt(), end.toInt(), tokens())
}

private fun JsonObject.model(): PricedModel? {
    if (get("enabled") == JsonPrimitive(false)) return null
    val name = requireNotNull(text("model_name"))
    val type = when (text("model_type")) {
        "text" -> ModelType.Text
        "image" -> ModelType.Image
        "video" -> ModelType.Video
        else -> ModelType.Other
    }
    val mode = when (text("billing_mode")) {
        "token" -> Billing.Token
        "request" -> Billing.Request
        "duration" -> Billing.Duration
        else -> Billing.Unknown
    }
    val unitPrice = when (mode) {
        Billing.Token -> price("output_token_price")
        Billing.Request, Billing.Duration -> price("request_price_usd")
        Billing.Unknown -> null
    }
    val routes = get("route_multipliers") as? JsonObject
    val factors = RelayLine.entries.mapNotNull { line -> routes?.price(line.routeKey)?.let { line to it } }.toMap()
    val high = (get("high_context_rule") as? JsonObject)?.takeIf {
        mode == Billing.Token && it["enabled"] == JsonPrimitive(true)
    }
    val windows = (get("time_window_rules") as? JsonArray).orEmpty()
    return PricedModel(
        name, text("provider") ?: "—", type,
        number("context_window")?.takeIf { it > 0 }, number("max_output_tokens")?.takeIf { it > 0 },
        Rate(mode, unitPrice, factors),
        if (mode == Billing.Token) tokens() else null,
        high?.number("input_tokens_threshold")?.let { LongContext(it, high.tokens()) },
        if (mode == Billing.Token) windows.mapNotNull { (it as? JsonObject)?.window() } else emptyList(),
    )
}

private val resolutions = listOf("480p", "720p", "1080p", "4k")
private val tierName = Regex("""(.+)-(480p|720p|1080p|4k)(-video)?""")

internal fun modelPricing(data: JsonElement): List<PricedModel> {
    require(data is JsonArray)
    val rows = data.mapNotNull { it.asObject().model() }.distinctBy { it.name }
    val videos = rows.filter { it.type == ModelType.Video }.associateBy { it.name }
    val tiers = mutableMapOf<String, MutableList<VideoTier>>()
    val children = mutableSetOf<String>()
    for (row in videos.values) {
        val (base, resolution, reference) = tierName.matchEntire(row.name)?.destructured ?: continue
        if (base !in videos) continue
        tiers.getOrPut(base) { mutableListOf() }.add(VideoTier(resolution, reference.isNotEmpty(), row.rate))
        children.add(row.name)
    }
    return rows.filterNot { it.name in children }.map { row ->
        val prices = tiers[row.name] ?: return@map row
        row.copy(video = prices.sortedWith(compareBy({ it.reference }, { resolutions.indexOf(it.resolution) })))
    }
}
