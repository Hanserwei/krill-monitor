package com.hanserwei.krill_monitor.core.model

import kotlin.time.Duration

sealed interface KrillResult<out T> {
    data class Success<T>(val value: T) : KrillResult<T>
    data class Failure(val error: KrillError) : KrillResult<Nothing>
}

sealed interface KrillError {
    data object Offline : KrillError
    data object Unauthorized : KrillError
    data object InvalidResponse : KrillError
    data class RateLimited(val retryAfter: Duration) : KrillError
    data class Http(val status: Int) : KrillError
    data object AuthenticationCancelled : KrillError
    data object VaultUnavailable : KrillError
}
