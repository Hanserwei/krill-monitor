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
import androidx.compose.foundation.layout.plus
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.designsystem.LocalKrillColors
import com.hanserwei.krill_monitor.core.model.AmountPrecision
import com.hanserwei.krill_monitor.core.model.KrillTime
import com.hanserwei.krill_monitor.core.model.Section
import com.hanserwei.krill_monitor.core.model.count
import com.hanserwei.krill_monitor.core.model.formatUsd
import com.hanserwei.krill_monitor.core.model.percent
import com.hanserwei.krill_monitor.core.ui.BindAction
import com.hanserwei.krill_monitor.core.ui.LocalPageInsets
import com.hanserwei.krill_monitor.core.ui.OnBeijingDay
import com.hanserwei.krill_monitor.core.ui.PageAction
import com.hanserwei.krill_monitor.core.ui.ReadIssue
import com.hanserwei.krill_monitor.core.ui.ScrollPosition
import com.hanserwei.krill_monitor.core.ui.rowKeys
import java.time.Instant

internal class LogState(initial: LogQuery) : ViewModel() {
    var query by mutableStateOf(initial)
        private set
    var position = ScrollPosition()
        private set
    var filters by mutableStateOf<FilterDraft?>(null)
    var refresh by mutableIntStateOf(0)
        private set
    var page by mutableIntStateOf(1)
        private set
    var summary by mutableStateOf<UsageStats?>(null)
    var expanded by mutableStateOf(false)
    var response by mutableStateOf<Section<LogReport>?>(null)
    var detail by mutableStateOf<LogRow?>(null)

    fun goTo(number: Int) {
        position = ScrollPosition()
        page = number
        detail = null
        response = null
    }

    fun applyQuery(next: LogQuery) {
        filters = null
        query = next
        summary = null
        expanded = false
        goTo(1)
        refresh++
    }

    override fun onCleared() {
        filters = null
        detail = null
        response = null
        summary = null
    }
}

@Composable
internal fun LogScreen(
    repository: AnalyticsRepository,
    state: LogState,
    fixedTokenId: Long? = null,
    onRefresh: () -> Unit = {},
    metrics: (@Composable (UsageStats?) -> Unit)? = null,
) {
    val query = state.query
    require(fixedTokenId == null || query.tokenId == fixedTokenId)
    var day by remember { mutableStateOf(KrillTime.day(Instant.now())) }
    OnBeijingDay { day = it }
    val apply: (LogQuery) -> Unit = {
        state.applyQuery(if (fixedTokenId == null) it else it.copy(tokenId = fixedTokenId, charge = null))
    }
    val open = { state.filters = FilterDraft(query.copy(preset = query.presetOn(day))) }
    BindAction(PageAction.Search, perform = open)
    BindAction(PageAction.Refresh) {
        if (state.response != null) {
            onRefresh()
            apply(query.refreshed(Instant.now()))
        }
    }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        ActiveFilters(query, query.presetOn(day), fixedTokenId != null, open, apply)
        val refresh = state.refresh
        key(query, refresh) {
            val page = state.page
            val summary = state.summary
            val expanded = state.expanded
            key(page) {
                val response = state.response
                val detail = state.detail
                var retry by remember { mutableIntStateOf(0) }
                LaunchedEffect(retry) {
                    if (response == null) {
                        val loaded = repository.logs(query, page, summary)
                        if (refresh == state.refresh && page == state.page) {
                            state.response = loaded
                            state.summary = loaded.data?.summary?.data
                        }
                    }
                }
                val result = response
                val report = result?.data
                val logs = report?.page?.data
                val rows = logs?.rows.orEmpty()
                val rowKeys = remember(rows) { rows.rowKeys { it.id ?: it.traceId ?: it.time } }
                val semantic = LocalKrillColors.current
                val levels = stringArrayResource(R.array.effort_levels)
                PullToRefreshBox(
                    isRefreshing = result == null && refresh > 0 && page == 1,
                    onRefresh = {
                        if (result != null) {
                            onRefresh()
                            apply(query.refreshed(Instant.now()))
                        }
                    },
                    modifier = Modifier.widthIn(max = 920.dp).fillMaxSize(),
                ) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(), state = state.position.list(result != null),
                        contentPadding = LocalPageInsets.current + PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        item(key = "range", contentType = "range") {
                            Text(
                                stringResource(R.string.beijing_range, query.range.label()),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (result == null) item(key = "progress", contentType = "progress") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                        if (metrics != null) {
                            item(key = "metrics", contentType = "metrics") { metrics(summary) }
                            item(key = "heading", contentType = "heading") { Text(stringResource(R.string.request_logs), style = MaterialTheme.typography.titleMedium) }
                        } else {
                            summary?.let { stats -> item(key = "summary", contentType = "summary") { LogSummary(stats, expanded) { state.expanded = !expanded } } }
                        }
                        if (result?.error != null || report?.page?.error != null || report?.summary?.error != null) {
                            item(key = "error", contentType = "error") {
                                Column {
                                    ReadIssue(stringResource(R.string.identity), result.error)
                                    ReadIssue(stringResource(R.string.request_logs), report?.page?.error)
                                    ReadIssue(stringResource(R.string.log_summary), report?.summary?.error)
                                    TextButton(onClick = { state.response = null; retry++ }) { Text(stringResource(R.string.retry)) }
                                }
                            }
                        }
                        if (logs?.total == 0L) item(key = "empty", contentType = "empty") { Text(stringResource(R.string.no_matching_logs)) }
                        itemsIndexed(rows, key = { i, _ -> rowKeys[i] }, contentType = { _, _ -> "log" }) { _, log ->
                            LogCard(log, semantic, levels) { state.detail = log }
                        }
                        if (page > 1 || logs?.hasNext == true) item(key = "pagination", contentType = "pagination") {
                            FlowRow(
                                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                itemVerticalAlignment = Alignment.CenterVertically,
                            ) {
                                FilledTonalButton(enabled = page > 1, onClick = { state.goTo(page - 1) }) {
                                    Text(stringResource(R.string.previous))
                                }
                                Text(stringResource(R.string.page_number, page))
                                FilledTonalButton(enabled = logs?.hasNext == true, onClick = { state.goTo(page + 1) }) {
                                    Text(stringResource(R.string.next))
                                }
                            }
                        }
                    }
                }
                detail?.let { LogDetailSheet(it) { state.detail = null } }
            }
        }
    }
    state.filters?.let { draft ->
        LogFilterSheet(repository, draft, fixedTokenId != null, onDismiss = { state.filters = null }, apply = apply)
    }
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
