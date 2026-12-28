package com.hanserwei.krill_monitor.feature.keys

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.plus
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.designsystem.KrillButton
import com.hanserwei.krill_monitor.core.designsystem.LocalKrillColors
import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.core.model.Section
import com.hanserwei.krill_monitor.core.security.LocalKeyVault
import com.hanserwei.krill_monitor.core.ui.ActionHint
import com.hanserwei.krill_monitor.core.ui.BindAction
import com.hanserwei.krill_monitor.core.ui.ClipboardNotice
import com.hanserwei.krill_monitor.core.ui.EmptyState
import com.hanserwei.krill_monitor.core.ui.LocalPageInsets
import com.hanserwei.krill_monitor.core.ui.PageAction
import com.hanserwei.krill_monitor.core.ui.PageColumn
import com.hanserwei.krill_monitor.core.ui.ReadIssue
import com.hanserwei.krill_monitor.core.ui.actionCursor
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

@Composable
internal fun KeysScreen(
    state: KeysUiState,
    repository: KeysRepository?,
    vault: LocalKeyVault,
    snackbar: SnackbarHostState,
    onLogin: () -> Unit,
    onDetail: (ApiKey) -> Unit,
    onLogs: (Long) -> Unit,
) {
    if (repository == null) {
        PageColumn {
            EmptyState(Icons.Rounded.Key, stringResource(R.string.keys_title), stringResource(R.string.keys_locked)) {
                KrillButton(stringResource(R.string.login_title), Icons.AutoMirrored.Rounded.Login, onLogin)
            }
        }
        return
    }
    DisposableEffect(vault) { onDispose { vault.lock() } }
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    val visible by vault.revealed.collectAsStateWithLifecycle()
    val operation by repository.issuance.collectAsStateWithLifecycle()
    var busy by state.busy
    BindAction(PageAction.New, !busy && operation == Issuance.Idle) { state.dialog = KeyDialog.Name() }

    fun notice(message: Int) {
        scope.launch { snackbar.showSnackbar(resources.getString(message)) }
    }

    fun unlock(id: Long, copy: Boolean) {
        if (busy) return
        busy = true
        vault.lock()
        scope.launch {
            try {
                when (val result = if (copy) vault.copy(id) else vault.view(id)) {
                    is KrillResult.Success -> if (copy) {
                        launch { snackbar.showSnackbar(ClipboardNotice(resources.getString(R.string.copied))) }
                    }
                    is KrillResult.Failure -> if (result.error != KrillError.AuthenticationCancelled) notice(R.string.vault_failed)
                }
            } finally {
                busy = false
            }
        }
    }

    fun <T> submit(request: suspend () -> KrillResult<T>, success: (T) -> Unit) {
        if (busy) return
        busy = true
        state.dialog = null
        scope.launch {
            try {
                val result = request()
                ensureActive()
                when (result) {
                    is KrillResult.Success -> success(result.value)
                    is KrillResult.Failure -> if (repository.issuance.value == Issuance.Idle) {
                        notice(when (val error = result.error) {
                            is KrillError.RateLimited -> R.string.write_limited
                            KrillError.VaultUnavailable -> R.string.key_vault_write_error
                            is KrillError.Http -> if (error.definiteRejection()) R.string.key_rejected else R.string.write_unclear
                            else -> R.string.write_unclear
                        })
                    }
                }
            } finally {
                busy = false
            }
        }
    }

    fun configure(issued: IssuedKey) {
        state.search = ""
        state.dialog = KeyDialog.Edit(issued.key, issued)
    }

    fun action(item: ApiKey, choice: KeyAction) {
        when (choice) {
            KeyAction.Logs -> onLogs(item.id)
            KeyAction.Configure -> state.dialog = KeyDialog.Edit(item)
            KeyAction.View, KeyAction.Copy -> unlock(item.id, choice == KeyAction.Copy)
            KeyAction.Rename -> state.dialog = KeyDialog.Name(item)
            else -> state.dialog = KeyDialog.Confirm(item, choice)
        }
    }

    KeyList(
        state, repository, vault, operation, busy,
        retry = { submit({ repository.retrySave(vault) }, ::configure) },
        onDetail = onDetail, onAction = ::action, onUnlock = ::unlock,
    )
    val dismiss = { state.dialog = null }
    when (val current = state.dialog) {
        null -> Unit
        is KeyDialog.Edit -> KeySettingsSheet(repository, current, dismiss) {
            dismiss()
            if (current.issued == null) notice(R.string.key_configured) else unlock(current.item.id, false)
        }
        is KeyDialog.Name -> NameDialog(current, dismiss) { name ->
            if (current.item == null) submit({ repository.create(name, vault) }, ::configure)
            else submit({ repository.rename(current.item, name) }) { notice(R.string.key_renamed) }
        }
        is KeyDialog.Confirm -> {
            val item = current.item
            val choice = current.action
            val warning = when (choice) {
                KeyAction.Rotate -> R.string.key_rotate_warning
                KeyAction.Revoke -> R.string.key_revoke_warning
                else -> R.string.key_delete_warning
            }
            DangerDialog(choice.label, stringResource(warning, item.name ?: item.prefix ?: "#${item.id}"), dismiss) {
                if (choice == KeyAction.Rotate) submit({ repository.rotate(item, vault) }, ::configure)
                else {
                    val permanent = choice == KeyAction.Destroy
                    submit({ repository.delete(item, permanent, vault) }) {
                        notice(if (permanent) R.string.key_deleted else R.string.key_revoked_done)
                    }
                }
            }
        }
    }
    visible?.let { RevealDialog(it, vault::lock) { unlock(it.keyId, true) } }
}

@Composable
private fun KeyList(
    state: KeysUiState, repository: KeysRepository, vault: LocalKeyVault, operation: Issuance,
    busy: Boolean, retry: () -> Unit,
    onDetail: (ApiKey) -> Unit, onAction: (ApiKey, KeyAction) -> Unit, onUnlock: (Long, Boolean) -> Unit,
) {
    val revision by repository.revision.collectAsStateWithLifecycle()
    val refresh = state.refresh
    val window = state.window
    var lastRefresh by remember { mutableIntStateOf(refresh) }
    var catalog by remember { mutableStateOf(Section<List<ApiKey>>()) }
    var local by remember { mutableStateOf(Section<List<Long>>()) }
    var usage by remember(window) { mutableStateOf(Section<Map<Long, KeyUsage>>()) }
    var loading by remember { mutableStateOf(true) }
    val listState = state.position.grid(!loading || catalog.data != null)
    val search = state.search
    var lastSearch by remember { mutableStateOf(search) }
    LaunchedEffect(operation, search) {
        if (operation is Issuance.RetrySave || operation == Issuance.Uncertain || search != lastSearch) {
            listState.scrollToItem(0)
            lastSearch = search
        }
    }
    var loadingUsage by remember(window) { mutableStateOf(true) }
    LaunchedEffect(refresh, revision) {
        loading = true
        val manual = lastRefresh != refresh
        lastRefresh = refresh
        local = Section<List<Long>>().merge(vault.savedIds())
        val result = repository.list(refresh = true, manual = manual)
        catalog = catalog.merge(result)
        loading = false
    }
    LaunchedEffect(refresh, revision, window) {
        loadingUsage = true
        usage = usage.merge(repository.usage(window))
        loadingUsage = false
    }
    val enabled = !busy && operation != Issuance.Sending
    val editable = enabled && operation != Issuance.Uncertain && catalog.error == null && !loading
    val records = catalog.data
    val savedIds = remember(local.data) { local.data?.toSet() }
    val semantic = LocalKrillColors.current
    val totals = remember(records, usage) { records?.let { usage.data?.totals(it) } }
    val matches = remember(records, search) { records?.filter { it.matches(search) }.orEmpty() }
    val refreshAll = { state.refresh++; Unit }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        PullToRefreshBox(
            isRefreshing = refresh > 0 && loading, onRefresh = refreshAll,
            modifier = Modifier.widthIn(max = 1440.dp).fillMaxSize(),
        ) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(320.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(), state = listState,
                contentPadding = LocalPageInsets.current + PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 108.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "period", span = { GridItemSpan(maxLineSpan) }, contentType = "period") {
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        KeyWindow.entries.forEach { option ->
                            FilterChip(
                                selected = window == option, onClick = { state.window = option },
                                label = { Text(stringResource(option.label)) },
                            )
                        }
                    }
                }
                if (loading || loadingUsage || busy || operation == Issuance.Sending) {
                    item(key = "progress", span = { GridItemSpan(maxLineSpan) }, contentType = "progress") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                }
                if (operation is Issuance.RetrySave || operation == Issuance.Uncertain) {
                    item(key = "issuance", span = { GridItemSpan(maxLineSpan) }, contentType = "issuance") {
                        val pending = operation is Issuance.RetrySave
                        Surface(
                            shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(16.dp)) {
                                Text(stringResource(if (pending) R.string.key_retry_hint else R.string.key_uncertain))
                                TextButton(enabled = enabled, onClick = if (pending) retry else refreshAll) {
                                    Text(stringResource(if (pending) R.string.key_retry else R.string.refresh_keys))
                                }
                            }
                        }
                    }
                }
                if (catalog.error != null || usage.error != null || local.error != null) item(key = "error", span = { GridItemSpan(maxLineSpan) }, contentType = "error") {
                    Column {
                        ReadIssue(stringResource(R.string.api_key), catalog.error, records != null)
                        ReadIssue(stringResource(R.string.key_usage), usage.error, usage.data != null)
                        ReadIssue(stringResource(R.string.key_vault), local.error)
                        TextButton(onClick = refreshAll) { Text(stringResource(R.string.retry)) }
                    }
                }
                if (records == null && catalog.error != null && catalog.error != KrillError.Unauthorized && !local.data.isNullOrEmpty()) {
                    // A network failure must not make previously saved, authenticated copies inaccessible.
                    item(key = "offline", span = { GridItemSpan(maxLineSpan) }, contentType = "offline") { Text(stringResource(R.string.key_offline), style = MaterialTheme.typography.titleMedium) }
                    items(local.data.orEmpty(), key = { "offline/$it" }, contentType = { "local" }) { id ->
                        Surface(
                            shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(16.dp)) {
                                Text(stringResource(R.string.local_key, id), style = MaterialTheme.typography.titleSmall)
                                FlowRow {
                                    TextButton(enabled = enabled, onClick = { onUnlock(id, false) }) {
                                        Text(stringResource(R.string.vault_view))
                                    }
                                    TextButton(enabled = enabled, onClick = { onUnlock(id, true) }) {
                                        Text(stringResource(R.string.vault_copy))
                                    }
                                }
                            }
                        }
                    }
                }
                if (records != null) {
                    item(key = "totals", span = { GridItemSpan(maxLineSpan) }, contentType = "totals") { KeyTotals(records.size, totals) }
                    if (matches.isEmpty()) item(key = "empty", span = { GridItemSpan(maxLineSpan) }, contentType = "empty") {
                        EmptyState(
                            Icons.Rounded.Key,
                            stringResource(if (records.isEmpty()) R.string.no_account_keys else R.string.key_no_match),
                            stringResource(if (records.isEmpty()) R.string.key_create_help else R.string.key_change_search),
                        )
                    }
                    items(matches, key = { it.id }, contentType = { "key" }) { item ->
                        val status = when {
                            operation is Issuance.RetrySave && item.id == operation.issued.key.id -> CopyStatus.Pending
                            savedIds == null -> CopyStatus.Unknown
                            item.id in savedIds -> CopyStatus.Saved
                            else -> CopyStatus.Missing
                        }
                        KeyCard(
                            item, usage.data?.getOrDefault(item.id, KeyUsage.zero), status, enabled, editable,
                            semantic = semantic, canRotate = operation == Issuance.Idle,
                            onOpen = { onDetail(item) }, onAction = { onAction(item, it) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun CreateKeyFab(state: KeysUiState, repository: KeysRepository) {
    val operation by repository.issuance.collectAsStateWithLifecycle()
    if (!state.busy.value && operation == Issuance.Idle) {
        val label = stringResource(R.string.key_create)
        ActionHint("$label (Ctrl+N)") {
            ExtendedFloatingActionButton(
                text = { Text(label) }, modifier = Modifier.actionCursor(),
                icon = { Icon(Icons.Rounded.Add, null) }, onClick = { state.dialog = KeyDialog.Name() },
            )
        }
    }
}
