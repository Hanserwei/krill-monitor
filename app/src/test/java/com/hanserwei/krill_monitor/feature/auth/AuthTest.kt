package com.hanserwei.krill_monitor.feature.auth

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import com.hanserwei.krill_monitor.ADDRESS
import com.hanserwei.krill_monitor.ALLOWED
import com.hanserwei.krill_monitor.JWT
import com.hanserwei.krill_monitor.LOCKED_MESSAGE
import com.hanserwei.krill_monitor.LOGIN
import com.hanserwei.krill_monitor.ME
import com.hanserwei.krill_monitor.TestServices
import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.core.security.SessionState
import com.hanserwei.krill_monitor.envelope
import com.hanserwei.krill_monitor.json
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.IOException
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthTest {
    private val ok = KrillResult.Success(LoginStep.SignedIn)
    private val invalid = KrillResult.Failure(KrillError.InvalidInput)

    @Test
    fun passwordIsOnlySentInThePostAndIdentityComesFromMe() = runTest {
        TestServices { call ->
            assertEquals("www.krill-code.com", call.url.host)
            assertNull(call.headers[HttpHeaders.Cookie])
            when (call.url.encodedPath) {
                "/api/auth/login" -> {
                    assertEquals(HttpMethod.Post, call.method)
                    assertNull(call.headers[HttpHeaders.Authorization])
                    assertEquals(Json.parseToJsonElement("""{"email":"$ADDRESS","password":" test-only "}"""), call.json())
                    respond(envelope(LOGIN), headers = headersOf(HttpHeaders.SetCookie, "demo=irrelevant"))
                }
                "/api/auth/me" -> {
                    assertEquals(HttpMethod.Get, call.method)
                    assertEquals("Bearer $JWT", call.headers[HttpHeaders.Authorization])
                    respond(envelope(ME))
                }
                else -> error("unexpected endpoint")
            }
        }.use { service ->
            val result = service.auth.login(LoginMethod.Password, " $ADDRESS ", " test-only ", true)
            assertEquals(ok, result)
            assertEquals(SessionState.SignedIn(37, ADDRESS), service.sessions.state.value)
            assertEquals(JWT, service.persistence.read())
            val files = service.dir.walk().filter { it.isFile }.toList()
            assertEquals(1, files.size)
            val bytes = files.single().readBytes().decodeToString()
            for (sensitive in listOf(ADDRESS, "test-only", JWT)) {
                assertFalse(sensitive in bytes)
                assertFalse(sensitive in result.toString())
                assertFalse(sensitive in service.sessions.current.toString())
            }
        }
    }

    @Test
    fun formClearsPasswordOnErrorAndDoesNotExposeResponseText() = runTest {
        TestServices { respond("confidential-test-error", HttpStatusCode.Unauthorized) }.use { service ->
            val form = LoginForm(service.auth)
            form.switchTo(LoginMethod.Password)
            form.updateEmail(ADDRESS)
            form.input.setTextAndPlaceCursorAtEnd("example-only")
            assertTrue(form.canSubmit)
            form.submit()
            assertTrue(form.input.text.isEmpty())
            assertEquals(KrillError.Unauthorized, form.error)
            assertFalse(form.error.toString().contains("confidential-test-error"))
            assertNull(service.persistence.read())
        }
    }

    @Test
    fun meMustReturnAPositiveIdBeforePublishingOrRememberingTheSession() = runTest {
        for (data in listOf("{}", """{"id":0}""", """{"id":1,"tos_accepted":false}""", "null")) {
            TestServices { call ->
                respond(envelope(if (call.url.encodedPath == "/api/auth/me") data else LOGIN))
            }.use { service ->
                val result = service.auth.login(LoginMethod.Password, ADDRESS, "example", true)
                assertTrue(result is KrillResult.Failure)
                assertEquals(SessionState.Guest, service.sessions.state.value)
                assertNull(service.persistence.read())
            }
        }
    }

    @Test
    fun turnstileOnlyPermitsLiteralFalseFromASuccessfulSettingsResponse() = runTest {
        val cases = listOf(
            """{"turnstile_enforced":true}""", """{"turnstile_enforced":"false"}""",
            """{"turnstile_enforced":0}""", "null", "{}", "broken", "unavailable", "offline",
        )
        for (settings in cases) {
            TestServices { call ->
                assertEquals("/api/public/auth-settings", call.url.encodedPath)
                assertEquals(HttpMethod.Get, call.method)
                assertNull(call.headers[HttpHeaders.Authorization])
                when (settings) {
                    "offline" -> throw IOException("offline")
                    "unavailable" -> respond(envelope(ALLOWED), HttpStatusCode.ServiceUnavailable)
                    else -> respond(envelope(settings))
                }
            }.use { service ->
                assertEquals(KrillResult.Failure(KrillError.WebsiteRequired), service.auth.sendCode(ADDRESS))
                assertEquals(SendStatus.Ready, service.auth.sendStatus(ADDRESS))
            }
        }
    }

    @Test
    fun mutexCoversPreflightAndPostAndHonorsTheExactResendInterval() = runTest {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var requests = 0
        TestServices { call ->
            assertNull(call.headers[HttpHeaders.Authorization])
            assertNull(call.headers[HttpHeaders.Cookie])
            if (call.url.encodedPath == "/api/public/auth-settings") {
                started.complete(Unit)
                release.await()
                respond(envelope(ALLOWED))
            } else {
                assertEquals("/api/auth/login/send-code", call.url.encodedPath)
                assertEquals(HttpMethod.Post, call.method)
                assertEquals(Json.parseToJsonElement("""{"email":"$ADDRESS"}"""), call.json())
                requests++
                respond(envelope("""{"resend_after_seconds":31}"""))
            }
        }.use { service ->
            val first = async { service.auth.sendCode(" $ADDRESS ") }
            started.await()
            assertEquals(KrillResult.Failure(KrillError.SendingCode), service.auth.sendCode(ADDRESS))
            release.complete(Unit)
            assertEquals(KrillResult.Success(Unit), first.await())
            service.clock += 30.seconds
            assertEquals(SendStatus.Waiting(1.seconds), service.auth.sendStatus(ADDRESS))
            assertEquals(KrillResult.Failure(KrillError.CodeAlreadyRequested), service.auth.sendCode(ADDRESS))
            assertEquals(1, requests)
            service.clock += 1.seconds
            assertEquals(KrillResult.Success(Unit), service.auth.sendCode(ADDRESS))
            assertEquals(2, requests)
        }
    }

    @Test
    fun missingOrInvalidResendUsesNormalizedAddressForThisSession() = runTest {
        for (data in listOf("null", "{}", """{"resend_after_seconds":-1}""", """{"resend_after_seconds":"x"}""")) {
            TestServices { call ->
                respond(envelope(if (call.method == HttpMethod.Get) ALLOWED else data))
            }.use { service ->
                assertEquals(KrillResult.Success(Unit), service.auth.sendCode(ADDRESS))
                service.clock += 86_400.seconds
                val other = "other@example.test"
                assertEquals(SendStatus.Ready, service.auth.sendStatus(other))
                assertEquals(KrillResult.Success(Unit), service.auth.sendCode(other))
                assertEquals(SendStatus.UnknownInterval, service.auth.sendStatus(" ${ADDRESS.uppercase()} "))
                assertEquals(KrillResult.Failure(KrillError.CodeAlreadyRequested), service.auth.sendCode(ADDRESS))
                assertEquals(4, service.engine.requestHistory.size)
                service.sessions.clear()
                assertEquals(SendStatus.Ready, service.auth.sendStatus(ADDRESS))
            }
        }
    }

    @Test
    fun emailCodeAcceptsPastedOneToSixCharactersAndRejectsBadInputsLocally() = runTest {
        for (value in listOf("X", " 01Aa29 ")) {
            TestServices { call ->
                if (call.method == HttpMethod.Get) respond(envelope(ME))
                else {
                    assertEquals("/api/auth/login/verify", call.url.encodedPath)
                    assertEquals(
                        Json.parseToJsonElement("""{"email":"$ADDRESS","verification_code":"${value.trim()}"}"""),
                        call.json(),
                    )
                    respond(envelope(LOGIN))
                }
            }.use { service ->
                assertEquals(invalid, service.auth.sendCode("no-at"))
                for (bad in listOf("", " ", "1 2", "1234567")) {
                    assertEquals(invalid, service.auth.login(LoginMethod.Email, ADDRESS, bad, false))
                }
                assertEquals(ok, service.auth.login(LoginMethod.Email, ADDRESS, value, false))
                assertNull(service.persistence.read())
                assertEquals(2, service.engine.requestHistory.size)
            }
        }
    }

    @Test
    fun bothMethodsCanRequireTotpAndPendingCredentialsAreNeverStored() = runTest {
        for (method in LoginMethod.entries) {
            TestServices { call ->
                when (call.url.encodedPath) {
                    "/api/auth/me" -> respond(envelope(ME))
                    "/api/auth/login/totp" -> {
                        assertNull(call.headers[HttpHeaders.Authorization])
                        assertEquals(
                            Json.parseToJsonElement("""{"pending_token":"pending-test","totp_code":"012345"}"""),
                            call.json(),
                        )
                        respond(envelope(LOGIN))
                    }
                    else -> respond(envelope("""{"requires_totp":true,"pending_token":"pending-test"}"""))
                }
            }.use { service ->
                val start = service.auth.login(method, ADDRESS, "abc", true) as KrillResult.Success
                val challenge = start.value as LoginStep.Totp
                assertFalse("pending-test" in challenge.toString())
                assertNull(service.persistence.read())
                assertEquals(SessionState.Guest, service.sessions.state.value)
                for (bad in listOf("12345", "1234567", "١٢٣٤٥٦", "12x456")) {
                    assertEquals(invalid, service.auth.verifyTotp(challenge, bad, true))
                }
                assertEquals(ok, service.auth.verifyTotp(challenge, "012345", true))
                assertEquals(invalid, service.auth.verifyTotp(challenge, "012345", true))
                assertEquals(3, service.engine.requestHistory.size)
                assertEquals(JWT, service.persistence.read())
                val stored = service.dir.walk().single { it.isFile }.readBytes().decodeToString()
                for (secret in listOf("pending-test", "012345", JWT)) assertFalse(secret in stored)
            }
        }
    }

    @Test
    fun accountLockHasNoFabricatedRetryTimeAndKeepsALocalDebounce() = runTest {
        TestServices {
            respond(
                """{"success":false,"message":"$LOCKED_MESSAGE","data":{"type":"rate_limit_error"}}""",
                HttpStatusCode.TooManyRequests,
            )
        }.use { service ->
            val locked = KrillResult.Failure(KrillError.RateLimited(null, accountLocked = true))
            repeat(2) {
                assertEquals(locked, service.auth.login(LoginMethod.Password, ADDRESS, "dummy", false))
                service.clock += 30.seconds
            }
            assertEquals(1, service.engine.requestHistory.size)
            assertEquals(locked, service.auth.login(LoginMethod.Password, ADDRESS, "dummy", false))
            assertEquals(2, service.engine.requestHistory.size)
        }
    }

    @Test
    fun cancellingAnInFlightLoginLeavesNoPasswordOrSession() = runTest {
        val started = CompletableDeferred<Unit>()
        TestServices {
            started.complete(Unit)
            awaitCancellation()
        }.use { service ->
            val form = LoginForm(service.auth)
            form.switchTo(LoginMethod.Password)
            form.updateEmail(ADDRESS)
            form.input.setTextAndPlaceCursorAtEnd("example-only")
            val job = async { form.submit() }
            started.await()
            assertTrue(form.input.text.isEmpty())
            assertTrue(form.submitting)
            job.cancelAndJoin()
            assertTrue(form.input.text.isEmpty())
            assertFalse(form.busy)
            assertNull(service.sessions.current.token)
            assertNull(service.persistence.read())
        }
    }

    @Test
    fun anExplicitRetryAfterIsDecrementedWithoutBlockingOtherEndpoints() = runTest {
        TestServices { call ->
            when (call.url.encodedPath) {
                "/api/auth/login" -> respond(
                    """{"data":{"type":"rate_limit_error","message":"$LOCKED_MESSAGE"}}""",
                    HttpStatusCode.TooManyRequests,
                    headersOf(HttpHeaders.RetryAfter, "17"),
                )
                "/api/auth/login/verify" -> respond("", HttpStatusCode.BadRequest)
                else -> error("unexpected call")
            }
        }.use { service ->
            suspend fun attempt() = service.auth.login(LoginMethod.Password, ADDRESS, "dummy", false)
            assertEquals(KrillResult.Failure(KrillError.RateLimited(17.seconds, true)), attempt())
            service.clock += 6.seconds
            assertEquals(KrillResult.Failure(KrillError.RateLimited(11.seconds, true)), attempt())
            assertEquals(
                KrillResult.Failure(KrillError.Http(400)),
                service.auth.login(LoginMethod.Email, ADDRESS, "X", false),
            )
            assertEquals(2, service.engine.requestHistory.size)
        }
    }
}
