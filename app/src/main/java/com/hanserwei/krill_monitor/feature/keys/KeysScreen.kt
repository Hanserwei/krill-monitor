package com.hanserwei.krill_monitor.feature.keys

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.designsystem.KrillButton
import com.hanserwei.krill_monitor.core.designsystem.KrillSection
import com.hanserwei.krill_monitor.core.model.KrillError
import com.hanserwei.krill_monitor.core.model.KrillResult
import com.hanserwei.krill_monitor.core.security.LocalKeyVault
import com.hanserwei.krill_monitor.core.ui.ClipboardNotice
import com.hanserwei.krill_monitor.core.ui.EmptyState
import com.hanserwei.krill_monitor.core.ui.PageColumn
import kotlinx.coroutines.launch

@Composable
internal fun KeysScreen(onLogin: (() -> Unit)?, vault: LocalKeyVault, snackbar: SnackbarHostState) {
    if (onLogin != null) {
        PageColumn {
            EmptyState(Icons.Rounded.Key, stringResource(R.string.keys_title), stringResource(R.string.keys_locked)) {
                KrillButton(stringResource(R.string.login_title), Icons.AutoMirrored.Rounded.Login, onLogin)
            }
        }
        return
    }
    DisposableEffect(vault) { onDispose { vault.lock() } }
    val scope = rememberCoroutineScope()
    val visible by vault.revealed.collectAsStateWithLifecycle()
    var ids by remember { mutableStateOf<List<Long>?>(null) }
    val failure = stringResource(R.string.vault_failed)
    val copied = stringResource(R.string.copied)
    LaunchedEffect(vault) {
        when (val result = vault.savedIds()) {
            is KrillResult.Success -> ids = result.value
            is KrillResult.Failure -> snackbar.showSnackbar(failure)
        }
    }
    PageColumn {
        if (ids?.isEmpty() == true) {
            EmptyState(Icons.Rounded.Key, stringResource(R.string.keys_title), stringResource(R.string.keys_empty))
        }
        ids.orEmpty().forEach { id ->
            KrillSection(stringResource(R.string.local_key, id)) {
                val displayed = visible?.takeIf { it.keyId == id }
                if (displayed != null) KeyText(displayed.chars)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FilledTonalButton(onClick = {
                        if (displayed != null) vault.lock()
                        else scope.launch {
                            if (vault.view(id) == KrillResult.Failure(KrillError.VaultUnavailable)) {
                                snackbar.showSnackbar(failure)
                            }
                        }
                    }) {
                        Text(stringResource(if (displayed == null) R.string.vault_view else R.string.vault_hide))
                    }
                    FilledTonalButton(onClick = {
                        scope.launch {
                            when (val result = vault.copy(id)) {
                                is KrillResult.Success -> snackbar.showSnackbar(ClipboardNotice(copied))
                                is KrillResult.Failure -> if (result.error != KrillError.AuthenticationCancelled) {
                                    snackbar.showSnackbar(failure)
                                }
                            }
                        }
                    }) { Text(stringResource(R.string.vault_copy)) }
                }
            }
        }
    }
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
