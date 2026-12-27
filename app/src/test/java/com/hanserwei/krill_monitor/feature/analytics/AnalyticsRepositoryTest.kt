package com.hanserwei.krill_monitor.feature.analytics

import com.hanserwei.krill_monitor.ME
import com.hanserwei.krill_monitor.TestServices
import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.security.SessionState
import com.hanserwei.krill_monitor.envelope
import com.hanserwei.krill_monitor.feature.overview.signedIn
import com.hanserwei.krill_monitor.json
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import java.time.Instant
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalyticsRepositoryTest {
    private val now = Instant.parse("2026-12-31T15:59:59Z")
    private val query = LogQuery.today(now, 43).copy(
        model = "demo-v1", protocol = Protocol.Search, status = StatusFilter.Abnormal, charge = ChargeType.Balance,
    )

    @Test
    fun activityUsesOneUtcWindowForAllFourEndpointsAndPartialFailureDoesNotLoseOtherCards() = runTest {
        val calls = ConcurrentLinkedQueue<Pair<String, JsonObject>>()
        TestServices { request ->
            val path = request.url.encodedPath
            if (path == "/api/auth/me") return@TestServices respond(envelope(ME))
            assertEquals(HttpMethod.Post, request.method)
            calls.add(path to request.json())
            when (path) {
                "/api/request-logs/stats" -> respond(envelope("""{"total_requests":17,"trend":[]}"""))
                "/api/request-logs/model-stats" -> respond(envelope("""{"items":[{"model":"A","request_count":17}]}"""))
                "/api/request-logs/quota-summary" -> respond("", HttpStatusCode.ServiceUnavailable)
                "/api/subscription/quota-usage" -> respond(envelope("""{"items":[{"plan_name":"B","limit_usd":8}]}"""))
                else -> error(path)
            }
        }.use { service ->
            val repository = service.signedIn().analytics
            UsagePeriod.entries.forEach { period ->
                calls.clear()
                val window = UsageWindow(period, period.window(now))
                val report = requireNotNull(repository.usage(window).data)
                assertEquals(4, calls.map { it.first }.distinct().size)
                assertTrue(calls.all { it.second == window.range.activityBody() })
                assertEquals(17L, report.stats.data?.total)
                assertEquals("A", report.models.data?.single()?.name)
                assertEquals("B", report.plans.data?.single()?.name)
                assertEquals(KrillError.Http(503), report.charges.error)
            }
        }
    }

    @Test
    fun identicalFiltersForListAndStatsAndNoLogFilesOrCachedPages() = runTest {
        val summaries = ConcurrentLinkedQueue<JsonObject>()
        val pages = ConcurrentLinkedQueue<JsonObject>()
        val expected = Json.parseToJsonElement(
            """{"start_time":"2026-12-31T00:00:00","end_time":"2026-12-31T23:59:59",
                "model":"demo-v1","token_id":43,"charge_type":"balance","method":9,"status":0}""",
        )
        TestServices { request ->
            when (request.url.encodedPath) {
                "/api/auth/me" -> respond(envelope(ME))
                "/api/request-logs/stats" -> {
                    summaries.add(request.json())
                    respond(envelope("""{"total_requests":21}"""))
                }
                "/api/request-logs" -> {
                    val body = request.json()
                    pages.add(body)
                    respond(envelope("""{"page":${body["page"]},"total":21,"items":[{"model":"${pages.size}"}]}"""))
                }
                else -> error(request.url.encodedPath)
            }
        }.use { service ->
            var clock = now
            val repo = service.signedIn { clock }.analytics
            val first = requireNotNull(repo.logs(query, 1).data)
            assertTrue(requireNotNull(first.page.data).hasNext)
            clock = clock.plusSeconds(10)
            val second = requireNotNull(repo.logs(query, 2, first.summary.data).data)
            assertFalse(requireNotNull(second.page.data).hasNext)
            assertEquals(21L, second.summary.data?.total)
            assertEquals(expected, summaries.single())
            pages.forEachIndexed { index, body ->
                assertEquals(expected, JsonObject(body - "page" - "page_size"))
                assertEquals(JsonPrimitive(index + 1), body["page"])
                assertEquals(JsonPrimitive(20), body["page_size"])
            }
            assertEquals("3", repo.logs(query, 1).data?.page?.data?.rows?.single()?.model)
            assertTrue(service.dir.walk().none { it.isFile })
        }
    }

    @Test
    fun summaryMayFailAndIdentityFailureNeverFallsBackToAnEarlierPage() = runTest {
        var identity = ME
        TestServices { request ->
            when (request.url.encodedPath) {
                "/api/auth/me" -> respond(envelope(identity))
                "/api/request-logs/stats" -> respond("", HttpStatusCode.ServiceUnavailable)
                "/api/request-logs" -> respond(envelope("""{"page":1,"total":1,"items":[{"model":"A"}]}"""))
                else -> error(request.url.encodedPath)
            }
        }.use { service ->
            val repo = service.signedIn().analytics
            val report = requireNotNull(repo.logs(query, 1).data)
            assertEquals("A", report.page.data?.rows?.single()?.model)
            assertEquals(KrillError.Http(503), report.summary.error)
            identity = """{"id":39}"""
            val other = repo.logs(query.copy(model = "B"), 1)
            assertNull(other.data)
            assertEquals(KrillError.InvalidResponse, other.error)
            assertEquals(4, service.engine.requestHistory.size)
        }
    }

    @Test
    fun optionsRetainOnlyNamesAndIdsAndNeverCrossSessions() = runTest {
        val calls = AtomicInteger()
        TestServices { request ->
            when (request.url.encodedPath) {
                "/api/auth/me" -> respond(envelope(ME))
                "/api/models" -> respond(envelope("""["X","Y","X"]"""))
                "/api/tokens" -> respond(envelope(
                    """[{"id":${calls.incrementAndGet()},"name":"build","token_prefix":"private","token":"secret"}]""",
                ))
                else -> error(request.url.encodedPath)
            }
        }.use { service ->
            val repo = service.signedIn().analytics
            val options = requireNotNull(repo.options().data)
            assertEquals(listOf("X", "Y"), options.models.data)
            assertEquals(listOf(KeyOption(1, "build")), options.keys.data)
            assertEquals(options.keys, repo.keyOptions())
            assertEquals(1, calls.get())
            assertFalse(options.toString().contains("secret"))
            assertFalse(options.toString().contains("private"))
            val next = service.signedIn(token = "session-b").analytics
            assertEquals(KrillError.Unauthorized, repo.options().error)
            assertEquals(listOf(KeyOption(2, "build")), next.options().data?.keys?.data)
            service.sessions.clear()
            assertEquals(KrillError.Unauthorized, next.logs(query, 1).error)
        }
    }

    @Test
    fun cancellationStopsBothNetworkReadsAndReleasesTheirLocks() = runTest {
        val started = CompletableDeferred<Unit>()
        val cancelled = AtomicInteger()
        val calls = AtomicInteger()
        TestServices { request ->
            if (request.url.encodedPath == "/api/auth/me") return@TestServices respond(envelope(ME))
            val index = calls.incrementAndGet()
            if (index <= 2) {
                if (index == 2) started.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    cancelled.incrementAndGet()
                }
            }
            respond(envelope("""{"items":[],"total":0,"page":1,"total_requests":0}"""))
        }.use { service ->
            val repo = service.signedIn().analytics
            val reading = launch { repo.logs(query, 1) }
            started.await()
            reading.cancelAndJoin()
            val newFilter = requireNotNull(repo.logs(query.copy(model = "B"), 1).data)
            assertTrue(requireNotNull(newFilter.page.data).rows.isEmpty())
            assertEquals(2, cancelled.get())
        }
    }

    @Test
    fun aLog401InvalidatesTheWholeReportEvenIfSummarySucceeded() = runTest {
        TestServices { request ->
            when (request.url.encodedPath) {
                "/api/auth/me" -> respond(envelope(ME))
                "/api/request-logs/stats" -> respond(envelope("""{"total_requests":10}"""))
                "/api/request-logs" -> respond("", HttpStatusCode.Unauthorized)
                else -> error(request.url.encodedPath)
            }
        }.use { service ->
            val scope = service.signedIn()
            service.sessions.onReset(scope::clear).use {
                val result = scope.analytics.logs(query, 1)
                assertNull(result.data)
                assertEquals(KrillError.Unauthorized, result.error)
                assertEquals(SessionState.Guest, service.sessions.state.value)
                assertEquals(KrillError.Unauthorized, scope.analytics.keyOptions().error)
            }
        }
    }

    @Test
    fun lateResponsesAreDiscardedWhenAccountChanges() = runTest {
        val requested = CompletableDeferred<Unit>()
        val respondNow = CompletableDeferred<Unit>()
        TestServices { request ->
            when (request.url.encodedPath) {
                "/api/auth/me" -> respond(envelope(ME))
                "/api/request-logs/stats" -> respond(envelope("""{"total_requests":1}"""))
                "/api/request-logs" -> {
                    requested.complete(Unit)
                    respondNow.await()
                    respond(envelope("""{"page":1,"total":1,"items":[{"model":"old"}]}"""))
                }
                else -> error(request.url.encodedPath)
            }
        }.use { service ->
            val repo = service.signedIn().analytics
            val reading = async { repo.logs(query, 1) }
            requested.await()
            service.sessions.establish(service.sessions.current, "other", SessionState.SignedIn(99, "B"), false)
            respondNow.complete(Unit)
            assertNull(reading.await().data)
            assertEquals(KrillError.Unauthorized, reading.await().error)
        }
    }
}
