package com.hanserwei.krill_monitor.feature.analytics

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.designsystem.KrillButton
import com.hanserwei.krill_monitor.core.ui.AdaptiveTabs
import com.hanserwei.krill_monitor.core.ui.EmptyState
import com.hanserwei.krill_monitor.core.ui.PageColumn
import java.time.Instant

@Composable
internal fun AnalyticsScreen(repository: AnalyticsRepository?, onLogin: () -> Unit, open: (LogQuery) -> Unit) {
    val logs = dropUnlessResumed {
        if (repository == null) onLogin() else open(LogQuery.today(Instant.now()))
    }
    Column(Modifier.fillMaxSize()) {
        AnalyticsTabs(false, logs)
        if (repository == null) {
            PageColumn {
                EmptyState(Icons.Rounded.Insights, stringResource(R.string.usage_title), stringResource(R.string.usage_locked)) {
                    KrillButton(stringResource(R.string.login_title), Icons.AutoMirrored.Rounded.Login, onLogin)
                }
            }
        } else {
            val period = rememberSaveable { mutableStateOf(UsagePeriod.Days7) }
            val metric = rememberSaveable { mutableStateOf(TrendMetric.Cost) }
            val state = viewModel { UsageState(period.value) }
            UsageScreen(repository, state, period, metric, open)
        }
    }
}

@Composable
internal fun LogsScreen(repository: AnalyticsRepository, initial: LogQuery?, consumed: () -> Unit, back: () -> Unit) {
    val state = viewModel { LogState(initial ?: LogQuery.today(Instant.now())) }
    if (initial != null) SideEffect(initial) { consumed() }
    Column(Modifier.fillMaxSize()) {
        AnalyticsTabs(true, back)
        LogScreen(repository, state)
    }
}

@Composable
private fun AnalyticsTabs(logs: Boolean, switch: () -> Unit) {
    val selected = if (logs) 1 else 0
    AdaptiveTabs(listOf(stringResource(R.string.usage_analysis), stringResource(R.string.request_logs)), selected) {
        if (it != selected) switch()
    }
}
