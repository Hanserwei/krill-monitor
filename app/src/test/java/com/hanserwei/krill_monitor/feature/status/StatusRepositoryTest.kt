package com.hanserwei.krill_monitor.feature.status

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.hanserwei.krill_monitor.JWT
import com.hanserwei.krill_monitor.ME
import com.hanserwei.krill_monitor.TestServices
import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.network.ChannelPeriod
import com.hanserwei.krill_monitor.core.network.LineResult
import com.hanserwei.krill_monitor.core.network.PublicClient
import com.hanserwei.krill_monitor.core.network.RelayLine
import com.hanserwei.krill_monitor.core.network.SITE
import com.hanserwei.krill_monitor.core.network.fastest
import com.hanserwei.krill_monitor.core.settings.SitePreferences
import com.hanserwei.krill_monitor.envelope
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StatusRepositoryTest {
    @get:Rule val temp = TemporaryFolder()

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun probesRunTogetherAndReportEachResponseWithoutWaitingForTheHangingLine() = runTest {
        val engine = MockEngine(MockEngineConfig().apply {
            dispatcher = StandardTestDispatcher(testScheduler)
            addHandler { request ->
                when (request.url.host) {
                    "api-slb.kbsfdxc.net" -> { delay(12_000); respond("") }
                    "api.kbsfdxc.net" -> { delay(80); respond("", HttpStatusCode.Unauthorized) }
                    else -> { delay(25); throw IOException("offline") }
                }
            }
        })
        HttpClient(engine).use { http ->
            val complete = mutableListOf<RelayLine>()
            val results = PublicClient(http, testScheduler.timeSource).measureAll { line, _ -> complete.add(line) }
            assertEquals(listOf(RelayLine.Cdn, RelayLine.Overseas, RelayLine.Domestic), complete)
            assertEquals(LineResult(null, 6000, timedOut = true), results[RelayLine.Domestic])
            assertEquals(LineResult(null, 25), results[RelayLine.Cdn])
            assertEquals(LineResult(401, 80), results[RelayLine.Overseas])
            assertEquals(6000L, testScheduler.currentTime)
            assertEquals(RelayLine.Overseas, results.fastest())
        }
    }

    @Test
    fun httpErrorsAndSocketTimeoutNeverWinEvenWhenFasterThanAHealthyEndpoint() = runTest {
        val engine = MockEngine(MockEngineConfig().apply {
            dispatcher = StandardTestDispatcher(testScheduler)
            addHandler { request ->
                when (request.url.host) {
                    "api-slb.kbsfdxc.net" -> respond("", HttpStatusCode.TooManyRequests)
                    "api.kbsfdxc.net" -> throw SocketTimeoutException()
                    else -> throw IllegalStateException("closed engine")
                }
            }
        })
        HttpClient(engine).use { http ->
            val results = PublicClient(http).measureAll()
            assertNull(results.fastest())
            assertEquals(429, results[RelayLine.Domestic]?.status)
            assertTrue(results.getValue(RelayLine.Overseas).timedOut)
            assertFalse(results.getValue(RelayLine.Cdn).timedOut)
            assertEquals(RelayLine.Cdn, (results + (RelayLine.Cdn to LineResult(200, 500))).fastest())
        }
        assertEquals(
            RelayLine.Overseas,
            mapOf(RelayLine.Domestic to LineResult(200, 17), RelayLine.Overseas to LineResult(401, 15)).fastest(),
        )
    }

    @Test(expected = CancellationException::class)
    fun externalCancellationIsNotConvertedToNetworkFailure() = runTest {
        HttpClient(MockEngine(MockEngineConfig().apply {
            dispatcher = StandardTestDispatcher(testScheduler)
            addHandler { throw CancellationException("left status") }
        })).use { http -> PublicClient(http).measure(RelayLine.Cdn) }
    }

    @Test
    fun guestRequestsUseOnlyAllowedGetsAndPersistOnlyTheLastSuccessfulWinner() = runTest {
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) { temp.root.resolve("site.preferences_pb") }
        val injected = listOf(HttpHeaders.Authorization, HttpHeaders.Cookie, "X-API-Key", "X-Device-Id", "X-Turnstile-Token")
        var offline = false
        val engine = MockEngine(MockEngineConfig().apply {
            dispatcher = StandardTestDispatcher(testScheduler)
            addHandler { request ->
                assertEquals(HttpMethod.Get, request.method)
                for (name in injected) assertNull(request.headers[name])
                when (request.url.toString()) {
                    "$SITE/api/public/model-pricing" -> if (offline) respond("", HttpStatusCode.Unauthorized)
                        else respond(envelope("""[{"model_name":"demo","model_type":"text","billing_mode":"token"}]"""))
                    "$SITE/api/public/channel-status?hours=24",
                    "$SITE/api/public/channel-status?hours=72",
                    "$SITE/api/public/channel-status?hours=168" -> respond(envelope("""{"channels":[]}"""))
                    "https://api-slb.kbsfdxc.net/v1/models" -> respond("", HttpStatusCode.BadGateway)
                    "https://api.kbsfdxc.net/v1/models" -> respond("", HttpStatusCode.Forbidden)
                    "https://api.kbsfdxc.com/v1/models" ->
                        respond("", if (offline) HttpStatusCode.ServiceUnavailable else HttpStatusCode.Unauthorized)
                    else -> error("unexpected destination")
                }
            }
        })
        HttpClient(engine) {
            defaultRequest { injected.forEach { header(it, "ignored") } }
        }.use { http ->
            val repo = StatusRepository(http, SitePreferences(store))
            assertNull(repo.fastestLine.first())
            ChannelPeriod.entries.forEach { assertNull(repo.client.channelStatus(it).error) }
            val models = repo.prices().data
            assertEquals("demo", models?.single()?.name)
            assertEquals(models, repo.prices().data)
            assertEquals(LineRecommendation(RelayLine.Cdn), repo.testLines { _, _ -> })
            assertEquals(7, engine.requestHistory.size)
            assertEquals(RelayLine.Cdn, SitePreferences(store).fastestLine.first())
            offline = true
            assertNull(repo.testLines { _, _ -> }.line)
            assertEquals(RelayLine.Cdn, repo.fastestLine.first())
            val fallback = repo.prices(refresh = true)
            assertEquals(KrillError.Unauthorized, fallback.error)
            assertEquals(models, fallback.data)
        }
    }

    @Test
    fun activeAccountIsNeitherSentNorExpiredByAnAnonymous401() = runTest {
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) { temp.root.resolve("site.preferences_pb") }
        TestServices { request ->
            if (request.url.encodedPath == "/api/auth/me") {
                assertEquals("Bearer $JWT", request.headers[HttpHeaders.Authorization])
                return@TestServices respond(envelope(ME))
            }
            assertNull(request.headers[HttpHeaders.Authorization])
            assertNull(request.headers[HttpHeaders.Cookie])
            assertNull(request.headers["X-Device-Id"])
            respond("", HttpStatusCode.Unauthorized)
        }.use { service ->
            service.account.verifyAndSignIn(service.sessions.current, JWT, false)
            val repo = StatusRepository(service.http, SitePreferences(store))
            assertNull(repo.client.channelStatus().data)
            assertNull(repo.prices().data)
            val response = repo.client.measureAll()
            assertTrue(response.values.all { it.reachable })
            assertEquals(JWT, service.sessions.current.token)
        }
    }
}
