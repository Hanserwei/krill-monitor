package com.hanserwei.krill_monitor.feature.analytics

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.designsystem.KrillButton
import com.hanserwei.krill_monitor.core.ui.EmptyState
import com.hanserwei.krill_monitor.core.ui.PageColumn

@Composable
fun AnalyticsScreen(onLogin: (() -> Unit)?) {
    PageColumn {
        EmptyState(
            Icons.Rounded.Insights,
            stringResource(R.string.usage_title),
            stringResource(if (onLogin == null) R.string.usage_empty else R.string.usage_locked),
        ) {
            if (onLogin != null) {
                KrillButton(stringResource(R.string.login_title), Icons.AutoMirrored.Rounded.Login, onLogin)
            }
        }
    }
}
