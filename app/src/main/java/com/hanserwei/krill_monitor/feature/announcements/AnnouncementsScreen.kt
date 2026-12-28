package com.hanserwei.krill_monitor.feature.announcements

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.plus
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.unit.dp
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.core.model.KrillTime
import com.hanserwei.krill_monitor.core.ui.BindAction
import com.hanserwei.krill_monitor.core.ui.EmptyState
import com.hanserwei.krill_monitor.core.ui.LocalPageInsets
import com.hanserwei.krill_monitor.core.ui.PageAction
import com.hanserwei.krill_monitor.core.ui.ReadIssue
import com.hanserwei.krill_monitor.core.ui.rowKeys
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun AnnouncementsScreen(repository: AnnouncementRepository, copy: (String) -> Unit, website: () -> Unit) {
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf<List<Announcement>?>(null) }
    var error by remember { mutableStateOf<KrillError?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }
    suspend fun load(force: Boolean) {
        if (refreshing) return
        refreshing = true
        try {
            when (val result = repository.list(force)) {
                is KrillResult.Failure -> error = result.error
                is KrillResult.Success -> {
                    entries = result.value
                    error = null
                    saveFailed = try {
                        repository.markRead(result.value)
                        false
                    } catch (_: IOException) {
                        true
                    }
                }
            }
        } finally {
            refreshing = false
        }
    }
    LaunchedEffect(repository) { load(false) }
    val notices = entries.orEmpty()
    val keys = remember(notices) { notices.rowKeys { it.updated.toString() + "/" + it.title } }
    val reload: () -> Unit = { scope.launch { load(true) } }
    BindAction(PageAction.Refresh, perform = reload)
    PullToRefreshBox(isRefreshing = refreshing, onRefresh = reload, modifier = Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(320.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(), contentPadding = LocalPageInsets.current + PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (error != null) item(key = "error", span = { GridItemSpan(maxLineSpan) }, contentType = "error") {
                Column {
                    ReadIssue(stringResource(R.string.announcements), error, entries != null)
                    TextButton(onClick = reload) { Text(stringResource(R.string.retry)) }
                    TextButton(onClick = website) { Text(stringResource(R.string.read_on_site)) }
                }
            }
            if (saveFailed) item(key = "readError", span = { GridItemSpan(maxLineSpan) }, contentType = "readError") { Text(stringResource(R.string.read_save_error)) }
            if (entries?.isEmpty() == true) item(key = "empty", span = { GridItemSpan(maxLineSpan) }, contentType = "empty") {
                EmptyState(Icons.Outlined.Notifications, stringResource(R.string.no_notices), stringResource(R.string.pull_hint))
            }
            itemsIndexed(notices, key = { i, _ -> keys[i] }, contentType = { _, _ -> "notice" }) { _, notice ->
                AnnouncementCard(notice, copy, website)
            }
        }
    }
}

@Composable
private fun AnnouncementCard(item: Announcement, copy: (String) -> Unit, website: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val tag = when {
        item.codes.isNotEmpty() -> R.string.notice_offer
        item.title?.contains("维护") == true -> R.string.notice_maintenance
        item.title?.contains("上线") == true || item.title?.contains("更新") == true -> R.string.notice_update
        else -> R.string.notice_official
    }
    Card(
        modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
        shape = MaterialTheme.shapes.largeIncreased,
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLow),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = if (item.codes.isEmpty()) colors.primaryContainer else colors.tertiaryContainer,
                ) {
                    Text(stringResource(tag), Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium)
                }
                Text(item.updated?.let(KrillTime::format) ?: "—", color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall)
            }
            Text(item.title ?: "—", style = MaterialTheme.typography.titleLarge)
            val primary = colors.primary
            val rich by produceState(AnnotatedString("…"), item.html, primary) {
                value = withContext(Dispatchers.Default) {
                    AnnotatedString.fromHtml(item.html ?: "—", linkStyles = TextLinkStyles(SpanStyle(color = primary)))
                }
            }
            Text(rich, style = MaterialTheme.typography.bodyMedium)
            if (item.codes.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item.codes.forEach { code ->
                        AssistChip(
                            onClick = { copy(code) },
                            label = { Text(code) },
                            leadingIcon = {
                                Icon(Icons.Outlined.ContentCopy, stringResource(R.string.copy_coupon), Modifier.size(18.dp))
                            },
                        )
                    }
                }
            }
            if (item.hasMedia) TextButton(onClick = website) { Text(stringResource(R.string.read_on_site)) }
        }
    }
}
