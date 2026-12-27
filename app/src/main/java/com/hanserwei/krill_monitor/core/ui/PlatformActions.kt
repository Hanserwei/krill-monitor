package com.hanserwei.krill_monitor.core.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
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
import com.hanserwei.krill_monitor.core.network.SITE
import com.hanserwei.krill_monitor.core.network.safeReference
import kotlinx.coroutines.launch

class WebPage private constructor(val url: String) {
    companion object {
        val SignIn = WebPage("$SITE/login")
        val Dashboard = WebPage("$SITE/app")
        val Shop = WebPage("$SITE/app/shop")
        val Recharge = WebPage("$SITE/app/shop?tab=balance")
        val Announcements = WebPage("$SITE/app/announcements")
        val Support = WebPage("$SITE/app/tickets")
        val Account = WebPage("$SITE/app/account")
        val Security = WebPage("$SITE/app/account?tab=security")
        val Alerts = WebPage("$SITE/app/account?tab=alerts")
        val Orders = WebPage("$SITE/app/orders?tab=orders")
        val Groups = WebPage("$SITE/app/orders?tab=groups")
        val Hall = WebPage("$SITE/app/group-buys")
        val Tutorial = WebPage("$SITE/app/tutorial")
        val Family = WebPage("$SITE/app/family")
        val Rebate = WebPage("$SITE/app/rebate")
        val Wheel = WebPage("$SITE/app/wheel")
        val Residential = WebPage("$SITE/app/shop?tab=residential-ip")
        val Draw = WebPage("$SITE/app/draw")
        val Community = WebPage("https://t.me/krill_ai_service_bot")
        val Project = WebPage("https://github.com/Hanserwei/krill-monitor")

        fun join(code: String) = if (safeReference(code)) WebPage("$SITE/app/group-buys/join/$code") else Hall
        fun invoice(no: String) = if (safeReference(no)) WebPage("$SITE/app/invoice?order_nos=$no") else Orders
    }
}

@Composable
internal fun rememberShareText(): (String) -> Unit {
    val context = LocalContext.current
    return remember(context) {
        { text ->
            val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            context.startActivity(Intent.createChooser(share, null))
        }
    }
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
