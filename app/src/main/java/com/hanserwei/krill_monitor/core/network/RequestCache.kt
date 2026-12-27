package com.hanserwei.krill_monitor.core.network

import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import kotlin.time.Duration
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** One instance per query. A reset swaps out the whole entry without waiting for a pending load. */
class RequestCache<T>(
    private val ttl: Duration,
    private val clock: TimeSource = TimeSource.Monotonic,
) {
    private class Entry<T> {
        val mutex = Mutex()
        var cached: KrillResult.Success<T>? = null
        var expiresAt: TimeMark? = null
        var limit: KrillError.RateLimited? = null
        var retryAt: TimeMark? = null
    }

    @Volatile private var current = Entry<T>()

    suspend fun get(
        refresh: Boolean = false,
        load: suspend () -> KrillResult<T>,
    ): KrillResult<T> {
        val entry = current
        return entry.mutex.withLock {
            if (entry !== current) return@withLock KrillResult.Failure(KrillError.Unauthorized)
            if (!refresh && entry.expiresAt?.hasNotPassedNow() == true) {
                entry.cached?.let { return@withLock it }
            }
            val remaining = entry.retryAt?.let { -it.elapsedNow() }
            if (remaining != null && remaining.isPositive()) {
                val previous = checkNotNull(entry.limit)
                return@withLock KrillResult.Failure(previous.copy(retryAfter = previous.retryAfter?.let { remaining }))
            }
            val result = load()
            if (entry !== current) return@withLock KrillResult.Failure(KrillError.Unauthorized)
            when (result) {
                is KrillResult.Success -> {
                    entry.cached = result
                    entry.expiresAt = clock.markNow() + ttl
                }
                is KrillResult.Failure -> if (result.error is KrillError.RateLimited) {
                    entry.limit = result.error
                    entry.retryAt = clock.markNow() + result.error.cooldown
                }
            }
            result
        }
    }

    fun clear() {
        current = Entry()
    }
}
