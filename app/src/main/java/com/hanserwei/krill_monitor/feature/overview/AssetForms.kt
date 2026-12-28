package com.hanserwei.krill_monitor.feature.overview

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.core.model.formatUsd
import com.hanserwei.krill_monitor.core.ui.PrivateContent
import com.hanserwei.krill_monitor.core.ui.ReadIssue
import com.hanserwei.krill_monitor.core.ui.dismissOnEscape
import kotlinx.coroutines.launch

internal class AssetDraft(val sheet: AssetSheet) {
    val code = mutableStateOf("")
    val target = mutableStateOf((sheet as? AssetSheet.Reset)?.card?.targets?.singleOrNull()?.id)
    val confirming = mutableStateOf(false)
    val editing = mutableStateOf<Voucher?>(null)
    val revoking = mutableStateOf<Voucher?>(null)
    val recipients = mutableMapOf<Long?, androidx.compose.runtime.MutableState<String>>()
}

internal typealias Submit = (suspend () -> String) -> Unit

internal fun <T> Resources.feedback(result: KrillResult<T>, success: (T) -> String): String = when (result) {
    is KrillResult.Success -> success(result.value)
    is KrillResult.Failure -> getString(when (val error = result.error) {
        KrillError.WebsiteRequired -> R.string.gift_verification
        is KrillError.RateLimited -> R.string.write_limited
        KrillError.InvalidInput -> R.string.refresh_assets
        is KrillError.Http -> if (error.status in 400..499) R.string.write_rejected else R.string.write_unclear
        else -> R.string.write_unclear
    })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AssetForms(
    draft: AssetDraft,
    state: OverviewState,
    repository: OverviewRepository,
    notify: (String) -> Unit,
    dismiss: () -> Unit,
    website: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val submit: Submit = { run ->
        if (!busy) {
            busy = true
            scope.launch {
                try {
                    val message = run()
                    dismiss()
                    notify(message)
                } finally {
                    busy = false
                }
            }
        }
    }
    val sheet = draft.sheet
    val title = when (sheet) {
        AssetSheet.Redeem -> R.string.redeem
        is AssetSheet.Reset -> R.string.reset_title
        is AssetSheet.Gift -> R.string.give
    }
    ModalBottomSheet(
        contentWindowInsets = { WindowInsets.safeDrawing },
        modifier = Modifier.dismissOnEscape { if (!busy) dismiss() },
        onDismissRequest = { if (!busy) dismiss() },
        sheetGesturesEnabled = !busy,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
            confirmValueChange = { !busy || it != SheetValue.Hidden },
        ),
    ) {
        PrivateContent {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 22.dp, end = 22.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(stringResource(title), style = MaterialTheme.typography.headlineSmall)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                when (sheet) {
                    AssetSheet.Redeem -> RedeemForm(draft, repository, busy, submit)
                    is AssetSheet.Reset -> ResetForm(draft, sheet.card, repository, busy, submit)
                    is AssetSheet.Gift -> GiftForm(draft, sheet.subscription, state.gifts, repository, busy, submit, website)
                }
            }
        }
    }
}

@Composable
private fun RedeemForm(draft: AssetDraft, repository: OverviewRepository, busy: Boolean, submit: Submit) {
    val resources = LocalResources.current
    var code by draft.code
    OutlinedTextField(
        value = code, onValueChange = { code = it }, modifier = Modifier.fillMaxWidth(),
        singleLine = true, enabled = !busy, label = { Text(stringResource(R.string.redeem_hint)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false),
    )
    Button(
        enabled = code.isNotBlank() && !busy,
        onClick = {
            val value = code
            submit {
                resources.feedback(repository.redeem(value)) {
                    resources.getString(when (it) {
                        Redemption.Plan -> R.string.redeemed_plan
                        Redemption.Credit -> R.string.redeemed_credit
                        Redemption.Other -> R.string.redeemed
                    })
                }
            }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(R.string.redeem_action)) }
}

@Composable
private fun ResetForm(draft: AssetDraft, card: ResetCard, repository: OverviewRepository, busy: Boolean, submit: Submit) {
    val resources = LocalResources.current
    var target by draft.target
    var preview by remember { mutableStateOf<KrillResult<ResetPreview>?>(null) }
    var confirming by draft.confirming
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(target, attempt) {
        val id = target ?: return@LaunchedEffect
        preview = repository.preview(card, id)
    }
    Text(stringResource(R.string.reset_target), style = MaterialTheme.typography.titleMedium)
    card.targets.forEach { sub ->
        val selected = sub.id == target
        Surface(
            Modifier.fillMaxWidth().selectable(selected, enabled = !busy, role = Role.RadioButton) {
                if (!selected) {
                    preview = null
                    target = sub.id
                }
            }.heightIn(min = 48.dp),
            shape = MaterialTheme.shapes.medium,
            color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected, onClick = null, modifier = Modifier.padding(14.dp))
                Column(Modifier.padding(vertical = 12.dp)) {
                    Text("${sub.plan ?: card.plan ?: "—"}  #${sub.id}")
                    Text(stringResource(R.string.reset_used, formatUsd(sub.used), formatUsd(sub.limit)),
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
    val estimate = (preview as? KrillResult.Success)?.value?.takeIf { it.subscriptionId == target }
    if (preview == null && target != null) LinearProgressIndicator(Modifier.fillMaxWidth())
    (preview as? KrillResult.Failure)?.let {
        ReadIssue(stringResource(R.string.preview_title), it.error)
        TextButton(onClick = { preview = null; attempt++ }) { Text(stringResource(R.string.retry)) }
    }
    if (estimate != null) {
        Text(stringResource(R.string.reset_preview, formatUsd(estimate.used), formatUsd(estimate.grant), formatUsd(estimate.remaining)))
        if (!estimate.canConfirm) Detail(stringResource(R.string.no_grant))
    }
    Button(onClick = { confirming = true }, enabled = estimate?.canConfirm == true && !busy, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.use_card))
    }
    if (confirming && estimate != null) {
        ConfirmAction(stringResource(R.string.confirm_reset),
            stringResource(R.string.reset_warning, estimate.subscriptionId, formatUsd(estimate.grant)),
            cancel = { confirming = false }) {
            confirming = false
            submit {
                resources.feedback(repository.apply(estimate)) {
                    resources.getString(R.string.reset_success, formatUsd(it))
                }
            }
        }
    }
}

@Composable
internal fun ConfirmAction(label: String, message: String, cancel: () -> Unit, confirm: () -> Unit) {
    AlertDialog(
        modifier = Modifier.dismissOnEscape(cancel),
        onDismissRequest = cancel, title = { Text(label) }, text = { Text(message) },
        dismissButton = { TextButton(onClick = cancel) { Text(stringResource(R.string.cancel)) } },
        confirmButton = { Button(onClick = confirm) { Text(label) } },
    )
}
