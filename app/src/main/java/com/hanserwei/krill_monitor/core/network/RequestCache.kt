package com.hanserwei.krill_monitor.core.network

import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import kotlin.time.Duration
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** One cooldown per endpoint. Retain only the last query unless a bounded set of variants is requested. */
class RequestCache<T>(
    private val ttl: Duration,
    private val clock: TimeSource = TimeSource.Monotonic,
    private val capacity: Int = 1,
) {
    init { require(capacity > 0) }

    private data class Snapshot<T>(val response: KrillResult.Success<T>, val expiresAt: TimeMark)

    private class Entry<T> {
        val mutex = Mutex()
        @Volatile var snapshots = emptyMap<Any, Snapshot<T>>()
        var limit: KrillError.RateLimited? = null
        var retryAt: TimeMark? = null
    }

    @Volatile private var current = Entry<T>()

    suspend fun get(
        refresh: Boolean = false,
        key: Any = Unit,
        load: suspend () -> KrillResult<T>,
    ): KrillResult<T> {
        val entry = current
        return entry.mutex.withLock {
            if (entry !== current) return@withLock KrillResult.Failure(KrillError.Unauthorized)
            val cached = entry.snapshots[key]
            if (!refresh && cached != null && cached.expiresAt.hasNotPassedNow()) return@withLock cached.response
            val remaining = entry.retryAt?.let { -it.elapsedNow() }
            if (remaining != null && remaining.isPositive()) {
                val previous = checkNotNull(entry.limit)
                return@withLock KrillResult.Failure(previous.copy(retryAfter = previous.retryAfter?.let { remaining }))
            }
            val result = load()
            if (entry !== current) return@withLock KrillResult.Failure(KrillError.Unauthorized)
            when (result) {
                is KrillResult.Success -> if (ttl.isPositive()) {
                    val snapshot = Snapshot(result, clock.markNow() + ttl)
                    entry.snapshots = if (capacity == 1) mapOf(key to snapshot) else {
                        val retained = entry.snapshots - key
                        val previous = if (retained.size >= capacity) retained - retained.keys.first() else retained
                        previous + (key to snapshot)
                    }
                }
                is KrillResult.Failure -> if (result.error is KrillError.RateLimited) {
                    entry.limit = result.error
                    entry.retryAt = clock.markNow() + result.error.cooldown
                }
            }
            result
        }
    }

    internal fun lastSuccess(key: Any = Unit): T? = current.snapshots[key]?.response?.value

    /** After a mutation, force the next read even if the screen is disposed before reloading. */
    suspend fun invalidate() {
        val entry = current
        entry.mutex.withLock { entry.snapshots = emptyMap() }
    }

    fun clear() {
        current = Entry()
    }
}
