package com.hanserwei.krill_monitor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hanserwei.krill_monitor.core.designsystem.Appearance
import com.hanserwei.krill_monitor.core.designsystem.ThemeMode
import com.hanserwei.krill_monitor.core.settings.AppearancePreferences
import java.io.IOException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal class AppearanceViewModel(private val preferences: AppearancePreferences) : ViewModel() {
    private val failures = Channel<Unit>(Channel.CONFLATED)
    val errors = failures.receiveAsFlow()
    val appearance = preferences.appearance
        .catch { error ->
            if (error !is IOException) throw error
            failures.trySend(Unit)
            emit(Appearance())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setMode(mode: ThemeMode) = save { preferences.setMode(mode) }

    fun setDynamicColor(enabled: Boolean) = save { preferences.setDynamicColor(enabled) }

    private fun save(change: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                change()
            } catch (_: IOException) {
                failures.trySend(Unit)
            }
        }
    }
}
