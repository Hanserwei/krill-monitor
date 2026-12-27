package com.hanserwei.krill_monitor.feature.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.ManageAccounts
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.designsystem.Appearance
import com.hanserwei.krill_monitor.core.designsystem.KrillListItem
import com.hanserwei.krill_monitor.core.designsystem.KrillSection
import com.hanserwei.krill_monitor.core.designsystem.ThemeMode
import com.hanserwei.krill_monitor.core.model.KrillTime
import com.hanserwei.krill_monitor.core.model.formatUsd
import com.hanserwei.krill_monitor.core.security.SessionState
import com.hanserwei.krill_monitor.core.ui.OnBeijingDay
import com.hanserwei.krill_monitor.core.ui.PageColumn
import com.hanserwei.krill_monitor.core.ui.ReadIssue
import com.hanserwei.krill_monitor.core.ui.WebPage
import com.hanserwei.krill_monitor.feature.overview.OverviewRepository
import com.hanserwei.krill_monitor.feature.overview.OverviewState
import java.time.Instant
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
internal enum class Service(val title: Int, val personal: Boolean = true) {
    Account(R.string.profile_account), Alerts(R.string.profile_alerts),
    Tickets(R.string.support), NewTicket(R.string.profile_new_ticket), Thread(R.string.profile_thread),
    Orders(R.string.profile_orders), Hall(R.string.profile_hall),
    Tutorial(R.string.profile_tutorial, false), Family(R.string.profile_family),
    Rebate(R.string.profile_rebate), Wheel(R.string.profile_wheel),
    Appearance(R.string.profile_appearance, false), Vault(R.string.profile_vault, false),
    Community(R.string.profile_community, false),
}

private class Link(val title: String, val icon: ImageVector, val external: Boolean = false, val open: () -> Unit)

@Composable
private fun GroupLinks(title: String, vararg links: Link) {
    KrillSection(title) {
        links.forEachIndexed { index, link ->
            KrillListItem(
                link.title, link.icon, link.open, index = index, count = links.size,
                trailingIcon = if (link.external) Icons.AutoMirrored.Rounded.OpenInNew
                else Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            )
        }
    }
}

@Composable
internal fun ProfileScreen(
    session: SessionState, overview: OverviewRepository?, onLogin: () -> Unit, onSignOut: () -> Unit,
    onService: (Service) -> Unit, onAbout: () -> Unit, onPricing: () -> Unit, openWebPage: (WebPage) -> Unit,
) {
    val user = session as? SessionState.SignedIn
    val state = overview?.state?.collectAsStateWithLifecycle()?.value
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    var refreshOnReturn by remember { mutableStateOf(false) }
    if (overview != null) OnBeijingDay {
        overview.refreshHeader(refreshOnReturn)
        refreshOnReturn = false
    }
    PullToRefreshBox(
        isRefreshing = state?.refreshing == true, modifier = Modifier.fillMaxSize(),
        onRefresh = { if (state?.refreshing == false) scope.launch { overview.refreshHeader(true) } },
    ) {
        @Composable fun link(page: Service, icon: ImageVector) =
            Link(stringResource(page.title), icon) { onService(page) }

        val account: @Composable ColumnScope.() -> Unit = {
            Header(user, state, onLogin) {
                refreshOnReturn = true
                openWebPage(it)
            }
            GroupLinks(
                stringResource(R.string.account_and_security),
                link(Service.Account, Icons.Rounded.ManageAccounts),
                link(Service.Alerts, Icons.Rounded.NotificationsActive),
            )
            GroupLinks(
                stringResource(R.string.service_trade),
                link(Service.Tickets, Icons.Rounded.SupportAgent),
                link(Service.Orders, Icons.AutoMirrored.Rounded.ReceiptLong),
                link(Service.Hall, Icons.Rounded.Groups),
            )
        }
        val services: @Composable ColumnScope.() -> Unit = {
            GroupLinks(
                stringResource(R.string.profile_ecosystem),
                link(Service.Tutorial, Icons.Rounded.Code),
                Link(stringResource(R.string.pricing), Icons.Rounded.Sell, open = onPricing),
                link(Service.Family, Icons.Rounded.Home),
                link(Service.Rebate, Icons.Rounded.CardGiftcard),
                link(Service.Wheel, Icons.Rounded.Casino),
                Link(stringResource(R.string.residential), Icons.Rounded.Router, true) { openWebPage(WebPage.Residential) },
                Link(stringResource(R.string.visual_creation), Icons.Rounded.Palette, true) { openWebPage(WebPage.Draw) },
            )
            GroupLinks(
                stringResource(R.string.app_settings),
                link(Service.Appearance, Icons.Rounded.Contrast),
                link(Service.Vault, Icons.Rounded.Fingerprint),
                link(Service.Community, Icons.Rounded.Forum),
                Link(stringResource(R.string.license_link), Icons.Rounded.Description, open = onAbout),
            )
            if (user != null) KrillListItem(stringResource(R.string.sign_out), Icons.AutoMirrored.Rounded.Logout, { confirm = true })
        }
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            if (maxWidth >= 840.dp) {
                val spacing = Arrangement.spacedBy(24.dp)
                Row(
                    Modifier.widthIn(max = 1120.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    horizontalArrangement = spacing,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = spacing, content = account)
                    Column(Modifier.weight(1f), verticalArrangement = spacing, content = services)
                }
            } else PageColumn {
                account()
                services()
            }
        }
    }
    if (confirm && user != null) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(stringResource(R.string.logout_question)) },
        text = { Text(stringResource(R.string.logout_effect)) },
        confirmButton = { TextButton({ confirm = false; onSignOut() }) { Text(stringResource(R.string.sign_out)) } },
        dismissButton = { TextButton({ confirm = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Header(
    user: SessionState.SignedIn?, state: OverviewState?, login: () -> Unit, open: (WebPage) -> Unit,
) {
    Surface(
        Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLargeIncreased,
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val display = state?.name ?: state?.email ?: user?.displayName
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary) {
                    Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                        if (display.isNullOrBlank()) Icon(Icons.Rounded.Person, null, Modifier.size(32.dp))
                        else Text(
                            display.substring(0, display.offsetByCodePoints(0, 1)).uppercase(),
                            Modifier.clearAndSetSemantics { }, style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(display ?: stringResource(R.string.guest), style = MaterialTheme.typography.titleLarge)
                    if (user == null) Text(stringResource(R.string.profile_guest))
                    else {
                        if (state?.email != null && state.email != display) Text(state.email)
                        Text("ID  ${user.userId}", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            if (user != null && state != null) {
                ReadIssue(stringResource(R.string.identity), state.identityError)
                ReadIssue(stringResource(R.string.active_plans), state.plans.error, state.plans.data != null)
                val now = Instant.now()
                val plans = state.plans.data?.filter { (it.end == null || it.end > now) && (it.start == null || it.start <= now) }
                if (plans?.isEmpty() == true) Text(stringResource(R.string.profile_no_plan))
                plans?.forEach {
                    val name = it.name ?: "—"
                    val expiry = it.end?.let(KrillTime::day)
                    val text = if (expiry == null) name else stringResource(R.string.profile_plan, name, expiry)
                    Text(if (it.frozen) "$text · " + stringResource(R.string.frozen) else text)
                }
                ReadIssue(stringResource(R.string.wallet), state.wallet.error, state.wallet.data != null)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((title, amount) in listOf(stringResource(R.string.wallet) to state.wallet.data?.cash, stringResource(R.string.gift_amount) to state.wallet.data?.gift)) {
                        Column {
                            Text(title, style = MaterialTheme.typography.labelLarge)
                            Text(formatUsd(amount), style = MaterialTheme.typography.headlineSmall)
                        }
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (user == null) Button(onClick = login) {
                    Icon(Icons.AutoMirrored.Rounded.Login, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.login))
                } else Button({ open(WebPage.Recharge) }) { Text(stringResource(R.string.recharge_on_site)) }
                FilledTonalButton({ open(WebPage.Shop) }) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.profile_shop))
                }
            }
        }
    }
}

@Composable
internal fun AppearanceScreen(
    appearance: Appearance, onModeChange: (ThemeMode) -> Unit, onDynamicColorChange: (Boolean) -> Unit,
) {
    PageColumn {
        KrillSection(stringResource(R.string.appearance)) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ThemeModePicker(appearance.mode, onModeChange)
                ListItem(
                    checked = appearance.dynamicColor, onCheckedChange = onDynamicColorChange,
                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    shapes = ListItemDefaults.segmentedShapes(0, 1),
                    leadingContent = { Icon(Icons.Rounded.Palette, null) },
                    supportingContent = { Text(stringResource(R.string.dynamic_summary)) },
                    trailingContent = { Switch(checked = appearance.dynamicColor, onCheckedChange = null) },
                ) { Text(stringResource(R.string.dynamic_color)) }
            }
        }
    }
}

@Composable
internal fun VaultInfo() {
    PageColumn {
        Panel(stringResource(R.string.profile_vault)) {
            Text(stringResource(R.string.vault_explanation))
            Note(stringResource(R.string.vault_lifecycle))
        }
    }
}

@Composable
internal fun CommunityScreen(open: (WebPage) -> Unit) {
    PageColumn {
        Panel(stringResource(R.string.profile_community)) {
            Text(stringResource(R.string.bot_info))
            Note(stringResource(R.string.bot_privacy))
            WebButton(open, WebPage.Community, stringResource(R.string.open_bot))
        }
    }
}

@Composable
private fun ThemeModePicker(current: ThemeMode, onSelect: (ThemeMode) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val modes = ThemeMode.entries
        if (maxWidth < 320.dp * LocalDensity.current.fontScale) {
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                modes.forEachIndexed { index, mode ->
                    ListItem(
                        selected = mode == current,
                        onClick = { onSelect(mode) },
                        shapes = ListItemDefaults.segmentedShapes(index, modes.size),
                        leadingContent = { RadioButton(selected = mode == current, onClick = null) },
                    ) { Text(stringResource(mode.label)) }
                }
            }
        } else {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                modes.forEachIndexed { index, mode ->
                    SegmentedButton(
                        selected = mode == current,
                        onClick = { onSelect(mode) },
                        shape = SegmentedButtonDefaults.itemShape(index, modes.size),
                    ) { Text(stringResource(mode.label)) }
                }
            }
        }
    }
}

private val ThemeMode.label
    get() = when (this) {
        ThemeMode.System -> R.string.mode_system
        ThemeMode.Light -> R.string.mode_light
        ThemeMode.Dark -> R.string.mode_dark
    }
