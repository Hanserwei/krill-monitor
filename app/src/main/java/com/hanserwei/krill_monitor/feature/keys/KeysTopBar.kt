package com.hanserwei.krill_monitor.feature.keys

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import com.hanserwei.krill_monitor.R

// Login-scoped UI state, never serialized into the navigation stack.
internal class KeysUiState {
    var search by mutableStateOf("")
    var window by mutableStateOf(KeyWindow.All)
    var refresh by mutableIntStateOf(0)
    var detail by mutableStateOf<ApiKey?>(null)
    var refreshDetail by mutableIntStateOf(0)
}

@Composable
internal fun KeysTopBar(state: KeysUiState, about: () -> Unit) {
    TopAppBar(
        title = {
            TextField(
                value = state.search, onValueChange = { state.search = it }, singleLine = true,
                modifier = Modifier.fillMaxWidth(), shape = CircleShape,
                placeholder = { Text(stringResource(R.string.key_search), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = if (state.search.isEmpty()) null else ({
                    IconButton(onClick = { state.search = "" }) {
                        Icon(Icons.Rounded.Close, stringResource(R.string.key_search_clear))
                    }
                }),
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            )
        },
        actions = {
            IconButton(onClick = { state.refresh++ }) { Icon(Icons.Rounded.Refresh, stringResource(R.string.refresh_keys)) }
            IconButton(onClick = about) { Icon(Icons.Outlined.Info, stringResource(R.string.about)) }
        },
    )
}

@Composable
internal fun KeyDetailTopBar(state: KeysUiState, back: () -> Unit) {
    TopAppBar(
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
            IconButton(onClick = back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) }
        },
        actions = {
            IconButton(onClick = { state.refreshDetail++ }) {
                Icon(Icons.Rounded.Refresh, stringResource(R.string.refresh_detail))
            }
        },
    )
}
