package com.hanserwei.krill_monitor.feature.status

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.designsystem.KrillListItem
import com.hanserwei.krill_monitor.core.designsystem.KrillSection
import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.core.network.ChannelSummary
import com.hanserwei.krill_monitor.core.network.LineResult
import com.hanserwei.krill_monitor.core.network.PublicClient
import com.hanserwei.krill_monitor.core.network.RelayLine
import com.hanserwei.krill_monitor.core.ui.PageColumn
import kotlinx.coroutines.launch

@Composable
internal fun StatusScreen(client: PublicClient, onWebsite: () -> Unit, onModels: () -> Unit) {
    val scope = rememberCoroutineScope()
    var summary by remember { mutableStateOf<KrillResult<ChannelSummary>?>(null) }
    var loading by remember { mutableStateOf(false) }
    PageColumn {
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.primaryContainer) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.status_title), style = MaterialTheme.typography.titleLarge)
                val message = when (val result = summary) {
                    null -> stringResource(R.string.status_note)
                    is KrillResult.Failure -> stringResource(R.string.load_error)
                    is KrillResult.Success -> with(result.value) {
                        stringResource(R.string.channel_summary, normal, unstable, down, unknown)
                    }
                }
                Text(message)
                FilledTonalButton(
                    enabled = !loading,
                    onClick = {
                        loading = true
                        scope.launch {
                            try {
                                summary = client.channelStatus(refresh = summary != null)
                            } finally {
                                loading = false
                            }
                        }
                    },
                ) { Text(stringResource(if (loading) R.string.measuring else R.string.refresh_status)) }
                TextButton(onClick = onWebsite) { Text(stringResource(R.string.web_status)) }
            }
        }
        KrillSection(stringResource(R.string.lines_title)) {
            RelayLine.entries.forEachIndexed { index, line ->
                var running by remember { mutableStateOf(false) }
                var result by remember { mutableStateOf<LineResult?>(null) }
                val current = result
                val label = when (line) {
                    RelayLine.Domestic -> R.string.line_domestic
                    RelayLine.Overseas -> R.string.line_overseas
                    RelayLine.Cdn -> R.string.line_cdn
                }
                KrillListItem(
                    title = stringResource(label),
                    supporting = when {
                        running -> stringResource(R.string.measuring)
                        current == null -> stringResource(R.string.measure)
                        current.reachable -> stringResource(R.string.latency, current.milliseconds)
                        else -> stringResource(R.string.unreachable)
                    },
                    icon = Icons.Outlined.Speed,
                    index = index,
                    count = RelayLine.entries.size,
                    enabled = !running,
                    onClick = {
                        running = true
                        scope.launch {
                            try {
                                result = client.measure(line)
                            } finally {
                                running = false
                            }
                        }
                    },
                )
            }
        }
        KrillListItem(
            title = stringResource(R.string.pricing),
            icon = Icons.Rounded.Sell,
            trailingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
            onClick = onModels,
        )
    }
}
