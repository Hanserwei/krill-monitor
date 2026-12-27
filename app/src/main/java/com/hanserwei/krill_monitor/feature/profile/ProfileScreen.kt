package com.hanserwei.krill_monitor.feature.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.designsystem.Appearance
import com.hanserwei.krill_monitor.core.designsystem.KrillListItem
import com.hanserwei.krill_monitor.core.designsystem.KrillSection
import com.hanserwei.krill_monitor.core.designsystem.ThemeMode
import com.hanserwei.krill_monitor.core.security.SessionState
import com.hanserwei.krill_monitor.core.ui.PageColumn
import com.hanserwei.krill_monitor.core.ui.WebPage

@Composable
fun ProfileScreen(
    session: SessionState,
    preview: Boolean,
    appearance: Appearance,
    onModeChange: (ThemeMode) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
    onAccountClick: () -> Unit,
    onAbout: () -> Unit,
    openWebPage: (WebPage) -> Unit,
) {
    PageColumn {
        val user = session as? SessionState.SignedIn
        KrillListItem(
            title = user?.displayName ?: stringResource(R.string.guest),
            icon = Icons.Rounded.AccountCircle,
            supporting = stringResource(
                when {
                    user == null -> R.string.login_title
                    preview -> R.string.exit_preview
                    else -> R.string.sign_out
                },
            ),
            trailingIcon = if (user == null) Icons.AutoMirrored.Rounded.Login else Icons.AutoMirrored.Rounded.Logout,
            onClick = onAccountClick,
        )
        KrillSection(stringResource(R.string.appearance)) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ThemeModePicker(appearance.mode, onModeChange)
                ListItem(
                    checked = appearance.dynamicColor,
                    onCheckedChange = onDynamicColorChange,
                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    shapes = ListItemDefaults.segmentedShapes(0, 1),
                    leadingContent = { Icon(Icons.Rounded.Palette, contentDescription = null) },
                    supportingContent = { Text(stringResource(R.string.dynamic_summary)) },
                    trailingContent = { Switch(checked = appearance.dynamicColor, onCheckedChange = null) },
                ) { Text(stringResource(R.string.dynamic_color)) }
            }
        }
        KrillSection(stringResource(R.string.website)) {
            KrillListItem(
                title = stringResource(R.string.pricing),
                icon = Icons.Rounded.Sell,
                onClick = { openWebPage(WebPage.Pricing) },
                trailingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                index = 0, count = 2,
            )
            KrillListItem(
                title = stringResource(R.string.support),
                icon = Icons.Rounded.SupportAgent,
                onClick = { openWebPage(WebPage.Support) },
                trailingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                index = 1, count = 2,
            )
        }
        KrillListItem(stringResource(R.string.about), Icons.Rounded.Info, onAbout)
    }
}

@Composable
private fun ThemeModePicker(current: ThemeMode, onSelect: (ThemeMode) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val modes = ThemeMode.entries
        if (maxWidth < 320.dp * LocalDensity.current.fontScale) {
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                modes.forEachIndexed { index, mode ->
                    ListItem(
                        selected = mode == current,
                        onClick = { onSelect(mode) },
                        shapes = ListItemDefaults.segmentedShapes(index, modes.size),
                        leadingContent = { RadioButton(selected = mode == current, onClick = null) },
                    ) { Text(stringResource(mode.label)) }
                }
            }
        } else {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                modes.forEachIndexed { index, mode ->
                    SegmentedButton(
                        selected = mode == current,
                        onClick = { onSelect(mode) },
                        shape = SegmentedButtonDefaults.itemShape(index, modes.size),
                    ) { Text(stringResource(mode.label)) }
                }
            }
        }
    }
}

private val ThemeMode.label
    get() = when (this) {
        ThemeMode.System -> R.string.mode_system
        ThemeMode.Light -> R.string.mode_light
        ThemeMode.Dark -> R.string.mode_dark
    }
