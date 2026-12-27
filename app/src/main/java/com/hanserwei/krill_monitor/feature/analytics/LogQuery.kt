package com.hanserwei.krill_monitor.feature.analytics

import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.model.KrillTime
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal const val LOG_PAGE_SIZE = 20
private val compactDate = DateTimeFormatter.ofPattern("MM/dd", Locale.ROOT)
private val compactTime = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
private val wireTime = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss", Locale.ROOT)
internal val displayTime: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss", Locale.ROOT)

internal fun beijingTime(now: Instant) = LocalDateTime.ofInstant(now, KrillTime.offset).withNano(0)

/** Closed interval, in Beijing wall time. Once built it never consults the clock again. */
internal data class TimeRange(val start: LocalDateTime, val end: LocalDateTime) {
    init { require(start <= end) }

    fun activityBody() = buildJsonObject {
        put("start_time", start.toInstant(KrillTime.offset).toString())
        put("end_time", end.toInstant(KrillTime.offset).toString())
    }

    fun chipLabel(): String = when {
        start.toLocalDate() != end.toLocalDate() -> compactDate.format(start) + " – " + compactDate.format(end)
        start.toLocalTime() == LocalTime.MIDNIGHT && end.toLocalTime() == LocalTime.of(23, 59, 59) -> compactDate.format(start)
        else -> compactTime.format(start) + " – " + compactTime.format(end)
    }

    fun label(): String = when {
        start.year != end.year -> wireTime.format(start).replace('T', ' ') + " – " + wireTime.format(end).replace('T', ' ')
        start.toLocalDate() == end.toLocalDate() -> displayTime.format(start) + " – " + DateTimeFormatter.ISO_LOCAL_TIME.format(end)
        else -> displayTime.format(start) + " – " + displayTime.format(end)
    }
}

internal enum class UsagePeriod(val days: Long, val label: Int) {
    Hours24(1, R.string.period_24h), Days7(7, R.string.period_7d), Days30(30, R.string.period_30d);

    fun window(now: Instant): TimeRange {
        val end = beijingTime(now)
        return TimeRange(end.minusDays(days), end)
    }
}

internal enum class LogPreset(val days: Long, val label: Int) {
    Today(1, R.string.period_today), Week(7, R.string.recent_week), Month(30, R.string.recent_month);

    fun range(now: Instant): TimeRange {
        val end = beijingTime(now)
        return TimeRange(end.toLocalDate().minusDays(days - 1).atStartOfDay(), end)
    }
}

internal enum class ChargeType(val value: String, val label: Int) {
    Plan("plan", R.string.charge_plan), Balance("balance", R.string.charge_balance)
}

internal enum class StatusFilter(val code: Int, val label: Int) {
    Success(1, R.string.status_success), Abnormal(0, R.string.status_abnormal),
    BadRequest(400, R.string.status_400), Blocked(451, R.string.status_451), Connecting(102, R.string.status_102)
}

// The service reserves a gap at 8. Never serialize the ordinal.
internal enum class Protocol(val code: Long, val label: Int) {
    Anthropic(1, R.string.method_anthropic),
    Completion(2, R.string.method_completion),
    Responses(3, R.string.method_responses),
    RemoteCompression(4, R.string.method_remote_compression),
    ImageGeneration(5, R.string.method_image_generation),
    ImageEdit(6, R.string.method_image_edit),
    Video(7, R.string.method_video),
    Search(9, R.string.method_search),
    Speech(10, R.string.method_speech),
    Transcription(11, R.string.method_transcription),
    Realtime(12, R.string.method_realtime),
    Context(13, R.string.method_context),
    BackgroundCompression(14, R.string.method_background_compression),
    Sound(15, R.string.method_sound);

    companion object {
        fun fromCode(code: Long) = entries.find { it.code == code }
    }
}

internal data class LogQuery(
    val range: TimeRange,
    val preset: LogPreset? = null,
    val model: String? = null,
    val tokenId: Long? = null,
    val charge: ChargeType? = null,
    val protocol: Protocol? = null,
    val status: StatusFilter? = null,
) {
    init { require(tokenId == null || tokenId > 0) }

    fun presetOn(day: LocalDate) = preset?.takeIf { range.end.toLocalDate() == day }

    /** Only an explicit new search or refresh moves a relative window. */
    fun refreshed(now: Instant) = if (preset == null) this else copy(range = preset.range(now))

    fun body(page: Int? = null) = buildJsonObject {
        put("start_time", wireTime.format(range.start))
        put("end_time", wireTime.format(range.end))
        model?.let { put("model", it) }
        tokenId?.let { put("token_id", it) }
        charge?.let { put("charge_type", it.value) }
        protocol?.let { put("method", it.code) }
        status?.let { put("status", it.code) }
        if (page != null) {
            require(page > 0)
            put("page", page)
            put("page_size", LOG_PAGE_SIZE)
        }
    }

    companion object {
        fun today(now: Instant, tokenId: Long? = null) =
            LogQuery(LogPreset.Today.range(now), LogPreset.Today, tokenId = tokenId)

        fun keyDetail(id: Long, now: Instant): LogQuery {
            val current = beijingTime(now)
            return LogQuery(
                TimeRange(current.minusDays(1).withSecond(0), current.toLocalDate().atTime(23, 59, 59)),
                tokenId = id,
            )
        }

        fun overview(day: LocalDate, now: Instant): LogQuery =
            if (KrillTime.day(now) == day) today(now)
            else LogQuery(TimeRange(day.atStartOfDay(), day.atTime(23, 59, 59)))
    }
}
