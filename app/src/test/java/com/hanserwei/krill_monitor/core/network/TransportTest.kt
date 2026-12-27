package com.hanserwei.krill_monitor.core.network

import com.hanserwei.krill_monitor.JWT
import com.hanserwei.krill_monitor.LOCKED_MESSAGE
import com.hanserwei.krill_monitor.ME
import com.hanserwei.krill_monitor.TestServices
import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.envelope
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteReadChannel
import java.io.IOException
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TransportTest {
    @Test
    fun accountAndPublicLimitsAreInclusiveWithoutTrustingContentLength() = runTest {
        val payload = envelope("""{"channels":[]}""")
        suspend fun read(http: HttpClient, public: Boolean): KrillResult<*> {
            if (!public) return http.requestJson("/api/test") { it }
            val result = PublicClient(http).channelStatus()
            return result.error?.let { KrillResult.Failure(it) } ?: KrillResult.Success(requireNotNull(result.data))
        }
        for (public in listOf(false, true)) {
            val size = if (public) STATUS_LIMIT else ACCOUNT_LIMIT
            for (extra in listOf(0, 1)) {
                val engine = MockEngine {
                    // No content length. A chunked response must still stop at limit + 1.
                    respond(ByteReadChannel(payload.padEnd(size + extra).encodeToByteArray()))
                }
                HttpClient(engine).use { http ->
                    val result = read(http, public)
                    if (extra == 0) assertTrue(result is KrillResult.Success)
                    else assertEquals(KrillResult.Failure(KrillError.ResponseTooLarge), result)
                }
            }
            val tooBig = headersOf(HttpHeaders.ContentLength, (size + 1).toString())
            HttpClient(MockEngine { respond(payload, headers = tooBig) }).use { http ->
                assertEquals(KrillResult.Failure(KrillError.ResponseTooLarge), read(http, public))
            }
        }
    }

    @Test
    fun invalidOrExpiredAdviceIsIgnoredAndUnrelatedErrorsAreNotAccountLocks() = runTest {
        val variations = mapOf(
            "0" to 0.seconds, "120" to 120.seconds, "-1" to null, "+10" to null,
            "1.5" to null, "Tue, 10 Nov 2026 12:00:00 GMT" to null, "999999999999999999999" to null,
        )
        for ((header, expected) in variations) {
            val engine = MockEngine {
                respond(
                    """{"error":{"type":"rate_limit_error","message":"$LOCKED_MESSAGE"}}""",
                    HttpStatusCode.TooManyRequests,
                    headersOf(
                        HttpHeaders.RetryAfter to listOf(header),
                        HttpHeaders.Date to listOf("Wed, 11 Nov 2026 12:00:00 GMT"),
                    ),
                )
            }
            HttpClient(engine).use { http ->
                assertEquals(
                    KrillResult.Failure(KrillError.RateLimited(expected, true)),
                    http.requestJson("/api/test") { it },
                )
            }
        }
        for (other in listOf(
            "invalid", """{"message":"too many failed attempts"}""",
            """{"message":"$LOCKED_MESSAGE","data":{"type":"other"}}""",
            """{"message":"rate exceeded","data":{"type":"rate_limit_error"}}""",
        )) {
            HttpClient(MockEngine { respond(other, HttpStatusCode.TooManyRequests) }).use { http ->
                assertEquals(
                    KrillResult.Failure(KrillError.RateLimited(null)),
                    http.requestJson("/api/test") { it },
                )
            }
        }
    }

    @Test
    fun anonymousRequestsStripInjectedCredentialsAndLinesFailIndependently() = runTest {
        // Run mock responses and the six-second timeout on the same virtual clock.
        val engine = MockEngine(MockEngineConfig().apply {
            dispatcher = StandardTestDispatcher(testScheduler)
            addHandler { call ->
                assertNull(call.headers[HttpHeaders.Cookie])
                assertNull(call.headers[HttpHeaders.Authorization])
                when (call.url.toString()) {
                    "$SITE/api/public/channel-status?hours=24" -> respond(envelope(
                        """{"channels":[{"fixed_status":0,"current_status":1},{"current_status":2},
                          {"current_status":1},{"fixed_status":10,"current_status":0}]}""",
                    ))
                    "https://api-slb.kbsfdxc.net/v1/models" -> respond("", HttpStatusCode.Unauthorized)
                    "https://api.kbsfdxc.net/v1/models" -> throw IOException("unavailable")
                    "https://api.kbsfdxc.com/v1/models" -> respond("")
                    else -> error("unexpected destination")
                }
            }
        })
        HttpClient(engine) {
            defaultRequest {
                header(HttpHeaders.Cookie, "ignored=test")
                header(HttpHeaders.Authorization, "Bearer ignored")
            }
        }.use { http ->
            val api = PublicClient(http)
            val results = RelayLine.entries.map { async { api.measure(it) } }.awaitAll()
            assertEquals(listOf(401, null, 200), results.map { it.status })
            assertEquals(listOf(true, false, true), results.map { it.reachable })
            assertEquals(
                listOf(Health.Down, Health.Unstable, Health.Normal, Health.Unknown),
                api.channelStatus().data?.models?.map { it.current },
            )
        }
    }

    @Test
    fun injectedClientCannotRedirectOrReplaceTheBearer() = runTest {
        var calls = 0
        val engine = MockEngine { call ->
            calls++
            assertEquals("$SITE/api/auth/me", call.url.toString())
            assertEquals(listOf("Bearer $JWT"), call.headers.getAll(HttpHeaders.Authorization))
            assertNull(call.headers[HttpHeaders.Cookie])
            respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "https://other.example.test/"))
        }
        HttpClient(engine) {
            defaultRequest {
                header(HttpHeaders.Cookie, "ignored=test")
                header(HttpHeaders.Authorization, "not-the-session")
            }
        }.use { http ->
            val result = http.requestJson("/api/auth/me", token = JWT) { it }
            assertTrue(result is KrillResult.Failure)
            assertEquals(1, calls)
        }
    }

    @Test
    fun creationAndBodylessRotationCannotReplayEvenFor503WithZeroRetryAfter() = runTest {
        TestServices { call ->
            assertEquals("Bearer $JWT", call.headers[HttpHeaders.Authorization])
            if (call.url.encodedPath == "/api/auth/me") return@TestServices respond(envelope(ME))
            assertEquals(HttpMethod.Post, call.method)
            val body = call.body.toByteArray()
            if (call.url.encodedPath.endsWith("/rotate")) assertTrue(body.isEmpty())
            else assertEquals("""{"name":"CI"}""", body.decodeToString())
            try {
                call.body.toByteArray()
                error("replayed a consumed request body")
            } catch (_: IOException) {
                // Expected even if the injected engine tries to read twice.
            }
            respond("", HttpStatusCode.ServiceUnavailable, headersOf(HttpHeaders.RetryAfter, "0"))
        }.use { service ->
            val account = service.account
            account.verifyAndSignIn(service.sessions.current, JWT, false)
            val failure = KrillResult.Failure(KrillError.Http(503))
            assertEquals(failure, account.postOnce("/api/tokens", buildJsonObject { put("name", "CI") }) { it })
            assertEquals(failure, account.postOnce("/api/tokens/3/rotate") { it })
            assertEquals(3, service.engine.requestHistory.size)
        }
        val oneShot = OneShotBody("single".toRequestBody())
        assertTrue(oneShot.isOneShot())
        val sink = Buffer()
        oneShot.writeTo(sink)
        assertThrows(IOException::class.java) { oneShot.writeTo(sink) }
        assertEquals("single", sink.readUtf8())
    }

    @Test
    fun productionOkHttpAdapterWrapsEveryPostIncludingZeroLengthBodies() = runTest {
        val settings = OkHttpClient.Builder().apply { configureTransport(false) }.build()
        assertFalse(settings.retryOnConnectionFailure)
        assertFalse(settings.followRedirects)
        assertFalse(settings.followSslRedirects)
        assertEquals(CookieJar.NO_COOKIES, settings.cookieJar)
        val bodies = mutableListOf<String>()
        HttpClient(OkHttp) {
            engine {
                config {
                    configureTransport(false)
                    // Stop before the network, after the real Ktor-to-OkHttp conversion.
                    addInterceptor { chain ->
                        val request = chain.request()
                        val body = requireNotNull(request.body)
                        assertTrue(body.isOneShot())
                        val buffer = Buffer()
                        body.writeTo(buffer)
                        bodies += buffer.readUtf8()
                        Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                            .code(200).message("OK").body(envelope("{}").toResponseBody()).build()
                    }
                }
            }
        }.use { http ->
            val body = buildJsonObject { put("name", "test") }
            val create = http.requestJson("/api/tokens", method = HttpMethod.Post, body = body) { Unit }
            val rotate = http.requestJson("/api/tokens/1/rotate", method = HttpMethod.Post) { Unit }
            assertEquals(KrillResult.Success(Unit), create)
            assertEquals(KrillResult.Success(Unit), rotate)
            assertEquals(listOf(body.toString(), ""), bodies)
        }
    }

    @Test
    fun publicCacheIsClearedWhenTheSessionEnds() = runTest {
        TestServices { respond(envelope("""{"channels":[]}""")) }.use { service ->
            val client = PublicClient(service.http, service.clock)
            service.sessions.onReset(client::clear)
            client.channelStatus()
            client.channelStatus()
            assertEquals(1, service.engine.requestHistory.size)
            service.sessions.clear()
            client.channelStatus()
            assertEquals(2, service.engine.requestHistory.size)
        }
    }
}
