package com.hanserwei.krill_monitor.feature.overview

import com.hanserwei.krill_monitor.ME
import com.hanserwei.krill_monitor.TestServices
import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.core.security.SessionState
import com.hanserwei.krill_monitor.envelope
import com.hanserwei.krill_monitor.feature.analytics.LogQuery
import com.hanserwei.krill_monitor.json
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

internal suspend fun TestServices.signedIn(
    token: String = "session-a",
    now: () -> Instant = { Instant.parse("2026-12-27T01:00:00Z") },
): OverviewRepository {
    sessions.establish(sessions.current, token, SessionState.SignedIn(37, "A"), false)
    return OverviewRepository(account, http, { "install-id" }, clock, now)
}

internal fun reply(path: String) = when (path) {
    "/api/auth/me" -> ME
    "/api/subscription" -> """{"subscriptions":[]}"""
    "/api/endpoint-settings/me" -> """{"routes":[{"key":"a","name":"海外线路"},{"key":"b","name":"三网优化 CDN"}]}"""
    "/api/credits" -> """{"balance_usd":"90.00","welfare_balance_usd":4}"""
    "/api/request-logs/stats" -> """{"total_requests":12,"total_cost_usd":"1.00"}"""
    "/api/request-logs/quota-summary" ->
        """{"same_day_quota_charged_usd":0.55,"carryover_quota_charged_usd":"0.17","total_credit_cost_usd":"0.28"}"""
    "/api/reset-cards", "/api/gift-trial/vouchers" -> """{"items":[]}"""
    else -> error("Unexpected path $path")
}

class RepositoryTest {
    @Test
    fun cachesFiveMinutesAndManualRefreshStillHonorsCooldownAcrossBeijingMidnight() = runTest {
        val bodies = ConcurrentLinkedQueue<String>()
        val walletCalls = AtomicInteger()
        var now = Instant.parse("2026-12-26T15:59:50Z")
        var limited = false
        TestServices { request ->
            val path = request.url.encodedPath
            if (path == "/api/request-logs/stats") {
                assertEquals(HttpMethod.Post, request.method)
                bodies.add(request.json().toString())
                if (limited) return@TestServices respond("", HttpStatusCode.TooManyRequests, headersOf(HttpHeaders.RetryAfter, "90"))
            }
            if (path == "/api/credits") walletCalls.incrementAndGet()
            respond(envelope(reply(path)))
        }.use { service ->
            val repository = service.signedIn { now }
            repository.refresh()
            service.clock += 299.seconds
            repository.refresh()
            assertEquals(1, bodies.size)
            assertEquals(1, walletCalls.get())
            assertEquals(BigDecimal("0.72"), repository.state.value.split.data?.plan)
            assertEquals(mapOf("a" to "全球线路", "b" to "优化 CDN"), repository.state.value.routes.data)
            service.clock += 1.seconds
            repository.refresh()
            assertEquals(2, bodies.size)
            limited = true
            repository.refresh(force = true)
            assertEquals(3, bodies.size)
            assertEquals(12L, repository.state.value.stats.data?.total)
            assertEquals(KrillError.RateLimited(90.seconds), repository.state.value.stats.error)
            service.clock += 10.seconds
            now = now.plusSeconds(10)
            repository.refresh(force = true)
            assertEquals(3, bodies.size)
            assertEquals(4, walletCalls.get())
            assertEquals(KrillError.RateLimited(80.seconds), repository.state.value.stats.error)
            assertNull(repository.state.value.stats.data)
            assertEquals(LocalDate.parse("2026-12-27"), repository.state.value.day)
            limited = false
            service.clock += 80.seconds
            repository.refresh(force = true)
            assertEquals(4, bodies.size)
            assertEquals("""{"start_time":"2026-12-26T00:00:00","end_time":"2026-12-26T23:59:59"}""", bodies.first())
            assertEquals("""{"start_time":"2026-12-27T00:00:00","end_time":"2026-12-27T23:59:59"}""", bodies.last())
            assertNull(repository.state.value.stats.error)
        }
    }

    @Test
    fun partialFailuresKeepTheLastGoodSectionAndNeverReuseItForANewToken() = runTest {
        var fail = false
        val costs = AtomicInteger()
        TestServices { request ->
            val path = request.url.encodedPath
            if (path == "/api/credits" && fail) return@TestServices respond("", HttpStatusCode.ServiceUnavailable)
            if (path == "/api/request-logs/stats") {
                return@TestServices respond(envelope("""{"total_requests":${costs.incrementAndGet()}}"""))
            }
            respond(envelope(reply(path)))
        }.use { service ->
            val first = service.signedIn()
            first.refresh()
            fail = true
            first.refresh(true)
            assertEquals(BigDecimal("86.00"), first.state.value.wallet.data?.cash)
            assertEquals(KrillError.Http(503), first.state.value.wallet.error)
            assertEquals(2L, first.state.value.stats.data?.total)
            val second = service.signedIn("session-b")
            second.refresh()
            assertNull(second.state.value.wallet.data)
            assertEquals(3L, second.state.value.stats.data?.total)
            assertEquals(KrillResult.Failure(KrillError.Unauthorized), first.redeem("old-form"))
            first.refresh()
            assertNull(first.state.value.stats.data)
        }
    }

    @Test
    fun identityAndUnauthorizedResponseCannotExposeCachedViews() = runTest {
        var id = 37
        var expired = false
        TestServices { request ->
            val path = request.url.encodedPath
            if (path == "/api/auth/me") return@TestServices respond(envelope("""{"id":$id}"""))
            if (expired && path == "/api/subscription") return@TestServices respond("", HttpStatusCode.Unauthorized)
            respond(envelope(reply(path)))
        }.use { service ->
            val repository = service.signedIn()
            id = 49
            repository.refresh()
            assertEquals(KrillError.InvalidResponse, repository.state.value.identityError)
            assertEquals(1, service.engine.requestHistory.size)
            id = 37
            repository.refresh()
            assertEquals(12L, repository.state.value.stats.data?.total)
            expired = true
            repository.refresh(force = true)
            assertEquals(SessionState.Guest, service.sessions.state.value)
            assertNull(repository.state.value.stats.data)
            assertFalse(repository.state.value.refreshing)
        }
    }

    @Test
    fun todayLogsUseBoundedPagesAndSharedCooldown() = runTest {
        val filter = LogQuery.today(Instant.parse("2026-12-27T09:00:00Z"))
        val calls = AtomicInteger()
        TestServices { request ->
            if (request.url.encodedPath == "/api/auth/me") return@TestServices respond(envelope(ME))
            if (request.url.encodedPath == "/api/request-logs/stats") return@TestServices respond(envelope(reply(request.url.encodedPath)))
            assertEquals("/api/request-logs", request.url.encodedPath)
            val query = request.json()
            assertEquals(JsonPrimitive("2026-12-27T00:00:00"), query["start_time"])
            assertEquals(JsonPrimitive(20), query["page_size"])
            if (calls.incrementAndGet() > 1) return@TestServices respond("", HttpStatusCode.TooManyRequests)
            respond(envelope("""{"page":1,"total":22,"items":[{"request_time":"2026-12-26T16:00:00Z","model":"X"}]}"""))
        }.use { service ->
            val repository = service.signedIn().analytics
            val page = requireNotNull(repository.logs(filter, 1).data?.page?.data)
            assertEquals("X", page.rows.single().model)
            assertNull(page.rows.single().cost)
            assertTrue(repository.logs(filter, 2).data?.page?.error is KrillError.RateLimited)
            assertTrue(repository.logs(filter, 1).data?.page?.error is KrillError.RateLimited)
            assertEquals(2, calls.get())
        }
    }

    @Test
    fun unifiedRedeemPreservesCaseAndRefreshesOnlyAffectedCaches() = runTest {
        val issued = AtomicInteger()
        val wallet = AtomicInteger()
        val plans = AtomicInteger()
        val stats = AtomicInteger()
        TestServices { request ->
            val path = request.url.encodedPath
            when (path) {
                "/api/redeem" -> {
                    assertEquals(HttpMethod.Post, request.method)
                    assertEquals(Json.parseToJsonElement("""{"code":"Code-a1"}"""), request.json())
                    val kind = if (issued.incrementAndGet() == 1) "plan" else "non-plan-example"
                    return@TestServices respond(envelope("""{"code_type":"$kind"}"""))
                }
                "/api/credits" -> wallet.incrementAndGet()
                "/api/subscription" -> plans.incrementAndGet()
                "/api/request-logs/stats" -> stats.incrementAndGet()
            }
            respond(envelope(reply(path)))
        }.use { service ->
            val repository = service.signedIn()
            repository.refresh()
            assertEquals(KrillResult.Failure(KrillError.InvalidInput), repository.redeem("  "))
            assertEquals(KrillResult.Success(Redemption.Plan), repository.redeem("  Code-a1  "))
            assertEquals(KrillResult.Success(Redemption.Credit), repository.redeem("Code-a1"))
            assertEquals(2, issued.get())
            assertEquals(3, wallet.get())
            assertEquals(3, plans.get())
            assertEquals(1, stats.get())
        }
    }
}
