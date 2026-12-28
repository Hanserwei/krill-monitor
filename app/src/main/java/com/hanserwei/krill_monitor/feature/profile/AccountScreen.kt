package com.hanserwei.krill_monitor.feature.profile

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.computedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.core.ui.AdaptiveTabs
import com.hanserwei.krill_monitor.core.ui.PageColumn
import com.hanserwei.krill_monitor.core.ui.WebPage
import com.hanserwei.krill_monitor.feature.auth.validEmail
import com.hanserwei.krill_monitor.feature.auth.validTotp

private class AccountDraft : ViewModel() {
    val address = mutableStateOf("")
    val emailCode = TextFieldState()
    val emailProof = mutableStateOf(false)
    val proof = TextFieldState()
    val password = TextFieldState()
    val confirm = TextFieldState()
    val setup = mutableStateOf<TotpSetup?>(null)
    val totpCode = TextFieldState()

    override fun onCleared() {
        address.value = ""
        setup.value = null
        emailCode.clearText()
        proof.clearText()
        password.clearText()
        confirm.clearText()
        totpCode.clearText()
    }
}

private class AlertDraft(initial: BalanceAlert) : ViewModel() {
    val method = mutableStateOf(initial.method)
    val amount = mutableStateOf(initial.amount)
    val address = mutableStateOf(initial.destination)
    val target = TextFieldState(initial.destination)

    override fun onCleared() {
        target.clearText()
        address.value = ""
    }
}

@Composable
internal fun AccountScreen(repo: ProfileRepository, subTab: MutableIntState, open: (WebPage) -> Unit) {
    var tab by subTab
    val labels = listOf(stringResource(R.string.personal_details), stringResource(R.string.security_tab), stringResource(R.string.profile_alerts))
    val links = listOf(WebPage.Account, WebPage.Security, WebPage.Alerts)
    val action = key(tab) { rememberSubmission() }
    Column {
        AdaptiveTabs(labels, tab) { if (!action.busy) tab = it }
        key(tab) {
            PageColumn {
                if (tab == 2) {
                    Load(repo, repo::balanceAlert) { settings, reload -> AlertForm(repo, settings, action, reload) }
                } else {
                    Load(repo, repo::info) { info, reload ->
                        val settings by produceState<KrillResult<Verification>?>(null, repo) {
                            value = repo.verification()
                        }
                        val policy = (settings as? KrillResult.Success)?.value
                        if (settings == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (settings is KrillResult.Failure) Note(stringResource(R.string.verification_unavailable))
                        if (tab == 0) {
                            EmailForm(repo, info, policy, action, open, reload)
                        } else {
                            PasswordForm(repo, info, policy, action, open)
                            TotpForm(repo, info.totp, action, reload)
                        }
                    }
                }
                Feedback(action)
                WebButton(open, links[tab], stringResource(R.string.manage_online, labels[tab]))
            }
        }
    }
}

@Composable
private fun Secret(label: String, state: TextFieldState, busy: Boolean, code: Boolean = false) {
    OutlinedSecureTextField(
        state = state, enabled = !busy, modifier = Modifier.fillMaxWidth(),
        textObfuscationMode = TextObfuscationMode.Hidden,
        shape = MaterialTheme.shapes.medium, label = { Text(label) },
        keyboardOptions = KeyboardOptions(
            keyboardType = if (code) KeyboardType.NumberPassword else KeyboardType.Password,
            autoCorrectEnabled = false,
        ),
    )
}

@Composable
private fun CodeRequest(
    repo: ProfileRepository, address: String?, settings: Verification, action: Submission, open: (WebPage) -> Unit,
) {
    if (settings.browser) {
        Note(stringResource(R.string.verify_online))
        WebButton(open, if (address == null) WebPage.Security else WebPage.Account, stringResource(R.string.code_online))
    } else {
        val sent = stringResource(R.string.check_inbox)
        TextButton(
            enabled = !action.busy && (address == null || validEmail(address)),
            onClick = { action.run({ repo.sendCode(address) }) { action.show(sent) } },
        ) { Text(stringResource(R.string.send_code)) }
    }
}

@Composable
private fun EmailForm(
    repo: ProfileRepository, info: AccountInfo, settings: Verification?, action: Submission,
    open: (WebPage) -> Unit, reload: () -> Unit,
) {
    Panel(stringResource(R.string.current_address)) {
        Text(info.email ?: "—")
        if (info.relay) Note(stringResource(R.string.relay_note))
        HorizontalDivider()
        Text(if (info.linuxEmail == null) stringResource(R.string.linux_unbound) else stringResource(R.string.linux_bound))
        info.linuxEmail?.let { Note(it) }
    }
    if (settings == null) return
    Panel(stringResource(R.string.replace_email)) {
        val draft = viewModel { AccountDraft() }
        var address by draft.address
        val code = draft.emailCode
        Field(stringResource(R.string.new_email), address, KeyboardType.Email, !action.busy) {
            if (address != it) code.clearText()
            address = it
        }
        if (settings.required) {
            CodeRequest(repo, address, settings, action, open)
            Secret(stringResource(R.string.email_code), code, action.busy, code = true)
        }
        val validCode by remember(code) { computedStateOf { validTotp(code.text.toString()) } }
        val done = stringResource(R.string.email_updated)
        Button(
            onClick = {
                val proof = code.text.toString()
                code.clearText()
                action.run({ repo.changeEmail(info, address, proof) }) { address = ""; action.show(done); reload() }
            },
            enabled = !action.busy && validEmail(address) && !address.trim().equals(info.email, true) &&
                (!settings.required || validCode),
        ) { Text(stringResource(R.string.confirm_email)) }
    }
}

@Composable
private fun PasswordForm(
    repo: ProfileRepository, info: AccountInfo, settings: Verification?, action: Submission, open: (WebPage) -> Unit,
) {
    Panel(stringResource(R.string.change_password)) {
        if (info.relay) {
            Note(stringResource(R.string.relay_note))
            return@Panel
        }
        val draft = viewModel { AccountDraft() }
        var email by draft.emailProof
        val proof = draft.proof
        val password = draft.password
        val confirm = draft.confirm
        if (settings?.required == true && info.email != null) {
            Choice(stringResource(R.string.proof_method), email, listOf(false, true), { if (it) stringResource(R.string.email_code) else stringResource(R.string.old_password) }) {
                if (!action.busy) { email = it; proof.clearText() }
            }
            if (email) CodeRequest(repo, null, settings, action, open)
        }
        Secret(if (email) stringResource(R.string.email_code) else stringResource(R.string.old_password), proof, action.busy, email)
        Secret(stringResource(R.string.new_password), password, action.busy)
        Secret(stringResource(R.string.confirm_password), confirm, action.busy)
        val mismatch by remember(password, confirm) {
            computedStateOf { confirm.text.isNotEmpty() && !password.text.contentEquals(confirm.text) }
        }
        val canSubmit by remember(password, proof, confirm, email) {
            computedStateOf {
                password.text.length >= 6 && password.text.contentEquals(confirm.text) &&
                    proof.text.isNotBlank() && (!email || validTotp(proof.text.toString()))
            }
        }
        if (mismatch) Note(stringResource(R.string.password_mismatch))
        val done = stringResource(R.string.password_changed)
        Button(
            enabled = !action.busy && canSubmit,
            onClick = {
                val old = proof.text.toString()
                val fresh = password.text.toString()
                proof.clearText()
                password.clearText()
                confirm.clearText()
                action.run({ repo.changePassword(info, email, old, fresh) }) { action.show(done) }
            },
        ) { Text(stringResource(R.string.change_password)) }
    }
}

@Composable
private fun TotpForm(repo: ProfileRepository, enabled: Boolean?, action: Submission, reload: () -> Unit) {
    Panel(stringResource(R.string.totp_header)) {
        val draft = viewModel { AccountDraft() }
        var setup by draft.setup
        val pending = setup
        when {
            enabled == null -> Note(stringResource(R.string.totp_unavailable))
            enabled -> Text(stringResource(R.string.totp_active))
            pending == null -> {
                Note(stringResource(R.string.totp_inactive))
                Button({ action.run(repo::startTotp) { setup = it } }, enabled = !action.busy) {
                    Text(stringResource(R.string.start_totp))
                }
            }
            else -> {
                val code = draft.totpCode
                Note(stringResource(R.string.totp_manual))
                Text(pending.secret, fontFamily = FontFamily.Monospace)
                Secret(stringResource(R.string.totp_code), code, action.busy, code = true)
                val canSubmit by remember(code) { computedStateOf { validTotp(code.text.toString()) } }
                val done = stringResource(R.string.totp_active)
                FlowRow {
                    Button(
                        enabled = !action.busy && canSubmit,
                        onClick = {
                            val value = code.text.toString()
                            code.clearText()
                            action.run({ repo.enableTotp(value) }) { setup = null; action.show(done); reload() }
                        },
                    ) { Text(stringResource(R.string.enable_totp)) }
                    TextButton({ code.clearText(); setup = null }, enabled = !action.busy) { Text(stringResource(R.string.cancel)) }
                }
            }
        }
    }
}

@Composable
private fun AlertForm(repo: ProfileRepository, initial: BalanceAlert, action: Submission, reload: () -> Unit) {
    val draft = viewModel { AlertDraft(initial) }
    var method by draft.method
    var amount by draft.amount
    var address by draft.address
    val target = draft.target
    Panel(stringResource(R.string.profile_alerts)) {
        Note(stringResource(R.string.alert_hint))
        if (initial.paused) Note(stringResource(R.string.alert_paused))
        else if ((initial.failures ?: 0) > 0) Note(stringResource(R.string.alert_failures, initial.failures!!))
        Choice(stringResource(R.string.alert_method), method, AlertMethod.entries, {
            when (it) {
                AlertMethod.Off -> stringResource(R.string.off)
                AlertMethod.Email -> stringResource(R.string.alert_email)
                else -> "${it.name} Webhook"
            }
        }) {
            if (!action.busy && it != method) {
                method = it
                address = ""
                target.clearText()
            }
        }
        if (method != AlertMethod.Off) {
            Field(stringResource(R.string.alert_threshold), amount, KeyboardType.Decimal, !action.busy) { amount = it }
            if (amount.isNotEmpty() && amount.money() == null) Note(stringResource(R.string.positive_amount))
            if (method == AlertMethod.Email) {
                Field(stringResource(R.string.alert_recipient), address, KeyboardType.Email, !action.busy) { address = it }
                Note(stringResource(R.string.alert_default))
            } else {
                Secret(stringResource(R.string.alert_url), target, action.busy)
                Note(stringResource(R.string.webhook_https))
            }
        }
        fun value() = BalanceAlert(method, amount, if (method == AlertMethod.Email) address else target.text.toString())
        val canSubmit by remember(target) { computedStateOf { value().valid() } }
        val done = stringResource(R.string.alert_saved)
        Button(
            onClick = { action.run({ repo.saveAlert(value()) }) { action.show(done); reload() } },
            enabled = !action.busy && canSubmit,
        ) { Text(stringResource(R.string.profile_save)) }
    }
}
