package com.hanserwei.krill_monitor.feature.analytics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Badge
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.designsystem.KrillSemanticColors
import com.hanserwei.krill_monitor.core.model.KrillTime
import com.hanserwei.krill_monitor.core.model.count
import com.hanserwei.krill_monitor.core.ui.dismissOnEscape

@Composable
private fun methodLabel(code: Long?): String {
    if (code == null) return "—"
    val protocol = Protocol.fromCode(code)
    return if (protocol != null) stringResource(protocol.label) else stringResource(R.string.unknown_protocol, code)
}

@Composable
private fun durationLabel(ms: Long?) = if (ms != null) stringResource(R.string.duration_ms, count(ms)) else "—"

private fun LogRow.speed() = (if (tps?.approximate == true) "≈" else "") + formatRate(tps?.value)

@Composable
private fun LogHeadline(row: LogRow, levels: Array<String>) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        FlowRow(
            Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(row.model ?: "—", style = MaterialTheme.typography.titleMedium)
            row.effort?.let { code ->
                Badge(containerColor = colors.tertiaryContainer, contentColor = colors.onTertiaryContainer) {
                    Text(if (code in 0L until levels.size.toLong()) levels[code.toInt()] else "#$code")
                }
            }
        }
        Text(formatRequestCost(row.cost), color = colors.primary, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
internal fun LogCard(row: LogRow, semantic: KrillSemanticColors, levels: Array<String>, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val timestamp = remember(row.time) { row.time?.let { displayTime.format(beijingTime(it)) } }
    val statusColor = when (row.status) {
        in 200L..299L -> semantic.success
        in 100L..199L, in 300L..399L -> semantic.warning
        null -> colors.onSurfaceVariant
        else -> colors.error
    }
    Surface(
        onClick = open, modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large, color = colors.surfaceContainerLow,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            LogHeadline(row, levels)
            FlowRow(
                Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(timestamp ?: "—",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                Text(row.channel ?: "—", style = MaterialTheme.typography.bodySmall)
                Text(methodLabel(row.method), style = MaterialTheme.typography.bodySmall)
                if (row.isWs) Badge(containerColor = colors.secondaryContainer, contentColor = colors.onSecondaryContainer) {
                    Text(stringResource(R.string.ws))
                }
                Badge(containerColor = statusColor.copy(alpha = 0.12f), contentColor = statusColor) {
                    Text(row.status?.let { "HTTP $it" } ?: "—")
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val style = MaterialTheme.typography.bodyMedium
                Text(stringResource(R.string.token_input) + " " + count(row.tokens.input), style = style)
                Text(stringResource(R.string.token_output) + " " + count(row.tokens.output), style = style)
                Text(stringResource(R.string.token_read) + " " + count(row.tokens.read), style = style)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val style = MaterialTheme.typography.bodySmall
                Text(stringResource(R.string.log_ttft, durationLabel(row.ttft)), color = colors.onSurfaceVariant, style = style)
                Text(stringResource(R.string.log_duration, durationLabel(row.duration)), color = colors.onSurfaceVariant, style = style)
                Text(stringResource(R.string.log_tps, row.speed()), color = colors.onSurfaceVariant, style = style)
            }
        }
    }
}

@Composable
private fun Field(label: Int, value: String?) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(label), style = MaterialTheme.typography.bodyMedium)
        Text(value ?: "—", Modifier.weight(1f), textAlign = TextAlign.End, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
internal fun TokenBreakdown(tokens: TokenCounts) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Field(R.string.token_input, count(tokens.input))
        Field(R.string.token_output, count(tokens.output))
        Field(R.string.token_read, count(tokens.read))
        Field(R.string.token_write, count(tokens.write))
        Field(R.string.token_reasoning, count(tokens.reasoning))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LogDetailSheet(row: LogRow, onDismiss: () -> Unit) {
    ModalBottomSheet(
        contentWindowInsets = { WindowInsets.safeDrawing },
        modifier = Modifier.dismissOnEscape(onDismiss),
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 22.dp, end = 22.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.log_details), style = MaterialTheme.typography.headlineSmall)
            LogHeadline(row, stringArrayResource(R.array.effort_levels))
            row.id?.let { Field(R.string.request_id, it.toString()) }
            Field(R.string.request_time, row.time?.let(KrillTime::format))
            Field(R.string.channel, row.channel)
            row.provider?.let { Field(R.string.provider, it) }
            Field(R.string.host, row.host)
            Field(R.string.protocol, methodLabel(row.method))
            row.traceId?.let { Field(R.string.trace_id, it) }
            Field(R.string.transport, when {
                row.isWs -> stringResource(R.string.ws)
                row.transport == 1L -> "HTTP"
                else -> row.transport?.let { "#$it" }
            })
            Field(R.string.http_status, row.status?.toString())
            row.tokenId?.let { Field(R.string.api_key, "#$it") }
            HorizontalDivider()
            Field(R.string.charge_source, row.source)
            Field(R.string.charge_plan, formatRequestCost(row.planCost))
            Field(R.string.charge_balance, formatRequestCost(row.creditCost))
            if (row.subscriptions.isNotEmpty()) Field(R.string.subscriptions, row.subscriptions.joinToString { "#$it" })
            row.credits?.let { Field(R.string.charge_credits, it.toPlainString()) }
            row.multiplier?.let { Field(R.string.multiplier, "×" + it.stripTrailingZeros().toPlainString()) }
            row.dedicated?.let { Field(R.string.dedicated, stringResource(if (it) R.string.yes else R.string.no)) }
            HorizontalDivider()
            Field(R.string.total_tokens, count(row.tokens.total))
            TokenBreakdown(row.tokens)
            row.write5m?.let { Field(R.string.write_5m, count(it)) }
            row.write1h?.let { Field(R.string.write_1h, count(it)) }
            HorizontalDivider()
            Field(R.string.ttft, durationLabel(row.ttft))
            Field(R.string.duration, durationLabel(row.duration))
            row.upload?.let { Field(R.string.upload_duration, durationLabel(it)) }
            Field(R.string.tps, row.speed())
            row.bodyBytes?.let { Field(R.string.upload_bytes, count(it)) }
            row.decodedBytes?.let { Field(R.string.decoded_bytes, count(it)) }
        }
    }
}
