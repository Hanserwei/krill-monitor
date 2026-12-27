package com.hanserwei.krill_monitor.core.security

import kotlinx.coroutines.flow.StateFlow

/** The UI observes identity only. Session credentials stay within the session implementation. */
sealed interface SessionState {
    data object Guest : SessionState
    data class SignedIn(val displayName: String) : SessionState
}

interface SessionStore {
    val state: StateFlow<SessionState>
    suspend fun clear()
}
