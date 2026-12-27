package com.hanserwei.krill_monitor.core.network

import com.hanserwei.krill_monitor.core.model.KrillResult
import io.ktor.client.HttpClient
import java.io.IOException
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

internal enum class RelayLine(val origin: String) {
    Domestic("https://api-slb.kbsfdxc.net"),
    Overseas("https://api.kbsfdxc.net"),
    Cdn("https://api.kbsfdxc.com"),
}

internal data class LineResult(val status: Int?, val milliseconds: Long) {
    val reachable get() = status == 200 || status == 401
}

internal data class ChannelSummary(val normal: Int, val unstable: Int, val down: Int, val unknown: Int)

internal class PublicClient(private val http: HttpClient, private val clock: TimeSource = TimeSource.Monotonic) {
    private val snapshots = listOf(24, 72, 168).associateWith { RequestCache<ChannelSummary>(60.seconds, clock) }

    fun clear() = snapshots.values.forEach { it.clear() }

    suspend fun channelStatus(hours: Int = 24, refresh: Boolean = false): KrillResult<ChannelSummary> {
        val cache = requireNotNull(snapshots[hours])
        return cache.get(refresh) { fetchChannels(hours) }
    }

    private suspend fun fetchChannels(hours: Int): KrillResult<ChannelSummary> =
        http.requestJson("/api/public/channel-status?hours=$hours", STATUS_LIMIT) { data ->
            val channels = (data as? JsonObject)?.get("channels") as? JsonArray
            requireNotNull(channels)
            val counts = IntArray(4)
            for (item in channels) {
                require(item is JsonObject)
                val value = item["fixed_status"]?.takeUnless { it is JsonNull } ?: item["current_status"]
                val status = (value as? JsonPrimitive)?.intOrNull
                counts[status?.takeIf { it in 0..2 } ?: 3]++
            }
            ChannelSummary(counts[1], counts[2], counts[0], counts[3])
        }

    /** Header latency only. An anonymous 401 from /v1/models is expected and cannot expire a session. */
    suspend fun measure(line: RelayLine): LineResult {
        val start = clock.markNow()
        val status = try {
            http.prepareKrillRequest(line.origin + "/v1/models").execute { it.status.value }
        } catch (_: IOException) {
            null
        }
        return LineResult(status, start.elapsedNow().inWholeMilliseconds)
    }
}
