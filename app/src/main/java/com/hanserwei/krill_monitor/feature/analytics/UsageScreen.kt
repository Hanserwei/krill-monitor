package com.hanserwei.krill_monitor.feature.analytics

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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.DonutSmall
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.designsystem.LocalKrillColors
import com.hanserwei.krill_monitor.core.designsystem.Metric
import com.hanserwei.krill_monitor.core.designsystem.MetricGrid
import com.hanserwei.krill_monitor.core.model.AmountPrecision
import com.hanserwei.krill_monitor.core.model.Section
import com.hanserwei.krill_monitor.core.model.count
import com.hanserwei.krill_monitor.core.model.formatUsd
import com.hanserwei.krill_monitor.core.model.percent
import com.hanserwei.krill_monitor.core.ui.BindAction
import com.hanserwei.krill_monitor.core.ui.LocalPageInsets
import com.hanserwei.krill_monitor.core.ui.PageAction
import com.hanserwei.krill_monitor.core.ui.ReadIssue
import com.hanserwei.krill_monitor.core.ui.ResponsiveChoices
import com.hanserwei.krill_monitor.core.ui.rowKeys
import java.math.BigDecimal
import java.time.Instant

/** Retain the selected chart and scroll position while inspecting its logs. */
internal class UsageState(initial: UsagePeriod) : ViewModel() {
    var selection by mutableIntStateOf(-1)
    var report by mutableStateOf<Section<UsageReport>?>(null)
    var window by mutableStateOf(newWindow(initial))
        private set
    var generation by mutableIntStateOf(0)
        private set

    private fun newWindow(period: UsagePeriod) = UsageWindow(period, period.window(Instant.now()))

    fun load(period: UsagePeriod) {
        selection = -1
        report = null
        window = newWindow(period)
        generation++
    }
}

@Composable
internal fun UsageScreen(
    repository: AnalyticsRepository, state: UsageState, selectedPeriod: MutableState<UsagePeriod>,
    metric: MutableState<TrendMetric>, onLogs: (LogQuery) -> Unit,
) {
    val fontScale = LocalDensity.current.fontScale
    val window = state.window
    val period = window.period
    val response = state.report
    val report = response?.data
    val models = report?.models?.data.orEmpty()
    val plans = report?.plans?.data.orEmpty()
    val modelKeys = remember(models) { models.rowKeys { it.name } }
    val planKeys = remember(plans) { plans.rowKeys { it.id ?: it.name } }
    val total = remember(models, report?.stats?.data?.total) {
        report?.stats?.data?.total?.toBigDecimal() ?: if (models.all { it.requests != null }) {
            models.sumOf { requireNotNull(it.requests).toBigDecimal() }
        } else null
    }
    val refresh = { if (response != null) state.load(period) }
    BindAction(PageAction.Refresh, perform = refresh)
    LaunchedEffect(state.generation) {
        if (response == null) {
            val result = repository.usage(window)
            if (window == state.window) state.report = result
        }
    }

    PullToRefreshBox(
        isRefreshing = response == null && state.generation > 0,
        onRefresh = refresh,
        modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            state = rememberLazyListState(), modifier = Modifier.widthIn(max = 920.dp).fillMaxSize(),
            contentPadding = LocalPageInsets.current + PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "filters", contentType = "filters") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ResponsiveChoices(UsagePeriod.entries, period, { stringResource(it.label) }) { choice ->
                        if (choice != period) {
                            selectedPeriod.value = choice
                            state.load(choice)
                        }
                    }
                    Text(
                        stringResource(R.string.beijing_range, window.range.label()),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (response == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    ReadIssue(stringResource(R.string.identity), response?.error)
                    ReadIssue(stringResource(R.string.usage_analysis), report?.stats?.error)
                    ReadIssue(stringResource(R.string.charge_split), report?.charges?.error)
                    if (response?.error != null || report?.stats?.error != null || report?.charges?.error != null) {
                        TextButton(onClick = refresh) { Text(stringResource(R.string.retry)) }
                    }
                }
            }
            if (report != null) {
                val stats = report.stats.data
                item(key = "metrics", contentType = "metrics") { UsageMetrics(stats, report.charges.data, fontScale) { onLogs(LogQuery(window.range)) } }
                if (stats != null) item(key = "trend", contentType = "trend") { TrendCard(stats.trend, state, metric, onLogs) }

                item(key = "models", contentType = "models") { SectionHeading(R.string.model_usage, report.models, R.string.no_models, refresh) }
                itemsIndexed(models, key = { i, _ -> "model/" + modelKeys[i] }, contentType = { _, _ -> "model" }) { index, model ->
                    ModelCard(index + 1, model, ratio(model.requests?.toBigDecimal(), total)) {
                        model.name?.let { onLogs(window.modelLogs(it)) }
                    }
                }
                item(key = "plans", contentType = "plans") { SectionHeading(R.string.plan_usage, report.plans, R.string.no_subscription, refresh) }
                itemsIndexed(plans, key = { i, _ -> "plan/" + planKeys[i] }, contentType = { _, _ -> "plan" }) { _, plan ->
                    PlanCard(plan)
                }
            }
        }
    }
}

@Composable
private fun UsageMetrics(stats: UsageStats?, split: Charges?, fontScale: Float, onLogs: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val semantic = LocalKrillColors.current
    fun amount(value: BigDecimal?) = formatUsd(value, AmountPrecision.Usage)
    MetricGrid(fontScale) { index, cell ->
        when (index) {
            0 -> Metric(
                cell, Icons.AutoMirrored.Rounded.ReceiptLong, stringResource(R.string.request_spend),
                amount(stats?.cost), colors.primaryContainer, colors.onPrimaryContainer, onLogs,
            ) {
                FlowRow(itemVerticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.request_logs), style = MaterialTheme.typography.labelLarge)
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(18.dp))
                }
            }
            1 -> Metric(
                cell, Icons.Rounded.DonutSmall, stringResource(R.string.deduction), amount(split?.deduction),
                colors.surfaceContainerHigh, colors.onSurface,
            ) {
                Text(stringResource(R.string.same_day_amount, amount(split?.sameDay)))
                Text(stringResource(R.string.carryover_amount, amount(split?.carryover)))
                Text(stringResource(R.string.wallet_charge, amount(split?.balance)))
            }
            2 -> Metric(
                cell, Icons.Rounded.Bolt, stringResource(R.string.requests), count(stats?.total),
                colors.surfaceContainerLow, semantic.success,
            ) {
                Text(stringResource(R.string.requests_ok, count(stats?.succeeded)))
                Text(stringResource(R.string.requests_failed, count(stats?.failed)))
            }
            3 -> Metric(
                cell, Icons.Rounded.DataUsage, stringResource(R.string.total_tokens), count(stats?.tokens?.total),
                colors.surfaceContainerLow, semantic.fluctuation,
            ) {
                Text(stringResource(R.string.includes_reasoning, count(stats?.tokens?.reasoning)))
            }
        }
    }
}

@Composable
private fun SectionHeading(label: Int, data: Section<out List<*>>, empty: Int, retry: () -> Unit) {
    Column(Modifier.padding(top = 8.dp)) {
        Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
        ReadIssue(stringResource(label), data.error)
        if (data.error != null) TextButton(onClick = retry) { Text(stringResource(R.string.retry)) }
        else if (data.data?.isEmpty() == true) Text(stringResource(empty), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ModelCard(rank: Int, model: ModelUsage, share: BigDecimal?, onClick: () -> Unit) {
    Surface(
        onClick = onClick, enabled = model.name != null, modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("#$rank", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text(model.name ?: "—", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text(formatUsd(model.cost, AmountPrecision.Usage), style = MaterialTheme.typography.titleSmall)
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, stringResource(R.string.model_logs), Modifier.size(20.dp))
            }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(R.string.model_requests, count(model.requests), percent(share)), style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.model_tokens, count(model.tokens)), style = MaterialTheme.typography.bodySmall)
            }
            Progress(share)
        }
    }
}

@Composable
private fun PlanCard(plan: PlanUsage) {
    Surface(
        modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(listOfNotNull(plan.name, plan.id?.let { "#$it" }).joinToString(" ").ifBlank { "—" },
                    style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.plan_spend, formatUsd(plan.used), formatUsd(plan.limit)),
                    style = MaterialTheme.typography.bodyMedium)
            }
            Progress(ratio(plan.used, plan.limit))
        }
    }
}

@Composable
private fun Progress(fraction: BigDecimal?) {
    if (fraction == null) return
    LinearProgressIndicator(
        progress = { fraction.toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth(),
        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    )
}
