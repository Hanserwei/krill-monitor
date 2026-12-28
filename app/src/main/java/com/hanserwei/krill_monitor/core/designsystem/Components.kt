package com.hanserwei.krill_monitor.core.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp

@Composable
fun KrillButton(text: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(onClick = onClick, shapes = ButtonDefaults.shapes(), modifier = modifier) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(text)
    }
}

@Composable
fun KrillSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = title,
            modifier = Modifier.padding(start = 4.dp, bottom = 10.dp).semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        content()
    }
}

@Composable
fun KrillListItem(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit,
    supporting: String? = null,
    trailingIcon: ImageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
    index: Int = 0,
    count: Int = 1,
    enabled: Boolean = true,
) {
    ListItem(
        onClick = onClick,
        enabled = enabled,
        shapes = ListItemDefaults.segmentedShapes(index, count),
        colors = ListItemDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            leadingContentColor = MaterialTheme.colorScheme.primary,
        ),
        leadingContent = { Icon(icon, contentDescription = null) },
        supportingContent = supporting?.let { { Text(it) } },
        trailingContent = { Icon(trailingIcon, contentDescription = null) },
    ) { Text(title) }
}

/** A small non-lazy grid. Measure each cell once and advance by the tallest cell in each row. */
@Composable
internal fun CellGrid(
    gap: Dp,
    columns: (width: Dp, count: Int) -> Int,
    content: @Composable () -> Unit,
) {
    Layout(content = content, modifier = Modifier.fillMaxWidth()) { cells, constraints ->
        val width = constraints.maxWidth
        val count = columns(width.toDp(), cells.size).coerceIn(1, maxOf(1, cells.size))
        val spacing = gap.roundToPx()
        val rowTops = IntArray((cells.size + count - 1) / count)
        var bottom = 0
        val children = cells.mapIndexed { index, cell ->
            val row = index / count
            val inRow = minOf(count, cells.size - row * count)
            val available = (width - spacing * (inRow - 1)).coerceAtLeast(0)
            val w = available / inRow + if (index % count < available % inRow) 1 else 0
            if (index > 0 && index % count == 0) rowTops[row] = bottom + spacing
            cell.measure(Constraints.fixedWidth(w)).also {
                bottom = maxOf(bottom, rowTops[row] + it.height)
            }
        }
        layout(width, constraints.constrainHeight(bottom)) {
            var x = 0
            children.forEachIndexed { index, child ->
                if (index % count == 0) x = 0
                child.placeRelative(x, rowTops[index / count])
                x += child.width + spacing
            }
        }
    }
}

@Composable
internal fun MetricGrid(
    fontScale: Float = LocalDensity.current.fontScale,
    content: @Composable (index: Int, cell: Modifier) -> Unit,
) {
    CellGrid(12.dp, columns = { width, _ ->
        when {
            width / fontScale >= 700.dp -> 4
            width / fontScale >= 316.dp -> 2
            else -> 1
        }
    }) {
        repeat(4) { content(it, Modifier.fillMaxWidth()) }
    }
}

@Composable
internal fun Metric(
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
