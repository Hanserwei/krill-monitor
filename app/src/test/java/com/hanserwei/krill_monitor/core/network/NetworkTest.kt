package com.hanserwei.krill_monitor.core.network

import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.get
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class NetworkTest {
    @Serializable private data class Payload(val count: Int)

    @Test
    fun mockEngineUsesConfiguredBaseUrlAndIgnoresNewFields() = runTest {
        val engine = MockEngine { call ->
            assertEquals("https://www.krill-code.com/api/public/test", call.url.toString())
            assertNull(call.headers[HttpHeaders.Authorization])
            respond(
                """{"count":42,"extra":true}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        HttpClient(engine) { configureKrillClient() }.use { client ->
            val result = request<Payload> { client.get("api/public/test") }
            assertEquals(KrillResult.Success(Payload(42)), result)
        }
    }

    @Test
    fun redirectsAreNotFollowedAndRateLimitsAreTyped() = runTest {
        val engine = MockEngine { call ->
            when (call.url.encodedPath) {
                "/login" -> respond("", HttpStatusCode.Unauthorized)
                "/redirect" -> respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "/login"))
                else -> respond("", HttpStatusCode.TooManyRequests, headersOf(HttpHeaders.RetryAfter, "8"))
            }
        }
        HttpClient(engine) { configureKrillClient() }.use { client ->
            assertEquals(KrillResult.Failure(KrillError.Http(302)), request<Payload> { client.get("redirect") })
            assertEquals(KrillResult.Failure(KrillError.Unauthorized), request<Payload> { client.get("login") })
            assertEquals(
                KrillResult.Failure(KrillError.RateLimited(8.seconds)),
                request<Payload> { client.get("stats") },
            )
        }
    }

    @Test
    fun nonJsonSuccessIsAnInvalidResponse() = runTest {
        val engine = MockEngine { respond("invalid", headers = headersOf(HttpHeaders.ContentType, "text/html")) }
        HttpClient(engine) { configureKrillClient() }.use { client ->
            assertEquals(KrillResult.Failure(KrillError.InvalidResponse), request<Payload> { client.get("stats") })
        }
    }

    @Test(expected = CancellationException::class)
    fun cancellationPropagates() = runTest {
        request<Payload> { throw CancellationException("refresh cancelled") }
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
