package com.hanserwei.krill_monitor.feature.overview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.core.model.Section
import com.hanserwei.krill_monitor.core.model.formatUsd
import com.hanserwei.krill_monitor.core.ui.ReadIssue

@Composable
internal fun GiftForm(
    draft: AssetDraft,
    subscription: Long,
    section: Section<Gifts>,
    repository: OverviewRepository,
    busy: Boolean,
    submit: Submit,
    website: () -> Unit,
) {
    val resources = LocalResources.current
    val data = section.data
    val vouchers = remember(data, subscription) { data?.forSubscription(subscription) }
    val available = vouchers?.filter { it.available }
    val sent = vouchers.orEmpty().filter { it.status == "pending" || it.status == "claimed" }
    val active = data?.enabled == true
    var editing by draft.editing
    var revoking by draft.revoking
    var allowed by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(active, vouchers) {
        if (active && vouchers.orEmpty().any { it.available || it.pending }) {
            allowed = repository.canAssign() == KrillResult.Success(true)
        }
    }

    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.gift_remaining, subscription, available?.size?.toString() ?: "—"),
                style = MaterialTheme.typography.titleMedium)
            data?.plan?.let {
                val period = when (it.type) {
                    "usd_daily" -> stringResource(R.string.per_day)
                    "usd_weekly" -> stringResource(R.string.per_week)
                    else -> ""
                }
                Text(stringResource(R.string.gift_plan, it.name ?: "—", formatUsd(it.amount) + period, it.days?.toString() ?: "—"))
            }
        }
    }
    Detail(stringResource(R.string.gift_rules))
    ReadIssue(stringResource(R.string.gift), section.error, data != null)
    when {
        data == null || data.enabled == null -> TextButton(onClick = website) { Text(stringResource(R.string.visit_dashboard)) }
        !active -> Text(stringResource(R.string.gift_disabled))
        available.isNullOrEmpty() && sent.none { it.pending } -> Text(stringResource(R.string.gift_empty))
        allowed == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
        allowed == false -> {
            Text(stringResource(R.string.gift_verification))
            Button(onClick = website, enabled = !busy) { Text(stringResource(R.string.visit_dashboard)) }
        }
        else -> available?.firstOrNull()?.let { item ->
            if (editing == null) RecipientForm(draft, item, repository, busy, submit)
        }
    }
    if (sent.isNotEmpty()) Text(stringResource(R.string.gift_sent), style = MaterialTheme.typography.titleMedium)
    sent.forEach { item ->
        HorizontalDivider()
        Text(item.recipient ?: "—", style = MaterialTheme.typography.titleSmall)
        if (item.status == "claimed") {
            Detail(stringResource(R.string.gift_claimed, item.claimedAt.timestamp()))
        } else {
            Detail(stringResource(R.string.gift_pending))
            if (editing == item && allowed == true) {
                RecipientForm(draft, item, repository, busy, submit)
                TextButton(onClick = { draft.recipients.remove(item.id); editing = null }, enabled = !busy) { Text(stringResource(R.string.cancel)) }
            } else if (item.pending) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (active) TextButton(
                        onClick = { if (allowed == true) editing = item else website() },
                        enabled = !busy && allowed != null,
                    ) {
                        Text(stringResource(if (allowed == true) R.string.gift_edit else R.string.gift_edit_web))
                    }
                    TextButton(onClick = { revoking = item }, enabled = !busy) { Text(stringResource(R.string.revoke)) }
                }
            }
        }
    }
    revoking?.let { item ->
        ConfirmAction(stringResource(R.string.revoke), stringResource(R.string.revoke_warning, item.recipient ?: "—"),
            cancel = { revoking = null }) {
            revoking = null
            submit { resources.feedback(repository.revoke(item)) { resources.getString(R.string.gift_revoked) } }
        }
    }
}

@Composable
private fun RecipientForm(draft: AssetDraft, item: Voucher, repository: OverviewRepository, busy: Boolean, submit: Submit) {
    val resources = LocalResources.current
    var email by remember(draft, item.id) { draft.recipients.getOrPut(item.id) { mutableStateOf("") } }
    val valid = validRecipient(email)
    OutlinedTextField(
        value = email, onValueChange = { email = it }, singleLine = true, enabled = !busy,
        modifier = Modifier.fillMaxWidth(), isError = email.isNotEmpty() && !valid,
        label = { Text(stringResource(R.string.recipient)) },
        supportingText = { Text(stringResource(R.string.email_requirements)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false),
    )
    Button(
        enabled = valid && !busy, modifier = Modifier.fillMaxWidth(),
        onClick = {
            val value = email
            submit {
                resources.feedback(repository.assign(item, value)) { updated ->
                    resources.getString(when (updated.emailSent) {
                        true -> R.string.gift_delivered
                        false -> R.string.gift_not_sent
                        null -> R.string.gift_unknown
                    })
                }
            }
        },
    ) { Text(stringResource(if (item.pending) R.string.gift_update else R.string.gift_send)) }
}
