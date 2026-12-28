package com.hanserwei.krill_monitor.navigation

import android.content.Context
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.KeyboardShortcutInfo
import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalFocusManager
import androidx.lifecycle.compose.dropUnlessResumed
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.ui.PageAction
import com.hanserwei.krill_monitor.core.ui.PageActions

private data class Shortcut(
    val code: Int,
    val label: Int,
    val action: PageAction? = null,
    val tab: Tab? = null,
    val ctrl: Boolean = true,
) {
    val modifiers = if (ctrl) KeyEvent.META_CTRL_ON else 0
}

private val shortcuts = buildList {
    Tab.entries.forEachIndexed { i, tab -> add(Shortcut(KeyEvent.KEYCODE_1 + i, tab.label, tab = tab)) }
    add(Shortcut(KeyEvent.KEYCODE_R, R.string.refresh, PageAction.Refresh))
    add(Shortcut(KeyEvent.KEYCODE_F5, R.string.refresh, PageAction.Refresh, ctrl = false))
    add(Shortcut(KeyEvent.KEYCODE_F, R.string.find, PageAction.Search))
    add(Shortcut(KeyEvent.KEYCODE_N, R.string.new_item, PageAction.New))
    add(Shortcut(KeyEvent.KEYCODE_ENTER, R.string.submit_form, PageAction.Submit))
    add(Shortcut(KeyEvent.KEYCODE_ESCAPE, R.string.dismiss, PageAction.Dismiss, ctrl = false))
}

internal fun Context.keyboardShortcuts() = KeyboardShortcutGroup(getString(R.string.app_name)).apply {
    shortcuts.forEach { addItem(KeyboardShortcutInfo(getString(it.label), it.code, it.modifiers)) }
}

@Composable
internal fun Modifier.shortcuts(navigator: NavigationState, actions: PageActions): Modifier {
    val root = remember { FocusRequester() }
    val focus = LocalFocusManager.current
    LaunchedEffect(root) {
        withFrameNanos { }
        root.requestFocus()
    }
    val select = Tab.entries.map { tab -> dropUnlessResumed { navigator.select(tab) } }
    return onPreviewKeyEvent { event ->
        val key = event.nativeKeyEvent
        if (key.action != KeyEvent.ACTION_DOWN || key.repeatCount != 0) return@onPreviewKeyEvent false
        val shortcut = shortcuts.firstOrNull { it.code == key.keyCode && key.hasModifiers(it.modifiers) }
            ?: return@onPreviewKeyEvent false
        when {
            shortcut.tab != null -> {
                select[shortcut.tab.ordinal]()
                true
            }
            shortcut.action == PageAction.Dismiss -> {
                if (!actions.run(PageAction.Dismiss)) focus.clearFocus()
                root.requestFocus()
                true
            }
            else -> actions.run(requireNotNull(shortcut.action))
        }
    }.focusRequester(root).focusable()
}
