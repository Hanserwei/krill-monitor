package com.hanserwei.krill_monitor.feature.status

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.designsystem.LocalKrillColors
import com.hanserwei.krill_monitor.core.network.LineResult
import com.hanserwei.krill_monitor.core.network.RelayLine
import com.hanserwei.krill_monitor.core.ui.ActionIcon
import com.hanserwei.krill_monitor.core.ui.BindAction
import com.hanserwei.krill_monitor.core.ui.PageAction
import com.hanserwei.krill_monitor.core.ui.PageColumn
import kotlinx.coroutines.launch

internal class LineTestState : ViewModel() {
    val results = mutableStateMapOf<RelayLine, LineResult>()
    var running by mutableStateOf(false)
        private set
    var recommendation by mutableStateOf<LineRecommendation?>(null)
        private set

    suspend fun start(repository: StatusRepository) {
        if (running) return
        running = true
        recommendation = null
        results.clear()
        try {
            recommendation = repository.testLines { line, result -> results[line] = result }
        } finally {
            running = false
        }
    }
}

internal val RelayLine.label get() = when (this) {
    RelayLine.Domestic -> R.string.line_domestic
    RelayLine.Overseas -> R.string.line_overseas
    RelayLine.Cdn -> R.string.line_cdn
}

@Composable
internal fun LineScreen(
    repository: StatusRepository,
    state: LineTestState,
    copy: (String) -> Unit,
) {
    val saved by repository.fastestLine.collectAsStateWithLifecycle(null)
    val best = state.recommendation
    val measure: () -> Unit = { state.viewModelScope.launch { state.start(repository) } }
    BindAction(PageAction.Refresh, perform = measure)
    PageColumn {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = measure,
                enabled = !state.running, modifier = Modifier.fillMaxWidth(), shapes = ButtonDefaults.shapes(),
            ) {
                Icon(Icons.Rounded.Speed, null, Modifier.padding(end = 8.dp))
                Text(stringResource(if (state.running) R.string.measuring else R.string.measure))
            }
            Text(stringResource(R.string.rtt_note), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(R.string.probe_note), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (best != null && best.line == null) {
                Text(stringResource(R.string.no_fastest), color = LocalKrillColors.current.warning)
            }
            if (best?.saveFailed == true) {
                Text(stringResource(R.string.line_save_failed), color = LocalKrillColors.current.warning)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (line in RelayLine.entries) {
                val fastest = line == best?.line
                val result = state.results[line]
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = if (fastest) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (fastest) StatusPill(stringResource(R.string.fastest), MaterialTheme.colorScheme.primary)
                        else if (best?.line == null && !state.running && line == saved) StatusPill(stringResource(R.string.previous_line))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(line.label), style = MaterialTheme.typography.titleMedium)
                                Text(line.origin, style = MaterialTheme.typography.bodyMedium)
                            }
                            ActionIcon(
                                Icons.Rounded.ContentCopy, stringResource(R.string.copy_url, stringResource(line.label)),
                                onClick = { copy(line.origin) },
                            )
                        }
                        when {
                            result != null -> LineMetrics(result)
                            state.running -> LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LineMetrics(result: LineResult) {
    if (result.status == null) {
        Text(
            stringResource(if (result.timedOut) R.string.line_timeout else R.string.line_error),
            color = MaterialTheme.colorScheme.error,
        )
    } else {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.latency, result.milliseconds), style = MaterialTheme.typography.titleLarge)
            StatusPill(
                "HTTP ${result.status}",
                if (result.reachable) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.errorContainer,
            )
        }
    }
}
