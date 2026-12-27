package com.hanserwei.krill_monitor.feature.keys

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.Key
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.designsystem.KrillButton
import com.hanserwei.krill_monitor.core.ui.EmptyState
import com.hanserwei.krill_monitor.core.ui.PageColumn

@Composable
fun KeysScreen(onLogin: (() -> Unit)?) {
    PageColumn {
        EmptyState(
            Icons.Rounded.Key,
            stringResource(R.string.keys_title),
            stringResource(if (onLogin == null) R.string.keys_empty else R.string.keys_locked),
        ) {
            if (onLogin != null) {
                KrillButton(stringResource(R.string.login_title), Icons.AutoMirrored.Rounded.Login, onLogin)
            }
        }
    }
}
