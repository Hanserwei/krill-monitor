package com.hanserwei.krill_monitor.feature.status

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.computedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.designsystem.LocalKrillColors
import com.hanserwei.krill_monitor.core.model.KrillTime
import com.hanserwei.krill_monitor.core.model.percent
import com.hanserwei.krill_monitor.core.network.ChannelModel
import com.hanserwei.krill_monitor.core.network.ChannelPeriod
import com.hanserwei.krill_monitor.core.network.ChannelSnapshot
import com.hanserwei.krill_monitor.core.network.Health
import com.hanserwei.krill_monitor.core.network.PublicClient
import com.hanserwei.krill_monitor.core.ui.BindAction
import com.hanserwei.krill_monitor.core.ui.PageAction
import com.hanserwei.krill_monitor.core.ui.ResponsiveChoices
import com.hanserwei.krill_monitor.core.ui.actionCursor
import java.math.RoundingMode
import java.time.format.DateTimeFormatter
import java.util.Locale

private val updateTime = DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.ROOT).withZone(KrillTime.offset)

@Composable
internal fun ChannelScreen(client: PublicClient) {
    var period by rememberSaveable { mutableStateOf(ChannelPeriod.Day) }
    var query by rememberSaveable { mutableStateOf("") }
    var affected by rememberSaveable { mutableStateOf(false) }
    var collapsed by rememberSaveable(
        stateSaver = listSaver<Set<String>, String>(save = { it.toList() }, restore = { it.toSet() }),
    ) { mutableStateOf(emptySet()) }
    val palette = MaterialTheme.colorScheme
    val semantic = LocalKrillColors.current
    val resources = LocalResources.current
    val healthColors = remember(palette, semantic) {
        Health.entries.map {
            when (it) {
                Health.Normal -> semantic.success
                Health.Unstable -> semantic.warning
                Health.Down -> palette.error
                Health.Unknown -> if (palette.surface.luminance() > 0.5f) Color(0xFF999DA2) else Color(0xFF75797E)
            }
        }
    }
    val healthLabels = remember(resources, resources.configuration.locales) {
        Health.entries.map { resources.getString(it.label) }
    }
    BindAction(PageAction.Dismiss) { query = "" }
    PublicList(
        requestKey = period, label = stringResource(R.string.status_title),
        previous = client.previous(period),
        load = { client.channelStatus(period, it) }, poll = true,
        header = { report, search ->
            ResponsiveChoices(ChannelPeriod.entries, period, { choice ->
                stringResource(when (choice) {
                    ChannelPeriod.Day -> R.string.channel_day
                    ChannelPeriod.ThreeDays -> R.string.channel_three_days
                    ChannelPeriod.Week -> R.string.channel_week
                })
            }) { period = it }
            ModelSearch(query, search) { query = it }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!affected, { affected = false }, { Text(stringResource(R.string.all)) })
                FilterChip(affected, { affected = true }, { Text(stringResource(R.string.affected_only)) })
            }
            if (report != null) ChannelLegend(report, period.step, healthColors, healthLabels)
        },
        rows = { report -> remember(report, query, affected) { report.groups(query, affected).entries.toList() } },
        rowKey = { it.key },
        empty = { Text(stringResource(R.string.no_status_match)) },
    ) { (name, models) ->
        val expanded by remember(name) { computedStateOf { name !in collapsed } }
        ChannelCard(name, models, expanded, healthColors, healthLabels) {
            collapsed = if (name in collapsed) collapsed - name else collapsed + name
        }
    }
}

private val Health.label get() = when (this) {
    Health.Normal -> R.string.health_normal
    Health.Unstable -> R.string.health_unstable
    Health.Down -> R.string.health_down
    Health.Unknown -> R.string.health_unknown
}

@Composable
private fun ChannelLegend(snapshot: ChannelSnapshot, step: Int, colors: List<Color>, labels: List<String>) {
    val counts = remember(snapshot) {
        IntArray(Health.entries.size).also { counts -> snapshot.models.forEach { counts[it.current.ordinal]++ } }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (status in listOf(Health.Normal, Health.Unstable, Health.Down, Health.Unknown)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.size(9.dp).background(colors[status.ordinal], CircleShape))
                Text(
                    labels[status.ordinal] + " " + counts[status.ordinal],
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
    Text(
        stringResource(R.string.history_scale, step, updateTime.format(snapshot.capturedAt)),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ChannelCard(name: String, models: List<ChannelModel>, expanded: Boolean, colors: List<Color>, labels: List<String>, toggle: () -> Unit) {
    val worst = remember(models) { models.maxOf { it.current } }
    val action = stringResource(if (expanded) R.string.channel_collapse else R.string.channel_expand)
    Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column {
            Row(
                Modifier.fillMaxWidth().actionCursor().clickable(onClickLabel = action, onClick = toggle)
                    .heightIn(min = 48.dp).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(Modifier.size(11.dp).background(colors[worst.ordinal], CircleShape))
                Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                StatusPill(stringResource(R.string.models_count, models.size))
                Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, action)
            }
            if (expanded) models.forEach { model ->
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                ChannelRow(model, colors, labels)
            }
        }
    }
}

@Composable
private fun ChannelRow(model: ChannelModel, colors: List<Color>, labels: List<String>) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(model.model, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(
                labels[model.current.ordinal], style = MaterialTheme.typography.labelMedium,
                color = if (model.current == Health.Unknown) MaterialTheme.colorScheme.onSurfaceVariant else colors[model.current.ordinal],
            )
        }
        HealthBar(model.history, colors, labels)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            model.throughputP50?.let {
                StatusPill(stringResource(R.string.throughput_p50, it.setScale(1, RoundingMode.HALF_UP).toPlainString()))
            }
            model.cacheRate?.let {
                StatusPill(stringResource(R.string.cache_rate) + " " + percent(it), MaterialTheme.colorScheme.surfaceContainerHigh)
            }
            model.imageSeconds?.let {
                StatusPill(stringResource(R.string.image_seconds, it.setScale(2, RoundingMode.HALF_UP).toPlainString()))
            }
        }
    }
}

@Composable
private fun HealthBar(history: List<Health>, colors: List<Color>, labels: List<String>) {
    if (history.isEmpty()) return
    val description = remember(history, labels) { history.joinToString("、") { labels[it.ordinal] } }
    Canvas(Modifier.fillMaxWidth().height(22.dp).semantics { contentDescription = description }) {
        val step = size.width / history.size
        val gap = minOf(2.dp.toPx(), step / 4)
        val barSize = Size(step - gap, size.height)
        val radius = CornerRadius(2.dp.toPx())
        for (index in history.indices) {
            drawRoundRect(
                color = colors[history[index].ordinal],
                topLeft = Offset(step * index, 0f),
                size = barSize, cornerRadius = radius,
            )
        }
    }
}
