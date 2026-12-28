package com.hanserwei.krill_monitor.feature.auth

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult

/** Screen-local only. Nothing in the form belongs in a Bundle, route or SavedStateHandle. */
internal class LoginForm(private val auth: AuthRepository) : ViewModel() {
    override fun onCleared() {
        input.clearText()
        email = ""
        challenge = null
    }

    var email by mutableStateOf("")
        private set
    var method by mutableStateOf(LoginMethod.Email)
        private set
    val input = TextFieldState()
    var rememberLogin by mutableStateOf(false)
    var submitting by mutableStateOf(false)
        private set
    var sending by mutableStateOf(false)
        private set
    var sent by mutableStateOf(false)
        private set
    var error by mutableStateOf<KrillError?>(null)
        private set
    private var challenge by mutableStateOf<LoginStep.Totp?>(null)
    val totp get() = challenge != null
    val busy get() = submitting || sending

    val canSubmit: Boolean
        get() = !busy && when {
            totp -> validTotp(input.text.toString())
            !validEmail(email) -> false
            method == LoginMethod.Email -> validCode(input.text.toString())
            else -> input.text.isNotEmpty()
        }

    fun switchTo(target: LoginMethod) {
        if (busy) return
        input.clearText()
        challenge = null
        error = null
        sent = false
        method = target
    }

    fun updateEmail(value: String) {
        if (busy) return
        if (method == LoginMethod.Email && value.trim().lowercase() != email.trim().lowercase()) input.clearText()
        email = value
        sent = false
        error = null
    }

    suspend fun send() {
        if (busy) return
        sending = true
        error = null
        sent = false
        try {
            when (val result = auth.sendCode(email)) {
                is KrillResult.Failure -> error = result.error
                is KrillResult.Success -> sent = true
            }
        } finally {
            sending = false
        }
    }

    suspend fun submit() {
        if (!canSubmit) return
        submitting = true
        sent = false
        error = null
        val step = challenge
        try {
            // Clear the editor (and undo history) before waiting for the server or /me.
            val value = input.text.toString()
            input.clearText()
            val result = if (step == null) auth.login(method, email, value, rememberLogin)
            else auth.verifyTotp(step, value, rememberLogin)
            when (result) {
                is KrillResult.Failure -> error = result.error
                is KrillResult.Success -> challenge = result.value as? LoginStep.Totp
            }
        } finally {
            input.clearText()
            submitting = false
        }
    }
}
