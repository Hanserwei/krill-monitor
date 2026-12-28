package com.hanserwei.krill_monitor.core.security

import com.hanserwei.krill_monitor.JWT
import com.hanserwei.krill_monitor.ME
import com.hanserwei.krill_monitor.TestServices
import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.envelope
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import java.io.File
import java.security.GeneralSecurityException
import java.security.KeyPairGenerator
import javax.crypto.Cipher
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalKeyVaultTest {
    private val unavailable = KrillResult.Failure(KrillError.VaultUnavailable)
    private val ok = KrillResult.Success(Unit)

    /** Only the Android Keystore boundary is replaced. The actual RSA and GCM codecs still run. */
    private class TestKeys : VaultKeys {
        val attempts = mutableListOf<Pair<VaultAction, Cipher>>()
        var prompt: suspend (Cipher) -> Cipher? = { it }
        override fun publicKey(allowCreation: Boolean) = pair.public
        override fun newUnwrapCipher(): Cipher = Cipher.getInstance(VaultCodec.RSA).apply {
            init(Cipher.DECRYPT_MODE, pair.private, VaultCodec.oaep)
        }
        override suspend fun authenticate(cipher: Cipher, action: VaultAction): Cipher? {
            attempts.add(action to cipher)
            return prompt(cipher)
        }
    }

    @Test
    fun randomizedSealingRoundTripsUtf8AndAuthenticatesBothIds() {
        val keys = TestKeys()
        val id = VaultKey(31, 7)
        val secret = "示例-test-value".toCharArray()
        val first = VaultCodec.seal(pair.public, id, secret)
        val second = VaultCodec.seal(pair.public, id, secret)
        assertFalse(first.contentEquals(second))
        assertFalse(first.decodeToString().contains(secret.concatToString()))
        assertArrayEquals(secret, VaultCodec.open(keys.newUnwrapCipher(), id, first))
        for (other in listOf(VaultKey(3, 17), VaultKey(31, 8), VaultKey(32, 7))) {
            assertThrows(GeneralSecurityException::class.java) { VaultCodec.open(keys.newUnwrapCipher(), other, first) }
        }
        assertThrows(IllegalArgumentException::class.java) { VaultKey(0, 1) }
        assertThrows(IllegalArgumentException::class.java) { VaultKey(1, -1) }
        assertThrows(IllegalArgumentException::class.java) { VaultCodec.validate(byteArrayOf(1)) }
        assertThrows(IllegalArgumentException::class.java) { VaultCodec.validate(first.clone().apply { this[0] = 0 }) }
        assertThrows(IllegalArgumentException::class.java) { VaultCodec.validate(ByteArray(VaultCodec.MAX_RECORD + 1)) }
        val modified = first.clone()
        modified[modified.lastIndex] = (modified.last().toInt() xor 1).toByte()
        assertThrows(GeneralSecurityException::class.java) { VaultCodec.open(keys.newUnwrapCipher(), id, modified) }
    }

    @Test
    fun viewAndCopyNeedDifferentAuthenticatedCiphersAndWipeTheirBuffers() = runTest {
        TestServices { respond(envelope(ME)) }.use { service ->
            val keys = TestKeys()
            var copied: CharArray? = null
            LocalKeyVault({ service.dir }, service.sessions, keys) {
                assertArrayEquals("example".toCharArray(), it)
                copied = it
            }.use { vault ->
                vault.start()
                val guest = "example".toCharArray()
                assertEquals(unavailable, vault.save(9, guest))
                assertTrue(guest.all { it == '\u0000' })
                service.account.verifyAndSignIn(service.sessions.current, JWT, false)
                val secret = "example".toCharArray()
                assertEquals(ok, vault.save(9, secret))
                assertTrue(secret.all { it == '\u0000' })
                assertEquals(ok, vault.view(9))
                val viewed = vault.revealed.value!!.chars
                assertArrayEquals("example".toCharArray(), viewed)
                assertEquals(ok, vault.copy(9))
                assertTrue(viewed.all { it == '\u0000' })
                assertTrue(copied!!.all { it == '\u0000' })
                assertNull(vault.revealed.value)
                assertEquals(listOf(VaultAction.View, VaultAction.Copy), keys.attempts.map { it.first })
                assertNotSame(keys.attempts[0].second, keys.attempts[1].second)
                keys.prompt = { null }
                copied = null
                assertEquals(KrillResult.Failure(KrillError.AuthenticationCancelled), vault.copy(9))
                assertNull(copied)
                keys.prompt = { keys.newUnwrapCipher() }
                assertEquals(unavailable, vault.view(9))
                assertNull(vault.revealed.value)
            }
        }
    }

    @Test
    fun directoryResolutionIsLazyAndPlatformCallbacksRunOutsideTheMonitor() = runTest {
        TestServices { respond(envelope(ME)) }.use { service ->
            service.account.verifyAndSignIn(service.sessions.current, JWT, false)
            val caller = Thread.currentThread()
            var resolved = false
            val keys = TestKeys()
            lateinit var vault: LocalKeyVault
            vault = LocalKeyVault({
                assertNotSame(caller, Thread.currentThread())
                resolved = true
                service.dir
            }, service.sessions, keys) {
                assertFalse(Thread.holdsLock(vault))
                assertNotSame(caller, Thread.currentThread())
            }
            vault.use {
                vault.start()
                assertFalse(resolved)
                assertEquals(ok, vault.save(7, "test".toCharArray()))
                assertTrue(resolved)
                assertEquals(ok, vault.copy(7))
                val started = CompletableDeferred<Unit>()
                val cancelled = CompletableDeferred<Boolean>()
                keys.prompt = {
                    suspendCancellableCoroutine { continuation ->
                        continuation.invokeOnCancellation { cancelled.complete(Thread.holdsLock(vault)) }
                        started.complete(Unit)
                    }
                }
                val request = async { vault.view(7) }
                started.await()
                vault.stop()
                assertFalse(cancelled.await())
                request.join()
                assertTrue(request.isCancelled)
            }
        }
    }

    @Test
    fun verifiedAccountsCannotReadOrRemoveEachOthersRecordsEvenAfterFileSubstitution() = runTest {
        var user = 37L
        TestServices { respond(envelope("""{"id":$user}""")) }.use { service ->
            val sessions = service.sessions
            LocalKeyVault({ service.dir }, sessions, TestKeys()) { error("no copying") }.use { vault ->
                vault.start()
                service.account.verifyAndSignIn(sessions.current, JWT, false)
                vault.save(4, "first".toCharArray())
                assertEquals(ok, vault.view(4))
                val previous = vault.revealed.value!!.chars
                sessions.clear()
                assertTrue(previous.all { it == '\u0000' })
                assertNull(vault.revealed.value)
                assertEquals(unavailable, vault.view(4))
                user = 38
                service.account.verifyAndSignIn(sessions.current, "second-user", false)
                assertEquals(KrillResult.Success(emptyList<Long>()), vault.savedIds())
                assertEquals(unavailable, vault.view(4))
                assertEquals(ok, vault.save(4, "second".toCharArray()))
                val first = File(service.dir, "$VAULT_DIR/37/4.bin")
                val second = File(service.dir, "$VAULT_DIR/38/4.bin")
                first.copyTo(second, overwrite = true)
                assertEquals(unavailable, vault.view(4))
                assertEquals(ok, vault.remove(4))
                assertTrue(first.exists())
                assertFalse(second.exists())
                sessions.clear()
                user = 37
                service.account.verifyAndSignIn(sessions.current, JWT, false)
                assertEquals(ok, vault.view(4))
                assertArrayEquals("first".toCharArray(), vault.revealed.value!!.chars)
            }
        }
    }

    @Test
    fun backgroundCancelsPendingPromptAnd401ErasesVisiblePlaintext() = runTest {
        TestServices { call ->
            if (call.url.encodedPath == "/api/auth/me") respond(envelope(ME))
            else respond("", HttpStatusCode.Unauthorized)
        }.use { service ->
            service.account.verifyAndSignIn(service.sessions.current, JWT, true)
            val keys = TestKeys()
            val started = CompletableDeferred<Unit>()
            keys.prompt = { started.complete(Unit); awaitCancellation() }
            LocalKeyVault({ service.dir }, service.sessions, keys) { error("must never copy") }.use { vault ->
                vault.start()
                assertEquals(ok, vault.save(19, "only-local".toCharArray()))
                val opening = async { vault.copy(19) }
                started.await()
                vault.stop()
                opening.join()
                assertTrue(opening.isCancelled)
                assertEquals(unavailable, vault.view(19))
                keys.prompt = { it }
                vault.start()
                assertEquals(ok, vault.view(19))
                val visible = vault.revealed.value!!.chars
                vault.stop()
                assertTrue(visible.all { it == '\u0000' })
                vault.start()
                assertEquals(ok, vault.view(19))
                val visibleAgain = vault.revealed.value!!.chars
                service.account.get("/api/tokens") { it }
                assertTrue(visibleAgain.all { it == '\u0000' })
                assertNull(vault.revealed.value)
                assertNull(service.persistence.read())
                assertTrue(File(service.dir, "$VAULT_DIR/37/19.bin").exists())
            }
        }
    }

    companion object {
        private val pair by lazy { KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair() }
    }
}
