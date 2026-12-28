package com.hanserwei.krill_monitor.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Let long translated labels scroll instead of fitting them into fixed-height two-line tabs. */
@Composable
internal fun AdaptiveTabs(labels: List<String>, selected: Int, select: (Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val needed = (labels.maxOf { it.length } * 15 + 28).dp * LocalDensity.current.fontScale
        val tabs: @Composable () -> Unit = {
            labels.forEachIndexed { index, label ->
                Tab(selected == index, onClick = { select(index) }, modifier = Modifier.actionCursor()) {
                    Box(Modifier.heightIn(min = 48.dp).padding(8.dp), contentAlignment = Alignment.Center) {
                        Text(label, maxLines = 1)
                    }
                }
            }
        }
        if (maxWidth / labels.size < needed) {
            PrimaryScrollableTabRow(selectedTabIndex = selected, edgePadding = 12.dp, tabs = tabs)
        } else {
            PrimaryTabRow(selectedTabIndex = selected, tabs = tabs)
        }
    }
}

@Composable
internal fun <T> ResponsiveChoices(
    choices: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    enabled: Boolean = true,
    available: Dp = LocalWindowInfo.current.containerDpSize.width - 32.dp,
    select: (T) -> Unit,
) {
    val minimum = if (choices.size == 2) 280.dp else 320.dp
    if (available < minimum * LocalDensity.current.fontScale) {
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            choices.forEachIndexed { index, choice ->
                ListItem(
                    selected = choice == selected, enabled = enabled,
                    onClick = { select(choice) },
                    shapes = ListItemDefaults.segmentedShapes(index, choices.size),
                    leadingContent = { RadioButton(selected = choice == selected, onClick = null, enabled = enabled) },
                ) { Text(label(choice)) }
            }
        }
    } else {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            choices.forEachIndexed { index, choice ->
                SegmentedButton(
                    selected = choice == selected, enabled = enabled, onClick = { select(choice) },
                    shape = SegmentedButtonDefaults.itemShape(index, choices.size),
                ) { Text(label(choice)) }
            }
        }
    }
}
