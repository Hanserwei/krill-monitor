package com.hanserwei.krill_monitor.feature.profile

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.ui.PageColumn
import com.hanserwei.krill_monitor.core.ui.WebPage
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun TicketsScreen(repo: TicketRepository, web: (WebPage) -> Unit, navigate: (Service) -> Unit) {
    Box(Modifier.fillMaxSize()) {
        Records(
            load = repo::list,
            header = { PortalNotice(repo, web) },
            footer = { Spacer(Modifier.height(72.dp)) },
        ) { ticket ->
            Card(
                onClick = { repo.selectedId = ticket.id; navigate(Service.Thread) },
                modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("#${ticket.id}", style = MaterialTheme.typography.labelLarge)
                        TicketStatus(ticket.status)
                    }
                    Text(ticket.subject, style = MaterialTheme.typography.titleMedium)
                    ticket.preview?.let { Note(it) }
                    Note(ticket.time.stamp())
                }
            }
        }
        FloatingActionButton(
            onClick = { navigate(Service.NewTicket) },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        ) { Icon(Icons.Rounded.Add, stringResource(R.string.profile_new_ticket)) }
    }
}

@Composable
private fun TicketStatus(status: String) {
    Surface(
        shape = CircleShape,
        color = if (status == "closed") MaterialTheme.colorScheme.surfaceContainerHighest
        else MaterialTheme.colorScheme.tertiaryContainer,
    ) {
        Text(
            when (status) {
                "open" -> stringResource(R.string.ticket_open)
                "answered" -> stringResource(R.string.ticket_answered)
                "processing" -> stringResource(R.string.ticket_processing)
                "closed" -> stringResource(R.string.ticket_closed)
                else -> status
            },
            Modifier.padding(horizontal = 10.dp, vertical = 3.dp), style = MaterialTheme.typography.labelMedium,
        )
    }
}

@Composable
private fun PortalNotice(repo: TicketRepository, web: (WebPage) -> Unit) {
    Column {
        Load(repo, repo::portal) { portal, _ ->
            if (portal.closed) Note(portal.notice ?: stringResource(R.string.portal_closed))
        }
        if (!repo.workingHours()) Note(stringResource(R.string.ticket_hours))
        WebButton(web, WebPage.Support, stringResource(R.string.ticket_website))
    }
}

@Composable
private fun Picture(bytes: ByteArray, description: String, modifier: Modifier) {
    val context = LocalContext.current
    val request = remember(context, bytes) {
        ImageRequest.Builder(context).data(bytes).memoryCachePolicy(CachePolicy.DISABLED)
            .diskCachePolicy(CachePolicy.DISABLED).build()
    }
    AsyncImage(
        model = request, contentDescription = description, modifier = modifier, contentScale = ContentScale.Fit,
    )
}

private class Draft {
    var body by mutableStateOf("")
    var image by mutableStateOf<Attachment?>(null)
    var loading by mutableStateOf(false)
    var failed by mutableStateOf(false)
    val ready get() = !loading && !failed && (image != null || body.isNotBlank())
    fun clear() { image = null; failed = false; body = "" }
}

@Composable
private fun Picker(draft: Draft, busy: Boolean) {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri: Uri? ->
        if (uri != null && uri.scheme == "content") {
            draft.loading = true
            scope.launch {
                try {
                    draft.image = withContext(Dispatchers.IO) {
                        try {
                            val type = resolver.getType(uri)
                            resolver.openInputStream(uri)?.use { Attachment.from(it.readNBytes(IMAGE_LIMIT + 1), type) }
                        } catch (_: IOException) {
                            null
                        } catch (_: SecurityException) {
                            null
                        } catch (_: IllegalArgumentException) {
                            null
                        }
                    }
                    draft.failed = draft.image == null
                } finally {
                    draft.loading = false
                }
            }
        }
    }
    FlowRow(verticalArrangement = Arrangement.Center) {
        IconButton(
            enabled = !busy && !draft.loading,
            onClick = { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
        ) { Icon(Icons.Rounded.AddPhotoAlternate, stringResource(R.string.pick_picture)) }
        if (draft.loading) CircularProgressIndicator(Modifier.padding(10.dp).size(28.dp))
        draft.image?.let { Picture(it.bytes, stringResource(R.string.preview_picture), Modifier.size(64.dp)) }
        if (draft.failed || draft.image != null) IconButton(
            enabled = !busy && !draft.loading,
            onClick = { draft.image = null; draft.failed = false },
        ) { Icon(Icons.Rounded.Close, stringResource(R.string.remove_picture)) }
    }
    if (draft.failed) Text(stringResource(R.string.picture_error), color = MaterialTheme.colorScheme.error)
}

@Composable
internal fun NewTicketScreen(repo: TicketRepository, web: (WebPage) -> Unit, created: () -> Unit) {
    val action = rememberSubmission()
    val draft = remember { Draft() }
    var subject by remember { mutableStateOf("") }
    PageColumn {
        Panel {
            Field(stringResource(R.string.ticket_subject), subject, enabled = !action.busy) { subject = it }
            Field(stringResource(R.string.ticket_body), draft.body, enabled = !action.busy, multiline = true) { draft.body = it }
            Note(stringResource(R.string.ticket_picture))
            Picker(draft, action.busy)
            Feedback(action)
            Button(
                enabled = !action.busy && draft.ready && subject.isNotBlank() && repo.workingHours(),
                onClick = {
                    action.run({ repo.create(subject, draft.body, draft.image) }) {
                        repo.selectedId = it.ticket.id
                        draft.clear()
                        created()
                    }
                },
            ) { Text(stringResource(R.string.submit_ticket)) }
        }
        PortalNotice(repo, web)
    }
}

@Composable
internal fun ThreadScreen(repo: TicketRepository, web: (WebPage) -> Unit) {
    val id = repo.selectedId ?: return
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
            var loaded by remember { mutableStateOf(false) }
            if (!loaded) WebButton(web, WebPage.Support)
            Load(id, { repo.detail(id) }) { initial, reload ->
                LaunchedEffect(initial) { loaded = true }
                var thread by remember(initial) { mutableStateOf(initial) }
                val ticket = thread.ticket
                val draft = remember { Draft() }
                val action = rememberSubmission()
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "#${ticket.id}  ${ticket.subject}", Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.titleMedium, maxLines = 2,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                    IconButton(reload, enabled = !action.busy) {
                        Icon(Icons.Rounded.Refresh, stringResource(R.string.reload_ticket))
                    }
                }
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(), reverseLayout = true,
                    contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(thread.messages.asReversed()) { Bubble(it) }
                    item { WebButton(web, WebPage.Support, stringResource(R.string.ticket_website)) }
                }
                Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(Modifier.fillMaxWidth().heightIn(max = 240.dp).verticalScroll(rememberScrollState()).padding(8.dp)) {
                        if (!ticket.canReply) {
                            Text(stringResource(R.string.ticket_locked), Modifier.padding(12.dp))
                        } else if (!repo.workingHours()) {
                            Note(stringResource(R.string.ticket_hours))
                        } else {
                            Feedback(action)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.widthIn(max = 112.dp)) { Picker(draft, action.busy) }
                                OutlinedTextField(
                                    value = draft.body, onValueChange = { draft.body = it },
                                    enabled = !action.busy, placeholder = { Text(stringResource(R.string.ticket_reply)) },
                                    modifier = Modifier.weight(1f), shape = MaterialTheme.shapes.medium, maxLines = 4,
                                )
                                IconButton(
                                    enabled = !action.busy && draft.ready,
                                    onClick = {
                                        action.run({ repo.reply(ticket, draft.body, draft.image) }) {
                                            thread = it
                                            draft.clear()
                                        }
                                    },
                                ) { Icon(Icons.AutoMirrored.Rounded.Send, stringResource(R.string.send_reply)) }
                            }
                            if (action.error != null) WebButton(web, WebPage.Support)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Bubble(message: Message) {
    val mine = message.mine
    val sender = if (mine) stringResource(R.string.my_message) else stringResource(R.string.support_agent)
    Column(
        Modifier.fillMaxWidth(), horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("$sender · ${message.time.stamp()}", style = MaterialTheme.typography.labelSmall)
        Surface(
            modifier = Modifier.fillMaxWidth(0.87f).wrapContentWidth(if (mine) Alignment.End else Alignment.Start),
            color = if (mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(18.dp, 18.dp, if (mine) 4.dp else 18.dp, if (mine) 18.dp else 4.dp),
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                when {
                    message.recalled -> Text(stringResource(R.string.recalled))
                    message.body == null && message.image == null -> Text(stringResource(R.string.missing_attachment))
                    else -> {
                        message.body?.let { Text(it) }
                        message.image?.let {
                            Picture(it, stringResource(R.string.attached_picture, sender), Modifier.fillMaxWidth().heightIn(max = 300.dp))
                        }
                    }
                }
            }
        }
    }
}
