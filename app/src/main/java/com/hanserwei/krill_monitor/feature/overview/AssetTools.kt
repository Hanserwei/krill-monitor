package com.hanserwei.krill_monitor.feature.overview

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Redeem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.designsystem.KrillListItem
import com.hanserwei.krill_monitor.core.designsystem.KrillSection
import com.hanserwei.krill_monitor.core.model.formatUsd
import com.hanserwei.krill_monitor.core.ui.ReadIssue
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.delay

internal sealed interface AssetSheet {
    data object Redeem : AssetSheet
    class Reset(val card: ResetCard) : AssetSheet
    class Gift(val subscription: Long) : AssetSheet
}

@Composable
internal fun AssetTools(state: OverviewState, open: (AssetSheet) -> Unit) {
    val cards = state.cards.data
    val now by produceState(Instant.now(), cards) {
        while (true) {
            value = Instant.now()
            val next = cards?.asSequence()?.mapNotNull { it.expires }?.filter { it > value }?.minOrNull() ?: break
            delay(Duration.between(value, next).toMillis().coerceAtLeast(1L))
        }
    }
    val (active, history) = remember(cards, now) { cards.orEmpty().partition { it.available(now) } }
    val count = remember(cards, now) { cards?.count { it.canUse(now) } }
    var expanded by rememberSaveable { mutableStateOf(false) }
    KrillSection(stringResource(R.string.asset_tools)) {
        KrillListItem(
            title = stringResource(R.string.redeem),
            supporting = stringResource(R.string.redeem_hint),
            icon = Icons.Rounded.Redeem,
            onClick = { open(AssetSheet.Redeem) },
        )
        Surface(
            Modifier.fillMaxWidth().padding(top = 10.dp), shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.reset_count, count?.toString() ?: "—"), style = MaterialTheme.typography.titleMedium)
                ReadIssue(stringResource(R.string.reset_cards), state.cards.error, state.cards.data != null)
                active.forEach { card ->
                    HorizontalDivider()
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(card.plan ?: "—", style = MaterialTheme.typography.titleSmall)
                            Detail(stringResource(R.string.reset_cap, formatUsd(card.cap)))
                            Detail(stringResource(R.string.ends, card.expires.timestamp()))
                            if (card.targets.isEmpty()) Detail(stringResource(R.string.no_target))
                        }
                        FilledTonalButton(onClick = { open(AssetSheet.Reset(card)) }, enabled = card.canUse(now)) {
                            Text(stringResource(R.string.use_card))
                        }
                    }
                }
                if (history.isNotEmpty()) {
                    TextButton(onClick = { expanded = !expanded }) {
                        Text(stringResource(R.string.reset_history, history.size))
                        Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
                    }
                    AnimatedVisibility(expanded) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            history.forEach {
                                HorizontalDivider()
                                val label = when (it.status) {
                                    CardStatus.Used -> stringResource(R.string.used_reset, formatUsd(it.granted))
                                    CardStatus.Revoked -> stringResource(R.string.revoked)
                                    CardStatus.Expired, CardStatus.Unused -> stringResource(R.string.expired)
                                    CardStatus.Unknown -> "—"
                                }
                                Text("${it.plan ?: "—"}  ·  $label", style = MaterialTheme.typography.titleSmall)
                                if (it.status == CardStatus.Used) Detail(it.usedAt.timestamp())
                                else Detail(stringResource(R.string.ends, it.expires.timestamp()))
                            }
                        }
                    }
                }
            }
        }
    }
}
