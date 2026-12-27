package com.hanserwei.krill_monitor.core.security

import com.hanserwei.krill_monitor.ADDRESS
import com.hanserwei.krill_monitor.ALLOWED
import com.hanserwei.krill_monitor.JWT
import com.hanserwei.krill_monitor.ME
import com.hanserwei.krill_monitor.TestServices
import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.core.network.AccountClient
import com.hanserwei.krill_monitor.core.network.RequestCache
import com.hanserwei.krill_monitor.envelope
import com.hanserwei.krill_monitor.feature.auth.SendStatus
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionStoreTest {
    @Test
    fun restoreVerifiesMeAndOptingOutRemovesAnOlderRememberedToken() = runTest {
        TestServices { call ->
            assertEquals("/api/auth/me", call.url.encodedPath)
            assertEquals("Bearer $JWT", call.headers[HttpHeaders.Authorization])
            respond(envelope(ME))
        }.use { service ->
            service.persistence.write(JWT)
            val first = service.dir.walk().single { it.isFile }.readBytes()
            service.persistence.write(JWT)
            val second = service.dir.walk().single { it.isFile }.readBytes()
            assertFalse(first.contentEquals(second))
            assertEquals(SessionState.Guest, service.sessions.state.value)
            assertEquals(KrillResult.Success(Unit), service.account.restore())
            assertEquals(SessionState.SignedIn(37, ADDRESS), service.sessions.state.value)
            assertEquals(1, service.engine.requestHistory.size)
            val next = SessionStore(service.persistence)
            AccountClient(service.http, next).verifyAndSignIn(next.current, JWT, remember = false)
            assertNull(service.persistence.read())
            assertEquals(JWT, next.current.token)
            next.clear()
            assertNull(next.current.token)
            assertEquals(SessionState.Guest, next.state.value)
        }
    }

    @Test
    fun corruptedSessionNeverHitsTheNetworkOrReachesTheUi() = runTest {
        TestServices { error("invalid file must not trigger a request") }.use { service ->
            service.persistence.write(JWT)
            val file = service.dir.walk().single { it.isFile }
            val data = file.readBytes()
            data[data.lastIndex] = (data.last().toInt() xor 1).toByte()
            file.writeBytes(data)
            assertEquals(KrillResult.Failure(KrillError.SessionUnavailable), service.account.restore())
            assertFalse(file.exists())
            assertEquals(SessionState.Guest, service.sessions.state.value)
        }
    }

    @Test
    fun authenticated401ImmediatelyResetsMemoryDiskCooldownAndInFlightCache() = runTest {
        TestServices { call ->
            when (call.url.encodedPath) {
                "/api/auth/me" -> respond(envelope(ME))
                "/api/public/auth-settings" -> respond(envelope(ALLOWED))
                "/api/auth/login/send-code" -> respond(envelope("{}"))
                else -> {
                    assertEquals("Bearer $JWT", call.headers[HttpHeaders.Authorization])
                    respond("untrusted text", HttpStatusCode.Unauthorized)
                }
            }
        }.use { service ->
            val sessions = service.sessions
            val cache = RequestCache<String>(5.minutes)
            sessions.onReset(cache::clear)
            service.account.verifyAndSignIn(sessions.current, JWT, true)
            cache.get { KrillResult.Success("previous") }
            service.auth.sendCode(ADDRESS)
            assertEquals(SendStatus.UnknownInterval, service.auth.sendStatus(ADDRESS))
            val result = cache.get(refresh = true) { service.account.get("/api/tokens") { "private" } }
            assertEquals(KrillResult.Failure(KrillError.Unauthorized), result)
            assertEquals(Unit, sessions.invalidations.first())
            assertNull(sessions.current.token)
            assertNull(service.persistence.read())
            assertEquals(SessionState.Guest, sessions.state.value)
            assertEquals(SendStatus.Ready, service.auth.sendStatus(ADDRESS))
            assertEquals(KrillResult.Success("new"), cache.get { KrillResult.Success("new") })
            assertEquals(result, service.account.get("/api/tokens") { error("cannot read without a session") })
            assertEquals(4, service.engine.requestHistory.size)
        }
    }

    @Test
    fun logoutAndLate401CannotRepopulateOrInvalidateNextSession() = runTest {
        val pending = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        TestServices { call ->
            if (call.url.encodedPath == "/api/auth/me") respond(envelope(ME))
            else {
                pending.complete(Unit)
                resume.await()
                respond("", HttpStatusCode.Unauthorized)
            }
        }.use { service ->
            val sessions = service.sessions
            service.account.verifyAndSignIn(sessions.current, JWT, true)
            val old = async { service.account.get("/api/old") { it } }
            pending.await()
            sessions.clear()
            assertNull(service.persistence.read())
            assertNull(sessions.current.token)
            service.account.verifyAndSignIn(sessions.current, "other-session", true)
            resume.complete(Unit)
            assertTrue(old.await() is KrillResult.Failure)
            assertEquals("other-session", sessions.current.token)
            assertEquals("other-session", service.persistence.read())
        }
    }

    @Test
    fun expiredRememberedLoginIsErasedBeforeAnySignedInStateIsPublished() = runTest {
        TestServices { respond("", HttpStatusCode.Unauthorized) }.use { service ->
            service.persistence.write(JWT)
            assertEquals(KrillResult.Failure(KrillError.Unauthorized), service.account.restore())
            assertNull(service.persistence.read())
            assertEquals(SessionState.Guest, service.sessions.state.value)
            assertEquals(Unit, service.sessions.invalidations.first())
        }
    }
}
