package com.hanserwei.krill_monitor.feature.overview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.designsystem.LocalKrillColors
import com.hanserwei.krill_monitor.core.model.KrillTime
import com.hanserwei.krill_monitor.core.model.formatUsd
import com.hanserwei.krill_monitor.core.ui.ReadIssue
import java.math.BigDecimal
import java.time.Instant
import java.time.temporal.ChronoUnit

internal fun Instant?.timestamp() = this?.let(KrillTime::format) ?: "—"

@Composable
internal fun SubscriptionCard(plan: Subscription, state: OverviewState, give: (Long) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val days = plan.end?.let { ChronoUnit.DAYS.between(state.day, KrillTime.day(it)) }
    val warning = plan.frozen || days != null && days <= 3
    Card(
        Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLow),
    ) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.padding(end = 10.dp)) {
                    Text(plan.name ?: "—", style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.subscription_id, plan.id?.toString() ?: "—"),
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = if (warning) colors.tertiaryContainer else colors.primaryContainer,
                ) {
                    Text(
                        when {
                            plan.frozen -> stringResource(R.string.frozen)
                            days == null -> "—"
                            days < 0 -> stringResource(R.string.expired)
                            days == 0L -> stringResource(R.string.expires_today)
                            else -> stringResource(R.string.plan_days, days)
                        },
                        modifier = Modifier.padding(vertical = 6.dp, horizontal = 12.dp),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Detail(stringResource(R.string.acquired, plan.start.timestamp()))
                Detail(stringResource(R.string.ends, plan.end.timestamp()))
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (plan.routes.isEmpty()) Detail(stringResource(R.string.routes_unknown))
                plan.routes.forEach { key ->
                    Surface(shape = MaterialTheme.shapes.small, color = colors.secondaryContainer) {
                        Row(
                            Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.Language, null, Modifier.size(16.dp))
                            Text(state.routes.data?.get(key) ?: key, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
            HorizontalDivider(color = colors.outlineVariant)
            if (plan.quotas.isEmpty()) Detail(stringResource(R.string.unknown_quota))
            plan.quotas.forEach { QuotaIndicator(it) }
            val vouchers = plan.id?.let { state.gifts.data?.forSubscription(it) }
            val available = vouchers?.count { it.available }
            FilledTonalButton(
                onClick = { plan.id?.let(give) },
                enabled = plan.id != null,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Rounded.CardGiftcard, null, Modifier.padding(end = 8.dp).size(18.dp))
                Text(if (available == null) stringResource(R.string.give) else stringResource(R.string.give_count, available))
            }
            ReadIssue(stringResource(R.string.gift), state.gifts.error, state.gifts.data != null)
        }
    }
}

@Composable
private fun QuotaIndicator(quota: Quota) {
    val requests = quota.unit == QuotaUnit.Requests
    val title = when (quota.period) {
        QuotaPeriod.FiveHours -> R.string.five_hours
        QuotaPeriod.Week -> R.string.week_quota
        QuotaPeriod.Month -> R.string.month_quota
        QuotaPeriod.Total -> R.string.total_quota
        QuotaPeriod.Carryover -> R.string.carry_quota
    }
    fun value(amount: BigDecimal?) = when (quota.unit) {
        QuotaUnit.Usd -> formatUsd(amount)
        else -> amount?.stripTrailingZeros()?.toPlainString() ?: "—"
    }
    val unit = when (quota.unit) {
        QuotaUnit.Usd -> ""
        QuotaUnit.Credits -> " Credits"
        QuotaUnit.Requests -> stringResource(R.string.requests_unit)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(title), Modifier.padding(end = 12.dp), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(if (requests) R.string.quota_used else R.string.quota_remaining,
                    value(quota.amount), value(quota.limit), unit),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        quota.progress?.let { fraction ->
            val warning = if (requests) fraction >= 0.9f else fraction <= 0.1f
            LinearProgressIndicator(
                progress = { fraction }, modifier = Modifier.fillMaxWidth().height(8.dp),
                color = if (warning) LocalKrillColors.current.warning else MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            )
        }
        quota.window?.let {
            Detail(stringResource(R.string.week_window, it.start.timestamp(), it.endInclusive.timestamp()))
        }
    }
}

@Composable
internal fun Detail(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
