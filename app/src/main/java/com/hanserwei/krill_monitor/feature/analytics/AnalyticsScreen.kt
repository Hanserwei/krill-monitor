package com.hanserwei.krill_monitor.feature.analytics

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.designsystem.KrillButton
import com.hanserwei.krill_monitor.core.ui.AdaptiveTabs
import com.hanserwei.krill_monitor.core.ui.EmptyState
import com.hanserwei.krill_monitor.core.ui.PageColumn
import java.time.Instant

@Composable
internal fun AnalyticsScreen(repository: AnalyticsRepository?, initialLogs: LogQuery?, onLogin: () -> Unit) {
    var query by remember { mutableStateOf(initialLogs) }
    var showingLogs by remember { mutableStateOf(initialLogs != null) }
    val usage by remember { lazy { UsageState() } }
    var fromUsage by remember { mutableStateOf(initialLogs == null) }
    var progress by remember { mutableFloatStateOf(0f) }
    PredictiveBackHandler(enabled = showingLogs && fromUsage) { events ->
        try {
            events.collect { progress = it.progress }
            showingLogs = false
        } finally {
            progress = 0f
        }
    }
    Column(Modifier.fillMaxSize().graphicsLayer {
        scaleX = 1f - 0.05f * progress
        scaleY = scaleX
    }) {
        AdaptiveTabs(
            listOf(stringResource(R.string.usage_analysis), stringResource(R.string.request_logs)),
            if (showingLogs) 1 else 0,
        ) { index ->
            if (index == 0) fromUsage = true
            else if (query == null) query = LogQuery.today(Instant.now())
            showingLogs = index == 1
        }
        if (repository == null) {
            PageColumn {
                EmptyState(Icons.Rounded.Insights, stringResource(R.string.usage_title), stringResource(R.string.usage_locked)) {
                    KrillButton(stringResource(R.string.login_title), Icons.AutoMirrored.Rounded.Login, onLogin)
                }
            }
        } else if (showingLogs) {
            val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
            if (lifecycle.isAtLeast(Lifecycle.State.STARTED)) {
                // Keep the list, sheet and even the controls’ internal saved state out of the activity bundle.
                CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
                    LogScreen(repository, requireNotNull(query)) { query = it }
                }
            }
        } else {
            UsageScreen(repository, usage) {
                query = it
                showingLogs = true
            }
        }
    }
}
