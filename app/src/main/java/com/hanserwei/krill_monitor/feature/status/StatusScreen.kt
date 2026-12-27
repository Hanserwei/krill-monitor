package com.hanserwei.krill_monitor.feature.status

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.Section
import com.hanserwei.krill_monitor.core.ui.ReadIssue
import kotlinx.coroutines.delay

@Composable
internal fun StatusScreen(repository: StatusRepository, initialPricing: Boolean, copy: (String) -> Unit) {
    val labels = listOf(R.string.status_title, R.string.lines_title, R.string.pricing)
    var selected by rememberSaveable { mutableIntStateOf(if (initialPricing) 2 else 0) }
    val pages = rememberSaveableStateHolder()
    val scope = rememberCoroutineScope()
    val lines = remember(repository) { LineTestState() }
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = selected) {
            labels.forEachIndexed { index, label ->
                Tab(
                    selected = selected == index,
                    onClick = { selected = index },
                    text = { Text(stringResource(label)) },
                )
            }
        }
        pages.SaveableStateProvider(selected) {
            when (selected) {
                0 -> ChannelScreen(repository.client)
                1 -> LineScreen(repository, lines, scope, copy)
                2 -> PricingScreen(repository, copy)
            }
        }
    }
}

@Composable
internal fun <T> PublicList(
    requestKey: Any,
    label: String,
    previous: T?,
    load: suspend (refresh: Boolean) -> Section<T>,
    poll: Boolean = false,
    header: @Composable (T?) -> Unit,
    content: LazyListScope.(T) -> Unit,
) {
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
    LaunchedEffect(lifecycle, requestKey, generation) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            do {
                response = load(refreshing)
                refreshing = false
                if (poll) delay(60_000)
            } while (poll)
        }
    }
    val result = response
    val data = if (result == null) previous else result.data
    PullToRefreshBox(
        isRefreshing = refreshing, onRefresh = refresh,
        modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 680.dp).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    header(data)
                    if (result == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (result?.error != null) {
                        // Public 401s never trigger a login prompt or a session change.
                        val error = if (result.error == KrillError.Unauthorized) KrillError.Http(401) else result.error
                        ReadIssue(label, error, result.data != null)
                        TextButton(onClick = refresh, enabled = !refreshing) { Text(stringResource(R.string.retry)) }
                    }
                }
            }
            data?.let { content(it) }
        }
    }
}

@Composable
internal fun ModelSearch(query: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = query,
        onValueChange = { onChange(it.take(256)) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        shape = CircleShape,
        placeholder = { Text(stringResource(R.string.model_search)) },
        leadingIcon = { Icon(Icons.Rounded.Search, null) },
        trailingIcon = if (query.isEmpty()) null else {
            {
                IconButton(onClick = { onChange("") }) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.key_search_clear))
                }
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
