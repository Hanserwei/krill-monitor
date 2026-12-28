package com.hanserwei.krill_monitor.feature.keys

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.designsystem.LocalKrillColors
import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.core.ui.PrivateContent
import com.hanserwei.krill_monitor.core.ui.ReadIssue
import com.hanserwei.krill_monitor.core.ui.dismissOnEscape
import com.hanserwei.krill_monitor.feature.analytics.formatRequestCost
import java.math.BigDecimal
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KeySettingsSheet(
    repository: KeysRepository,
    dialog: KeyDialog.Edit,
    dismiss: () -> Unit,
    done: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val item = dialog.item
    val issued = dialog.issued
    val draft = dialog.draft
    var readError by remember { mutableStateOf<KrillError?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<KrillError?>(null) }
    val creating = issued?.created == true
    LaunchedEffect(retry) {
        if (draft != null) return@LaunchedEffect
        readError = null
        when (val result = repository.settings(item, creating, refresh = retry > 0)) {
            is KrillResult.Success -> dialog.draft = KeyDraft(result.value)
            is KrillResult.Failure -> readError = result.error
        }
    }
    ModalBottomSheet(
        contentWindowInsets = { WindowInsets.safeDrawing },
        modifier = Modifier.dismissOnEscape { if (!saving) dismiss() },
        onDismissRequest = { if (!saving) dismiss() },
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
            confirmValueChange = { !saving || it != SheetValue.Hidden },
        ),
    ) {
        PrivateContent {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
            ) {
                Text(stringResource(R.string.key_configure), style = MaterialTheme.typography.headlineSmall)
                Text(
                    listOfNotNull(item.name ?: "#${item.id}", item.prefix).joinToString("  ·  "),
                    style = MaterialTheme.typography.bodyMedium, maxLines = 2,
                )
                if (issued != null) {
                    Text(
                        stringResource(R.string.key_secured), color = LocalKrillColors.current.success,
                        style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp),
                    )
                }
                val current = draft
                Column(
                    Modifier.padding(vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    when {
                        current != null -> SettingsFields(dialog, current, !saving) { dialog.draft = it }
                        readError == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                        else -> {
                            ReadIssue(stringResource(R.string.key_channels), readError)
                            TextButton(onClick = { retry++ }) { Text(stringResource(R.string.retry)) }
                        }
                    }
                }
                HorizontalDivider()
                if (saveError != null) Text(
                    stringResource(if (saveError is KrillError.RateLimited) R.string.write_limited else R.string.key_config_partial),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                )
                if (saving) LinearProgressIndicator(Modifier.fillMaxWidth())
                Button(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    enabled = !saving && current?.valid == true,
                    onClick = {
                        if (current != null && !saving) {
                            saving = true
                            saveError = null
                            scope.launch {
                                when (val result = repository.save(current, creating)) {
                                    is KrillResult.Success -> done()
                                    is KrillResult.Failure -> saveError = result.error
                                }
                                saving = false
                            }
                        }
                    },
                ) { Text(stringResource(if (issued == null) R.string.key_save else R.string.key_save_view)) }
                TextButton(
                    enabled = !saving, modifier = Modifier.fillMaxWidth(),
                    onClick = if (issued == null) dismiss else done,
                ) { Text(stringResource(if (issued == null) R.string.cancel else R.string.key_skip_view)) }
            }
        }
    }
}

@Composable
private fun SettingsFields(dialog: KeyDialog.Edit, draft: KeyDraft, enabled: Boolean, change: (KeyDraft) -> Unit) {
    val key = draft.settings.key
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    var conflict by dialog.conflict
    var confirmDisable by dialog.confirmDisable
    Text(stringResource(R.string.key_channels), style = typography.titleMedium)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        draft.settings.catalog.forEach { channel ->
            val selected = channel.id in draft.selected
            Surface(
                modifier = Modifier.fillMaxWidth().toggleable(selected, enabled = enabled, role = Role.Checkbox) {
                    conflict = draft.settings.conflict(draft.selected, channel)
                    change(draft.toggle(channel))
                }.heightIn(min = 48.dp),
                shape = MaterialTheme.shapes.medium,
                color = if (selected) colors.secondaryContainer else colors.surfaceContainerHigh,
            ) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 13.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = selected, enabled = enabled, onCheckedChange = null)
                    Column(Modifier.weight(1f)) {
                        Text(channel.name, style = typography.titleSmall)
                        if (channel.default) Text(stringResource(R.string.key_default), style = typography.labelSmall)
                    }
                    Text(channel.rate, style = typography.labelLarge)
                }
            }
        }
    }
    if (draft.settings.unknown.isNotEmpty()) {
        Text(
            stringResource(R.string.key_unknown_channels, draft.settings.unknown.joinToString { "#$it" }),
            style = typography.bodySmall, color = colors.onSurfaceVariant,
        )
    }
    if (draft.selected.isEmpty()) Text(stringResource(R.string.key_empty_channels), style = typography.bodySmall)
    conflict?.let {
        AlertDialog(
            modifier = Modifier.dismissOnEscape { conflict = null },
            onDismissRequest = { conflict = null }, title = { Text(stringResource(R.string.key_conflict_title)) },
            text = { Text(stringResource(R.string.key_conflict, it)) },
            confirmButton = { TextButton(onClick = { conflict = null }) { Text(stringResource(R.string.confirm_time)) } },
        )
    }
    HorizontalDivider()
    SwitchRow(R.string.key_fallback, R.string.key_fallback_hint, draft.fallback, enabled) {
        change(draft.copy(fallback = it))
    }
    HorizontalDivider()
    Text(stringResource(R.string.key_ips), style = typography.titleMedium)
    if (key.grey) {
        SwitchRow(R.string.key_any_ip, R.string.key_any_hint, draft.disabled, enabled) {
            if (it) confirmDisable = true else change(draft.copy(disabled = false))
        }
    }
    if (confirmDisable) {
        DangerDialog(R.string.key_any_ip, stringResource(R.string.key_disable_warning), { confirmDisable = false }) {
            confirmDisable = false
            change(draft.copy(disabled = true))
        }
    }
    if (!key.grey || !draft.disabled) {
        OutlinedTextField(
            value = draft.whitelist, onValueChange = { change(draft.copy(whitelist = it)) },
            modifier = Modifier.fillMaxWidth(), enabled = enabled,
            label = { Text(stringResource(R.string.key_ip_label)) },
            placeholder = { Text("192.0.2.1, 2001:db8::/32") },
            isError = draft.ipError != null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false),
            supportingText = {
                Text(stringResource(when (draft.ipError) {
                    IpError.Invalid -> R.string.key_ip_invalid
                    IpError.Required -> R.string.key_ip_required
                    IpError.TooLong -> R.string.key_ip_long
                    null -> if (key.grey) R.string.key_ip_protected else R.string.key_ip_hint
                }))
            },
        )
    }
    if (key.canLimit) {
        HorizontalDivider()
        Text(stringResource(R.string.key_limits), style = typography.titleMedium)
        Text(stringResource(R.string.key_limit_hint), style = typography.bodySmall, color = colors.onSurfaceVariant)
        LimitField(R.string.key_daily, draft.daily, key.dailySpent, enabled) { change(draft.copy(daily = it)) }
        LimitField(R.string.key_monthly, draft.monthly, key.monthlySpent, enabled) { change(draft.copy(monthly = it)) }
    }
}

@Composable
private fun SwitchRow(label: Int, hint: Int, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = change)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun LimitField(label: Int, value: String, spent: BigDecimal?, enabled: Boolean, change: (String) -> Unit) {
    val valid = validLimit(value)
    OutlinedTextField(
        value = value, onValueChange = change, singleLine = true, modifier = Modifier.fillMaxWidth(),
        enabled = enabled, label = { Text(stringResource(label)) },
        placeholder = { Text(stringResource(R.string.key_unlimited)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        isError = !valid, supportingText = {
            if (!valid) Text(stringResource(R.string.key_limit_invalid))
            else if (spent != null) Text(stringResource(R.string.key_spent, formatRequestCost(spent)))
        },
    )
}
