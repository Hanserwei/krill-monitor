package com.hanserwei.krill_monitor.core.network

import com.hanserwei.krill_monitor.core.model.KrillTime
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeParseException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

internal fun JsonElement.asObject() = requireNotNull(this as? JsonObject)

internal fun JsonObject.flag(field: String) = (get(field) as? JsonPrimitive)?.booleanOrNull

internal fun JsonObject.rows(name: String = "items") =
    requireNotNull(get(name) as? JsonArray).map { it.asObject() }

internal fun JsonObject.number(name: String): Long? =
    (get(name) as? JsonPrimitive)?.longOrNull?.takeIf { it >= 0 }

internal fun JsonObject.id(name: String = "id") = number(name)?.takeIf { it > 0 }

internal fun JsonObject.decimal(name: String): BigDecimal? =
    (get(name) as? JsonPrimitive)?.content?.takeIf { it.length <= 64 }
        ?.toBigDecimalOrNull()?.takeIf { it.scale() in -32..32 }

internal fun JsonObject.instant(name: String, defaultOffset: ZoneOffset = KrillTime.offset): Instant? {
    val value = text(name)?.replace(' ', 'T') ?: return null
    return try {
        OffsetDateTime.parse(value).toInstant()
    } catch (_: DateTimeParseException) {
        try {
            LocalDateTime.parse(value).toInstant(defaultOffset)
        } catch (_: DateTimeParseException) {
            null
        }
    }
}

internal fun dayQuery(day: LocalDate) = buildJsonObject {
    put("start_time", "${day}T00:00:00")
    put("end_time", "${day}T23:59:59")
}

// Order and group codes are opaque single path segments from server responses.
private val referencePattern = Regex("[A-Za-z0-9_-]{1,128}")
internal fun safeReference(value: String) = referencePattern.matches(value)
