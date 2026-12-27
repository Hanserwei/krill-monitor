package com.hanserwei.krill_monitor.feature.analytics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.designsystem.KrillButton
import com.hanserwei.krill_monitor.core.model.AmountPrecision
import com.hanserwei.krill_monitor.core.model.KrillTime
import com.hanserwei.krill_monitor.core.model.formatUsd
import com.hanserwei.krill_monitor.core.network.LOG_PAGE_SIZE
import com.hanserwei.krill_monitor.core.ui.EmptyState
import com.hanserwei.krill_monitor.core.ui.OnBeijingDay
import com.hanserwei.krill_monitor.core.ui.PageColumn
import com.hanserwei.krill_monitor.core.ui.ReadIssue
import com.hanserwei.krill_monitor.feature.overview.OverviewRepository
import com.hanserwei.krill_monitor.feature.overview.Section
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.launch

@Composable
internal fun AnalyticsScreen(repository: OverviewRepository?, onLogin: () -> Unit) {
    if (repository == null) {
        PageColumn {
            EmptyState(Icons.Rounded.Insights, stringResource(R.string.usage_title), stringResource(R.string.usage_locked)) {
                KrillButton(stringResource(R.string.login_title), Icons.AutoMirrored.Rounded.Login, onLogin)
            }
        }
        return
    }
    var day by remember { mutableStateOf(KrillTime.day(Instant.now())) }
    OnBeijingDay { day = it }
    key(day) { Logs(repository, day) }
}

@Composable
private fun Logs(repository: OverviewRepository, day: LocalDate) {
    val scope = rememberCoroutineScope()
    var page by remember { mutableIntStateOf(1) }
    var result by remember { mutableStateOf(Section<LogPage>()) }
    var loading by remember { mutableStateOf(false) }
    suspend fun load(wanted: Int, force: Boolean = false) {
        if (loading) return
        loading = true
        try {
            val response = repository.logs(day, wanted, force)
            result = result.merge(response)
            page = result.data?.page ?: page
        } finally {
            loading = false
        }
    }
    LaunchedEffect(day) { load(1) }
    val refresh: () -> Unit = { scope.launch { load(page, force = true) } }
    PullToRefreshBox(isRefreshing = loading, onRefresh = refresh, modifier = Modifier.fillMaxSize()) {
        val logs = result.data
        key(page) {
            LazyColumn(
                Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(16.dp),
            ) {
                item {
                    Column(Modifier.widthIn(max = 680.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.today_logs), style = MaterialTheme.typography.titleLarge)
                        Text("$day  ·  UTC+8", style = MaterialTheme.typography.bodyMedium)
                        ReadIssue(stringResource(R.string.today_logs), result.error, logs != null)
                        if (result.error != null) TextButton(onClick = refresh) { Text(stringResource(R.string.retry)) }
                    }
                }
                if (logs?.rows?.isEmpty() == true) item { Text(stringResource(R.string.no_requests)) }
                items(logs?.rows.orEmpty()) { row ->
                    Surface(
                        modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(), shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(row.model ?: "—", Modifier.padding(end = 8.dp), style = MaterialTheme.typography.titleMedium)
                                Text(formatUsd(row.cost, AmountPrecision.Request), color = MaterialTheme.colorScheme.primary)
                            }
                            Text(stringResource(R.string.log_channel, row.channel ?: "—", row.status ?: "—"))
                            Text(row.time?.let(KrillTime::format) ?: "—", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (logs != null && (page > 1 || (logs.total ?: 0) > LOG_PAGE_SIZE)) item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                        FilledTonalButton(enabled = !loading && page > 1, onClick = { scope.launch { load(page - 1) } }) {
                            Text(stringResource(R.string.previous))
                        }
                        Text(stringResource(R.string.page_number, page))
                        FilledTonalButton(
                            enabled = !loading && page.toLong() * LOG_PAGE_SIZE < (logs.total ?: 0),
                            onClick = { scope.launch { load(page + 1) } },
                        ) { Text(stringResource(R.string.next)) }
                    }
                }
            }
        }
    }
}
