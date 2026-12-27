package com.hanserwei.krill_monitor.core.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.PersistableBundle
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import com.hanserwei.krill_monitor.R
import kotlinx.coroutines.launch

enum class WebPage(val url: String) {
    SignIn("https://www.krill-code.com/login"),
    Dashboard("https://www.krill-code.com/app"),
    Recharge("https://www.krill-code.com/app/shop?tab=balance"),
    Announcements("https://www.krill-code.com/app/announcements"),
    Status("https://www.krill-code.com/app/status"),
    Pricing("https://www.krill-code.com/app/pricing"),
    Support("https://www.krill-code.com/app/tickets"),
    Project("https://github.com/Hanserwei/krill-monitor"),
}

@Composable
fun rememberOpenWebPage(snackbar: SnackbarHostState): (WebPage) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val noBrowser = stringResource(R.string.no_browser)
    return remember(context, snackbar, scope, noBrowser) {
        { page ->
            try {
                CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(context, page.url.toUri())
            } catch (_: ActivityNotFoundException) {
                scope.launch { snackbar.showSnackbar(noBrowser) }
            }
        }
    }
}

@Composable
fun rememberCopyText(snackbar: SnackbarHostState, sensitive: Boolean = false): (String) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val label = stringResource(R.string.app_name)
    val copied = stringResource(R.string.copied)
    return remember(context, snackbar, scope, sensitive, label, copied) {
        { text ->
            val clip = ClipData.newPlainText(label, text)
            if (sensitive) {
                clip.description.extras = PersistableBundle().apply {
                    putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                }
            }
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
            scope.launch { snackbar.showSnackbar(ClipboardNotice(copied)) }
        }
    }
}

internal data class ClipboardNotice(override val message: String) : SnackbarVisuals {
    override val actionLabel: String? = null
    override val withDismissAction = false
    override val duration = SnackbarDuration.Short
}
