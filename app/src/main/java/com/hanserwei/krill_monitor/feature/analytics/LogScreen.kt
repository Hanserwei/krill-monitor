package com.hanserwei.krill_monitor.feature.analytics

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.model.AmountPrecision
import com.hanserwei.krill_monitor.core.model.KrillTime
import com.hanserwei.krill_monitor.core.model.Section
import com.hanserwei.krill_monitor.core.model.count
import com.hanserwei.krill_monitor.core.model.formatUsd
import com.hanserwei.krill_monitor.core.model.percent
import com.hanserwei.krill_monitor.core.ui.OnBeijingDay
import com.hanserwei.krill_monitor.core.ui.ReadIssue
import java.time.Instant

@Composable
internal fun LogScreen(
    repository: AnalyticsRepository,
    query: LogQuery,
    fixedTokenId: Long? = null,
    onRefresh: () -> Unit = {},
    metrics: (@Composable (UsageStats?) -> Unit)? = null,
    onQuery: (LogQuery) -> Unit,
) {
    require(fixedTokenId == null || query.tokenId == fixedTokenId)
    // A midnight tick only updates the chip label. The page and its request stay pinned.
    var day by remember { mutableStateOf(KrillTime.day(Instant.now())) }
    OnBeijingDay { day = it }
    var filtering by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    val apply: (LogQuery) -> Unit = {
        filtering = false
        val next = if (fixedTokenId == null) it else it.copy(tokenId = fixedTokenId, charge = null)
        if (query == next) refresh++ else onQuery(next)
    }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        ActiveFilters(query, query.presetOn(day), fixedTokenId != null, open = { filtering = true }, apply = apply)
        // No page, summary or detail sheet survives a filter change. Cancel even a pending /me.
        key(query, refresh) {
            var page by remember { mutableIntStateOf(1) }
            var summary by remember { mutableStateOf<UsageStats?>(null) }
            var expanded by remember { mutableStateOf(false) }
            key(page) {
                var response by remember { mutableStateOf<Section<LogReport>?>(null) }
                var detail by remember { mutableStateOf<LogRow?>(null) }
                var retry by remember { mutableIntStateOf(0) }
                LaunchedEffect(retry) {
                    response = repository.logs(query, page, summary)
                    summary = response?.data?.summary?.data
                }
                val result = response
                val report = result?.data
                val logs = report?.page?.data
                PullToRefreshBox(
                    isRefreshing = result == null && refresh > 0 && page == 1,
                    onRefresh = {
                        if (result != null) {
                            onRefresh()
                            apply(query.refreshed(Instant.now()))
                        }
                    },
                    modifier = Modifier.widthIn(max = 680.dp).fillMaxSize(),
                ) {
                    LazyColumn(
                        Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        item {
                            Text(
                                stringResource(R.string.beijing_range, query.range.label()),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (result == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                        if (metrics != null) {
                            item { metrics(summary) }
                            item { Text(stringResource(R.string.request_logs), style = MaterialTheme.typography.titleMedium) }
                        } else {
                            summary?.let { stats -> item { LogSummary(stats, expanded) { expanded = !expanded } } }
                        }
                        if (result?.error != null || report?.page?.error != null || report?.summary?.error != null) {
                            item {
                                Column {
                                    ReadIssue(stringResource(R.string.identity), result.error)
                                    ReadIssue(stringResource(R.string.request_logs), report?.page?.error)
                                    ReadIssue(stringResource(R.string.log_summary), report?.summary?.error)
                                    TextButton(onClick = { response = null; retry++ }) { Text(stringResource(R.string.retry)) }
                                }
                            }
                        }
                        if (logs?.total == 0L) item { Text(stringResource(R.string.no_matching_logs)) }
                        items(logs?.rows.orEmpty()) { log -> LogCard(log) { detail = log } }
                        if (page > 1 || logs?.hasNext == true) item {
                            FlowRow(
                                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                itemVerticalAlignment = Alignment.CenterVertically,
                            ) {
                                FilledTonalButton(enabled = page > 1, onClick = { page-- }) {
                                    Text(stringResource(R.string.previous))
                                }
                                Text(stringResource(R.string.page_number, page))
                                FilledTonalButton(enabled = logs?.hasNext == true, onClick = { page++ }) {
                                    Text(stringResource(R.string.next))
                                }
                            }
                        }
                    }
                }
                detail?.let { LogDetailSheet(it) { detail = null } }
            }
        }
    }
    if (filtering) LogFilterSheet(
        repository, query.copy(preset = query.presetOn(day)), fixedTokenId != null,
        onDismiss = { filtering = false }, apply = apply,
    )
}

@Composable
private fun ActiveFilters(query: LogQuery, preset: LogPreset?, fixedKey: Boolean, open: () -> Unit, apply: (LogQuery) -> Unit) {
    Row(
        Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (preset == LogPreset.Today) {
                InputChip(selected = true, onClick = open, label = { Text(stringResource(R.string.period_today)) })
            } else {
                val timeLabel = when {
                    preset != null -> stringResource(preset.label)
                    query.preset == LogPreset.Today -> query.range.start.toLocalDate().toString()
                    else -> query.range.chipLabel()
                }
                RemovableFilter(timeLabel) {
                    apply(query.copy(preset = LogPreset.Today, range = LogPreset.Today.range(Instant.now())))
                }
            }
            query.model?.let { RemovableFilter(it) { apply(query.copy(model = null)) } }
            if (!fixedKey) query.tokenId?.let {
                RemovableFilter(stringResource(R.string.key_id, it)) { apply(query.copy(tokenId = null)) }
            }
            query.charge?.let { RemovableFilter(stringResource(it.label)) { apply(query.copy(charge = null)) } }
            query.protocol?.let { RemovableFilter(stringResource(it.label)) { apply(query.copy(protocol = null)) } }
            query.status?.let { RemovableFilter(stringResource(it.label)) { apply(query.copy(status = null)) } }
        }
        FilledTonalButton(onClick = open, contentPadding = PaddingValues(horizontal = 16.dp)) {
            Icon(Icons.Rounded.Tune, null, Modifier.size(18.dp))
            Text(stringResource(R.string.filter), Modifier.padding(start = 6.dp))
        }
    }
}

@Composable
private fun RemovableFilter(text: String, remove: () -> Unit) {
    InputChip(
        selected = true, onClick = remove,
        label = { Text(text, Modifier.widthIn(max = 190.dp), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingIcon = { Icon(Icons.Rounded.Close, stringResource(R.string.clear_filter, text), Modifier.size(18.dp)) },
    )
}

@Composable
private fun LogSummary(stats: UsageStats, expanded: Boolean, toggle: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.largeIncreased,
        color = MaterialTheme.colorScheme.secondaryContainer, onClick = toggle,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            FlowRow(
                Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SummaryValue(R.string.total_requests, count(stats.total))
                SummaryValue(R.string.cost, formatUsd(stats.cost, AmountPrecision.Usage))
                SummaryValue(R.string.cache_rate, percent(stats.hitRate))
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                SummaryValue(R.string.total_tokens, count(stats.tokens.total), Modifier.weight(1f))
                SummaryValue(R.string.overall_tps, formatRate(stats.tps))
                Icon(
                    if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    stringResource(if (expanded) R.string.collapse_tokens else R.string.expand_tokens),
                )
            }
            if (expanded) {
                HorizontalDivider()
                TokenBreakdown(stats.tokens)
            }
        }
    }
}

@Composable
private fun SummaryValue(label: Int, value: String, modifier: Modifier = Modifier) {
    Column(modifier.padding(end = 6.dp)) {
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium)
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}
