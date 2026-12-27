package com.hanserwei.krill_monitor.core.network

import com.hanserwei.krill_monitor.core.model.KrillTime
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

internal fun JsonElement.asObject() = requireNotNull(this as? JsonObject)

internal fun JsonObject.rows(name: String = "items") =
    requireNotNull(get(name) as? JsonArray).map { it.asObject() }

internal fun JsonObject.number(name: String): Long? =
    (get(name) as? JsonPrimitive)?.longOrNull?.takeIf { it >= 0 }

internal fun JsonObject.id(name: String = "id") = number(name)?.takeIf { it > 0 }

internal fun JsonObject.decimal(name: String): BigDecimal? =
    (get(name) as? JsonPrimitive)?.content?.takeIf { it.length <= 64 }
        ?.toBigDecimalOrNull()?.takeIf { it.scale() in -32..32 }

internal fun JsonObject.instant(name: String): Instant? {
    val value = text(name)?.replace(' ', 'T') ?: return null
    return try {
        OffsetDateTime.parse(value).toInstant()
    } catch (_: DateTimeParseException) {
        try {
            LocalDateTime.parse(value).toInstant(KrillTime.offset)
        } catch (_: DateTimeParseException) {
            null
        }
    }
}

internal const val LOG_PAGE_SIZE = 20

internal fun dayQuery(day: LocalDate, page: Int? = null) = buildJsonObject {
    put("start_time", "${day}T00:00:00")
    put("end_time", "${day}T23:59:59")
    if (page != null) {
        put("page", page)
        put("page_size", LOG_PAGE_SIZE)
    }
}
