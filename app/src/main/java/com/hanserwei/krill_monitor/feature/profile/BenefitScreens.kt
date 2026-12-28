package com.hanserwei.krill_monitor.feature.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.designsystem.Metric
import com.hanserwei.krill_monitor.core.designsystem.MetricGrid
import com.hanserwei.krill_monitor.core.model.formatUsd
import com.hanserwei.krill_monitor.core.ui.AdaptiveTabs
import com.hanserwei.krill_monitor.core.ui.PageColumn
import com.hanserwei.krill_monitor.core.ui.WebPage
import com.hanserwei.krill_monitor.core.ui.dismissOnEscape
import java.math.MathContext

private class BenefitsDraft : ViewModel() {
    val name = mutableStateOf("")
    val code = mutableStateOf("")
    val confirm = mutableStateOf(false)
    val limits = mutableStateMapOf<Long, MutableMap<Period, String>>()
}

@Composable
internal fun FamilyScreen(repo: BenefitsRepository, web: (WebPage) -> Unit) {
    val action = rememberSubmission()
    PageColumn {
        Load(repo, repo::family) { family, reload ->
            if (family == null) {
                var name by viewModel { BenefitsDraft() }.name
                val created = stringResource(R.string.family_created)
                Panel(stringResource(R.string.create_family)) {
                    Note(stringResource(R.string.family_hint))
                    Field(stringResource(R.string.family_name), name, enabled = !action.busy) { name = it }
                    Button(
                        enabled = !action.busy && name.isNotBlank(),
                        onClick = { action.run({ repo.create(name) }) { action.show(created); reload() } },
                    ) { Text(stringResource(R.string.create_family)) }
                }
            } else {
                Panel(family.name ?: stringResource(R.string.profile_family)) {
                    Text(stringResource(R.string.family_count, family.used, family.maximum))
                    family.pending.forEach { Note(stringResource(R.string.family_pending, it ?: "—")) }
                    if (family.owner && family.used < family.maximum) {
                        WebButton(web, WebPage.Family, stringResource(R.string.family_invite))
                    }
                    TextButton(reload, enabled = !action.busy) { Text(stringResource(R.string.family_refresh)) }
                }
                family.members.forEach { member ->
                    key(member.id) { MemberCard(repo, family, member, action, reload) }
                }
            }
        }
        Feedback(action)
        WebButton(web, WebPage.Family, stringResource(R.string.family_web))
    }
}

@Composable
private fun MemberCard(
    repo: BenefitsRepository, family: Family, member: FamilyMember, action: Submission, reload: () -> Unit,
) {
    val edits = viewModel { BenefitsDraft() }.limits
    val amounts = edits[member.id]
    val labels = listOf(stringResource(R.string.family_day), stringResource(R.string.family_week), stringResource(R.string.family_month))
    Panel(member.email ?: "#${member.id}") {
        Note(if (member.owner) stringResource(R.string.family_owner) else stringResource(R.string.family_member))
        for (period in Period.entries) {
            val limit = member.limits[period]
            val amount = if (limit == null) stringResource(R.string.no_limit) else formatUsd(limit)
            Text("${labels[period.ordinal]}　${formatUsd(member.spent[period])} / $amount")
        }
        if (family.owner && amounts == null) {
            FilledTonalButton({
                edits[member.id] = mutableStateMapOf<Period, String>().apply {
                    member.limits.forEach { (period, limit) -> put(period, limit?.toPlainString().orEmpty()) }
                }
            }, enabled = !action.busy) { Text(stringResource(R.string.edit_limit)) }
        }
        if (family.owner && amounts != null) {
            Note(stringResource(R.string.family_limits))
            for (period in Period.entries) {
                Field(
                    stringResource(R.string.period_limit, labels[period.ordinal]), amounts.getValue(period),
                    KeyboardType.Decimal, !action.busy,
                ) { amounts[period] = it }
            }
            val done = stringResource(R.string.limit_updated)
            FlowRow {
                Button(
                    enabled = !action.busy && amounts.values.all { it.isBlank() || it.money() != null },
                    onClick = {
                        action.run({ repo.update(family, member, amounts.toMap()) }) { edits.remove(member.id); action.show(done); reload() }
                    },
                ) { Text(stringResource(R.string.profile_save)) }
                TextButton({ edits.remove(member.id) }, enabled = !action.busy) { Text(stringResource(R.string.cancel)) }
            }
        }
    }
}

@Composable
internal fun RebateScreen(repo: BenefitsRepository, subTab: MutableIntState, web: (WebPage) -> Unit, copy: (String) -> Unit) {
    var tab by subTab
    Column {
        AdaptiveTabs(listOf(stringResource(R.string.rebate_stats), stringResource(R.string.rebate_history), stringResource(R.string.withdrawals)), tab) { tab = it }
        if (tab == 0) {
            PageColumn(maxWidth = 920.dp) {
                Load(repo, repo::balance) { values, _ ->
                    val labels = listOf(stringResource(R.string.rebate_available), stringResource(R.string.rebate_pending), stringResource(R.string.withdrawing), stringResource(R.string.withdrawn))
                    val icons = listOf(Icons.Rounded.Savings, Icons.Rounded.Schedule, Icons.Rounded.Payments, Icons.Rounded.CheckCircle)
                    val colors = MaterialTheme.colorScheme
                    MetricGrid { index, modifier ->
                        Metric(
                            modifier, icons[index], labels[index], formatUsd(values[index]),
                            if (index == 0) colors.primaryContainer else colors.surfaceContainerLow,
                            if (index == 0) colors.onPrimaryContainer else colors.primary,
                        ) { }
                    }
                }
                val action = rememberSubmission()
                Load(repo, repo::invite) { invite, reload ->
                    Panel(stringResource(R.string.invite_title)) {
                        Text(invite.code ?: "—", style = MaterialTheme.typography.titleLarge)
                        Note(stringResource(R.string.referral_summary, invite.count ?: "—", formatUsd(invite.earned)))
                        invite.link?.let { link ->
                            Note(link)
                            FilledTonalButton({ copy(link) }) { Text(stringResource(R.string.copy_invite)) }
                        }
                    }
                    if (invite.bound == false) {
                        val draft = viewModel { BenefitsDraft() }
                        var code by draft.code
                        var confirm by draft.confirm
                        val done = stringResource(R.string.invite_bound)
                        Panel(stringResource(R.string.bind_invite)) {
                            Field(stringResource(R.string.inviter_code), code, enabled = !action.busy) { code = it }
                            Button({ confirm = true }, enabled = !action.busy && code.isNotBlank() && code.trim() != invite.code) {
                                Text(stringResource(R.string.bind_invite))
                            }
                        }
                        if (confirm) AlertDialog(
                            modifier = Modifier.dismissOnEscape { confirm = false },
                            onDismissRequest = { confirm = false },
                            title = { Text(stringResource(R.string.confirm_invite)) },
                            text = { Text(code.trim()) },
                            confirmButton = {
                                TextButton({
                                    confirm = false
                                    action.run({ repo.bind(invite, code) }) { action.show(done); reload() }
                                }) { Text(stringResource(R.string.bind_invite)) }
                            },
                            dismissButton = { TextButton({ confirm = false }) { Text(stringResource(R.string.cancel)) } },
                        )
                    }
                }
                Feedback(action)
                WebButton(web, WebPage.Rebate, stringResource(R.string.web_withdraw))
            }
        } else key(tab) {
            val withdrawal = tab == 2
            Records(
                section = if (withdrawal) "withdrawals" else "rewards", key = { it.time },
                load = { repo.rewards(it, withdrawal) },
                header = { WebButton(web, WebPage.Rebate, stringResource(R.string.web_withdraw)) },
            ) { record ->
                val status = when (record.status) {
                    "pending" -> if (withdrawal) stringResource(R.string.withdraw_pending) else stringResource(R.string.rebate_pending)
                    "approved" -> stringResource(R.string.approved)
                    "rejected" -> stringResource(R.string.rejected)
                    "cancelled" -> stringResource(R.string.cancelled_status)
                    "settled", "credited" -> stringResource(R.string.credited)
                    else -> record.status ?: "—"
                }
                Panel("${formatUsd(record.amount)} · $status") {
                    if (withdrawal) {
                        Text(stringResource(R.string.withdraw_fee, formatUsd(record.fee), formatUsd(record.paid)))
                        Note(record.time.stamp())
                    } else {
                        Text(if (record.type == "rebate_plan") stringResource(R.string.plan_rebate) else stringResource(R.string.quota_rebate))
                        record.source?.let { Note(it) }
                        Note(stringResource(R.string.mature_time, record.time.stamp()))
                    }
                }
            }
        }
    }
}

@Composable
internal fun WheelScreen(repo: BenefitsRepository, web: (WebPage) -> Unit) {
    Records(
        section = "spins", key = { it.key ?: it.time },
        load = repo::spins,
        header = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Load(repo, repo::wheel) { wheel, reload ->
                    Panel(stringResource(R.string.wheel_count, wheel.count ?: "—")) {
                        if (wheel.enabled == false) Note(stringResource(R.string.wheel_disabled))
                        Text(stringResource(R.string.wheel_base, formatUsd(wheel.base)))
                        for ((type, expiry) in wheel.tickets) {
                            val source = when (type) {
                                "plan_purchase" -> stringResource(R.string.wheel_purchase)
                                "plan_consumption" -> stringResource(R.string.wheel_plan)
                                "balance_consumption" -> stringResource(R.string.wheel_balance)
                                "admin_grant" -> stringResource(R.string.wheel_grant)
                                "spin_again" -> stringResource(R.string.wheel_again)
                                else -> type ?: "—"
                            }
                            Note(stringResource(R.string.wheel_expiry, source, expiry.stamp()))
                        }
                        TextButton(reload) { Text(stringResource(R.string.wheel_reload)) }
                    }
                    for (progress in wheel.progress) {
                        val title = when (progress.bucket) {
                            "plan" -> stringResource(R.string.wheel_plan_usage)
                            "balance" -> stringResource(R.string.wheel_balance_usage)
                            else -> progress.bucket
                        }
                        Panel(title) {
                            Text("${formatUsd(progress.cycle)} / ${formatUsd(progress.threshold)}")
                            if (progress.cycle != null && progress.threshold != null) {
                                LinearProgressIndicator(
                                    progress = { progress.cycle.divide(progress.threshold, MathContext.DECIMAL64).toFloat() },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            Note(stringResource(R.string.wheel_accumulated, formatUsd(progress.accumulated), progress.awarded ?: "—"))
                        }
                    }
                }
                WebButton(web, WebPage.Wheel, stringResource(R.string.wheel_site))
                Text(stringResource(R.string.wheel_records), style = MaterialTheme.typography.titleMedium)
            }
        },
    ) { spin ->
        Panel(when (spin.key) {
            "spin_again" -> stringResource(R.string.wheel_again)
            "reset_quota" -> stringResource(R.string.wheel_reset)
            "boost_5h" -> stringResource(R.string.wheel_boost)
            "quota_30", "quota_60", "quota_120", "quota_240" -> stringResource(R.string.wheel_bonus)
            else -> spin.key ?: "—"
        }) {
            Text(stringResource(R.string.wheel_won, formatUsd(spin.base), formatUsd(spin.prize)))
            if (spin.pending) Note(stringResource(R.string.wheel_pending))
            Note(spin.time.stamp())
        }
    }
}
