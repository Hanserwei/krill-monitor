package com.hanserwei.krill_monitor.navigation

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker

internal data class Pane(
    val width: Dp, val height: Dp,
    val left: Dp = 0.dp, val right: Dp = 0.dp, val bottom: Dp = 0.dp,
) {
    val modifier get() = Modifier.absolutePadding(left = left, right = right, bottom = bottom)
    fun compact(scale: Float) = height < 480.dp || scale >= 1.5f
    fun rail(scale: Float) = width >= 840.dp || width >= 600.dp && compact(scale)
}

/** Keep a single column clear of a separating hinge. In tabletop posture use the upper display. */
internal fun Pane.split(vertical: Boolean, start: Dp, end: Dp): Pane = when {
    start <= 0.dp || start > end -> this
    vertical && end < width -> if (start >= width - end) copy(width = start, right = width - start)
        else copy(width = width - end, left = end)
    !vertical && end < height -> copy(height = start, bottom = height - start)
    else -> this
}

@Composable
internal fun rememberPane(): Pane {
    val size = LocalWindowInfo.current.containerDpSize
    val whole = Pane(size.width, size.height)
    val activity = LocalActivity.current ?: return whole
    val info by remember(activity) {
        WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity)
    }.collectAsStateWithLifecycle(null)
    val hinge = info?.displayFeatures?.filterIsInstance<FoldingFeature>()?.firstOrNull { it.isSeparating }
        ?: return whole
    val bounds = hinge.bounds
    return with(LocalDensity.current) {
        if (hinge.orientation == FoldingFeature.Orientation.VERTICAL) {
            whole.split(true, bounds.left.toDp(), bounds.right.toDp())
        } else whole.split(false, bounds.top.toDp(), bounds.bottom.toDp())
    }
}
