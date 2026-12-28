package com.hanserwei.krill_monitor.feature.status

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.plus
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.Section
import com.hanserwei.krill_monitor.core.ui.ActionIcon
import com.hanserwei.krill_monitor.core.ui.AdaptiveTabs
import com.hanserwei.krill_monitor.core.ui.BindAction
import com.hanserwei.krill_monitor.core.ui.LocalPageInsets
import com.hanserwei.krill_monitor.core.ui.PageAction
import com.hanserwei.krill_monitor.core.ui.ReadIssue
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun StatusScreen(repository: StatusRepository, initialPricing: Boolean, consumed: () -> Unit, copy: (String) -> Unit) {
    val labels = listOf(R.string.status_title, R.string.lines_title, R.string.pricing)
    var selected by rememberSaveable { mutableIntStateOf(if (initialPricing) 2 else 0) }
    SideEffect(initialPricing) {
        if (initialPricing) {
            selected = 2
            consumed()
        }
    }
    val visible = if (initialPricing) 2 else selected
    val pages = rememberSaveableStateHolder()
    val lines = viewModel { LineTestState() }
    val compactKeyboard = LocalWindowInfo.current.containerDpSize.height < 480.dp &&
        WindowInsets.ime.getBottom(LocalDensity.current) > 0
    Column(Modifier.fillMaxSize()) {
        // In compact landscape an IME can leave less than one field plus one tab row.
        if (!compactKeyboard) AdaptiveTabs(labels.map { stringResource(it) }, visible) { selected = it }
        pages.SaveableStateProvider(visible) {
            when (visible) {
                0 -> ChannelScreen(repository.client)
                1 -> LineScreen(repository, lines, copy)
                2 -> PricingScreen(repository, copy)
            }
        }
    }
}

@Composable
internal fun <T, R> PublicList(
    requestKey: Any,
    label: String,
    previous: T?,
    load: suspend (refresh: Boolean) -> Section<T>,
    poll: Boolean = false,
    header: @Composable (T?, FocusRequester) -> Unit,
    rows: @Composable (T) -> List<R>,
    rowKey: (R) -> String,
    empty: @Composable () -> Unit,
    row: @Composable (R) -> Unit,
) {
    val list = rememberLazyGridState()
    val search = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    BindAction(PageAction.Search) {
        scope.launch {
            list.scrollToItem(0)
            withFrameNanos { }
            search.requestFocus()
        }
    }
    val currentLoad by rememberUpdatedState(load)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var response by remember(requestKey) { mutableStateOf<Section<T>?>(null) }
    var refreshing by remember(requestKey) { mutableStateOf(false) }
    var generation by remember(requestKey) { mutableIntStateOf(0) }
    val refresh = {
        if (!refreshing) {
            refreshing = true
            generation++
        }
    }
    BindAction(PageAction.Refresh, perform = refresh)
    LaunchedEffect(lifecycle, requestKey, generation) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            do {
                response = currentLoad(refreshing)
                refreshing = false
                if (poll) delay(60_000)
            } while (poll)
        }
    }
    val result = response
    val data = if (result == null) previous else result.data
    val cards = data?.let { rows(it) }
    PullToRefreshBox(
        isRefreshing = refreshing, onRefresh = refresh,
        modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter,
    ) {
        LazyVerticalGrid(
            state = list,
            columns = GridCells.Adaptive(320.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.widthIn(max = 1440.dp).fillMaxSize(),
            contentPadding = LocalPageInsets.current + PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "header", span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    header(data, search)
                    if (result == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (result?.error != null) {
                        // Public 401s never trigger a login prompt or a session change.
                        val error = if (result.error == KrillError.Unauthorized) KrillError.Http(401) else result.error
                        ReadIssue(label, error, result.data != null)
                        TextButton(onClick = refresh, enabled = !refreshing) { Text(stringResource(R.string.retry)) }
                    }
                }
            }
            if (cards != null) {
                if (cards.isEmpty()) item(key = "empty", span = { GridItemSpan(maxLineSpan) }, contentType = "empty") { empty() }
                items(cards, key = { "card/" + rowKey(it) }, contentType = { "card" }) { row(it) }
            }
        }
    }
}

@Composable
internal fun ModelSearch(query: String, focus: FocusRequester, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = query,
        onValueChange = { onChange(it.take(256)) },
        modifier = Modifier.focusRequester(focus).widthIn(max = 560.dp).fillMaxWidth(),
        singleLine = true,
        shape = CircleShape,
        placeholder = { Text(stringResource(R.string.model_search)) },
        leadingIcon = { Icon(Icons.Rounded.Search, null) },
        trailingIcon = if (query.isEmpty()) null else {
            {
                ActionIcon(Icons.Rounded.Close, stringResource(R.string.key_search_clear), { onChange("") })
            }
        },
    )
}

@Composable
internal fun StatusPill(text: String, color: Color = MaterialTheme.colorScheme.secondaryContainer) {
    Surface(shape = CircleShape, color = color) {
        Text(text, Modifier.padding(horizontal = 10.dp, vertical = 5.dp), style = MaterialTheme.typography.labelMedium)
    }
}
