package com.hanserwei.krill_monitor.feature.keys

import com.hanserwei.krill_monitor.TestServices
import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.core.security.LocalKeyVault
import com.hanserwei.krill_monitor.core.security.SessionState
import com.hanserwei.krill_monitor.core.security.VaultAction
import com.hanserwei.krill_monitor.core.security.VaultCodec
import com.hanserwei.krill_monitor.core.security.VaultKeys
import com.hanserwei.krill_monitor.envelope
import com.hanserwei.krill_monitor.feature.overview.signedIn
import com.hanserwei.krill_monitor.json
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.net.SocketTimeoutException
import java.security.KeyPairGenerator
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IssuanceTest {
    private val ok = KrillResult.Success(Unit)
    private val unavailable = KrillResult.Failure(KrillError.VaultUnavailable)
    private val issued = envelope("""{"item":{"id":9,"name":"CI","token_prefix":"test…"},"token":"new-example"}""")

    private class Device : VaultKeys {
        var secured = true
        var cancelled = false
        val attempts = mutableListOf<VaultAction>()
        override fun publicKey(allowCreation: Boolean) = pair.public.also { check(secured) }
        override fun newUnwrapCipher() = Cipher.getInstance(VaultCodec.RSA).apply {
            init(Cipher.DECRYPT_MODE, pair.private, VaultCodec.oaep)
        }
        override suspend fun authenticate(cipher: Cipher, action: VaultAction): Cipher? {
            attempts.add(action)
            return cipher.takeUnless { cancelled }
        }
    }

    private fun TestServices.vault(device: Device = Device(), copy: (CharArray) -> Unit = { error("no copy") }) =
        LocalKeyVault({ dir }, sessions, device, copy).apply { start() }

    @Test
    fun createAndRotateAreSentOnceEvenOnTimeout503OrInconsistentResponses() = runTest {
        for (rotate in listOf(false, true)) for (case in 0..3) {
            // MockEngine history excludes calls whose handler throws before responding.
            val sent = AtomicInteger()
            TestServices { request ->
                sent.incrementAndGet()
                assertEquals(HttpMethod.Post, request.method)
                assertEquals("Bearer session-a", request.headers[HttpHeaders.Authorization])
                if (rotate) {
                    assertEquals("/api/tokens/9/rotate", request.url.encodedPath)
                    assertTrue(request.body.toByteArray().isEmpty())
                } else {
                    assertEquals("/api/tokens", request.url.encodedPath)
                    assertEquals(JsonPrimitive("CI"), request.json()["name"])
                }
                when (case) {
                    0 -> throw SocketTimeoutException("timeout")
                    1 -> respond("", HttpStatusCode.ServiceUnavailable, headersOf(HttpHeaders.RetryAfter, "0"))
                    2 -> respond(envelope("""{"item":{"id":9}}"""))
                    else -> respond(envelope("""{"item":{"id":0},"token":"invalid"}"""))
                }
            }.use { service ->
                val repo = service.signedIn().keys
                service.vault().use { vault ->
                    if (rotate) assertEquals(ok, vault.save(9, "old".toCharArray()))
                    val result = if (rotate) repo.rotate(exampleKey(), vault) else repo.create(" CI ", vault)
                    assertTrue(result is KrillResult.Failure)
                    assertEquals(Issuance.Uncertain, repo.issuance.value)
                    assertTrue(repo.create("CI", vault) is KrillResult.Failure)
                    assertEquals(1, sent.get())
                    assertEquals(unavailable, vault.view(9))
                    assertEquals(unavailable, vault.copy(9))
                    assertNull(vault.revealed.value)
                }
            }
        }
    }

    @Test
    fun onlyTheLocalSaveIsRetriedAndCancellationNeverDisclosesNewKey() = runTest {
        TestServices { request ->
            assertEquals(JsonNull, request.json()["name"])
            respond(issued)
        }.use { service ->
            val repo = service.signedIn().keys
            val device = Device().apply { secured = false }
            var copies = 0
            service.vault(device) { copies++ }.use { vault ->
                assertEquals(unavailable, repo.create("  ", vault))
                assertTrue(repo.issuance.value is Issuance.RetrySave)
                assertFalse(repo.issuance.value.toString().contains("new-example"))
                assertEquals(unavailable, repo.retrySave(vault))
                assertTrue(repo.create("other", vault) is KrillResult.Failure)
                assertTrue(service.dir.walk().none { it.isFile })
                vault.stop()
                device.secured = true
                assertEquals(unavailable, repo.retrySave(vault))
                vault.start()
                val result = repo.retrySave(vault) as KrillResult.Success
                assertTrue(result.value.created)
                assertEquals(Issuance.Idle, repo.issuance.value)
                assertEquals(KrillResult.Success(listOf(9L)), vault.savedIds())
                assertEquals(1, service.engine.requestHistory.size)
                assertNull(vault.revealed.value)
                assertTrue(device.attempts.isEmpty())
                device.cancelled = true
                assertEquals(KrillResult.Failure(KrillError.AuthenticationCancelled), vault.view(9))
                assertEquals(KrillResult.Failure(KrillError.AuthenticationCancelled), vault.copy(9))
                assertEquals(0, copies)
                assertNull(vault.revealed.value)
                device.cancelled = false
                assertEquals(ok, vault.view(9))
                val shown = vault.revealed.value!!.chars
                assertArrayEquals("new-example".toCharArray(), shown)
                assertEquals(ok, vault.copy(9))
                assertTrue(shown.all { it == '\u0000' })
                assertEquals(1, copies)
                assertEquals(listOf(VaultAction.View, VaultAction.Copy, VaultAction.View, VaultAction.Copy), device.attempts)
                assertTrue(repo.retrySave(vault) is KrillResult.Failure)
            }
        }
    }

    @Test
    fun rotationBlocksExistingCopyBeforeThePostAcrossRecreationAndFailedSaves() = runTest {
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        TestServices {
            started.complete(Unit)
            finish.await()
            respond(issued)
        }.use { service ->
            val repo = service.signedIn().keys
            val device = Device()
            service.vault(device).use { vault ->
                assertEquals(ok, vault.save(9, "old".toCharArray()))
                assertEquals(ok, vault.view(9))
                val old = vault.revealed.value!!.chars
                device.secured = false
                val rotating = async { repo.rotate(exampleKey(), vault) }
                started.await()
                assertTrue(old.all { it == '\u0000' })
                assertEquals(unavailable, vault.view(9))
                assertEquals(unavailable, vault.copy(9))
                assertTrue(repo.rotate(exampleKey(), vault) is KrillResult.Failure)
                finish.complete(Unit)
                assertEquals(unavailable, rotating.await())
                assertTrue(repo.issuance.value is Issuance.RetrySave)
                assertEquals(unavailable, vault.view(9))
            }
            service.vault(device).use { next ->
                assertEquals(KrillResult.Success(emptyList<Long>()), next.savedIds())
                assertEquals(unavailable, next.copy(9))
                device.secured = true
                val saved = repo.retrySave(next) as KrillResult.Success
                assertFalse(saved.value.created)
                assertEquals(ok, next.view(9))
                assertArrayEquals("new-example".toCharArray(), next.revealed.value!!.chars)
                assertEquals(1, service.engine.requestHistory.size)
                assertTrue(service.dir.walk().none { it.extension == "blocked" })
            }
        }
    }

    @Test
    fun rejectedRotationRestoresOnlyItsOwnCopyAndConfirmedDeletesRemoveCiphertext() = runTest {
        TestServices { call ->
            if (call.url.encodedPath.endsWith("/rotate")) respond("", HttpStatusCode.Forbidden)
            else {
                assertEquals(HttpMethod.Delete, call.method)
                respond(envelope("null"))
            }
        }.use { service ->
            val repo = service.signedIn().keys
            service.vault().use { vault ->
                assertEquals(ok, vault.save(9, "old".toCharArray()))
                assertEquals(KrillResult.Failure(KrillError.Http(403)), repo.rotate(exampleKey(), vault))
                assertEquals(Issuance.Idle, repo.issuance.value)
                assertEquals(ok, vault.view(9))
                assertArrayEquals("old".toCharArray(), vault.revealed.value!!.chars)
                assertEquals(ok, repo.delete(exampleKey(), false, vault))
                assertNull(vault.revealed.value)
                assertEquals(unavailable, vault.view(9))
                assertEquals(ok, repo.delete(exampleKey(), true, vault))
                assertEquals(listOf("/api/tokens/9/rotate", "/api/tokens/9", "/api/tokens/9/destroy"),
                    service.engine.requestHistory.map { it.url.encodedPath })
            }
        }
    }

    @Test
    fun leavingThePageDoesNotLoseTheOneTimeResponseAndResetClearsTheRetry() = runTest {
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        TestServices {
            started.complete(Unit)
            finish.await()
            respond(issued)
        }.use { service ->
            val account = service.signedIn()
            val repo = account.keys
            service.sessions.onReset(account::clear).use {
                service.vault().use { vault ->
                    val request = launch { repo.create("CI", vault) }
                    started.await()
                    request.cancel()
                    vault.stop()
                    finish.complete(Unit)
                    request.join()
                    assertTrue(repo.issuance.value is Issuance.RetrySave)
                    val sessions = service.sessions
                    sessions.establish(sessions.current, "other", SessionState.SignedIn(44, "B"), false)
                    vault.start()
                    assertEquals(Issuance.Idle, repo.issuance.value)
                    assertEquals(KrillResult.Failure(KrillError.Unauthorized), repo.retrySave(vault))
                    assertEquals(KrillResult.Success(emptyList<Long>()), vault.savedIds())
                    assertEquals(1, service.engine.requestHistory.size)
                }
            }
        }
    }

    @Test
    fun onlyASuccessfulManualRefreshAcknowledgesAnUnknownResultAndNeverUnlocksTheOldKey() = runTest {
        var failList = false
        TestServices { request ->
            if (request.method == HttpMethod.Post) {
                respond(envelope("""{"item":{"id":11},"token":"unexpected-id"}"""))
            } else if (failList) respond("", HttpStatusCode.BadGateway)
            else respond(envelope("""[{"id":9}]"""))
        }.use { service ->
            val repo = service.signedIn().keys
            service.vault().use { vault ->
                assertEquals(ok, vault.save(9, "old".toCharArray()))
                assertEquals(KrillResult.Failure(KrillError.InvalidResponse), repo.rotate(exampleKey(), vault))
                repo.list(refresh = true)
                assertEquals(Issuance.Uncertain, repo.issuance.value)
                failList = true
                repo.list(manual = true)
                assertEquals(Issuance.Uncertain, repo.issuance.value)
                failList = false
                repo.list(manual = true)
                assertEquals(Issuance.Idle, repo.issuance.value)
                assertEquals(unavailable, vault.view(9))
                assertEquals(unavailable, vault.copy(11))
                assertEquals(1, service.engine.requestHistory.count { it.method == HttpMethod.Post })
            }
        }
    }

    @Test
    fun aRateLimitNeverResendsAndOnlyAnExplicitLaterCreateCanSucceed() = runTest {
        var attempts = 0
        TestServices {
            if (++attempts == 1) respond("", HttpStatusCode.TooManyRequests, headersOf(HttpHeaders.RetryAfter, "30"))
            else respond(issued)
        }.use { service ->
            val repo = service.signedIn().keys
            service.vault().use { vault ->
                repeat(2) { assertTrue((repo.create("CI", vault) as KrillResult.Failure).error is KrillError.RateLimited) }
                assertEquals(1, attempts)
                service.clock += 30.seconds
                assertEquals(1, attempts)
                assertTrue(repo.create("CI", vault) is KrillResult.Success)
                assertEquals(2, attempts)
            }
        }
    }

    @Test
    fun lateCreationCannotWriteAnotherAccountsVault() = runTest {
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        TestServices {
            started.complete(Unit)
            finish.await()
            respond(issued)
        }.use { service ->
            val account = service.signedIn()
            service.sessions.onReset(account::clear).use {
                service.vault().use { vault ->
                    val request = async { account.keys.create("CI", vault) }
                    started.await()
                    val sessions = service.sessions
                    sessions.establish(sessions.current, "next", SessionState.SignedIn(99, "Other"), false)
                    finish.complete(Unit)
                    assertEquals(KrillResult.Failure(KrillError.Unauthorized), request.await())
                    assertEquals(Issuance.Idle, account.keys.issuance.value)
                    assertTrue(service.dir.walk().none { it.isFile })
                }
            }
        }
    }

    @Test
    fun revokingAnUnsavedKeyDoesNotLoseItOnRejectionOrAllowSavingItAfterConfirmation() = runTest {
        var rejected = true
        TestServices { request ->
            when (request.method) {
                HttpMethod.Post -> respond(issued)
                HttpMethod.Delete -> if (rejected) respond("", HttpStatusCode.Forbidden) else respond(envelope("null"))
                else -> error("unexpected request")
            }
        }.use { service ->
            val repo = service.signedIn().keys
            val device = Device().apply { secured = false }
            service.vault(device).use { vault ->
                assertEquals(unavailable, repo.create("CI", vault))
                assertEquals(KrillResult.Failure(KrillError.Http(403)), repo.delete(exampleKey(), false, vault))
                assertTrue(repo.issuance.value is Issuance.RetrySave)
                rejected = false
                assertEquals(ok, repo.delete(exampleKey(), false, vault))
                assertEquals(Issuance.Idle, repo.issuance.value)
                device.secured = true
                assertEquals(KrillResult.Failure(KrillError.InvalidInput), repo.retrySave(vault))
                assertEquals(KrillResult.Success(emptyList<Long>()), vault.savedIds())
            }
        }
    }

    companion object {
        private val pair by lazy { KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair() }
    }
}
