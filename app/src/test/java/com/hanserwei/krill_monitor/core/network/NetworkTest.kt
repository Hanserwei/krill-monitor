package com.hanserwei.krill_monitor.core.network

import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class NetworkTest {

    @Test
    fun mockEngineUsesConfiguredBaseUrlAndIgnoresNewFields() = runTest {
        val engine = MockEngine { call ->
            assertEquals("https://www.krill-code.com/api/public/test", call.url.toString())
            assertNull(call.headers[HttpHeaders.Authorization])
            respond(
                """{"success":true,"data":{"count":42,"extra":true}}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        HttpClient(engine) { followRedirects = false }.use { client ->
            val result = client.requestJson("/api/public/test") { data ->
                ((data as JsonObject)["count"] as JsonPrimitive).int
            }
            assertEquals(KrillResult.Success(42), result)
        }
    }

    @Test
    fun redirectsAreNotFollowedAndRateLimitsAreTyped() = runTest {
        val engine = MockEngine { call ->
            when (call.url.encodedPath) {
                "/api/login" -> respond("", HttpStatusCode.Unauthorized)
                "/api/redirect" -> respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "/api/login"))
                else -> respond("", HttpStatusCode.TooManyRequests, headersOf(HttpHeaders.RetryAfter, "8"))
            }
        }
        HttpClient(engine) { followRedirects = false }.use { client ->
            assertEquals(KrillResult.Failure(KrillError.Http(302)), client.requestJson("/api/redirect") { it })
            assertEquals(KrillResult.Failure(KrillError.Unauthorized), client.requestJson("/api/login") { it })
            assertEquals(
                KrillResult.Failure(KrillError.RateLimited(8.seconds)),
                client.requestJson("/api/stats") { it },
            )
        }
    }

    @Test
    fun absoluteRetryAfterUsesServerTimeAndPreventsForcedReloads() = runTest {
        val engine = MockEngine {
            respond("", HttpStatusCode.TooManyRequests, headersOf(
                HttpHeaders.Date to listOf("Tue, 10 Nov 2026 12:00:00 GMT"),
                HttpHeaders.RetryAfter to listOf("Tue, 10 Nov 2026 12:03:00 GMT"),
            ))
        }
        HttpClient(engine).use { client ->
            val clock = TestTimeSource()
            val cache = RequestCache<Unit>(60.seconds, clock)
            val response = cache.get { client.requestJson("/api/request-logs/stats") { } }
            assertEquals(KrillResult.Failure(KrillError.RateLimited(180.seconds)), response)
            clock += 90.seconds
            assertEquals(KrillResult.Failure(KrillError.RateLimited(90.seconds)),
                cache.get(refresh = true) { error("cooldown is still active") })
        }
    }

    @Test
    fun nonJsonSuccessIsAnInvalidResponse() = runTest {
        val engine = MockEngine { respond("invalid", headers = headersOf(HttpHeaders.ContentType, "text/html")) }
        HttpClient(engine) { followRedirects = false }.use { client ->
            assertEquals(KrillResult.Failure(KrillError.InvalidResponse), client.requestJson("/api/stats") { it })
        }
    }

    @Test(expected = CancellationException::class)
    fun cancellationPropagates() = runTest {
        HttpClient(MockEngine { throw CancellationException("refresh cancelled") }).use { client ->
            client.requestJson("/api/stats") { it }
        }
    }

    @Test
    fun concurrentReadsShareOneLoadAndTtlIsExclusive() = runTest {
        val clock = TestTimeSource()
        val cache = RequestCache<Int>(60.seconds, clock)
        var calls = 0
        val load = suspend { delay(1); KrillResult.Success(++calls) }
        val results = List(5) { async { cache.get(load = load) } }.awaitAll()
        assertEquals(List(5) { KrillResult.Success(1) }, results)
        clock += 60.seconds
        assertEquals(KrillResult.Success(2), cache.get(load = load))
        cache.clear()
        assertEquals(KrillResult.Success(3), cache.get(load = load))
    }

    @Test
    fun manualRefreshDoesNotBypassCooldownOrDiscardTheLastGoodResponse() = runTest {
        val clock = TestTimeSource()
        val cache = RequestCache<String>(60.seconds, clock)
        val previous = KrillResult.Success("previous")
        cache.get { previous }
        cache.get(refresh = true) { KrillResult.Failure(KrillError.RateLimited(12.seconds)) }
        clock += 4.seconds
        assertEquals(
            KrillResult.Failure(KrillError.RateLimited(8.seconds)),
            cache.get(refresh = true) { error("must not hit network") },
        )
        assertEquals(previous, cache.get { error("must use cache") })
        clock += 8.seconds
        val updated = KrillResult.Success("updated")
        assertEquals(updated, cache.get(refresh = true) { updated })
    }
}
