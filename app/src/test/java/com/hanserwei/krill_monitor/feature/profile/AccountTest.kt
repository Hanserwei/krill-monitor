package com.hanserwei.krill_monitor.feature.profile

import com.hanserwei.krill_monitor.TestServices
import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.envelope
import com.hanserwei.krill_monitor.feature.overview.signedIn
import com.hanserwei.krill_monitor.json
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

internal fun <T> KrillResult<T>.success(): T {
    assertTrue("Expected success, got $this", this is KrillResult.Success)
    return (this as KrillResult.Success).value
}

private const val SETTINGS = """{"email_verification_required":true,"turnstile_enforced":false}"""

class AccountTest {
    @Test
    fun verifiedIdentityEmailAndPasswordProofsDoNotOverlap() = runTest {
        val bodies = ConcurrentLinkedQueue<Pair<String, JsonObject>>()
        TestServices { r ->
            val path = r.url.encodedPath
            if (path == "/api/public/auth-settings") {
                assertEquals(null, r.headers[HttpHeaders.Authorization])
                return@TestServices respond(envelope(SETTINGS))
            }
            assertEquals("Bearer session-a", r.headers[HttpHeaders.Authorization])
            if (path == "/api/auth/me") {
                return@TestServices respond(envelope("""{"id":37,"email":"a@b.me","linux_do_email":"u@linux.do","totp_enabled":false}"""))
            }
            assertEquals(HttpMethod.Post, r.method)
            bodies.add(path to r.json())
            respond(envelope("{}"))
        }.use {
            val repo = it.signedIn().profile
            val info = repo.info().success()
            assertEquals(false, info.totp)
            assertEquals("u@linux.do", info.linuxEmail)
            assertEquals(invalid, repo.changeEmail(info, "A@b.me", "012345"))
            assertEquals(invalid, repo.changePassword(info, false, "old", "short"))
            repo.changeEmail(info, " new@example.test ", "012345").success()
            repo.changePassword(info, true, "012345", "new-test").success()
            repo.changePassword(info, false, "old-test", "new-test").success()
            val email = bodies.remove()
            assertEquals("/api/auth/change-email", email.first)
            assertEquals(Json.parseToJsonElement("""{"email":"new@example.test","verification_code":"012345"}"""), email.second)
            for (body in listOf(
                """{"verification_code":"012345","new_password":"new-test"}""",
                """{"old_password":"old-test","new_password":"new-test"}""",
            )) {
                val (path, actual) = bodies.remove()
                assertEquals("/api/auth/change-password", path)
                assertEquals(Json.parseToJsonElement(body), actual)
            }
            assertTrue(bodies.isEmpty())
        }
    }

    @Test
    fun challengeAndRelayFailClosedAndOldSessionCannotSubmit() = runTest {
        for (settings in listOf(
            "{}",
            """{"email_verification_required":true,"turnstile_enforced":true}""",
            """{"email_verification_required":true,"turnstile_enforced":false,"turnstile_site_key":"configured"}""",
        )) {
            TestServices { r ->
                assertEquals("/api/public/auth-settings", r.url.encodedPath)
                respond(envelope(settings))
            }.use {
                val repo = it.signedIn().profile
                assertEquals(website, repo.sendCode("new@example.test"))
                assertEquals(website, repo.sendCode(null))
                val relay = AccountInfo("test@privaterelay.linux.do", null, false)
                assertEquals(invalid, repo.changePassword(relay, false, "old", "new-test"))
                it.signedIn("session-b")
                assertEquals(KrillResult.Failure(KrillError.Unauthorized), repo.enableTotp("123456"))
            }
        }
    }

    @Test
    fun independentCodeCooldownsAndTotpSetupAndEnable() = runTest {
        val paths = ConcurrentLinkedQueue<String>()
        TestServices { r ->
            val path = r.url.encodedPath
            if (path == "/api/public/auth-settings") return@TestServices respond(envelope(SETTINGS))
            paths.add(path)
            when (path) {
                "/api/auth/change-email/send-code" -> assertEquals(JsonPrimitive("new@example.test"), r.json()["email"])
                "/api/auth/change-password/send-code" -> assertTrue(r.json().isEmpty())
                "/api/auth/totp/setup" -> {
                    assertTrue(r.body.toByteArray().isEmpty())
                    return@TestServices respond(envelope("""{"secret":"EXAMPLE","otpauth_uri":"otpauth://totp/test"}"""))
                }
                "/api/auth/totp/enable" -> assertEquals(JsonPrimitive("012345"), r.json()["totp_code"])
                else -> error(path)
            }
            respond(envelope("""{"resend_after_seconds":30}"""))
        }.use {
            val repo = it.signedIn().profile
            repo.sendCode("new@example.test").success()
            assertEquals(KrillResult.Failure(KrillError.CodeAlreadyRequested), repo.sendCode("another@example.test"))
            repo.sendCode(null).success()
            it.clock += 30.seconds
            repo.sendCode(null).success()
            val setup = repo.startTotp().success()
            assertEquals("EXAMPLE", setup.secret)
            assertFalse(setup.toString().contains("EXAMPLE"))
            assertEquals(invalid, repo.enableTotp("12345a"))
            repo.enableTotp("012345").success()
            assertEquals(5, paths.size)
        }
    }

    @Test
    fun alertAllFiveWireValuesAndResetSemantics() = runTest {
        val updates = ConcurrentLinkedQueue<JsonObject>()
        TestServices { r ->
            assertEquals("/api/balance-alert", r.url.encodedPath)
            if (r.method == HttpMethod.Get) {
                respond(envelope("""{"method":4,"amount":"0.00","url":"https://example.test/h","webhook_paused":true}"""))
            } else {
                assertEquals(HttpMethod.Put, r.method)
                updates.add(r.json())
                respond(envelope("{}"))
            }
        }.use {
            val repo = it.signedIn().profile
            val initial = repo.balanceAlert().success()
            assertEquals(AlertMethod.DingTalk, initial.method)
            assertEquals("0", initial.amount)
            assertTrue(initial.paused)
            for ((id, method) in AlertMethod.entries.withIndex()) {
                val address = if (method == AlertMethod.Email) "" else "https://hooks.example.test/send?key=example"
                repo.saveAlert(BalanceAlert(method, "2.75", address)).success()
                val body = updates.remove()
                assertEquals(JsonPrimitive(id), body["method"])
                assertEquals(JsonPrimitive(if (id == 0) "0" else "2.75"), body["amount"])
                assertEquals(if (id < 2) JsonNull else JsonPrimitive(address), body["url"])
            }
            repo.saveAlert(BalanceAlert(AlertMethod.Email, "0", "a@b.me")).success()
            assertEquals(JsonPrimitive("a@b.me"), updates.remove()["url"])
            for (address in listOf("", "https://", "http://invalid", "https://user@example.test/")) {
                assertEquals(invalid, repo.saveAlert(BalanceAlert(AlertMethod.WeCom, "2", address)))
            }
            for (amount in listOf("NaN", "-1", "", "1e3000")) {
                assertEquals(invalid, repo.saveAlert(BalanceAlert(AlertMethod.Email, amount, "")))
            }
            assertTrue(updates.isEmpty())
        }
    }

    @Test
    fun unknownAlertNeverClobbersSettingsAnd429IsSharedAcrossForms() = runTest {
        var writes = 0
        TestServices { r ->
            if (r.method == HttpMethod.Get) respond(envelope("""{"method":6}"""))
            else { writes++; respond("", HttpStatusCode.TooManyRequests) }
        }.use {
            val repo = it.signedIn().profile
            assertEquals(KrillResult.Failure(KrillError.InvalidResponse), repo.balanceAlert())
            repeat(2) {
                val failure = repo.saveAlert(BalanceAlert(AlertMethod.Off, "", "")) as KrillResult.Failure
                assertTrue(failure.error is KrillError.RateLimited)
            }
            assertEquals(1, writes)
        }
    }
}
