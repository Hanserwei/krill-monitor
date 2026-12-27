package com.hanserwei.krill_monitor.feature.status

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.designsystem.KrillButton
import com.hanserwei.krill_monitor.core.ui.EmptyState
import com.hanserwei.krill_monitor.core.ui.PageColumn

@Composable
fun StatusScreen(onWebsite: () -> Unit) {
    PageColumn {
        EmptyState(
            Icons.Rounded.MonitorHeart,
            stringResource(R.string.status_title),
            stringResource(R.string.status_note),
        ) {
            KrillButton(stringResource(R.string.web_status), Icons.AutoMirrored.Rounded.OpenInNew, onWebsite)
        }
    }
}
