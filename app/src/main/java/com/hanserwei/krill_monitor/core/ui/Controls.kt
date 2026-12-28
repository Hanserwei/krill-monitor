package com.hanserwei.krill_monitor.core.ui

import android.view.KeyEvent
import androidx.compose.foundation.focusable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon

internal fun Modifier.actionCursor(enabled: Boolean = true) =
    pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ActionHint(label: String, content: @Composable () -> Unit) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState(),
        content = content,
    )
}

@Composable
internal fun ActionIcon(
    icon: ImageVector, label: String, onClick: () -> Unit, enabled: Boolean = true,
) {
    ActionHint(label) {
        IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.actionCursor(enabled)) {
            Icon(icon, label)
        }
    }
}

// Sheets and dialogs own a separate window, so the activity's shortcut handler
// never receives their keys. Match the window's normal dismiss policy.
@Composable
internal fun Modifier.dismissOnEscape(dismiss: () -> Unit): Modifier {
    val root = remember { FocusRequester() }
    LaunchedEffect(root) {
        withFrameNanos { }
        root.requestFocus()
    }
    return onPreviewKeyEvent {
        val event = it.nativeKeyEvent
        if (event.keyCode == KeyEvent.KEYCODE_ESCAPE && event.action == KeyEvent.ACTION_DOWN &&
            event.hasNoModifiers() && event.repeatCount == 0
        ) {
            dismiss()
            true
        } else false
    }.focusRequester(root).focusable()
}
