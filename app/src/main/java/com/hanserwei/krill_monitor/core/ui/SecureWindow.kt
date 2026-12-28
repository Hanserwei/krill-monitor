package com.hanserwei.krill_monitor.core.ui

import android.view.Window
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import java.util.WeakHashMap

// Sensitive entries can overlap throughout a predictive transition or in two panes.
private class Protection(val alreadySecure: Boolean, var users: Int = 0)
private val protections = WeakHashMap<Window, Protection>()

@Composable
internal fun SecureWindow() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val flag = WindowManager.LayoutParams.FLAG_SECURE
        val protection = protections.getOrPut(window) {
            Protection(window.attributes.flags and flag != 0).also { window.addFlags(flag) }
        }
        protection.users++
        onDispose {
            if (--protection.users == 0) {
                protections.remove(window)
                if (!protection.alreadySecure) window.clearFlags(flag)
            }
        }
    }
}

@Composable
internal fun PrivateContent(sensitive: Boolean = true, content: @Composable () -> Unit) {
    if (sensitive) {
        SecureWindow()
        CompositionLocalProvider(LocalSaveableStateRegistry provides null, content = content)
    } else content()
}
