package com.hanserwei.krill_monitor.navigation

import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.layout.AdaptStrategy
import androidx.compose.material3.adaptive.layout.HingePolicy
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldDefaults
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.layout.PaneScaffoldDirective
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.material3.adaptive.navigation.BackNavigationBehavior
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigation3.rememberListDetailSceneStrategy
import androidx.compose.material3.adaptive.separatingHorizontalHingeBounds
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass
import com.hanserwei.krill_monitor.feature.profile.Service

internal data class HorizontalHinge(val top: Dp, val bottom: Dp)

internal data class Pane(
    val rail: Boolean, val height: Dp, val directive: PaneScaffoldDirective, val hinge: HorizontalHinge?,
) {
    fun compact(scale: Float) = height < 480.dp || scale >= 1.5f

    // The adaptive strategy handles vertical hinges through excludedBounds. For a horizontal
    // hinge, reflow the list below the detail, allowing for the app bar above the scene.
    fun contentDirective(topInset: Dp, keyboard: Boolean): PaneScaffoldDirective {
        val fold = hinge ?: return directive
        val upper = fold.top - topInset
        val lower = height - fold.bottom
        if (keyboard || minOf(upper, lower) < 120.dp) {
            return directive.copy(maxHorizontalPartitions = 1, maxVerticalPartitions = 1)
        }
        val lowerHeight = minOf(upper, lower)
        return directive.copy(
            maxHorizontalPartitions = 1, maxVerticalPartitions = 2,
            defaultPanePreferredHeight = lowerHeight,
            verticalPartitionSpacerSize = height - fold.top - lowerHeight,
        )
    }
}

internal fun WindowSizeClass.useRail() = isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
internal fun rememberPane(): Pane {
    val info = currentWindowAdaptiveInfoV2()
    val density = LocalDensity.current
    val directive = remember(info) {
        val standard = calculatePaneScaffoldDirective(info, HingePolicy.AlwaysAvoid)
        standard.copy(
            maxHorizontalPartitions = if (standard.excludedBounds.isNotEmpty()) 2
                else standard.maxHorizontalPartitions.coerceAtMost(2),
            maxVerticalPartitions = 1,
            horizontalPartitionSpacerSize = 12.dp,
        )
    }
    val fold = remember(info, density) {
        info.windowPosture.separatingHorizontalHingeBounds.firstOrNull()?.let {
            with(density) { HorizontalHinge(it.top.toDp(), it.bottom.toDp()) }
        }
    }
    return Pane(info.windowSizeClass.useRail(), LocalWindowInfo.current.containerDpSize.height, directive, fold)
}

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
internal fun Pane.sceneStrategy(topInset: Dp, keyboard: Boolean) = rememberListDetailSceneStrategy<Route>(
    directive = contentDirective(topInset, keyboard),
    adaptStrategies = ListDetailPaneScaffoldDefaults.adaptStrategies(
        listPaneAdaptStrategy = if (hinge == null) AdaptStrategy.Hide
            else AdaptStrategy.Reflow(ListDetailPaneScaffoldRole.Detail),
    ),
    backNavigationBehavior = BackNavigationBehavior.PopLatest,
)

// Tickets is the profile detail until a conversation is opened, then becomes the list.
internal fun Route.listRoute(): Route? = when (this) {
    Route.KeyDetail -> Route.Home(Tab.Keys)
    is Route.Document -> Route.About
    is Route.Profile -> when (service) {
        Service.Thread, Service.NewTicket -> Route.Profile(Service.Tickets)
        else -> Route.Home(Tab.Profile)
    }
    else -> null
}

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
internal fun paneMetadata(tab: Tab, list: Route?, detail: Route, route: Route): Map<String, Any> {
    if (list == null) return emptyMap()
    val scene = "$tab/$list"
    return when (route) {
        list -> ListDetailSceneStrategy.listPane(scene)
        detail -> ListDetailSceneStrategy.detailPane(scene)
        else -> emptyMap()
    }
}
