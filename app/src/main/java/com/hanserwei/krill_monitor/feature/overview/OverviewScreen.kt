package com.hanserwei.krill_monitor.feature.overview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.designsystem.KrillSection
import com.hanserwei.krill_monitor.core.designsystem.LocalKrillColors
import com.hanserwei.krill_monitor.core.model.AmountPrecision
import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.core.model.formatUsd
import com.hanserwei.krill_monitor.core.ui.OnBeijingDay
import com.hanserwei.krill_monitor.core.ui.PageColumn
import com.hanserwei.krill_monitor.core.ui.ReadIssue
import com.hanserwei.krill_monitor.core.ui.WebPage
import com.hanserwei.krill_monitor.feature.announcements.AnnouncementRepository
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

@Composable
internal fun OverviewScreen(
    repository: OverviewRepository?,
    announcements: AnnouncementRepository,
    snackbar: SnackbarHostState,
    openWebPage: (WebPage) -> Unit,
    onLogin: () -> Unit,
    onAnalytics: () -> Unit,
    onKeys: () -> Unit,
    onStatus: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var pulling by remember { mutableStateOf(false) }
    var returningFromSite by remember { mutableStateOf(false) }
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
    PullToRefreshBox(
        isRefreshing = pulling,
        onRefresh = {
            if (!pulling && repository?.state?.value?.refreshing != true) {
                pulling = true
                scope.launch {
                    try { load(true) } finally { pulling = false }
                }
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) {
        if (repository == null) {
            GuestOverview(onLogin, onAnalytics, onKeys, onStatus) { openWebPage(WebPage.Pricing) }
        } else {
            val state by repository.state.collectAsStateWithLifecycle()
            var sheet by remember { mutableStateOf<AssetSheet?>(null) }
            PageColumn {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ReadIssue(stringResource(R.string.identity), state.identityError, state.stats.data != null)
                    Metrics(state, onAnalytics) {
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
                            SubscriptionCard(plan, state) { sheet = AssetSheet.Gift(it) }
                        }
                    }
                }
                AssetTools(state) { sheet = it }
            }
            sheet?.let {
                AssetForms(it, state, repository, notify = { message ->
                    scope.launch { snackbar.showSnackbar(message) }
                }, dismiss = { sheet = null }, website = {
                    sheet = null
                    returningFromSite = true
                    openWebPage(WebPage.Dashboard)
                })
            }
        }
    }
}

private fun percent(value: BigDecimal?) = value?.coerceIn(BigDecimal.ZERO, BigDecimal.ONE)
    ?.movePointRight(2)?.setScale(1, RoundingMode.HALF_UP)?.stripTrailingZeros()?.toPlainString()?.plus("%") ?: "—"

private fun count(value: Long?) = value?.let { NumberFormat.getIntegerInstance(Locale.US).format(it) } ?: "—"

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
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth / LocalDensity.current.fontScale >= 316.dp) 2 else 1
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (row in 0 until 4 step columns) {
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    repeat(columns) { col ->
                        val cell = Modifier.weight(1f).fillMaxHeight()
                        when (row + col) {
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
            }
        }
    }
}

@Composable
private fun Metric(
    modifier: Modifier,
    icon: ImageVector,
    label: String,
    value: String,
    background: Color,
    accent: Color,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = MaterialTheme.shapes.largeIncreased
    val body: @Composable () -> Unit = {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(icon, null, Modifier.size(18.dp), tint = accent)
                Text(label, style = MaterialTheme.typography.labelLarge)
            }
            Text(
                value, color = accent, modifier = Modifier.padding(vertical = 3.dp),
                style = if (value.length > 9) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
            )
            ProvideTextStyle(MaterialTheme.typography.bodySmall) { content() }
        }
    }
    if (onClick != null) Surface(onClick = onClick, modifier = modifier, shape = shape, color = background, content = body)
    else Surface(modifier = modifier, shape = shape, color = background, content = body)
}
