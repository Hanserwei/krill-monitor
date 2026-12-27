package com.hanserwei.krill_monitor.feature.auth

import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.designsystem.KrillButton
import com.hanserwei.krill_monitor.core.ui.EmptyState
import com.hanserwei.krill_monitor.core.ui.PageColumn

@Composable
fun AuthScreen(onWebsite: () -> Unit, onContinue: () -> Unit, onPreview: (() -> Unit)?) {
    PageColumn {
        EmptyState(
            Icons.Rounded.AccountCircle,
            stringResource(R.string.login_title),
            stringResource(R.string.login_note),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                KrillButton(stringResource(R.string.web_login), Icons.AutoMirrored.Rounded.OpenInNew, onWebsite)
                TextButton(onClick = onContinue) { Text(stringResource(R.string.continue_guest)) }
            }
        }
        if (onPreview != null) {
            TextButton(onClick = onPreview, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text(stringResource(R.string.preview_login))
            }
        }
    }
}
