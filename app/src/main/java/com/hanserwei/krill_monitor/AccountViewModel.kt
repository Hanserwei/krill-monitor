package com.hanserwei.krill_monitor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.core.network.AccountClient
import com.hanserwei.krill_monitor.core.network.createKrillClient
import com.hanserwei.krill_monitor.core.security.EncryptedSessionFile
import com.hanserwei.krill_monitor.core.security.SessionState
import com.hanserwei.krill_monitor.core.security.SessionStore
import com.hanserwei.krill_monitor.core.settings.SitePreferences
import com.hanserwei.krill_monitor.feature.announcements.AnnouncementRepository
import com.hanserwei.krill_monitor.feature.auth.AuthRepository
import com.hanserwei.krill_monitor.feature.overview.OverviewRepository
import com.hanserwei.krill_monitor.feature.status.StatusRepository
import java.io.File
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class AccountViewModel(filesDir: () -> File, site: SitePreferences) : ViewModel() {
    private val http = createKrillClient(anonymous = false)
    private val anonymous = createKrillClient(anonymous = true)
    val sessions = SessionStore(EncryptedSessionFile(filesDir))
    private val account = AccountClient(http, sessions)
    val auth = AuthRepository(http, sessions, account)
    val status = StatusRepository(anonymous, site)
    val announcements = AnnouncementRepository(anonymous, site)
    // A new login replaces the whole scope even when user ID and display name are unchanged.
    class SignedInAccount(val user: SessionState.SignedIn, val overview: OverviewRepository)
    data class AccountState(val restoring: Boolean = true, val signedIn: SignedInAccount? = null)
    private val activeAccount = MutableStateFlow(AccountState())
    val state = activeAccount.asStateFlow()
    private val messages = Channel<Int>(Channel.CONFLATED)
    val notices = messages.receiveAsFlow()

    init {
        sessions.onReset(status::clear)
        sessions.onReset {
            activeAccount.value.signedIn?.overview?.clear()
            val next = sessions.current.user?.let {
                SignedInAccount(it, OverviewRepository(account, anonymous, site::deviceId))
            }
            activeAccount.update { it.copy(signedIn = next) }
        }
        viewModelScope.launch {
            sessions.invalidations.collect { messages.trySend(R.string.session_invalidated) }
        }
        viewModelScope.launch {
            val result = account.restore()
            if (result is KrillResult.Failure && result.error != KrillError.Unauthorized) {
                messages.trySend(R.string.session_restore_failed)
            }
            activeAccount.update { it.copy(restoring = false) }
        }
    }

    fun signOut() {
        viewModelScope.launch {
            if (sessions.clear() is KrillResult.Failure) messages.trySend(R.string.session_clear_failed)
        }
    }

    override fun onCleared() {
        activeAccount.value.signedIn?.overview?.clear()
        http.close()
        anonymous.close()
    }
}
