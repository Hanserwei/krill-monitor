package com.hanserwei.krill_monitor.feature.keys

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.ui.ActionIcon
import com.hanserwei.krill_monitor.core.ui.BindAction
import com.hanserwei.krill_monitor.core.ui.PageAction
import com.hanserwei.krill_monitor.core.ui.ScrollPosition

// Login-scoped UI state, never serialized into the navigation stack.
internal class KeysUiState : ViewModel() {
    var search by mutableStateOf("")
    var window by mutableStateOf(KeyWindow.All)
    var refresh by mutableIntStateOf(0)
    var detail by mutableStateOf<ApiKey?>(null)
    var refreshDetail by mutableIntStateOf(0)
    var dialog by mutableStateOf<KeyDialog?>(null)
    val busy = mutableStateOf(false)
    var position = ScrollPosition()
        private set

    fun clear() {
        search = ""
        busy.value = false
        position = ScrollPosition()
        window = KeyWindow.All
        dialog = null
        detail = null
        refreshDetail = 0
        refresh = 0
    }

    override fun onCleared() = clear()
}

@Composable
internal fun KeysTopBar(state: KeysUiState, about: () -> Unit, scroll: TopAppBarScrollBehavior) {
    val search = remember { FocusRequester() }
    BindAction(PageAction.Search) {
        scroll.state.heightOffset = 0f
        search.requestFocus()
    }
    BindAction(PageAction.Dismiss) { state.search = "" }
    BindAction(PageAction.Refresh) { state.refresh++ }
    TopAppBar(
        scrollBehavior = scroll,
        title = {
            TextField(
                value = state.search, onValueChange = { state.search = it }, singleLine = true,
                modifier = Modifier.focusRequester(search).widthIn(max = 560.dp).fillMaxWidth(), shape = CircleShape,
                placeholder = { Text(stringResource(R.string.key_search), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = if (state.search.isEmpty()) null else ({
                    ActionIcon(Icons.Rounded.Close, stringResource(R.string.key_search_clear), { state.search = "" })
                }),
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            )
        },
        actions = {
            ActionIcon(Icons.Rounded.Refresh, stringResource(R.string.refresh_keys), { state.refresh++ })
            ActionIcon(Icons.Outlined.Info, stringResource(R.string.about), about)
        },
    )
}

@Composable
internal fun KeyDetailTopBar(state: KeysUiState, back: (() -> Unit)?, scroll: TopAppBarScrollBehavior) {
    TopAppBar(
        scrollBehavior = scroll,
        title = {
            state.detail?.let { item ->
                Column {
                    Text(item.name ?: stringResource(R.string.key_id, item.id), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        item.prefix ?: "—", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        navigationIcon = {
            if (back != null) ActionIcon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back), back)
        },
        actions = {
            ActionIcon(Icons.Rounded.Refresh, stringResource(R.string.refresh_detail), { state.refreshDetail++ })
        },
    )
}
