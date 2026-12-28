package com.hanserwei.krill_monitor.feature.keys

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.designsystem.KrillSemanticColors
import com.hanserwei.krill_monitor.core.model.KrillTime
import com.hanserwei.krill_monitor.core.model.count
import com.hanserwei.krill_monitor.core.ui.ActionIcon
import com.hanserwei.krill_monitor.feature.analytics.formatRequestCost

internal enum class KeyAction(val label: Int, val icon: ImageVector) {
    Logs(R.string.key_history, Icons.AutoMirrored.Rounded.ReceiptLong),
    Configure(R.string.key_configure, Icons.Rounded.Tune),
    View(R.string.vault_view, Icons.Rounded.Visibility),
    Copy(R.string.vault_copy, Icons.Rounded.ContentCopy),
    Rename(R.string.key_rename, Icons.Rounded.Edit),
    Rotate(R.string.key_rotate, Icons.Rounded.Sync),
    Revoke(R.string.key_revoke, Icons.Rounded.Block),
    Destroy(R.string.key_destroy, Icons.Rounded.DeleteForever),
}

internal enum class CopyStatus(val label: Int) {
    Saved(R.string.saved_locally), Missing(R.string.key_not_saved), Pending(R.string.key_pending),
    Unknown(R.string.key_vault_unknown),
}

@Composable
internal fun KeyTotals(size: Int, usage: KeyUsage?) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = colors.primaryContainer) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.key_cost), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Surface(shape = CircleShape, color = colors.onPrimaryContainer.copy(alpha = 0.09f)) {
                    Row(
                        Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Key, null, Modifier.size(16.dp))
                        Text(stringResource(R.string.key_count, count(size.toLong())), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            Text(formatRequestCost(usage?.cost), style = MaterialTheme.typography.headlineLarge)
            HorizontalDivider(color = colors.onPrimaryContainer.copy(alpha = 0.15f))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Stat(R.string.total_requests, count(usage?.requests), Modifier.weight(1f))
                Stat(R.string.total_tokens, count(usage?.tokens), Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Stat(label: Int, value: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium)
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
internal fun KeyCard(
    item: ApiKey, usage: KeyUsage?, local: CopyStatus, enabled: Boolean, editable: Boolean,
    semantic: KrillSemanticColors, canRotate: Boolean, onOpen: () -> Unit, onAction: (KeyAction) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val lastUsed = remember(item.lastUsed) { item.lastUsed?.let(KrillTime::format) }
    Surface(
        modifier = Modifier.fillMaxWidth(), onClick = onOpen, enabled = enabled,
        shape = MaterialTheme.shapes.largeIncreased, color = colors.surfaceContainerLow,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        item.name ?: stringResource(R.string.key_id, item.id), style = MaterialTheme.typography.titleMedium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        item.prefix ?: "—", style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant, fontFamily = FontFamily.Monospace,
                    )
                }
                KeyMenu(item, enabled, editable, canRotate, local, onAction)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                StatusPill(
                    if (item.revoked) R.string.key_revoked else R.string.key_normal,
                    if (item.revoked) colors.error else semantic.success,
                )
                StatusPill(
                    local.label,
                    when (local) {
                        CopyStatus.Saved -> colors.primary
                        CopyStatus.Missing -> colors.onSurfaceVariant
                        else -> semantic.warning
                    },
                    locked = local == CopyStatus.Saved,
                )
            }
            FlowRow(
                Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Stat(R.string.cost, remember(usage?.cost) { formatRequestCost(usage?.cost) }, Modifier.padding(end = 10.dp))
                Stat(R.string.requests, count(usage?.requests), Modifier.padding(end = 10.dp))
                Stat(R.string.tokens, count(usage?.tokens))
            }
            if (item.canLimit && (item.dailyLimit != null || item.monthlyLimit != null)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    item.dailyLimit?.let {
                        Text(
                            stringResource(R.string.key_day_spend, formatRequestCost(item.dailySpent), formatRequestCost(it)),
                            color = if (item.dailySpent != null && item.dailySpent >= it) colors.error else colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    item.monthlyLimit?.let {
                        Text(
                            stringResource(R.string.key_month_spend, formatRequestCost(item.monthlySpent), formatRequestCost(it)),
                            color = if (item.monthlySpent != null && item.monthlySpent >= it) colors.error else colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            Text(
                stringResource(R.string.key_last_used, lastUsed ?: stringResource(R.string.key_never)),
                color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun StatusPill(label: Int, color: Color, locked: Boolean = false) {
    Surface(shape = CircleShape, color = color.copy(alpha = 0.11f), contentColor = color) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            if (locked) Icon(Icons.Rounded.Lock, null, Modifier.size(14.dp))
            Text(stringResource(label), style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun KeyMenu(
    item: ApiKey, enabled: Boolean, editable: Boolean, canRotate: Boolean, local: CopyStatus, choose: (KeyAction) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        ActionIcon(
            Icons.Rounded.MoreVert, stringResource(R.string.key_more, item.name ?: "#" + item.id),
            onClick = { open = true }, enabled = enabled,
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            KeyAction.entries.forEach { action ->
                val allowed = when (action) {
                    KeyAction.Logs -> true
                    KeyAction.Copy, KeyAction.View -> local == CopyStatus.Saved && !item.revoked
                    KeyAction.Destroy -> editable
                    KeyAction.Revoke -> editable && !item.revoked
                    KeyAction.Rotate -> editable && !item.revoked && canRotate
                    KeyAction.Configure, KeyAction.Rename -> editable && !item.revoked && local != CopyStatus.Pending
                }
                val danger = action == KeyAction.Revoke || action == KeyAction.Destroy
                val color = if (allowed && danger) MaterialTheme.colorScheme.error else Color.Unspecified
                if (action == KeyAction.Revoke) HorizontalDivider()
                DropdownMenuItem(
                    text = { Text(stringResource(action.label), color = color) },
                    leadingIcon = { Icon(action.icon, null, tint = if (allowed && danger) color else LocalContentColor.current) },
                    enabled = enabled && allowed, onClick = { open = false; choose(action) },
                )
            }
        }
    }
}
