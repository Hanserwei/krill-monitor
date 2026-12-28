package com.hanserwei.krill_monitor.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.rememberUpdatedState

internal enum class PageAction { Refresh, Search, New, Submit, Dismiss }

// Owned by the currently selected destination, never retained by the activity or a ViewModel.
internal class PageActions {
    val handlers = mutableStateMapOf<PageAction, () -> Unit>()

    fun run(action: PageAction): Boolean {
        val handler = handlers[action] ?: return false
        handler()
        return true
    }
}

internal val LocalPageActions = compositionLocalOf<PageActions?> { null }

@Composable
internal fun BindAction(action: PageAction, enabled: Boolean = true, perform: () -> Unit) {
    val actions = LocalPageActions.current ?: return
    val latest by rememberUpdatedState(perform)
    if (enabled) DisposableEffect(actions, action) {
        val handler = { latest() }
        actions.handlers[action] = handler
        onDispose {
            if (actions.handlers[action] === handler) actions.handlers.remove(action)
        }
    }
}
