package com.hanserwei.krill_monitor.feature.status

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.designsystem.CellGrid
import com.hanserwei.krill_monitor.core.model.count
import com.hanserwei.krill_monitor.core.model.multiplierLabel
import com.hanserwei.krill_monitor.core.model.percent
import com.hanserwei.krill_monitor.core.ui.actionCursor
import java.math.BigDecimal
import java.util.Locale

@Composable
internal fun PriceCard(model: PricedModel, filter: ModelFilter, fontScale: Float, copy: (String) -> Unit) {
    val factor = remember(model.rate, filter.line, filter.trial) { model.rate.factor(filter) }
    val copyLabel = stringResource(R.string.copy_model)
    Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusPill(model.provider)
                val trial = filter.trial != Trial.Public
                val rate = if (trial) stringResource(R.string.combined_factor, factor.multiplierLabel()) else factor.multiplierLabel()
                StatusPill(rate, MaterialTheme.colorScheme.primaryContainer)
                if (factor < BigDecimal.ONE) {
                    StatusPill(
                        stringResource(R.string.rate_saving, percent(BigDecimal.ONE - factor)),
                        MaterialTheme.colorScheme.tertiaryContainer,
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth().actionCursor().clickable(onClickLabel = copyLabel) { copy(model.name) }
                    .heightIn(min = 48.dp).padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    model.name, Modifier.weight(1f),
                    style = if (model.name.length > 26) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                )
                Icon(Icons.Rounded.ContentCopy, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            }
            if (model.context != null || model.maxOutput != null) {
                Text(
                    stringResource(R.string.price_limits, count(model.context), count(model.maxOutput)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            when {
                model.video.isNotEmpty() -> VideoPrices(model.video, filter, fontScale)
                model.tokens != null -> {
                    var high by rememberSaveable { mutableStateOf(false) }
                    val rule = model.longContext
                    if (rule != null) {
                        FilterChip(
                            selected = high, onClick = { high = !high },
                            label = { Text(stringResource(R.string.high_context, count(rule.threshold))) },
                        )
                    }
                    val prices = if (high && rule != null) rule.prices else model.tokens
                    TokenGrid(prices, factor, fontScale)
                    if (!high || rule == null) TimeWindows(model.windows, factor, fontScale)
                }
                model.rate.mode == Billing.Unknown -> Text(stringResource(R.string.unknown_price))
                else -> {
                    val title = if (model.rate.mode == Billing.Duration) R.string.price_duration else R.string.price_request
                    PriceValue(PriceCell(stringResource(title), model.rate.price(filter), model.rate.mode))
                }
            }
        }
    }
}

@Composable
private fun TokenGrid(prices: TokenPrices, factor: BigDecimal, fontScale: Float, window: Boolean = false) {
    val resources = LocalResources.current
    val cells = remember(prices, factor, window, resources, resources.configuration.locales) {
        val result = mutableListOf(
            PriceCell(resources.getString(R.string.token_input), prices.input?.times(factor)),
            PriceCell(resources.getString(R.string.token_output), prices.output?.times(factor)),
        )
        if (!window) {
            if (prices.write5m != null && prices.write1h != null) {
                result += PriceCell(resources.getString(R.string.price_write_5m), prices.write5m * factor)
                result += PriceCell(resources.getString(R.string.price_write_1h), prices.write1h * factor)
            } else {
                result += PriceCell(resources.getString(R.string.price_write), prices.write?.times(factor))
            }
        }
        result += PriceCell(resources.getString(R.string.price_read), prices.read?.times(factor))
        result
    }
    PriceGrid(cells, fontScale)
}

private fun clockTime(minute: Int) = String.format(Locale.ROOT, "%02d:%02d", minute / 60, minute % 60)

@Composable
private fun TimeWindows(windows: List<TimePrice>, factor: BigDecimal, fontScale: Float) {
    if (windows.isEmpty()) return
    HorizontalDivider()
    val tomorrow = stringResource(R.string.next_day)
    val groups = remember(windows) { windows.groupBy { it.label to it.prices } }
    for ((key, ranges) in groups) {
        val times = remember(ranges, tomorrow) {
            ranges.joinToString("、") {
                val next = if (it.start > it.end) tomorrow else ""
                clockTime(it.start) + "–" + next + clockTime(it.end)
            }
        }
        Text(
            (key.first ?: stringResource(R.string.off_peak)) + " · " + times,
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
        )
        TokenGrid(key.second, factor, fontScale, window = true)
    }
    Text(stringResource(R.string.off_peak_note), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun VideoPrices(tiers: List<VideoTier>, filter: ModelFilter, fontScale: Float) {
    for ((reference, group) in remember(tiers) { tiers.groupBy { it.reference } }) {
        Text(
            stringResource(if (reference) R.string.with_reference else R.string.without_reference),
            style = MaterialTheme.typography.labelLarge,
        )
        val cells = remember(group, filter.line, filter.trial) {
            group.map { PriceCell(it.resolution, it.rate.price(filter), it.rate.mode) }
        }
        PriceGrid(cells, fontScale)
    }
}

private data class PriceCell(val label: String, val price: BigDecimal?, val mode: Billing = Billing.Token)

@Composable
private fun PriceGrid(cells: List<PriceCell>, fontScale: Float) {
    CellGrid(5.dp, columns = { width, count ->
        val available = (width / (105.dp * fontScale)).toInt()
        if (count == 4 && available == 3) 2 else available
    }) {
        cells.forEach { PriceValue(it) }
    }
}

@Composable
private fun PriceValue(cell: PriceCell) {
    Surface(
        modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                cell.label, style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val unit = when (cell.mode) {
                Billing.Token -> "/M"
                Billing.Request -> "/request"
                Billing.Duration -> stringResource(R.string.per_second)
                Billing.Unknown -> ""
            }
            Text(
                cell.price.priceLabel() + if (cell.price == null) "" else unit,
                style = MaterialTheme.typography.titleSmall,
            )
        }
    }
}
