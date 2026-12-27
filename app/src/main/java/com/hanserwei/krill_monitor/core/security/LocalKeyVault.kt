package com.hanserwei.krill_monitor.core.security

import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class VisibleKey(val keyId: Long, val chars: CharArray)

/** Activity scoped. Callers supply only keyId; the account is always captured from verified state. */
internal class LocalKeyVault(
    filesDir: File,
    private val sessions: SessionStore,
    private val keys: VaultKeys,
    private val clipboard: (CharArray) -> Unit,
) : AutoCloseable {
    private val directory = File(filesDir, VAULT_DIR)
    private val writes = Mutex()
    private val visible = MutableStateFlow<VisibleKey?>(null)
    val revealed = visible.asStateFlow()
    private var foreground = false
    private var pending: Job? = null
    private var saving: CharArray? = null
    private val listener = sessions.onReset(::lock)

    @Synchronized
    fun start() { foreground = true }

    @Synchronized
    fun stop() {
        foreground = false
        lock()
    }

    @Synchronized
    fun lock() {
        pending?.cancel()
        pending = null
        saving?.fill('\u0000')
        saving = null
        visible.value?.chars?.fill('\u0000')
        visible.value = null
    }

    override fun close() {
        stop()
        listener.close()
    }

    private fun VaultKey.file() = File(directory, "$userId/$keyId.bin")

    suspend fun savedIds(): KrillResult<List<Long>> = guarded {
        val session = sessions.current
        val user = requireNotNull(session.user)
        val ids = withContext(Dispatchers.IO) {
            File(directory, user.userId.toString()).listFiles().orEmpty()
                .filter { it.extension == "bin" }
                .mapNotNull { it.nameWithoutExtension.toLongOrNull()?.takeIf { id -> id > 0 } }.sorted()
        }
        check(sessions.current === session)
        ids
    }

    /** Takes ownership of the supplied buffer, including on failure or cancellation. */
    suspend fun save(keyId: Long, secret: CharArray): KrillResult<Unit> = try {
        sensitive(keyId, secret) { session, id ->
            writes.withLock {
                withContext(Dispatchers.IO) {
                    val publicKey = keys.publicKey(allowCreation = directory.listFiles().isNullOrEmpty())
                    ensureActive()
                    val record = VaultCodec.seal(publicKey, id, secret)
                    secret.fill('\u0000')
                    ensureActive()
                    check(session === sessions.current)
                    id.file().replaceCiphertext(record)
                }
            }
        }
    } finally {
        secret.fill('\u0000')
    }

    suspend fun remove(keyId: Long): KrillResult<Unit> = guarded {
        val session = sessions.current
        val id = VaultKey(requireNotNull(session.user).userId, keyId)
        writes.withLock {
            lock()
            withContext(Dispatchers.IO) {
                check(session === sessions.current)
                Files.deleteIfExists(id.file().toPath())
            }
        }
    }

    suspend fun view(keyId: Long) = unlock(keyId, VaultAction.View)
    suspend fun copy(keyId: Long) = unlock(keyId, VaultAction.Copy)

    private suspend fun unlock(keyId: Long, action: VaultAction) = sensitive(keyId) { session, id ->
        val (record, cipher) = writes.withLock {
            withContext(Dispatchers.IO) {
                val file = id.file()
                require(file.length() in 1L..VaultCodec.MAX_RECORD.toLong())
                file.readBytes().also(VaultCodec::validate) to keys.newUnwrapCipher()
            }
        }
        val authenticated = keys.authenticate(cipher, action) ?: throw PromptCancelled()
        check(authenticated === cipher)
        var plain: CharArray? = null
        try {
            withContext(Dispatchers.IO) {
                ensureActive()
                plain = VaultCodec.open(authenticated, id, record)
            }
            val context = currentCoroutineContext()
            synchronized(this) {
                context.ensureActive()
                check(foreground && pending === context.job && sessions.current === session)
                val value = checkNotNull(plain)
                when (action) {
                    VaultAction.View -> {
                        visible.value = VisibleKey(keyId, value)
                        plain = null // lock() takes ownership
                    }
                    VaultAction.Copy -> clipboard(value)
                }
            }
        } finally {
            plain?.fill('\u0000')
        }
    }

    private suspend fun sensitive(
        keyId: Long,
        input: CharArray? = null,
        operation: suspend (Session, VaultKey) -> Unit,
    ): KrillResult<Unit> = guarded {
        coroutineScope {
            val session = sessions.current
            val id = VaultKey(requireNotNull(session.user).userId, keyId)
            val job = coroutineContext.job
            synchronized(this@LocalKeyVault) {
                check(foreground && pending == null && session === sessions.current)
                lock()
                pending = job
                saving = input
            }
            try {
                operation(session, id)
            } finally {
                synchronized(this@LocalKeyVault) {
                    if (pending === job) {
                        pending = null
                        saving = null
                    }
                }
            }
        }
    }

    private class PromptCancelled : Exception()

    private suspend fun <T> guarded(operation: suspend () -> T): KrillResult<T> = try {
        KrillResult.Success(operation())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: PromptCancelled) {
        KrillResult.Failure(KrillError.AuthenticationCancelled)
    } catch (_: Exception) {
        KrillResult.Failure(KrillError.VaultUnavailable)
    }
}
