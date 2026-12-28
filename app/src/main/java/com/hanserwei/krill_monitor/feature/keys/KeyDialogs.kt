package com.hanserwei.krill_monitor.feature.keys

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.security.VisibleKey
import com.hanserwei.krill_monitor.core.ui.PrivateContent
import com.hanserwei.krill_monitor.core.ui.dismissOnEscape

internal sealed interface KeyDialog {
    data class Name(val item: ApiKey? = null) : KeyDialog {
        var name by mutableStateOf(item?.name.orEmpty())
    }
    data class Confirm(val item: ApiKey, val action: KeyAction) : KeyDialog
    data class Edit(val item: ApiKey, val issued: IssuedKey? = null) : KeyDialog {
        var draft by mutableStateOf<KeyDraft?>(null)
        val conflict = mutableStateOf<String?>(null)
        val confirmDisable = mutableStateOf(false)
    }
}

@Composable
internal fun NameDialog(dialog: KeyDialog.Name, dismiss: () -> Unit, submit: (String) -> Unit) {
    val item = dialog.item
    val name = dialog.name
    val title = stringResource(if (item == null) R.string.key_create else R.string.key_rename)
    AlertDialog(
        modifier = Modifier.dismissOnEscape(dismiss),
        onDismissRequest = dismiss, title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (item == null) Text(stringResource(R.string.key_create_help))
                PrivateContent {
                    OutlinedTextField(
                        value = name, onValueChange = { dialog.name = it }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.key_name)) },
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = item == null || item.name.orEmpty() != name.trim(),
                onClick = { submit(name) },
            ) { Text(title) }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
internal fun DangerDialog(label: Int, message: String, dismiss: () -> Unit, submit: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        modifier = Modifier.dismissOnEscape(dismiss),
        onDismissRequest = dismiss,
        icon = { Icon(Icons.Rounded.Warning, null, tint = colors.error) },
        title = { Text(stringResource(label), color = colors.error) },
        text = { Text(message) },
        confirmButton = {
            Button(
                onClick = submit,
                colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError),
            ) { Text(stringResource(label)) }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
internal fun RevealDialog(key: VisibleKey, dismiss: () -> Unit, copy: () -> Unit) {
    AlertDialog(
        modifier = Modifier.dismissOnEscape(dismiss),
        onDismissRequest = dismiss,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text(stringResource(R.string.local_key, key.keyId)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { KeyText(key.chars) } },
        confirmButton = { Button(onClick = dismiss) { Text(stringResource(R.string.vault_hide)) } },
        dismissButton = { TextButton(onClick = copy) { Text(stringResource(R.string.vault_copy)) } },
    )
}

// Avoid retaining the plaintext in Compose text layout caches, accessibility nodes or saved state.
@Composable
private fun KeyText(chars: CharArray) {
    val density = LocalDensity.current
    val fontSize = MaterialTheme.typography.bodyLarge.fontSize
    val color = MaterialTheme.colorScheme.onSurface.toArgb()
    val paint = remember(density, fontSize, color) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE
            textSize = with(density) { fontSize.toPx() }
            this.color = color
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = (constraints.maxWidth / paint.measureText("M")).toInt().coerceAtLeast(1)
        val lines = (chars.size + columns - 1) / columns
        val spacing = paint.fontSpacing
        Canvas(Modifier.fillMaxWidth().height(with(density) { (lines * spacing).toDp() })) {
            for (line in 0 until lines) {
                val offset = line * columns
                drawContext.canvas.nativeCanvas.drawText(
                    chars, offset, minOf(columns, chars.size - offset), 0f, line * spacing - paint.ascent(), paint,
                )
            }
        }
    }
}
