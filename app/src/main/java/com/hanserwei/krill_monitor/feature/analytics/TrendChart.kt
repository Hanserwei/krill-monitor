package com.hanserwei.krill_monitor.feature.analytics

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.model.count
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

internal enum class TrendMetric(val label: Int) {
    Cost(R.string.cost), Requests(R.string.requests), Tokens(R.string.tokens);

    fun number(bucket: TrendBucket) = when (this) {
        Cost -> bucket.cost?.toDouble()
        Requests -> bucket.requests?.toDouble()
        Tokens -> bucket.tokens?.toDouble()
    }

    fun formatted(bucket: TrendBucket) = when (this) {
        Cost -> formatRequestCost(bucket.cost)
        Requests -> count(bucket.requests)
        Tokens -> count(bucket.tokens)
    }
}

internal fun bucketAt(x: Float, width: Int, count: Int): Int =
    (x / width.coerceAtLeast(1) * count).toInt().coerceIn(0, count - 1)

@Composable
internal fun TrendCard(buckets: List<TrendBucket>?, state: UsageState, selectedMetric: MutableState<TrendMetric>, onLogs: (LogQuery) -> Unit) {
    val metric = selectedMetric.value
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = colors.surfaceContainerLow) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.usage_trend), style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TrendMetric.entries.forEach { choice ->
                    FilterChip(
                        selected = metric == choice, onClick = { selectedMetric.value = choice },
                        label = { Text(stringResource(choice.label)) },
                    )
                }
            }
            if (buckets.isNullOrEmpty() || buckets.none { metric.number(it) != null }) {
                Text(stringResource(R.string.no_trend), style = MaterialTheme.typography.bodyMedium)
                return@Column
            }
            val values = remember(metric, buckets) { buckets.map(metric::number) }
            val fallback = remember(values) {
                values.indexOfLast { (it ?: 0.0) > 0.0 }.takeIf { it >= 0 } ?: values.lastIndex
            }
            val selection = { state.selection.takeIf { it in buckets.indices } ?: fallback }
            val title = stringResource(metric.label)
            TrendLabel(buckets, metric, title, selection)
            TrendBars(values, selection, summary = { index ->
                val bucket = buckets[index]
                bucket.range.label() + "   " + title + " " + metric.formatted(bucket)
            }) { state.selection = it }
            val hourly = state.window.period == UsagePeriod.Hours24
            val axis = remember(hourly) {
                DateTimeFormatter.ofPattern(if (hourly) "HH:mm" else "MM/dd", Locale.ROOT)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf(0, buckets.lastIndex / 2, buckets.lastIndex).forEach { i ->
                    Text(axis.format(buckets[i].range.start), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                }
            }
            FilledTonalButton(onClick = { onLogs(buckets[selection()].logs()) }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.bucket_logs))
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.padding(start = 6.dp))
            }
        }
    }
}

@Composable
private fun TrendLabel(buckets: List<TrendBucket>, metric: TrendMetric, title: String, selection: () -> Int) {
    val colors = MaterialTheme.colorScheme
    val index = selection()
    val selected = buckets[index]
    val time = selected.range.label()
    val amount = metric.formatted(selected)
    val bias = (index + 0.5f) / buckets.size * 2f - 1f
    Box(Modifier.fillMaxWidth(), contentAlignment = BiasAlignment(bias, 0f)) {
        Surface(
            shape = MaterialTheme.shapes.medium, color = colors.inverseSurface, shadowElevation = 3.dp,
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                Text(time, style = MaterialTheme.typography.labelSmall)
                Text("$title   $amount", style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun TrendBars(
    values: List<Double?>, selectedProvider: () -> Int, summary: (Int) -> String, select: (Int) -> Unit,
) {
    val max = remember(values) {
        var peak = 0.0
        for (value in values) if (value != null && value > peak) peak = value
        if (peak > 0) peak else 1.0
    }
    val colors = MaterialTheme.colorScheme
    val hint = stringResource(R.string.trend_hint)
    var dragging by remember { mutableStateOf(false) }
    val grab = remember { PointerIcon(android.view.PointerIcon.TYPE_GRAB) }
    val grabbing = remember { PointerIcon(android.view.PointerIcon.TYPE_GRABBING) }
    Canvas(
        Modifier.fillMaxWidth().height(144.dp).pointerHoverIcon(if (dragging) grabbing else grab)
            .semantics {
                contentDescription = hint
                val selected = selectedProvider()
                stateDescription = summary(selected)
                progressBarRangeInfo = ProgressBarRangeInfo(selected.toFloat(), 0f..values.lastIndex.toFloat(), (values.size - 2).coerceAtLeast(0))
                setProgress {
                    select(it.roundToInt().coerceIn(values.indices))
                    true
                }
            }
            .pointerInput(values) { detectTapGestures { select(bucketAt(it.x, size.width, values.size)) } }
            .pointerInput(values) {
                detectHorizontalDragGestures(
                    onDragStart = { dragging = true; select(bucketAt(it.x, size.width, values.size)) },
                    onDragEnd = { dragging = false },
                    onDragCancel = { dragging = false },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        select(bucketAt(change.position.x, size.width, values.size))
                    },
                )
            },
    ) {
        val selected = selectedProvider()
        val step = size.width / values.size
        val width = minOf(step * 0.68f, 30.dp.toPx())
        val radius = CornerRadius(width / 2f)
        val height = size.height - 6.dp.toPx()
        repeat(4) {
            val y = size.height - it * height / 3f
            drawLine(colors.outlineVariant.copy(alpha = 0.55f), Offset(0f, y), Offset(size.width, y))
        }
        values.forEachIndexed { i, value ->
            val x = step * (i + 0.5f)
            val active = i == selected
            if (active) {
                drawLine(colors.primary.copy(alpha = 0.45f), Offset(x, 0f), Offset(x, size.height), 1.5.dp.toPx())
            }
            if (value == null) return@forEachIndexed
            val h = ((value / max).toFloat() * height).coerceIn(2.dp.toPx(), height)
            drawRoundRect(
                if (active) colors.primary else colors.primary.copy(alpha = 0.38f),
                topLeft = Offset(x - width / 2f, size.height - h), size = Size(width, h), cornerRadius = radius,
            )
            if (active) drawCircle(colors.primary, 4.dp.toPx(), Offset(x, size.height - h))
        }
    }
}
