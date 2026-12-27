package com.hanserwei.krill_monitor.feature.announcements

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import com.hanserwei.krill_monitor.core.ui.EmptyState
import com.hanserwei.krill_monitor.core.ui.ReadIssue
import java.io.IOException
import kotlinx.coroutines.launch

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
    val reload: () -> Unit = { scope.launch { load(true) } }
    PullToRefreshBox(isRefreshing = refreshing, onRefresh = reload, modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (error != null) item {
                Column {
                    ReadIssue(stringResource(R.string.announcements), error, entries != null)
                    TextButton(onClick = reload) { Text(stringResource(R.string.retry)) }
                    TextButton(onClick = website) { Text(stringResource(R.string.read_on_site)) }
                }
            }
            if (saveFailed) item { Text(stringResource(R.string.read_save_error)) }
            if (entries?.isEmpty() == true) item {
                EmptyState(Icons.Outlined.Notifications, stringResource(R.string.no_notices), stringResource(R.string.pull_hint))
            }
            items(entries.orEmpty()) { AnnouncementCard(it, copy, website) }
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
            val rich = remember(item.html, colors.primary) {
                AnnotatedString.fromHtml(item.html ?: "—", linkStyles = TextLinkStyles(SpanStyle(color = colors.primary)))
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
