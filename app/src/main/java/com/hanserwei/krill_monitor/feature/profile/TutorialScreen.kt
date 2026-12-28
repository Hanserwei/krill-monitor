package com.hanserwei.krill_monitor.feature.profile

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.core.network.RelayLine
import com.hanserwei.krill_monitor.core.ui.PageColumn
import com.hanserwei.krill_monitor.core.ui.WebPage
import com.hanserwei.krill_monitor.core.ui.rememberShareText
import com.hanserwei.krill_monitor.feature.status.StatusRepository
import com.hanserwei.krill_monitor.feature.status.label

@Composable
internal fun TutorialScreen(
    repo: TutorialRepository?, status: StatusRepository, web: (WebPage) -> Unit, copy: (String) -> Unit,
) {
    val fastest by status.fastestLine.collectAsStateWithLifecycle(null)
    PageColumn {
        if (repo == null) {
            Note(stringResource(R.string.tutorial_public))
        }
        Load(repo ?: status, load = {
            if (repo != null) repo.models()
            else {
                val prices = status.prices()
                if (prices.data != null) KrillResult.Success(publicCatalog(prices.data))
                else KrillResult.Failure(prices.error ?: KrillError.InvalidResponse)
            }
        }) { catalog, _ ->
            if (catalog.isEmpty()) Note(stringResource(R.string.tutorial_no_models))
            else ConfigForm(catalog, fastest, copy)
        }
        WebButton(web, WebPage.Tutorial, stringResource(R.string.web_tutorial))
    }
}

@Composable
private fun ConfigForm(catalog: Catalog, fastest: RelayLine?, copy: (String) -> Unit) {
    var preferred by rememberSaveable { mutableStateOf(catalog.keys.first()) }
    val channel = preferred.takeIf { it in catalog } ?: catalog.keys.first()
    val names = catalog.getValue(channel)
    var chosen by rememberSaveable(channel) { mutableStateOf(names.first()) }
    val model = chosen.takeIf { it in names } ?: names.first()
    var selectedClient by rememberSaveable(channel) { mutableStateOf(channel.clients.first()) }
    val client = selectedClient.takeIf { it in channel.clients } ?: channel.clients.first()
    var explicit by rememberSaveable(channel) { mutableStateOf<RelayLine?>(null) }
    val line = explicit ?: channel.recommended(fastest)
    Panel {
        Choice(stringResource(R.string.tutorial_channel), channel, catalog.keys.toList(), { it.title }) { preferred = it }
        Choice(stringResource(R.string.tutorial_model), model, names, { it }) { chosen = it }
        Choice(stringResource(R.string.tutorial_client), client, channel.clients, { it.title }) { selectedClient = it }
        Choice(stringResource(R.string.tutorial_line), line, channel.lines, { stringResource(it.label) }) { explicit = it }
        Note(when {
            explicit != null -> stringResource(R.string.manual_line)
            fastest == null -> stringResource(R.string.tutorial_no_fastest)
            line == fastest -> stringResource(R.string.fastest_selected)
            else -> stringResource(R.string.fastest_unavailable)
        })
    }
    val snippet = remember(channel, model, client, line) { snippet(channel, model, client, line) }
    val share = rememberShareText()
    Panel(stringResource(R.string.tutorial_snippet)) {
        Text(snippet.target, style = MaterialTheme.typography.bodyMedium)
        Note(stringResource(R.string.tutorial_hint))
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.medium) {
            SelectionContainer(Modifier.pointerHoverIcon(PointerIcon.Text)) {
                Text(
                    snippet.text,
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(14.dp),
                    style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace,
                )
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ copy(snippet.text) }) { Text(stringResource(R.string.copy_config)) }
            FilledTonalButton({ share(snippet.text) }) { Text(stringResource(R.string.share_config)) }
        }
    }
}
