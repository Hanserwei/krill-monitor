package com.hanserwei.krill_monitor.core.network

import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.core.model.Section
import io.ktor.client.HttpClient
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import java.io.InterruptedIOException
import java.time.Instant
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

internal enum class RelayLine(val origin: String, val routeKey: String) {
    Domestic("https://api-slb.kbsfdxc.net", "均衡"),
    Overseas("https://api.kbsfdxc.net", "直连"),
    Cdn("https://api.kbsfdxc.com", "cdn"),
}

internal data class LineResult(val status: Int?, val milliseconds: Long, val timedOut: Boolean = false) {
    val reachable get() = status == 200 || status == 401
}

internal fun Map<RelayLine, LineResult>.fastest(): RelayLine? =
    RelayLine.entries.filter { get(it)?.reachable == true }.minByOrNull { getValue(it).milliseconds }

internal class PublicClient(
    private val http: HttpClient,
    private val clock: TimeSource = TimeSource.Monotonic,
    private val now: () -> Instant = Instant::now,
) {
    private val channels = RequestCache<ChannelSnapshot>(60.seconds, clock, capacity = ChannelPeriod.entries.size)

    fun clear() = channels.clear()

    fun previous(period: ChannelPeriod) = channels.lastSuccess(period)

    suspend fun channelStatus(period: ChannelPeriod = ChannelPeriod.Day, refresh: Boolean = false) =
        channels.publicSnapshot(refresh, period) {
            http.requestJson("/api/public/channel-status?hours=${period.hours}", STATUS_LIMIT) {
                channelSnapshot(it, period, now())
            }
        }

    suspend fun measureAll(onResult: (RelayLine, LineResult) -> Unit = { _, _ -> }): Map<RelayLine, LineResult> =
        coroutineScope {
            RelayLine.entries.map { line ->
                async {
                    val result = measure(line)
                    onResult(line, result)
                    line to result
                }
            }.awaitAll().toMap()
        }

    /** Stop the clock at the response headers. A 401 is expected and cannot expire a session. */
    suspend fun measure(line: RelayLine): LineResult {
        val start = clock.markNow()
        fun result(status: Int?, timeout: Boolean = false) =
            LineResult(status, start.elapsedNow().inWholeMilliseconds, timeout)
        return try {
            withTimeoutOrNull(6.seconds) {
                http.prepareKrillRequest(line.origin + "/v1/models").execute { result(it.status.value) }
            } ?: result(null, timeout = true)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val timeout = error is InterruptedIOException || error is ConnectTimeoutException ||
                error is HttpRequestTimeoutException
            result(null, timeout)
        }
    }
}

/** Public feeds can show stale data even on an anonymous 401. The original key must still match. */
internal suspend fun <T> RequestCache<T>.publicSnapshot(
    refresh: Boolean,
    key: Any = Unit,
    load: suspend () -> KrillResult<T>,
): Section<T> = when (val result = get(refresh, key, load)) {
    is KrillResult.Success -> Section(result.value)
    is KrillResult.Failure -> Section(lastSuccess(key), result.error)
}
