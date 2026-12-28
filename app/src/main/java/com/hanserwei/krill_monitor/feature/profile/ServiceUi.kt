package com.hanserwei.krill_monitor.feature.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.plus
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.core.model.KrillTime
import com.hanserwei.krill_monitor.core.ui.BindAction
import com.hanserwei.krill_monitor.core.ui.LocalPageInsets
import com.hanserwei.krill_monitor.core.ui.PageAction
import com.hanserwei.krill_monitor.core.ui.ReadIssue
import com.hanserwei.krill_monitor.core.ui.ScrollPosition
import com.hanserwei.krill_monitor.core.ui.WebPage
import com.hanserwei.krill_monitor.core.ui.rowKeys
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal fun Instant?.stamp() = this?.let(KrillTime::format) ?: "—"

@Composable
internal fun Panel(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.largeIncreased,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            title?.let { Text(it, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium) }
            content()
        }
    }
}

@Composable
internal fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun WebButton(open: (WebPage) -> Unit, page: WebPage, label: String = stringResource(R.string.open_site)) {
    OutlinedButton(onClick = { open(page) }) {
        Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(label)
    }
}

@Composable
internal fun <T> Choice(label: String, selected: T, options: List<T>, name: @Composable (T) -> String, choose: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(
            onClick = { expanded = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            shape = MaterialTheme.shapes.medium, contentPadding = LocalPageInsets.current + PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelMedium)
                Text(name(selected), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge)
            }
            Icon(Icons.Rounded.ArrowDropDown, null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { value ->
                DropdownMenuItem(
                    text = { Text(name(value)) }, onClick = { expanded = false; choose(value) },
                    trailingIcon = if (value == selected) ({ Icon(Icons.Rounded.Check, stringResource(R.string.selected_value)) }) else null,
                )
            }
        }
    }
}

@Composable
internal fun Field(
    label: String, value: String, type: KeyboardType = KeyboardType.Text, enabled: Boolean = true,
    multiline: Boolean = false, change: (String) -> Unit,
) {
    OutlinedTextField(
        value = value, onValueChange = change, label = { Text(label) }, enabled = enabled,
        modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
        singleLine = !multiline, minLines = if (multiline) 3 else 1,
        keyboardOptions = KeyboardOptions(keyboardType = type, autoCorrectEnabled = false),
    )
}

/** The coroutine belongs to the visible form. Recomposition or restoration never resubmits a write. */
internal class Submission(private val scope: CoroutineScope) {
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<KrillError?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    fun <T> run(request: suspend () -> KrillResult<T>, success: (T) -> Unit) {
        if (busy) return
        busy = true
        error = null
        message = null
        scope.launch {
            try {
                when (val result = request()) {
                    is KrillResult.Failure -> error = result.error
                    is KrillResult.Success -> success(result.value)
                }
            } finally {
                busy = false
            }
        }
    }

    fun show(text: String) { message = text }
}

@Composable
internal fun rememberSubmission(): Submission {
    val scope = rememberCoroutineScope()
    return remember(scope) { Submission(scope) }
}

@Composable
internal fun Feedback(action: Submission) {
    if (action.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    val text = when (action.error) {
        null -> action.message
        is KrillError.RateLimited -> stringResource(R.string.rate_limited)
        KrillError.WebsiteRequired -> stringResource(R.string.service_web_required)
        KrillError.InvalidInput -> stringResource(R.string.invalid_form)
        KrillError.CodeAlreadyRequested -> stringResource(R.string.code_wait)
        KrillError.Unauthorized -> stringResource(R.string.session_invalidated)
        else -> stringResource(R.string.service_uncertain)
    }
    if (text != null) {
        val requester = remember { BringIntoViewRequester() }
        Text(
            text, Modifier.bringIntoViewRequester(requester).semantics { liveRegion = LiveRegionMode.Polite },
            color = if (action.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        )
        LaunchedEffect(text) { requester.bringIntoView() }
    }
}

@Composable
internal fun <T> Load(
    key: Any, load: suspend () -> KrillResult<T>, retryLabel: String = stringResource(R.string.service_data),
    content: @Composable (T, reload: () -> Unit) -> Unit,
) {
    var generation by remember(key) { mutableIntStateOf(0) }
    var result by remember(key, generation) { mutableStateOf<KrillResult<T>?>(null) }
    val retry: () -> Unit = { generation++ }
    LaunchedEffect(key, generation) { result = load() }
    when (val state = result) {
        null -> LinearProgressIndicator(Modifier.fillMaxWidth())
        is KrillResult.Failure -> {
            ReadIssue(retryLabel, state.error)
            TextButton(onClick = retry) { Text(stringResource(R.string.retry)) }
        }
        is KrillResult.Success -> key(generation) { content(state.value, retry) }
    }
}

private class RecordPage : ViewModel() {
    var number by mutableIntStateOf(1)
        private set
    var position = ScrollPosition()
        private set

    fun move(delta: Int) {
        position = ScrollPosition()
        number += delta
    }
}

@Composable
internal fun <T> Records(
    section: String,
    key: (T) -> Any?,
    load: suspend (Int) -> KrillResult<Page<T>>,
    header: @Composable () -> Unit = {},
    footer: @Composable (Page<T>) -> Unit = {},
    row: @Composable (T) -> Unit,
) {
    val paging = viewModel(key = section) { RecordPage() }
    val page = paging.number
    var refresh by remember { mutableIntStateOf(0) }
    var response by remember(page, refresh) { mutableStateOf<KrillResult<Page<T>>?>(null) }
    LaunchedEffect(page, refresh) { response = load(page) }
    val data = (response as? KrillResult.Success)?.value
    BindAction(PageAction.Refresh) { if (response != null) refresh++ }
    val keys = remember(data, key) { data?.items.orEmpty().rowKeys(key) }
    PullToRefreshBox(
        isRefreshing = response == null && refresh > 0, onRefresh = { if (response != null) refresh++ },
        modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter,
    ) {
        key(page, refresh) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 680.dp).fillMaxSize(), state = paging.position.list(data != null),
                contentPadding = LocalPageInsets.current + PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "header", contentType = "header") { header() }
                if (response == null) item(key = "progress", contentType = "progress") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                (response as? KrillResult.Failure)?.let { failure ->
                    item(key = "error", contentType = "error") {
                        ReadIssue(stringResource(R.string.service_data), failure.error)
                        TextButton({ refresh++ }) { Text(stringResource(R.string.retry)) }
                    }
                }
                if (data != null) {
                    if (data.items.isEmpty()) item(key = "empty", contentType = "empty") { Panel { Note(stringResource(R.string.no_records)) } }
                    itemsIndexed(data.items, key = { i, _ -> keys[i] }, contentType = { _, _ -> "record" }) { _, it -> row(it) }
                    item(key = "footer", contentType = "footer") { footer(data) }
                }
                if (page > 1 || data?.more == true) item(key = "pagination", contentType = "pagination") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TextButton({ paging.move(-1) }, enabled = page > 1) { Text(stringResource(R.string.profile_previous)) }
                        Text(stringResource(R.string.page_number, page), Modifier.align(Alignment.CenterVertically))
                        TextButton({ paging.move(1) }, enabled = data?.more == true) { Text(stringResource(R.string.profile_next)) }
                    }
                }
            }
        }
    }
}
