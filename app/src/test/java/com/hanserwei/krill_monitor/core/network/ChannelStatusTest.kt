package com.hanserwei.krill_monitor.core.network

import com.hanserwei.krill_monitor.TestServices
import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.envelope
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.time.Instant
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelStatusTest {
    private val end = Instant.parse("2026-12-27T10:00:00Z")

    @Test
    fun rollingBucketsUseWorstKnownStatusAndIncludeTheRightEndpointOnlyInTheLastCell() {
        for (period in ChannelPeriod.entries) {
            val start = end.minusSeconds(period.hours * 3600L)
            val boundary = start.plusSeconds(period.step * 3600L)
            val samples = Json.parseToJsonElement(
                """[
                    {"ts":"${start.minusSeconds(1)}","s":0},
                    {"ts":"$start","s":1},
                    {"ts":"${boundary.minusMillis(1)}","s":2},
                    {"ts":"$boundary","s":0},
                    {"ts":"$boundary","s":2},
                    {"ts":"$boundary","s":1},
                    {"ts":"${boundary.plusSeconds(period.step * 3600L)}","s":7},
                    {"ts":"bad","s":0}, null,
                    {"ts":"2026-12-27 10:00:00","s":1},
                    {"ts":"2026-12-27T18:00:00+08:00","s":9},
                    {"ts":"2026-12-27T18:00:00.001+08:00","s":0}
                ]""",
            ).jsonArray
            val result = healthHistory(period, end, samples)
            assertEquals(if (period == ChannelPeriod.Week) 28 else 24, result.size)
            assertEquals(Health.Unstable, result[0])
            assertEquals(Health.Down, result[1])
            assertTrue(result.drop(2).dropLast(1).all { it == Health.Unknown })
            assertEquals(Health.Normal, result.last())
            assertTrue(healthHistory(period, end, null).all { it == Health.Unknown })
        }
    }

    @Test
    fun channelsUseFixedStatusJoinPerfByKeyAndNeverSubstituteAveragesForPercentiles() {
        val snapshot = channelSnapshot(Json.parseToJsonElement(
            """{"channels":[
                {"channel":"国产模型官渠","model_name":"Alpha","channel_key":"a","current_status":1,
                 "fixed_status":0,"history":[{"ts":"2026-12-27 09:40:00","s":1}]},
                {"channel":"OpenAI 官渠","model_name":"Beta","channel_key":"b","current_status":1,"fixed_status":null},
                {"channel":"OpenAI 官渠","model_name":"Gamma","channel_key":"c","current_status":2},
                {"channel":"Other","model_name":"Other","channel_key":"d","current_status":0,"fixed_status":7}
            ],"perf":[
                {"channel_key":"c","throughput_avg_tps":83,"cache_rate":1.12,"ttft_p99_ms":1200},
                {"channel_key":"b","avg_image_time_ms":1250,"throughput_p50_tps":null},
                {"channel_key":"a","throughput_p50_tps":"112.25","cache_rate":0.25}
            ]}""",
        ), ChannelPeriod.Day, end)
        val (alpha, beta, gamma, unknown) = snapshot.models
        assertEquals(Health.Down, alpha.current)
        assertTrue(alpha.history.all { it == Health.Down })
        assertEquals("112.25", alpha.throughputP50?.toPlainString())
        assertEquals("0.25", alpha.cacheRate?.toPlainString())
        assertEquals("1.250", beta.imageSeconds?.toPlainString())
        assertNull(gamma.throughputP50)
        assertNull(gamma.cacheRate)
        assertEquals(Health.Unknown, unknown.current)
        assertEquals(listOf(beta, gamma), snapshot.groups("", false)["OpenAI 官渠"])
        assertEquals(listOf(alpha), snapshot.groups(" ALP ", true)["精选模型官渠"])
        assertEquals(listOf(alpha, gamma), snapshot.groups("", true).values.flatten())
    }

    @Test
    fun snapshotsExpireIndependentlyAndSharedCooldownCannotLeakAResponseToAnotherPeriod() = runTest {
        var failure: HttpStatusCode? = null
        TestServices { request ->
            val hours = request.url.parameters["hours"]
            failure?.let { return@TestServices respond("", it, headersOf(HttpHeaders.RetryAfter, "30")) }
            respond(envelope("""{"channels":[{"model_name":"$hours","current_status":1}]}"""))
        }.use { service ->
            val client = PublicClient(service.http, service.clock) { end }
            val day = ChannelPeriod.Day
            val days = ChannelPeriod.ThreeDays
            val week = ChannelPeriod.Week
            suspend fun read(period: ChannelPeriod) = client.channelStatus(period).data?.models?.single()?.model
            assertEquals(listOf("24", "24", "24"), List(3) { async { read(day) } }.awaitAll())
            service.clock += 10.seconds
            assertEquals("72", read(days))
            service.clock += 49.seconds
            assertEquals("24", read(day))
            assertEquals(2, service.engine.requestHistory.size)
            failure = HttpStatusCode.TooManyRequests
            service.clock += 1.seconds
            val limited = client.channelStatus(day)
            assertEquals(KrillError.RateLimited(30.seconds), limited.error)
            assertEquals("24", limited.data?.models?.single()?.model)
            assertNull(client.channelStatus(days).error)
            service.clock += 11.seconds
            assertEquals(KrillError.RateLimited(19.seconds), client.channelStatus(week, refresh = true).error)
            assertNull(client.channelStatus(week).data)
            assertEquals("72", read(days))
            assertEquals(3, service.engine.requestHistory.size)
            failure = null
            service.clock += 19.seconds
            assertEquals("168", read(week))
            assertEquals("24", read(day))
            assertEquals("72", read(days))
            assertEquals(6, service.engine.requestHistory.size)
            failure = HttpStatusCode.ServiceUnavailable
            service.clock += 60.seconds
            for (period in ChannelPeriod.entries) {
                val stale = client.channelStatus(period)
                assertEquals(KrillError.Http(503), stale.error)
                assertEquals(period.hours.toString(), stale.data?.models?.single()?.model)
            }
            client.clear()
            assertNull(client.channelStatus(day).data)
        }
    }

    @Test
    fun cooldownWithNoRetryHeaderEndsAtSixtySecondsForEveryPeriod() = runTest {
        TestServices { respond("", HttpStatusCode.TooManyRequests) }.use { service ->
            val client = PublicClient(service.http, service.clock)
            client.channelStatus()
            service.clock += 59.seconds
            assertEquals(KrillError.RateLimited(null), client.channelStatus(ChannelPeriod.Week).error)
            assertEquals(1, service.engine.requestHistory.size)
            service.clock += 1.seconds
            client.channelStatus(ChannelPeriod.Week)
            assertEquals(2, service.engine.requestHistory.size)
        }
    }
}
