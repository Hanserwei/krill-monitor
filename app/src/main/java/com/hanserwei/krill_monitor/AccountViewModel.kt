package com.hanserwei.krill_monitor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.core.network.AccountClient
import com.hanserwei.krill_monitor.core.network.PublicClient
import com.hanserwei.krill_monitor.core.network.createKrillClient
import com.hanserwei.krill_monitor.core.security.EncryptedSessionFile
import com.hanserwei.krill_monitor.core.security.SessionStore
import com.hanserwei.krill_monitor.core.settings.SitePreferences
import com.hanserwei.krill_monitor.feature.announcements.AnnouncementRepository
import com.hanserwei.krill_monitor.feature.auth.AuthRepository
import com.hanserwei.krill_monitor.feature.overview.OverviewRepository
import java.io.File
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

internal class AccountViewModel(filesDir: File, site: SitePreferences) : ViewModel() {
    private val http = createKrillClient(anonymous = false)
    private val anonymous = createKrillClient(anonymous = true)
    val sessions = SessionStore(EncryptedSessionFile(filesDir))
    private val account = AccountClient(http, sessions)
    val auth = AuthRepository(http, sessions, account)
    val publicClient = PublicClient(anonymous)
    val announcements = AnnouncementRepository(anonymous, site)
    var overview: OverviewRepository? = null
        private set
    val restoring = MutableStateFlow(true)
    private val messages = Channel<Int>(Channel.CONFLATED)
    val notices = messages.receiveAsFlow()

    init {
        sessions.onReset(publicClient::clear)
        sessions.onReset {
            overview?.clear()
            overview = sessions.current.user?.let { OverviewRepository(account, anonymous, site::deviceId) }
        }
        viewModelScope.launch {
            sessions.invalidations.collect { messages.trySend(R.string.session_invalidated) }
        }
        viewModelScope.launch {
            val result = account.restore()
            if (result is KrillResult.Failure && result.error != KrillError.Unauthorized) {
                messages.trySend(R.string.session_restore_failed)
            }
            restoring.value = false
        }
    }

    fun signOut() {
        viewModelScope.launch {
            if (sessions.clear() is KrillResult.Failure) messages.trySend(R.string.session_clear_failed)
        }
    }

    override fun onCleared() {
        http.close()
        anonymous.close()
    }
}
