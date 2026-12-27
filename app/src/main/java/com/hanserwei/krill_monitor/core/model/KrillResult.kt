package com.hanserwei.krill_monitor.core.model

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

sealed interface KrillResult<out T> {
    data class Success<T>(val value: T) : KrillResult<T> {
        // A successful response may contain a bearer token or a one-time secret.
        override fun toString() = "Success"
    }
    data class Failure(val error: KrillError) : KrillResult<Nothing>
}

sealed interface KrillError {
    data object Offline : KrillError
    data object Unauthorized : KrillError
    data object InvalidResponse : KrillError
    data object ResponseTooLarge : KrillError
    data class RateLimited(val retryAfter: Duration?, val accountLocked: Boolean = false) : KrillError {
        // A local debounce is never displayed as a server-provided retry time.
        val cooldown get() = retryAfter ?: 60.seconds
    }
    data class Http(val status: Int) : KrillError
    data object WebsiteRequired : KrillError
    data object InvalidInput : KrillError
    data object SendingCode : KrillError
    data object CodeAlreadyRequested : KrillError
    data object SessionUnavailable : KrillError
    data object AuthenticationCancelled : KrillError
    data object VaultUnavailable : KrillError
}

internal data class Section<T>(val data: T? = null, val error: KrillError? = null) {
    fun merge(result: KrillResult<T>): Section<T> = when (result) {
        is KrillResult.Success -> Section(result.value)
        is KrillResult.Failure -> Section(data.takeUnless { result.error == KrillError.Unauthorized }, result.error)
    }
}
