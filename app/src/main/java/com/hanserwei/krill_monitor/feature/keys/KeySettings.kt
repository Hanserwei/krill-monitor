package com.hanserwei.krill_monitor.feature.keys

import com.hanserwei.krill_monitor.core.model.multiplierLabel
import com.hanserwei.krill_monitor.core.network.asObject
import com.hanserwei.krill_monitor.core.network.decimal
import com.hanserwei.krill_monitor.core.network.flag
import com.hanserwei.krill_monitor.core.network.id
import com.hanserwei.krill_monitor.core.network.text
import java.math.BigDecimal
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

internal data class KeyChannel(val id: Long, val name: String, val default: Boolean, val multiplier: BigDecimal?) {
    val rate: String get() = multiplier?.multiplierLabel() ?: "—"
}

internal fun channels(data: JsonElement): List<KeyChannel> {
    require(data is JsonArray)
    return data.map {
        val row = it.asObject()
        KeyChannel(
            requireNotNull(row.id()), requireNotNull(row.text("name")),
            row.flag("default_routed") == true, row.decimal("billing_multiplier"),
        )
    }
}

internal fun channelIds(data: JsonElement): Set<Long> {
    val values = requireNotNull(data.asObject()["channel_ids"] as? JsonArray)
    return values.mapTo(linkedSetOf()) { value ->
        requireNotNull((value as? JsonPrimitive)?.longOrNull?.takeIf { it > 0 })
    }
}

private val exclusive = listOf(
    listOf("国产模型官渠", "阿里云直连"),
    listOf("Max 官渠", "Kiro 渠道", "Max 官渠高可用", "Anthropic 官key"),
)

internal class KeySettings(val key: ApiKey, val catalog: List<KeyChannel>, ids: Set<Long>) {
    // Never filter existing IDs through the catalog or replay them as user clicks.
    val original = ids.ifEmpty { catalog.filter { it.default }.map { it.id }.toSet() }
    val unknown = ids - catalog.map { it.id }.toSet()

    fun conflict(selected: Set<Long>, choice: KeyChannel): String? {
        if (choice.id in selected) return null
        val group = exclusive.find { choice.name in it } ?: return null
        return group.firstOrNull { name ->
            name != choice.name && catalog.any { it.name == name && it.id in selected }
        }
    }
}

internal enum class IpError { Invalid, TooLong, Required }

private fun ipv4(value: String) = value.split('.').let { parts ->
    parts.size == 4 && parts.all {
        it.length in 1..3 && it.all { c -> c in '0'..'9' } && it.toInt() <= 255 &&
            (it.length == 1 || it.first() != '0')
    }
}

// Parse literals only. Never resolve a hostname or send a draft IP to a validation service.
private fun ipv6(value: String): Boolean {
    val sides = value.split("::")
    if (sides.size > 2) return false
    val groups = sides.filter { it.isNotEmpty() }.flatMap { it.split(':') }
    var count = 0
    for ((index, group) in groups.withIndex()) {
        if ('.' in group && index == groups.lastIndex && !value.endsWith(':') && ipv4(group)) count += 2
        else if (group.length in 1..4 && group.all { it in "0123456789abcdefABCDEF" }) count++
        else return false
    }
    return if (sides.size == 2) count < 8 else count == 8
}

private fun validAddress(value: String): Boolean {
    val host = value.substringBefore('/')
    val isV6 = ':' in host
    val validHost = if (isV6) ipv6(host) else ipv4(host)
    if (!validHost) return false
    if ('/' !in value) return true
    val mask = value.substringAfter('/')
    val max = if (isV6) 128 else 32
    return mask.length in 1..max.toString().length && mask.all { it in '0'..'9' } && mask.toInt() <= max
}

internal fun normalizeIps(input: String) = input.split(',').map(String::trim).distinct().joinToString(", ")

internal fun validateIps(input: String, required: Boolean = false): IpError? {
    if (input.isBlank()) return if (required) IpError.Required else null
    val normalized = normalizeIps(input)
    return when {
        normalized.length > 200 -> IpError.TooLong
        !normalized.split(", ").all(::validAddress) -> IpError.Invalid
        else -> null
    }
}

private val usd = Regex("""(?:[0-9]+(?:\.[0-9]*)?|\.[0-9]+)""")
internal fun validLimit(input: String): Boolean {
    val value = input.trim()
    if (value.isEmpty()) return true
    if (!usd.matches(value)) return false
    val amount = value.toBigDecimalOrNull() ?: return false
    return amount.signum() > 0 && amount <= BigDecimal(1_000_000)
}

private fun BigDecimal?.field() = this?.stripTrailingZeros()?.toPlainString().orEmpty()
internal fun nullableText(input: String?) = input?.trim()?.takeIf(String::isNotEmpty)?.let(::JsonPrimitive) ?: JsonNull

internal data class KeyDraft(
    val settings: KeySettings,
    val selected: Set<Long> = settings.original,
    val fallback: Boolean = settings.key.fallback,
    val whitelist: String = settings.key.whitelist,
    val disabled: Boolean = settings.key.disabled,
    val daily: String = settings.key.dailyLimit.field(),
    val monthly: String = settings.key.monthlyLimit.field(),
) {
    private val key get() = settings.key
    val ipError get() = if (key.grey && disabled) null else validateIps(whitelist, key.grey)
    val valid get() = ipError == null && (!key.canLimit || validLimit(daily) && validLimit(monthly))

    fun toggle(choice: KeyChannel): KeyDraft = when {
        choice.id in selected -> copy(selected = selected - choice.id)
        settings.conflict(selected, choice) != null -> this
        else -> copy(selected = selected + choice.id)
    }

    /** Independent PUTs. An unrelated change must not rewrite default routes or clear an existing limit. */
    fun updates(saveDefaults: Boolean): Map<String, JsonObject> = buildMap {
        require(valid && !key.revoked)
        val path = "/api/tokens/${key.id}"
        if (saveDefaults || selected != settings.original) {
            put("$path/channels", buildJsonObject {
                put("provider_ids", JsonArray((selected + settings.unknown).map(::JsonPrimitive)))
            })
        }
        val ipEdited = whitelist != key.whitelist && !(key.grey && disabled)
        if (fallback != key.fallback || disabled != key.disabled || ipEdited) {
            put(path, buildJsonObject {
                put("name", key.name?.let(::JsonPrimitive) ?: JsonNull)
                put("allow_balance_fallback", fallback)
                put("ip_whitelist_disabled", disabled)
                if (ipEdited) put("ip_whitelist", normalizeIps(whitelist))
            })
        }
        if (key.canLimit && (daily.trim().toBigDecimalOrNull().field() != key.dailyLimit.field() ||
                monthly.trim().toBigDecimalOrNull().field() != key.monthlyLimit.field())) {
            put("$path/spend-limits", buildJsonObject {
                put("daily_limit_usd", nullableText(daily))
                put("monthly_limit_usd", nullableText(monthly))
            })
        }
    }
}
