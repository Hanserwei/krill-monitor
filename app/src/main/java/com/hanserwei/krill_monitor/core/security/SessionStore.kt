package com.hanserwei.krill_monitor.core.security

import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import java.util.concurrent.CopyOnWriteArraySet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface SessionState {
    data object Guest : SessionState
    data class SignedIn(val userId: Long, val displayName: String) : SessionState {
        init { require(userId > 0) }
    }
}

/** Only a successful /api/auth/me exchange can publish an identity. Never serialize this snapshot. */
internal class Session(val token: String? = null, val user: SessionState.SignedIn? = null)

internal interface SessionPersistence {
    fun read(): String?
    fun write(token: String)
    fun erase()
}

internal class SessionStore(private val persistence: SessionPersistence) {
    private val lock = Mutex()
    private val resets = CopyOnWriteArraySet<() -> Unit>()
    private val mutableState = MutableStateFlow<SessionState>(SessionState.Guest)
    private val expired = Channel<Unit>(Channel.CONFLATED)
    val state = mutableState.asStateFlow()
    val invalidations = expired.receiveAsFlow()

    @Volatile
    var current = Session()
        private set

    fun onReset(clear: () -> Unit): AutoCloseable {
        resets.add(clear)
        return AutoCloseable { resets.remove(clear) }
    }

    suspend fun remembered(): KrillResult<String?> = lock.withLock {
        storage { persistence.read() }
    }

    suspend fun establish(
        expected: Session,
        token: String,
        user: SessionState.SignedIn,
        remember: Boolean,
    ): KrillResult<Unit> = lock.withLock {
        if (current !== expected) return KrillResult.Failure(KrillError.Unauthorized)
        // Finish the disk and memory commit as a unit if the login screen is disposed.
        withContext(NonCancellable) {
            val saved = storage {
                if (remember) persistence.write(token) else persistence.erase()
            }
            if (saved is KrillResult.Success) {
                current = Session(token, user)
                resets.forEach { it() }
                mutableState.value = user
            }
            saved
        }
    }

    /** A late 401 belonging to an older request must never sign out the next account. */
    suspend fun clear(expiredSession: Session? = null): KrillResult<Unit> = withContext(NonCancellable) {
        lock.withLock {
            if (expiredSession != null && current !== expiredSession) return@withLock KrillResult.Success(Unit)
            current = Session()
            resets.forEach { it() }
            mutableState.value = SessionState.Guest
            if (expiredSession != null) expired.trySend(Unit)
            storage { persistence.erase() }
        }
    }

    private suspend fun <T> storage(block: () -> T): KrillResult<T> = try {
        withContext(Dispatchers.IO) { KrillResult.Success(block()) }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        KrillResult.Failure(KrillError.SessionUnavailable)
    }
}
