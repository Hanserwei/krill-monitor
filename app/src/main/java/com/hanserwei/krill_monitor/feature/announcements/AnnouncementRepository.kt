package com.hanserwei.krill_monitor.feature.announcements

import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.core.network.RequestCache
import com.hanserwei.krill_monitor.core.network.asObject
import com.hanserwei.krill_monitor.core.network.instant
import com.hanserwei.krill_monitor.core.network.requestJson
import com.hanserwei.krill_monitor.core.network.rows
import com.hanserwei.krill_monitor.core.network.text
import com.hanserwei.krill_monitor.core.settings.SitePreferences
import io.ktor.client.HttpClient
import java.time.Instant
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.serialization.json.JsonElement

private const val PATH = "/api/public/announcements"
private const val HTML_LIMIT = 64 * 1024
private const val ANNOUNCEMENT_LIMIT = 8 * 1024 * 1024

internal data class Announcement(
    val title: String?,
    val updated: Instant?,
    val html: String?,
    val codes: List<String>,
    val hasMedia: Boolean,
)

internal class AnnouncementRepository(
    private val anonymous: HttpClient,
    private val preferences: SitePreferences,
    private val clock: TimeSource = TimeSource.Monotonic,
) {
    // One cooldown for the two representations. A fresh full list also satisfies a badge lookup.
    private val cache = RequestCache<List<Announcement>>(5.minutes, clock)
    @Volatile private var fullUntil: TimeMark? = null
    private val latest = MutableStateFlow<Instant?>(null)
    val unread = combine(latest, preferences.readAt) { published, read ->
        published != null && (read == null || published > read)
    }.distinctUntilChanged()

    suspend fun check(force: Boolean = false): KrillResult<Unit> {
        if (!force && fullUntil?.hasNotPassedNow() == true) return KrillResult.Success(Unit)
        return when (val result = fetch(lean = true, force)) {
            is KrillResult.Success -> KrillResult.Success(Unit)
            is KrillResult.Failure -> result
        }
    }

    suspend fun list(force: Boolean = false) = fetch(lean = false, force)

    private suspend fun fetch(lean: Boolean, force: Boolean): KrillResult<List<Announcement>> {
        return cache.get(refresh = force, key = if (lean) "summary" else "full") {
            val path = if (lean) "$PATH?lean=1" else PATH
            val response = anonymous.requestJson(path, ANNOUNCEMENT_LIMIT) { announcements(it, lean) }
            if (response is KrillResult.Success) {
                fullUntil = if (lean) null else clock.markNow() + 5.minutes
                latest.value = response.value.firstOrNull()?.updated
            }
            response
        }
    }

    suspend fun markRead(items: List<Announcement>) {
        items.firstOrNull()?.updated?.let { preferences.markRead(it) }
    }
}

internal fun announcements(data: JsonElement, lean: Boolean = false) =
    data.asObject().rows().map { row ->
        val raw = if (lean) null else row.text("content") ?: row.text("summary")
        // Oversized items stay readable on the website. Never truncate a link or coupon.
        val body = raw?.takeIf { it.length <= HTML_LIMIT }?.let(::safeHtml)?.takeIf { it.length <= HTML_LIMIT }
        Announcement(
            row.text("title"), row.instant("updated_at"), body,
            body?.let(::couponCodes).orEmpty(), raw != null && (body == null || raw.contains("<img", ignoreCase = true)),
        )
    }.sortedByDescending { it.updated }

// Keep typography, never load inline images, scripts, styles or arbitrary URI schemes.
private val tags = Regex("""<(/?)([a-zA-Z0-9]+)[^>]*>""")
private val allowed = setOf("p", "strong", "b", "em", "i", "s", "u", "h1", "h2", "h3", "br", "blockquote")
private val link = Regex("""\bhref\s*=\s*["'](https://[^"'<> \s]+)["']""", RegexOption.IGNORE_CASE)

private fun safeHtml(source: String): String = tags.replace(source) { match ->
    val name = match.groupValues[2].lowercase()
    val close = match.groupValues[1]
    when (name) {
        in allowed -> "<$close$name>"
        "code" -> "<${close}tt>"
        "li" -> if (close.isEmpty()) "<p>• " else "</p>"
        "a" -> if (close.isNotEmpty()) "</a>" else {
            link.find(match.value)?.let { """<a href="${it.groupValues[1]}">""" }.orEmpty()
        }
        else -> ""
    }
}.replace("<p>• <p>", "<p>• ").replace("</p></p>", "</p>").replace("<p></p>", "").trim()

private val couponContext = Regex("""优惠码|折扣码|兑换码|券码|赠金码|充值码|(?:coupon|promo|discount)\s*code""", RegexOption.IGNORE_CASE)
private const val CODE = """([a-z0-9][a-z0-9_-]{2,63})(?![a-z0-9_-])"""
private val codePattern = Regex(
    """(?:${couponContext.pattern}|(?:使用|适用|输入)\s*[:：]|→|改为)(?:为|是)?[\s:：=！!“"'「【\x60]*$CODE""" +
        """|用\s*$CODE(?=\s*\d+(?:\.\d+)?\s*折)|(?<![a-z0-9_-])$CODE(?=\s*(?:折扣码|优惠码|充值码))""",
    RegexOption.IGNORE_CASE,
)

internal fun couponCodes(html: String): List<String> {
    val text = tags.replace(html, " ").replace("&nbsp;", " ")
    if (!couponContext.containsMatchIn(text)) return emptyList()
    return codePattern.findAll(text).map { it.groupValues.drop(1).first(String::isNotEmpty) }
        .filter { !it.equals("https", true) && !it.equals("http", true) }
        .distinctBy { it.lowercase() }.toList()
}
