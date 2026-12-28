package com.hanserwei.krill_monitor.feature.profile

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.State
import androidx.compose.runtime.computedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.core.model.formatUsd
import com.hanserwei.krill_monitor.core.ui.AdaptiveTabs
import com.hanserwei.krill_monitor.core.ui.ReadIssue
import com.hanserwei.krill_monitor.core.ui.WebPage
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.util.Locale
import kotlinx.coroutines.delay

private fun yuan(amount: BigDecimal?) = amount?.setScale(2, RoundingMode.HALF_UP)?.let { "¥${it.toPlainString()}" } ?: "—"

@Composable
internal fun OrdersScreen(repo: ShopRepository, subTab: MutableIntState, web: (WebPage) -> Unit, copy: (String) -> Unit) {
    var tab by subTab
    Column {
        AdaptiveTabs(listOf(stringResource(R.string.my_orders), stringResource(R.string.my_groups), stringResource(R.string.invoice_history)), tab) { tab = it }
        when (tab) {
            0 -> Records(
                section = "orders", key = { it.no },
                load = repo::orders,
                header = { WebButton(web, WebPage.Orders, stringResource(R.string.apply_invoice)) },
                footer = { Panel { Text(stringResource(R.string.orders_total, yuan(it.totalPaid)), style = MaterialTheme.typography.titleMedium) } },
            ) { order -> OrderCard(repo, order, web, copy) }
            1 -> GroupList(repo, false, web, copy)
            else -> Records(
                section = "invoices", key = { it.id ?: it.number ?: it.created },
                load = repo::invoices,
                header = { WebButton(web, WebPage.Orders, stringResource(R.string.apply_invoice)) },
            ) { invoice ->
                Panel(invoice.title ?: "#${invoice.id ?: "—"}") {
                    val state = when (invoice.state) {
                        "pending" -> stringResource(R.string.invoice_pending)
                        "issued" -> stringResource(R.string.invoice_issued)
                        "sent" -> stringResource(R.string.invoice_sent)
                        "cancelled" -> stringResource(R.string.cancelled_status)
                        else -> invoice.state ?: "—"
                    }
                    Text("$state · ${yuan(invoice.amount)}")
                    invoice.number?.let { Note(stringResource(R.string.invoice_number, it)) }
                    if (invoice.orders.isNotEmpty()) Note(stringResource(R.string.invoice_orders, invoice.orders.joinToString("、")))
                    Note(stringResource(R.string.invoice_requested, invoice.created.stamp()))
                    invoice.sent?.let { Note(stringResource(R.string.invoice_sent_time, it.stamp())) }
                }
            }
        }
    }
}

@Composable
private fun orderStatus(status: String?) = when (status) {
    "pending" -> stringResource(R.string.order_pending)
    "paid" -> stringResource(R.string.order_paid)
    "fulfilled" -> stringResource(R.string.order_fulfilled)
    "expired" -> stringResource(R.string.order_expired)
    "failed" -> stringResource(R.string.order_failed)
    "refunded" -> stringResource(R.string.order_refunded)
    "cancelled" -> stringResource(R.string.cancelled_status)
    else -> status ?: "—"
}

@Composable
private fun payment(method: String?) = when (method) {
    "balance" -> stringResource(R.string.balance_payment)
    "alipay" -> stringResource(R.string.alipay)
    "wxpay" -> stringResource(R.string.wechat)
    "cloudpay" -> stringResource(R.string.cloudpay)
    "bank" -> stringResource(R.string.bank_card)
    else -> method ?: "—"
}

private class OrderExpansion : ViewModel() {
    var expanded by mutableStateOf(emptySet<String>())
}

@Composable
private fun OrderCard(repo: ShopRepository, order: Order, web: (WebPage) -> Unit, copy: (String) -> Unit) {
    val expansion = viewModel { OrderExpansion() }
    val expanded by remember(expansion, order.no) { computedStateOf { order.no in expansion.expanded } }
    val state = if (expanded) stringResource(R.string.expanded_state) else stringResource(R.string.collapsed_state)
    Card(
        onClick = {
            expansion.expanded = if (expanded) expansion.expanded - order.no else expansion.expanded + order.no
        },
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().semantics { stateDescription = state },
    ) {
        Column(Modifier.animateContentSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(order.name ?: order.no, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
            }
            Text("${orderStatus(order.status)} · ${yuan(order.paid)}", color = MaterialTheme.colorScheme.primary)
            Note(order.created.stamp())
            if (expanded) {
                HorizontalDivider()
                val result by produceState<KrillResult<Order>?>(null, order) { value = repo.detail(order.no) }
                val detail = (result as? KrillResult.Success)?.value
                if (result == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                ReadIssue(stringResource(R.string.order_detail), (result as? KrillResult.Failure)?.error, cached = true)
                Text(order.no, style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.order_original, yuan(detail?.original ?: order.original)))
                Text(stringResource(R.string.order_discount, yuan(detail?.discount ?: order.discount)))
                Text(stringResource(R.string.actual_payment, yuan(detail?.paid ?: order.paid)))
                Text(stringResource(R.string.payment_method, payment(detail?.method ?: order.method)))
                Note(stringResource(R.string.paid_time, (detail?.paidAt ?: order.paidAt).stamp()))
                Note(stringResource(R.string.fulfilled_time, (detail?.fulfilled ?: order.fulfilled).stamp()))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton({ copy(order.no) }) { Text(stringResource(R.string.copy_order)) }
                    if (order.invoiceable) WebButton(web, WebPage.invoice(order.no), stringResource(R.string.apply_invoice))
                    if ((detail ?: order).status == "pending") WebButton(web, WebPage.Orders, stringResource(R.string.web_pay))
                }
            }
        }
    }
}

@Composable
internal fun GroupList(repo: ShopRepository, hall: Boolean, web: (WebPage) -> Unit, copy: (String) -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val now = produceState(Instant.now(), lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) { value = Instant.now(); delay(1_000) }
        }
    }
    Records(
        section = "groups", key = { it.code },
        load = { repo.groups(it, hall) },
        header = { WebButton(web, if (hall) WebPage.Hall else WebPage.Groups) },
    ) { group ->
        Panel(group.name ?: group.code) {
            val state = when (group.status) {
                "open" -> stringResource(R.string.group_open)
                "settled", "expired" -> stringResource(R.string.group_settled)
                "cancelled" -> stringResource(R.string.cancelled_status)
                else -> group.status ?: "—"
            }
            val role = when (group.role) {
                "leader" -> stringResource(R.string.group_leader)
                "member" -> stringResource(R.string.group_member)
                else -> group.role
            }
            Text(listOfNotNull(role, state, group.code).joinToString(" · "))
            Text(stringResource(R.string.group_progress, group.joined ?: "—", group.target ?: "—"))
            if (group.joined != null && group.target != null) {
                LinearProgressIndicator(
                    progress = { (group.joined.toFloat() / group.target).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Text(stringResource(R.string.group_current, formatUsd(group.current)))
            if (group.status == "open") {
                Note(stringResource(R.string.group_next, formatUsd(group.next)))
                GroupCountdown(group, now)
                val expired by remember(group, now) { computedStateOf { group.remaining(now.value) == 0L } }
                Note(stringResource(R.string.group_deadline, group.expires.stamp()))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton({ copy(group.code) }) { Text(stringResource(R.string.copy_group)) }
                    if (!expired) WebButton(web, WebPage.join(group.code), stringResource(R.string.join_group))
                }
            } else if (!hall && group.settled) {
                Load(group.code, { repo.unlocked(group) }) { amount, _ ->
                    Text(stringResource(R.string.group_unlocked, formatUsd(amount)), color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
private fun GroupCountdown(group: Group, now: State<Instant>) {
    val remaining = group.remaining(now.value) ?: return
    if (remaining == 0L) Note(stringResource(R.string.group_ended))
    else {
        val time = String.format(Locale.ROOT, "%02d:%02d:%02d", remaining / 3600, remaining / 60 % 60, remaining % 60)
        Text(stringResource(R.string.group_time, time), color = MaterialTheme.colorScheme.primary)
    }
}
