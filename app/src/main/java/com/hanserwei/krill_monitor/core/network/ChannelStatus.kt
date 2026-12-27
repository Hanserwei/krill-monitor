package com.hanserwei.krill_monitor.core.network

import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeParseException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

internal enum class ChannelPeriod(val hours: Int, val step: Int) {
    Day(24, 1), ThreeDays(72, 3), Week(168, 6);

    val cells get() = hours / step
}

// Ordered by severity, unlike the wire values.
internal enum class Health {
    Unknown, Normal, Unstable, Down;

    val affected get() = this == Unstable || this == Down
}

internal data class ChannelModel(
    val channel: String,
    val model: String,
    val current: Health,
    val history: List<Health>,
    val throughputP50: BigDecimal?,
    val cacheRate: BigDecimal?,
    val imageSeconds: BigDecimal?,
)

internal data class ChannelSnapshot(val capturedAt: Instant, val models: List<ChannelModel>) {
    fun groups(query: String, affectedOnly: Boolean): Map<String, List<ChannelModel>> {
        val term = query.trim()
        return models.filter { (!affectedOnly || it.current.affected) && it.model.contains(term, ignoreCase = true) }
            .groupBy { it.channel }
    }
}

private fun JsonElement?.health() = when ((this as? JsonPrimitive)?.intOrNull) {
    1 -> Health.Normal
    2 -> Health.Unstable
    0 -> Health.Down
    else -> Health.Unknown
}

// Most rows are timezone-less UTC. Avoid throwing an offset parse exception for every sample.
private fun JsonObject.sampleTime(): Instant? {
    val ts = text("ts") ?: return null
    if (ts.length != 19) return instant("ts", ZoneOffset.UTC)
    return try {
        LocalDateTime.parse(ts.replace(' ', 'T')).toInstant(ZoneOffset.UTC)
    } catch (_: DateTimeParseException) {
        null
    }
}

internal fun healthHistory(period: ChannelPeriod, end: Instant, samples: JsonArray?): List<Health> {
    val start = end.minusSeconds(period.hours * 3600L)
    val result = MutableList(period.cells) { Health.Unknown }
    for (sample in samples.orEmpty()) {
        if (sample !is JsonObject) continue
        val status = sample["s"].health()
        if (status == Health.Unknown) continue
        val time = sample.sampleTime() ?: continue
        if (time < start || time > end) continue
        val elapsed = java.time.Duration.between(start, time).seconds
        val cell = (elapsed / (period.step * 3600)).toInt().coerceAtMost(result.lastIndex)
        result[cell] = maxOf(result[cell], status)
    }
    return result
}

internal fun channelSnapshot(data: JsonElement, period: ChannelPeriod, end: Instant): ChannelSnapshot {
    val root = data.asObject()
    val metrics = (root["perf"] as? JsonArray).orEmpty().mapNotNull {
        val row = it as? JsonObject ?: return@mapNotNull null
        row.text("channel_key")?.let { key -> key to row }
    }.toMap()
    val models = root.rows("channels").map { row ->
        val perf = metrics[row.text("channel_key")]
        val fixed = row["fixed_status"]?.takeUnless { it == JsonNull }?.health()
        ChannelModel(
            channel = (row.text("channel") ?: row.text("display_name") ?: "—").replace("国产模型", "精选模型"),
            model = row.text("model_name") ?: row.text("channel_key") ?: "—",
            current = fixed ?: row["current_status"].health(),
            history = if (fixed != null) List(period.cells) { fixed }
                else healthHistory(period, end, row["history"] as? JsonArray),
            // The site labels ttft_p99_ms as P90. Neither it nor average TPS is a reliable percentile.
            throughputP50 = perf?.decimal("throughput_p50_tps")?.takeIf { it.signum() >= 0 },
            cacheRate = perf?.decimal("cache_rate")?.takeIf { it in BigDecimal.ZERO..BigDecimal.ONE },
            imageSeconds = perf?.decimal("avg_image_time_ms")?.takeIf { it.signum() >= 0 }?.movePointLeft(3),
        )
    }
    return ChannelSnapshot(end, models)
}
