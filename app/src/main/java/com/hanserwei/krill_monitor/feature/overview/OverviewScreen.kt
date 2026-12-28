package com.hanserwei.krill_monitor.feature.overview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.designsystem.KrillSection
import com.hanserwei.krill_monitor.core.designsystem.LocalKrillColors
import com.hanserwei.krill_monitor.core.designsystem.Metric
import com.hanserwei.krill_monitor.core.designsystem.MetricGrid
import com.hanserwei.krill_monitor.core.model.AmountPrecision
import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.core.model.count
import com.hanserwei.krill_monitor.core.model.formatUsd
import com.hanserwei.krill_monitor.core.model.percent
import com.hanserwei.krill_monitor.core.ui.BindAction
import com.hanserwei.krill_monitor.core.ui.OnBeijingDay
import com.hanserwei.krill_monitor.core.ui.PageAction
import com.hanserwei.krill_monitor.core.ui.PageColumn
import com.hanserwei.krill_monitor.core.ui.ReadIssue
import com.hanserwei.krill_monitor.core.ui.WebPage
import com.hanserwei.krill_monitor.feature.announcements.AnnouncementRepository
import com.hanserwei.krill_monitor.core.ui.PrivateContent
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

private class AssetEditor : ViewModel() {
    var draft by mutableStateOf<AssetDraft?>(null)
    fun show(sheet: AssetSheet) { draft = AssetDraft(sheet) }
    fun dismiss() { draft = null }
    override fun onCleared() = dismiss()
}

@Composable
internal fun OverviewScreen(
    repository: OverviewRepository?,
    announcements: AnnouncementRepository,
    snackbar: SnackbarHostState,
    openWebPage: (WebPage) -> Unit,
    onLogin: () -> Unit,
    onAnalytics: (LocalDate?) -> Unit,
    onKeys: () -> Unit,
    onStatus: () -> Unit,
    onPricing: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var pulling by remember { mutableStateOf(false) }
    var returningFromSite by rememberSaveable { mutableStateOf(false) }
    val noticeError = stringResource(R.string.check_notices_error)
    suspend fun load(force: Boolean) = coroutineScope {
        val sync = returningFromSite
        returningFromSite = false
        launch {
            if (announcements.check(force) is KrillResult.Failure && force) {
                scope.launch { snackbar.showSnackbar(noticeError) }
            }
        }
        repository?.refresh(force || sync)
        Unit
    }
    OnBeijingDay { load(false) }
    val refresh: () -> Unit = {
        if (!pulling && repository?.state?.value?.refreshing != true) {
            pulling = true
            scope.launch {
                try { load(true) } finally { pulling = false }
            }
        }
    }
    BindAction(PageAction.Refresh, perform = refresh)
    PullToRefreshBox(
        isRefreshing = pulling, onRefresh = refresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        if (repository == null) {
            GuestOverview(onLogin, { onAnalytics(null) }, onKeys, onStatus, onPricing)
        } else {
            val state by repository.state.collectAsStateWithLifecycle()
            val editor = viewModel { AssetEditor() }
            PageColumn(maxWidth = 920.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ReadIssue(stringResource(R.string.identity), state.identityError, state.stats.data != null)
                    Metrics(state, { onAnalytics(state.day) }) {
                        returningFromSite = true
                        openWebPage(WebPage.Recharge)
                    }
                    ReadIssue(stringResource(R.string.today_stats), state.stats.error, state.stats.data != null)
                    ReadIssue(stringResource(R.string.charge_split), state.split.error, state.split.data != null)
                    ReadIssue(stringResource(R.string.wallet), state.wallet.error, state.wallet.data != null)
                }
                KrillSection(stringResource(R.string.active_plans)) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        ReadIssue(stringResource(R.string.active_plans), state.plans.error, state.plans.data != null)
                        ReadIssue(stringResource(R.string.routes), state.routes.error, state.routes.data != null)
                        if (state.plans.data?.isEmpty() == true) Text(stringResource(R.string.no_subscription))
                        if (state.plans.data == null) Text(if (state.refreshing) stringResource(R.string.loading_plans) else "—")
                        state.plans.data?.forEach { plan ->
                            SubscriptionCard(plan, state) { editor.show(AssetSheet.Gift(it)) }
                        }
                    }
                }
                AssetTools(state, editor::show)
            }
            editor.draft?.let { draft ->
                PrivateContent {
                    AssetForms(draft, state, repository, notify = { message ->
                        scope.launch { snackbar.showSnackbar(message) }
                    }, dismiss = editor::dismiss, website = {
                        editor.dismiss()
                        returningFromSite = true
                        openWebPage(WebPage.Dashboard)
                    })
                }
            }
        }
    }
}

private fun cash(value: BigDecimal?) = if (value != null && value.signum() < 0) {
    "-" + formatUsd(value.abs().max(BigDecimal("0.01")))
} else formatUsd(value)

@Composable
private fun Metrics(state: OverviewState, logs: () -> Unit, recharge: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val semantic = LocalKrillColors.current
    val stats = state.stats.data
    val split = state.split.data
    val wallet = state.wallet.data
    val precision = AmountPrecision.Usage
    MetricGrid { index, cell ->
        when (index) {
            0 -> Metric(
                cell, Icons.AutoMirrored.Rounded.ReceiptLong, stringResource(R.string.today_cost),
                formatUsd(stats?.cost, precision), colors.primaryContainer, colors.onPrimaryContainer, logs,
            ) {
                Text(stringResource(R.string.plan_charge, formatUsd(split?.plan, precision)))
                Text(stringResource(R.string.wallet_charge, formatUsd(split?.balance, precision)))
                Spacer(Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.today_logs), style = MaterialTheme.typography.labelLarge)
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(16.dp))
                }
            }
            1 -> Metric(
                cell, Icons.Rounded.AccountBalanceWallet, stringResource(R.string.wallet),
                cash(wallet?.cash), colors.surfaceContainerHigh, colors.onSurface,
            ) {
                Text(stringResource(R.string.nonrefundable, formatUsd(wallet?.gift)))
                Spacer(Modifier.weight(1f))
                FilledTonalButton(onClick = recharge) {
                    Text(stringResource(R.string.recharge))
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.padding(start = 6.dp).size(16.dp))
                }
            }
            2 -> Metric(
                cell, Icons.Rounded.Bolt, stringResource(R.string.today_requests),
                count(stats?.total), colors.surfaceContainerLow, semantic.success,
            ) {
                Text(stringResource(R.string.requests_ok, count(stats?.succeeded)), color = semantic.success)
                Text(stringResource(R.string.requests_failed, count(stats?.failed)),
                    color = if ((stats?.failed ?: 0) > 0) colors.error else colors.onSurfaceVariant)
            }
            3 -> Metric(
                cell, Icons.Rounded.DataUsage, stringResource(R.string.today_cache),
                percent(stats?.hitRate), colors.surfaceContainerLow, semantic.fluctuation,
            ) {
                val channels = stats?.channels.orEmpty()
                if (channels.isEmpty()) Text(stringResource(R.string.cache_channels))
                channels.take(3).forEach {
                    Text("${it.name ?: "—"}  ${percent(it.ratio)}")
                }
            }
        }
    }
}
