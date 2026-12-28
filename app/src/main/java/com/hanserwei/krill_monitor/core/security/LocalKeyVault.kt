package com.hanserwei.krill_monitor.core.security

import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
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
    filesDir: () -> File,
    private val sessions: SessionStore,
    private val keys: VaultKeys,
    private val clipboard: (CharArray) -> Unit,
) : AutoCloseable {
    private val directory by lazy { File(filesDir(), VAULT_DIR) }
    private val writes = Mutex()
    private val visible = MutableStateFlow<VisibleKey?>(null)
    val revealed = visible.asStateFlow()
    private var foreground = false
    private var pending: Job? = null
    private var saving: CharArray? = null
    private val listener = sessions.onReset(::lock)

    @Synchronized
    fun start() { foreground = true }

    fun stop() = reset(stopping = true)
    fun lock() = reset(stopping = false)

    private fun reset(stopping: Boolean) {
        val operation = synchronized(this) {
            if (stopping) foreground = false
            detachAndWipe()
        }
        // Cancellation handlers may call BiometricPrompt over Binder.
        operation?.cancel()
    }

    // Caller holds the monitor. Never invoke a platform callback here.
    private fun detachAndWipe(): Job? {
        val operation = pending
        pending = null
        saving?.fill('\u0000')
        saving = null
        visible.value?.chars?.fill('\u0000')
        visible.value = null
        return operation
    }

    override fun close() {
        stop()
        listener.close()
    }

    private fun VaultKey.file() = File(directory, "$userId/$keyId.bin")

    private fun VaultKey.blocked() = File(directory, "$userId/$keyId.blocked")

    // Move the old ciphertext out of the readable namespace BEFORE sending a rotation.
    // Even a process death or a timeout cannot expose the old value as the new one.
    suspend fun beginRotation(keyId: Long, session: Session): KrillResult<Boolean> = guarded {
        val id = VaultKey(requireNotNull(session.user).userId, keyId)
        writes.withLock {
            check(session === sessions.current)
            lock()
            withContext(Dispatchers.IO) {
                val path = id.file().toPath()
                if (Files.notExists(path)) false else {
                    Files.move(path, id.blocked().toPath(), StandardCopyOption.ATOMIC_MOVE)
                    true
                }
            }
        }
    }

    /** Only a definitive rejection can roll back a move made by this request. */
    suspend fun undoRotation(keyId: Long, session: Session) = guarded {
        val id = VaultKey(requireNotNull(session.user).userId, keyId)
        writes.withLock {
            withContext(Dispatchers.IO) {
                check(session === sessions.current && Files.notExists(id.file().toPath()))
                Files.move(id.blocked().toPath(), id.file().toPath(), StandardCopyOption.ATOMIC_MOVE)
                Unit
            }
        }
    }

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
    suspend fun save(keyId: Long, secret: CharArray, owner: Session = sessions.current): KrillResult<Unit> = try {
        sensitive(keyId, secret, owner) { session, id ->
            writes.withLock {
                withContext(Dispatchers.IO) {
                    val publicKey = keys.publicKey(allowCreation = directory.listFiles().isNullOrEmpty())
                    ensureActive()
                    val record = VaultCodec.seal(publicKey, id, secret)
                    secret.fill('\u0000')
                    ensureActive()
                    check(session === sessions.current)
                    id.file().replaceCiphertext(record)
                    id.blocked().delete()
                }
            }
        }
    } finally {
        secret.fill('\u0000')
    }

    suspend fun remove(keyId: Long, session: Session = sessions.current): KrillResult<Unit> = guarded {
        val id = VaultKey(requireNotNull(session.user).userId, keyId)
        writes.withLock {
            lock()
            withContext(Dispatchers.IO) {
                check(session === sessions.current)
                Files.deleteIfExists(id.file().toPath())
                Files.deleteIfExists(id.blocked().toPath())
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
            val value = checkNotNull(plain)
            val operation = currentCoroutineContext().job
            fun verify() {
                operation.ensureActive()
                check(foreground && pending === operation && sessions.current === session)
            }
            when (action) {
                VaultAction.View -> synchronized(this) {
                    verify()
                    visible.value = VisibleKey(keyId, value)
                    plain = null // lock() takes ownership
                }
                VaultAction.Copy -> withContext(Dispatchers.IO) {
                    synchronized(this@LocalKeyVault) {
                        verify()
                        saving = value // stop/reset can still wipe the buffer during IPC
                    }
                    ensureActive()
                    clipboard(value)
                }
            }
        } finally {
            plain?.fill('\u0000')
        }
    }

    private suspend fun sensitive(
        keyId: Long,
        input: CharArray? = null,
        session: Session = sessions.current,
        operation: suspend (Session, VaultKey) -> Unit,
    ): KrillResult<Unit> = guarded {
        coroutineScope {
            val id = VaultKey(requireNotNull(session.user).userId, keyId)
            val job = coroutineContext.job
            synchronized(this@LocalKeyVault) {
                check(foreground && pending == null && session === sessions.current)
                detachAndWipe()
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
