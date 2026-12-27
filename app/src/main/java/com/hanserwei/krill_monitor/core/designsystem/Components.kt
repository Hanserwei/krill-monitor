package com.hanserwei.krill_monitor.core.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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

@Composable
internal fun MetricGrid(content: @Composable (index: Int, cell: Modifier) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth / LocalDensity.current.fontScale >= 316.dp) 2 else 1
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (row in 0 until 4 step columns) {
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    repeat(columns) { col ->
                        val cell = Modifier.weight(1f).fillMaxHeight()
                        content(row + col, cell)
                    }
                }
            }
        }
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
