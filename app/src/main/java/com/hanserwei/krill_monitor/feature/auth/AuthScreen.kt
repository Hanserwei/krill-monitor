package com.hanserwei.krill_monitor.feature.auth

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.designsystem.KrillListItem
import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.ui.PageColumn
import kotlin.math.ceil
import kotlin.time.Duration
import kotlin.time.DurationUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun AuthScreen(repository: AuthRepository, onWebsite: () -> Unit, onContinue: () -> Unit) {
    val form = remember(repository) { LoginForm(repository) }
    val scope = rememberCoroutineScope()
    val submit: () -> Unit = { scope.launch { form.submit() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { form.input.clearText() }
    DisposableEffect(form) { onDispose { form.input.clearText() } }
    val fade = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    PageColumn {
        Column(
            modifier = Modifier.fillMaxWidth().animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                if (form.totp) {
                    Icon(Icons.Outlined.Security, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
                } else {
                    Image(painterResource(R.drawable.krill_logo), null, Modifier.size(44.dp))
                }
                Column {
                    Text(
                        stringResource(if (form.totp) R.string.totp_title else R.string.login_title),
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    Text(
                        stringResource(if (form.totp) R.string.totp_details else R.string.login_note),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            AnimatedVisibility(visible = !form.totp) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        LoginMethod.entries.forEachIndexed { index, method ->
                            SegmentedButton(
                                selected = form.method == method,
                                onClick = { if (form.method != method) form.switchTo(method) },
                                shape = SegmentedButtonDefaults.itemShape(index, LoginMethod.entries.size),
                                enabled = !form.busy,
                            ) {
                                Text(stringResource(if (method == LoginMethod.Email) R.string.email_login else R.string.password_login))
                            }
                        }
                    }
                    OutlinedTextField(
                        value = form.email,
                        onValueChange = form::updateEmail,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.email_address)) },
                        leadingIcon = { Icon(Icons.Outlined.Email, null) },
                        singleLine = true,
                        enabled = !form.busy,
                        shape = MaterialTheme.shapes.medium,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Email, imeAction = ImeAction.Next, autoCorrectEnabled = false,
                        ),
                    )
                }
            }
            AnimatedContent(
                targetState = if (form.totp) null else form.method,
                transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) },
                label = "login method",
            ) { method ->
                SecretField(form, method, submit) {
                    SendButton(repository, form) { scope.launch { form.send() } }
                }
            }
            if (!form.totp) {
                Row(
                    modifier = Modifier.fillMaxWidth().toggleable(
                        value = form.rememberLogin,
                        enabled = !form.busy,
                        role = Role.Checkbox,
                        onValueChange = { form.rememberLogin = it },
                    ).heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Checkbox(form.rememberLogin, onCheckedChange = null, enabled = !form.busy)
                    Column {
                        Text(stringResource(R.string.remember_login), style = MaterialTheme.typography.titleSmall)
                        Text(
                            stringResource(R.string.remember_details),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Feedback(form, repository, onWebsite)
            Button(
                onClick = submit,
                modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                shapes = ButtonDefaults.shapes(),
                enabled = form.canSubmit,
            ) {
                if (form.submitting) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else Icon(Icons.AutoMirrored.Rounded.Login, null, Modifier.size(20.dp))
                Text(
                    stringResource(if (form.totp) R.string.verify_login else R.string.login),
                    Modifier.padding(start = 10.dp),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            if (form.totp) {
                TextButton(
                    onClick = { form.switchTo(form.method) },
                    enabled = !form.busy,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) { Text(stringResource(R.string.reset_challenge)) }
            }
        }
        if (!form.totp) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                KrillListItem(
                    title = stringResource(R.string.continue_guest),
                    icon = Icons.Outlined.Public,
                    supporting = stringResource(R.string.guest_services),
                    onClick = onContinue,
                    enabled = !form.busy,
                )
                KrillListItem(
                    title = stringResource(R.string.external_signin),
                    icon = Icons.Outlined.Lock,
                    supporting = stringResource(R.string.browser_only),
                    trailingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                    onClick = onWebsite,
                    enabled = !form.busy,
                )
            }
        }
    }
}

@Composable
private fun SecretField(
    form: LoginForm,
    method: LoginMethod?,
    submit: () -> Unit,
    send: @Composable () -> Unit,
) {
    val password = method == LoginMethod.Password
    val totp = method == null
    OutlinedSecureTextField(
        state = form.input,
        textObfuscationMode = TextObfuscationMode.Hidden,
        modifier = Modifier.fillMaxWidth(),
        enabled = !form.busy,
        shape = MaterialTheme.shapes.medium,
        label = {
            Text(stringResource(when (method) {
                LoginMethod.Password -> R.string.password
                LoginMethod.Email -> R.string.email_code
                null -> R.string.totp_code
            }))
        },
        leadingIcon = { Icon(if (password) Icons.Outlined.Lock else Icons.Outlined.MarkEmailRead, null) },
        trailingIcon = if (method == LoginMethod.Email) send else null,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (totp) KeyboardType.NumberPassword else KeyboardType.Password,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Done,
        ),
        onKeyboardAction = { if (form.canSubmit) submit() },
        inputTransformation = if (password) null else InputTransformation {
            val code = asCharSequence().toString().trim()
            if (code.length > 6 || code.any { it.isWhitespace() || it.isISOControl() || totp && it !in '0'..'9' }) {
                revertAllChanges()
            } else if (code.length != length) {
                replace(0, length, code)
            }
        },
    )
}

@Composable
private fun SendButton(repository: AuthRepository, form: LoginForm, send: () -> Unit) {
    var status by remember(form.email, form.sending, form.sent) { mutableStateOf(repository.sendStatus(form.email)) }
    LaunchedEffect(form.email, form.sending, form.sent) {
        while (status is SendStatus.Waiting) {
            delay(1_000)
            status = repository.sendStatus(form.email)
        }
    }
    FilledTonalButton(
        modifier = Modifier.padding(end = 8.dp),
        enabled = !form.busy && validEmail(form.email) && status == SendStatus.Ready,
        onClick = send,
        shapes = ButtonDefaults.shapes(),
    ) {
        when (val current = status) {
            SendStatus.Ready -> Text(stringResource(if (form.sending) R.string.sending else R.string.send_code))
            SendStatus.UnknownInterval -> Text(stringResource(R.string.requested))
            is SendStatus.Waiting -> Text(stringResource(R.string.resend, current.remaining.secondsRoundedUp()))
        }
    }
}

private fun Duration.secondsRoundedUp() = ceil(toDouble(DurationUnit.SECONDS)).toLong()

@Composable
private fun Feedback(form: LoginForm, repository: AuthRepository, onWebsite: () -> Unit) {
    val unknown = !form.totp && !form.busy && form.method == LoginMethod.Email &&
        repository.sendStatus(form.email) == SendStatus.UnknownInterval
    val error = form.error ?: if (unknown) KrillError.CodeAlreadyRequested else null
    if (error == null && !form.sent) return
    val website = error == KrillError.WebsiteRequired || error == KrillError.Http(403) ||
        error == KrillError.CodeAlreadyRequested
    val text = when (error) {
        null -> stringResource(R.string.check_inbox)
        KrillError.WebsiteRequired -> stringResource(R.string.turnstile)
        KrillError.CodeAlreadyRequested -> stringResource(R.string.unknown_resend)
        KrillError.Offline -> stringResource(R.string.login_offline)
        KrillError.SessionUnavailable -> stringResource(R.string.session_unavailable)
        KrillError.Unauthorized, KrillError.Http(400), KrillError.Http(422) -> stringResource(when {
            form.totp -> R.string.bad_totp
            form.method == LoginMethod.Email -> R.string.bad_code
            else -> R.string.bad_password
        })
        KrillError.Http(403) -> stringResource(R.string.website_required)
        is KrillError.RateLimited -> {
            val message = stringResource(if (error.accountLocked) R.string.account_locked else R.string.rate_limited)
            val retry = error.retryAfter
            message + when {
                retry != null -> stringResource(R.string.server_retry, retry.secondsRoundedUp())
                error.accountLocked -> stringResource(R.string.no_unlock_time)
                else -> stringResource(R.string.retry_later)
            }
        }
        else -> stringResource(R.string.login_failed)
    }
    Surface(
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.medium,
        color = if (error == null) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.errorContainer,
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium)
            if (website) TextButton(onClick = onWebsite) { Text(stringResource(R.string.web_login)) }
        }
    }
}
