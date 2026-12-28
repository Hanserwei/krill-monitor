package com.hanserwei.krill_monitor.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.designsystem.KrillButton

// Only the scrolling content consumes the bottom inset. Backgrounds extend to the window edge.
internal val LocalPageInsets = compositionLocalOf { PaddingValues() }

@Composable
fun PageColumn(maxWidth: Dp = 680.dp, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier.widthIn(max = maxWidth).fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(LocalPageInsets.current)
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
            content = content,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LoadingState() {
    Surface(Modifier.fillMaxSize()) {
        Box(contentAlignment = Alignment.Center) {
            LoadingIndicator(Modifier.semantics { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate })
        }
    }
}

@Composable
fun TextSkeleton() {
    PageColumn {
        Column(
            modifier = Modifier.fillMaxWidth().semantics {
                progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
            },
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            repeat(4) {
                for (width in listOf(1f, 0.94f, 0.72f)) {
                    Spacer(
                        Modifier.fillMaxWidth(width).height(16.dp)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    detail: String,
    action: @Composable () -> Unit = {},
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                Icon(icon, contentDescription = null, modifier = Modifier.padding(22.dp).size(36.dp))
            }
            Spacer(Modifier.height(2.dp))
            Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text(
                text = detail,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 360.dp),
            )
            action()
        }
    }
}

@Composable
fun ErrorState(message: String, retry: () -> Unit) {
    PageColumn {
        EmptyState(Icons.Rounded.ErrorOutline, stringResource(R.string.load_error), message) {
            KrillButton(stringResource(R.string.retry), Icons.Rounded.Refresh, retry)
        }
    }
}

// Some endpoints omit IDs or repeat timestamps. Disambiguate only matching rows.
internal fun <T> List<T>.rowKeys(identity: (T) -> Any?): List<String> {
    val seen = mutableMapOf<String, Int>()
    return map {
        val id = identity(it).toString()
        val occurrence = seen.getOrDefault(id, 0)
        seen[id] = occurrence + 1
        "$occurrence/$id"
    }
}

// A sensitive entry has no saveable registry. Retain only scroll coordinates in its
// ViewModel, never LazyLayout item providers, Android contexts or item identifiers.
internal class ScrollPosition {
    private var index = 0
    private var offset = 0

    @Composable
    fun list(ready: Boolean = true): LazyListState {
        val state = rememberLazyListState(index, offset)
        if (ready) {
            LaunchedEffect(state) {
                if (index != 0 || offset != 0) state.scrollToItem(index, offset)
            }
            DisposableEffect(state) {
                onDispose {
                    index = state.firstVisibleItemIndex
                    offset = state.firstVisibleItemScrollOffset
                }
            }
        }
        return state
    }

    @Composable
    fun grid(ready: Boolean): LazyGridState {
        val state = rememberLazyGridState(index, offset)
        if (ready) {
            LaunchedEffect(state) {
                if (index != 0 || offset != 0) state.scrollToItem(index, offset)
            }
            DisposableEffect(state) {
                onDispose {
                    index = state.firstVisibleItemIndex
                    offset = state.firstVisibleItemScrollOffset
                }
            }
        }
        return state
    }
}
