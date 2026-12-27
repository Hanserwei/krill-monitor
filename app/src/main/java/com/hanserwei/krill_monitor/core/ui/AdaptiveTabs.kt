package com.hanserwei.krill_monitor.core.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/** Let long translated labels scroll instead of fitting them into fixed-height two-line tabs. */
@Composable
internal fun AdaptiveTabs(labels: List<String>, selected: Int, select: (Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val needed = (labels.maxOf { it.length } * 15 + 28).dp * LocalDensity.current.fontScale
        val tabs: @Composable () -> Unit = {
            labels.forEachIndexed { index, label ->
                Tab(selected == index, onClick = { select(index) }) {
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
