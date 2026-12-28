package com.hanserwei.krill_monitor.feature.status

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSerializable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.model.multiplierLabel
import com.hanserwei.krill_monitor.core.network.RelayLine
import com.hanserwei.krill_monitor.core.ui.ActionHint
import com.hanserwei.krill_monitor.core.ui.BindAction
import com.hanserwei.krill_monitor.core.ui.PageAction
import com.hanserwei.krill_monitor.core.ui.actionCursor
import com.hanserwei.krill_monitor.core.ui.dismissOnEscape

@Composable
internal fun PricingScreen(repository: StatusRepository, copy: (String) -> Unit) {
    val fontScale = LocalDensity.current.fontScale
    var filter by rememberSerializable(stateSerializer = ModelFilter.serializer()) { mutableStateOf(ModelFilter()) }
    var sheet by rememberSaveable { mutableStateOf(false) }
    BindAction(PageAction.Dismiss) { filter = filter.copy(query = "") }
    PublicList(
        requestKey = repository, label = stringResource(R.string.pricing),
        previous = repository.previousPrices(), load = repository::prices,
        header = { models, search ->
            if (models != null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusPill(stringResource(R.string.price_unit), MaterialTheme.colorScheme.primaryContainer)
                    StatusPill(stringResource(R.string.models_count, models.size))
                    StatusPill(stringResource(R.string.providers_count, remember(models) { models.distinctBy { it.provider }.size }))
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f, fill = false).widthIn(max = 560.dp)) { ModelSearch(filter.query, search) { filter = filter.copy(query = it) } }
                val label = stringResource(R.string.filter_models)
                ActionHint(label) {
                    FilledTonalIconButton(
                        onClick = { sheet = true }, enabled = models != null,
                        modifier = Modifier.actionCursor(models != null),
                    ) { Icon(Icons.Rounded.Tune, label) }
                }
            }
            Column {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Speed.entries.forEach { speed ->
                        val label = when (speed) {
                            Speed.Standard -> "Standard"
                            Speed.Fast -> "Fast ⚡"
                            Speed.Ultrafast -> "Ultrafast ⚡⚡"
                        }
                        FilterChip(filter.speed == speed, { filter = filter.copy(speed = speed) }, { Text(label) })
                    }
                }
                TypeChips(filter.type) { filter = filter.copy(type = it) }
            }
            val selected = listOfNotNull(
                stringResource(filter.line.label),
                filter.group?.let { stringResource(it.label) },
                filter.provider,
                if (filter.trial == Trial.Public) stringResource(R.string.public_price)
                else stringResource(R.string.trial_price, filter.trial.factor.multiplierLabel()),
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { sheet = true }, enabled = models != null, modifier = Modifier.weight(1f, false)) {
                    Text(selected.joinToString(" · "))
                }
                Text(
                    stringResource(R.string.per_million), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (sheet && models != null) {
                PricingSheet(models, filter, onDismiss = { sheet = false }) {
                    filter = it
                    sheet = false
                }
            }
        },
        rows = { models -> remember(models, filter) { models.filterModels(filter).models } },
        rowKey = { it.name },
        empty = {
            Column {
                Text(stringResource(R.string.no_price_match))
                TextButton(onClick = { filter = ModelFilter() }) { Text(stringResource(R.string.reset_filters)) }
            }
        },
    ) { model -> PriceCard(model, filter, fontScale, copy) }
}

private val ModelGroup.label get() = when (this) {
    ModelGroup.OpenAI -> R.string.group_openai
    ModelGroup.Max -> R.string.group_max
    ModelGroup.Grok -> R.string.group_grok
    ModelGroup.Selected -> R.string.group_selected
    ModelGroup.Visual -> R.string.group_visual
    ModelGroup.Other -> R.string.group_other
}

@Composable
private fun TypeChips(current: ModelType?, choose: (ModelType?) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (type in listOf(null, ModelType.Text, ModelType.Image, ModelType.Video)) {
            val label = when (type) {
                null -> R.string.all
                ModelType.Text -> R.string.type_text
                ModelType.Image -> R.string.type_image
                ModelType.Video -> R.string.type_video
                ModelType.Other -> R.string.group_other
            }
            FilterChip(current == type, { choose(type) }, { Text(stringResource(label)) })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PricingSheet(
    models: List<PricedModel>,
    current: ModelFilter,
    onDismiss: () -> Unit,
    apply: (ModelFilter) -> Unit,
) {
    var draft by rememberSerializable(stateSerializer = ModelFilter.serializer()) { mutableStateOf(current) }
    val results = remember(models, draft) { models.filterModels(draft) }
    ModalBottomSheet(
        contentWindowInsets = { WindowInsets.safeDrawing },
        modifier = Modifier.dismissOnEscape(onDismiss),
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Text(stringResource(R.string.filter_models), style = MaterialTheme.typography.headlineSmall)
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SheetLabel(R.string.model_type)
                TypeChips(draft.type) { draft = draft.copy(type = it) }
                SheetLabel(R.string.model_endpoint)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(RelayLine.Overseas, RelayLine.Domestic, RelayLine.Cdn).forEach { line ->
                        FilterChip(draft.line == line, { draft = draft.copy(line = line) }, { Text(stringResource(line.label)) })
                    }
                }
                SheetLabel(R.string.public_group)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(draft.group == null, { draft = draft.copy(group = null) }, { Text(stringResource(R.string.all)) })
                    remember(models) { ModelGroup.entries.filter { group -> models.any { it.group == group } } }.forEach { group ->
                        FilterChip(
                            draft.group == group, { draft = draft.copy(group = group) },
                            { Text(stringResource(group.label)) },
                        )
                    }
                }
                SheetLabel(R.string.trial_factor)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Trial.entries.forEach { trial ->
                        FilterChip(
                            draft.trial == trial, { draft = draft.copy(trial = trial) },
                            { Text(trial.factor.multiplierLabel()) },
                        )
                    }
                }
                Text(
                    stringResource(R.string.trial_note), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SheetLabel(R.string.pricing_provider)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val suppliers = remember(models, results.providers) {
                        listOf(null) + models.map { it.provider }.distinct().sortedByDescending { results.providers[it] ?: 0 }
                    }
                    for (name in suppliers) {
                        val count = if (name == null) results.providers.values.sum() else results.providers[name] ?: 0
                        FilterChip(
                            selected = draft.provider == name,
                            onClick = { draft = draft.copy(provider = name) },
                            label = { Text(name ?: stringResource(R.string.all)) },
                            trailingIcon = {
                                Badge(containerColor = MaterialTheme.colorScheme.secondaryContainer) { Text(count.toString()) }
                            },
                        )
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { draft = ModelFilter() }) { Text(stringResource(R.string.reset_filters)) }
                Button(onClick = { apply(draft) }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.show_models, results.models.size))
                }
            }
        }
    }
}

@Composable
private fun SheetLabel(label: Int) {
    Text(stringResource(label), style = MaterialTheme.typography.titleSmall)
}
