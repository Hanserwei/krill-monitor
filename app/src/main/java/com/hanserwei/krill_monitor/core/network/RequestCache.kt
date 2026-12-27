package com.hanserwei.krill_monitor.core.network

import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import kotlin.time.Duration
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** One instance per account and query. Manual refresh bypasses the TTL but respects Retry-After. */
class RequestCache<T>(
    private val ttl: Duration,
    private val clock: TimeSource = TimeSource.Monotonic,
) {
    private val mutex = Mutex()
    private var cached: KrillResult.Success<T>? = null
    private var expiresAt: TimeMark? = null
    private var retryAt: TimeMark? = null

    suspend fun get(
        refresh: Boolean = false,
        load: suspend () -> KrillResult<T>,
    ): KrillResult<T> = mutex.withLock {
        if (!refresh && expiresAt?.hasNotPassedNow() == true) {
            cached?.let { return@withLock it }
        }
        val remaining = retryAt?.let { -it.elapsedNow() }
        if (remaining != null && remaining.isPositive()) {
            return@withLock KrillResult.Failure(KrillError.RateLimited(remaining))
        }
        val result = load()
        when (result) {
            is KrillResult.Success -> {
                cached = result
                expiresAt = clock.markNow() + ttl
            }
            is KrillResult.Failure -> if (result.error is KrillError.RateLimited) {
                retryAt = clock.markNow() + result.error.retryAfter
            }
        }
        result
    }

    suspend fun clear() = mutex.withLock {
        cached = null
        expiresAt = null
        retryAt = null
    }
}
