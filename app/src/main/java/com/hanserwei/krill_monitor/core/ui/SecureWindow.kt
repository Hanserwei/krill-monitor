package com.hanserwei.krill_monitor.core.ui

import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect

@Composable
internal fun SecureWindow() {
    val window = LocalActivity.current?.window
    DisposableEffect(window) {
        val flag = WindowManager.LayoutParams.FLAG_SECURE
        val wasSecure = window?.attributes?.flags?.and(flag) != 0
        window?.addFlags(flag)
        onDispose { if (!wasSecure) window.clearFlags(flag) }
    }
}
