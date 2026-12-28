package com.hanserwei.krill_monitor.feature.keys

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.QueryStats
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.designsystem.Metric
import com.hanserwei.krill_monitor.core.designsystem.MetricGrid
import com.hanserwei.krill_monitor.core.model.AmountPrecision
import com.hanserwei.krill_monitor.core.model.Section
import com.hanserwei.krill_monitor.core.model.count
import com.hanserwei.krill_monitor.core.model.formatUsd
import com.hanserwei.krill_monitor.core.model.percent
import com.hanserwei.krill_monitor.core.ui.ReadIssue
import com.hanserwei.krill_monitor.core.ui.dismissOnEscape
import com.hanserwei.krill_monitor.feature.analytics.AnalyticsRepository
import com.hanserwei.krill_monitor.feature.analytics.LogQuery
import com.hanserwei.krill_monitor.feature.analytics.LogScreen
import com.hanserwei.krill_monitor.feature.analytics.LogState
import com.hanserwei.krill_monitor.feature.analytics.UsageStats
import com.hanserwei.krill_monitor.feature.analytics.formatRate
import com.hanserwei.krill_monitor.feature.analytics.formatRequestCost
import com.hanserwei.krill_monitor.feature.analytics.ratio
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

private class DailyState : ViewModel() {
    var lastRefresh = 0
    val expanded = mutableStateOf(false)
}

@Composable
internal fun KeyDetailScreen(
    id: Long, repository: KeysRepository, analytics: AnalyticsRepository, refresh: Int,
) {
    val fontScale = LocalDensity.current.fontScale
    val state = viewModel { LogState(LogQuery.keyDetail(id, Instant.now())) }
    val history = viewModel { DailyState() }
    var pull by remember { mutableIntStateOf(0) }
    var daily by remember(refresh, pull) { mutableStateOf<Section<List<SubscriptionDay>>?>(null) }
    LaunchedEffect(refresh, pull) { daily = Section<List<SubscriptionDay>>().merge(repository.dailyConsumption()) }
    SideEffect(refresh) {
        if (refresh != history.lastRefresh) {
            history.lastRefresh = refresh
            state.applyQuery(state.query.refreshed(Instant.now()))
        }
    }
    LogScreen(
        analytics, state, fixedTokenId = id, onRefresh = { pull++ },
        metrics = { stats -> KeyMetrics(stats, daily, fontScale) },
    )
}

@Composable
private fun KeyMetrics(stats: UsageStats?, daily: Section<List<SubscriptionDay>>?, fontScale: Float) {
    val colors = MaterialTheme.colorScheme
    val days = remember(daily) { daily?.data.orEmpty().groupBy { it.date }.toList() }
    val latest = days.firstOrNull()
    var expanded by viewModel { DailyState() }.expanded
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MetricGrid(fontScale) { index, cell ->
            when (index) {
                0 -> Metric(
                    cell, Icons.Rounded.QueryStats, stringResource(R.string.total_requests), count(stats?.total),
                    colors.primaryContainer, colors.onPrimaryContainer,
                ) {
                    Text(stringResource(R.string.requests_ok, count(stats?.succeeded)))
                    Text(stringResource(R.string.requests_failed, count(stats?.failed)))
                    Text("RPM　" + formatRate(stats?.rpm))
                    Text("TPM　" + formatRate(stats?.tpm))
                }
                1 -> Metric(
                    cell, Icons.Rounded.DataUsage, stringResource(R.string.total_tokens), count(stats?.tokens?.total),
                    colors.secondaryContainer, colors.onSecondaryContainer,
                ) {
                    Text(stringResource(R.string.token_input) + "　" + count(stats?.tokens?.input))
                    Text(stringResource(R.string.token_output) + "　" + count(stats?.tokens?.output))
                    Text(stringResource(R.string.token_read) + "　" + count(stats?.tokens?.read))
                    Text(stringResource(R.string.token_write) + "　" + count(stats?.tokens?.write))
                }
                2 -> Metric(
                    cell, Icons.Rounded.AccountBalanceWallet, stringResource(R.string.request_spend),
                    formatRequestCost(stats?.cost), colors.tertiaryContainer, colors.onTertiaryContainer,
                ) {
                    Text(stringResource(R.string.cache_rate) + "　" + percent(stats?.hitRate))
                    Text(stringResource(R.string.key_filtered))
                }
                else -> Metric(
                    cell, Icons.Rounded.CalendarMonth, stringResource(R.string.active_daily),
                    formatUsd(latest?.second?.totalUsed(), AmountPrecision.Usage),
                    colors.surfaceContainerHigh, colors.primary, onClick = if (latest != null) ({ expanded = true }) else null,
                ) {
                    Text(stringResource(R.string.account_wide))
                    when {
                        daily == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                        latest != null -> {
                            Text(latest.first.toString())
                            RecentDays(remember(days) { days.take(5).asReversed().map { it.second.totalUsed() } })
                            Text(stringResource(R.string.daily_history), color = colors.primary)
                        }
                        daily.error == null -> Text(stringResource(R.string.no_daily))
                    }
                }
            }
        }
        ReadIssue(stringResource(R.string.active_daily), daily?.error)
    }
    if (expanded) DailySheet(days) { expanded = false }
}

@Composable
private fun RecentDays(amounts: List<BigDecimal?>) {
    val peak = remember(amounts) { amounts.maxOfOrNull { it ?: BigDecimal.ZERO } } ?: return
    if (amounts.size < 2 || peak.signum() <= 0) return
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.extraSmall
    Row(Modifier.fillMaxWidth().height(26.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.Bottom) {
        amounts.forEachIndexed { index, amount ->
            val fraction = ratio(amount, peak)?.toFloat()?.coerceIn(0f, 1f) ?: 0f
            Box(Modifier.weight(1f).height((26 * fraction).dp).background(
                if (index == amounts.lastIndex) colors.primary else colors.outline,
                shape,
            ))
        }
    }
}

private fun List<SubscriptionDay>.totalUsed(): BigDecimal? =
    fold(BigDecimal.ZERO) { sum, entry -> sum + (entry.used ?: return null) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DailySheet(days: List<Pair<LocalDate, List<SubscriptionDay>>>, dismiss: () -> Unit) {
    ModalBottomSheet(
        contentWindowInsets = { WindowInsets.safeDrawing },
        modifier = Modifier.dismissOnEscape(dismiss),
        onDismissRequest = dismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.active_daily), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.daily_explained), style = MaterialTheme.typography.bodyMedium)
            val peak = remember(days) { days.maxOfOrNull { it.second.totalUsed() ?: BigDecimal.ZERO } }
            LazyColumn(
                modifier = Modifier.weight(1f, fill = false),
                contentPadding = PaddingValues(top = 14.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(days, key = { it.first.toEpochDay() }, contentType = { "day" }) { (date, subscriptions) ->
                    val total = remember(subscriptions) { subscriptions.totalUsed() }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(date.toString(), style = MaterialTheme.typography.titleSmall)
                            Text(formatRequestCost(total), color = MaterialTheme.colorScheme.primary)
                        }
                        ratio(total, peak)?.let { LinearProgressIndicator(progress = { it.toFloat() }, modifier = Modifier.fillMaxWidth()) }
                        subscriptions.forEach { day ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(listOfNotNull(day.plan, "#${day.id}").joinToString(" "), Modifier.weight(1f))
                                Text(formatRequestCost(day.used))
                            }
                        }
                    }
                    HorizontalDivider(Modifier.padding(top = 12.dp))
                }
            }
        }
    }
}
