package com.hanserwei.krill_monitor.navigation

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.SpaceDashboard
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.SpaceDashboard
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSerializable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.serialization.NavBackStackSerializer
import androidx.navigation3.ui.NavDisplay
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.designsystem.Appearance
import com.hanserwei.krill_monitor.core.designsystem.ThemeMode
import com.hanserwei.krill_monitor.core.security.LocalKeyVault
import com.hanserwei.krill_monitor.core.security.SessionState
import com.hanserwei.krill_monitor.core.ui.ClipboardNotice
import com.hanserwei.krill_monitor.core.ui.SecureWindow
import com.hanserwei.krill_monitor.core.ui.WebPage
import com.hanserwei.krill_monitor.core.ui.rememberCopyText
import com.hanserwei.krill_monitor.core.ui.rememberOpenWebPage
import com.hanserwei.krill_monitor.feature.analytics.AnalyticsScreen
import com.hanserwei.krill_monitor.feature.analytics.LogQuery
import com.hanserwei.krill_monitor.feature.announcements.AnnouncementRepository
import com.hanserwei.krill_monitor.feature.announcements.AnnouncementsScreen
import com.hanserwei.krill_monitor.feature.auth.AuthRepository
import com.hanserwei.krill_monitor.feature.auth.AuthScreen
import com.hanserwei.krill_monitor.feature.keys.KeyDetailScreen
import com.hanserwei.krill_monitor.feature.keys.KeyDetailTopBar
import com.hanserwei.krill_monitor.feature.keys.KeysScreen
import com.hanserwei.krill_monitor.feature.keys.KeysTopBar
import com.hanserwei.krill_monitor.feature.keys.KeysUiState
import com.hanserwei.krill_monitor.feature.overview.OverviewRepository
import com.hanserwei.krill_monitor.feature.overview.OverviewScreen
import com.hanserwei.krill_monitor.feature.profile.AboutScreen
import com.hanserwei.krill_monitor.feature.profile.LicenseScreen
import com.hanserwei.krill_monitor.feature.profile.ProfileScreen
import com.hanserwei.krill_monitor.feature.profile.Service
import com.hanserwei.krill_monitor.feature.profile.ServiceScreen
import com.hanserwei.krill_monitor.feature.status.StatusRepository
import com.hanserwei.krill_monitor.feature.status.StatusScreen
import java.time.Instant

@Composable
internal fun KrillApp(
    session: SessionState,
    onSignOut: () -> Unit,
    auth: AuthRepository,
    status: StatusRepository,
    announcements: AnnouncementRepository,
    overview: OverviewRepository?,
    vault: LocalKeyVault,
    appearance: Appearance,
    onModeChange: (ThemeMode) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
    snackbar: SnackbarHostState,
) {
    val stack = rememberSerializable(serializer = NavBackStackSerializer(Route.serializer())) {
        NavBackStack<Route>(Route.Home(Tab.Overview))
    }
    val navigator = remember(stack, overview) { Navigator(stack) }
    val keys = remember(overview) { KeysUiState() }
    val current = stack.last()
    val service = (current as? Route.Profile)?.service
    var pending by remember { mutableStateOf<Service?>(null) }
    LaunchedEffect(current, session) {
        if (current == Route.Login && session is SessionState.SignedIn) {
            navigator.back()
            pending?.let { navigator.open(Route.Profile(it)) }
        }
        if (current != Route.Login) pending = null
        if (service?.personal == true && overview == null) navigator.select(Tab.Profile)
        if (service == Service.Thread && overview != null && overview.profile.tickets.selectedId == null) navigator.back()
        if (current != Route.Home(Tab.Keys)) vault.lock()
        if (current == Route.KeyDetail && keys.detail == null) navigator.back()
        if (current != Route.KeyDetail) keys.detail = null
    }
    val tab = (current as? Route.Home)?.tab
    // Hold one flag across the transition from login back to the vault.
    if (current == Route.Login || current == Route.KeyDetail ||
        tab == Tab.Keys && session is SessionState.SignedIn || service?.personal == true
    ) SecureWindow()
    val scroll = key(tab) { TopAppBarDefaults.exitUntilCollapsedScrollBehavior() }
    val openWebPage = rememberOpenWebPage(snackbar)
    val copy = rememberCopyText(snackbar)
    val login: () -> Unit = { navigator.open(Route.Login) }
    val about: () -> Unit = { navigator.open(Route.About) }
    val fade = MaterialTheme.motionScheme.fastEffectsSpec<Float>()

    val pane = rememberPane()
    val scale = LocalDensity.current.fontScale
    val compact = pane.compact(scale)
    val rail = tab != null && pane.rail(scale)
    val showRailLabels = pane.height >= 480.dp
    val openService: (Service) -> Unit = {
        if (it.personal && overview == null) {
            pending = it
            login()
        } else navigator.open(Route.Profile(it))
    }

    Row(Modifier.fillMaxSize().then(pane.modifier)) {
        if (rail) {
            NavigationRail(modifier = Modifier.widthIn(min = 88.dp, max = 128.dp)) {
                Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                    Tab.entries.forEach { item ->
                        val selected = tab == item
                        NavigationRailItem(
                            selected = selected, onClick = { navigator.select(item) },
                            icon = { Icon(item.icon(selected), if (showRailLabels) null else stringResource(item.label)) },
                            label = if (showRailLabels) ({ Text(stringResource(item.label)) }) else null,
                        )
                    }
                }
            }
        }
        Scaffold(
            modifier = if (tab != null && !compact) Modifier.nestedScroll(scroll.nestedScrollConnection) else Modifier,
            topBar = {
                if (tab == Tab.Keys && overview != null) {
                    KeysTopBar(keys, about)
                } else if (current == Route.KeyDetail) {
                    KeyDetailTopBar(keys, navigator::back)
                } else if (tab != null) {
                    val title: @Composable () -> Unit = { Text(stringResource(tab.label)) }
                    val logo: @Composable () -> Unit = {
                        Image(
                            painterResource(R.drawable.krill_logo),
                            contentDescription = stringResource(R.string.app_name),
                            modifier = Modifier.padding(start = 12.dp, end = 8.dp).size(34.dp),
                        )
                    }
                    val actions: @Composable RowScope.() -> Unit = {
                        if (tab == Tab.Overview) {
                            val unread by announcements.unread.collectAsStateWithLifecycle(false)
                            IconButton(onClick = { navigator.open(Route.Announcements) }) {
                                BadgedBox(badge = { if (unread) Badge() }) {
                                    Icon(
                                        Icons.Outlined.Notifications,
                                        stringResource(if (unread) R.string.announcements_unread else R.string.announcements),
                                    )
                                }
                            }
                        }
                        IconButton(onClick = about) {
                            Icon(Icons.Outlined.Info, contentDescription = stringResource(R.string.about))
                        }
                    }
                    if (compact) TopAppBar(title = title, navigationIcon = logo, actions = actions)
                    else LargeTopAppBar(title = title, navigationIcon = logo, actions = actions, scrollBehavior = scroll)
                } else {
                    TopAppBar(
                        title = { Text(stringResource(current.title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        navigationIcon = {
                            IconButton(onClick = navigator::back) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back))
                            }
                        },
                    )
                }
            },
            bottomBar = {
                if (tab != null && !rail) {
                    NavigationBar {
                        Tab.entries.forEach { item ->
                            val selected = tab == item
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigator.select(item) },
                                icon = { Icon(item.icon(selected), contentDescription = null) },
                                label = { Text(stringResource(item.label)) },
                            )
                        }
                    }
                }
            },
            snackbarHost = {
                SnackbarHost(snackbar) { data ->
                    // Leave room for the system clipboard preview above the gesture inset.
                    val gap = if (data.visuals is ClipboardNotice) 112.dp else 0.dp
                    Snackbar(snackbarData = data, modifier = Modifier.padding(bottom = gap))
                }
            },
        ) { padding ->
            NavDisplay(
                backStack = stack,
                modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding(),
                onBack = navigator::back,
                transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) },
                popTransitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) },
                entryProvider = entryProvider {
                    entry<Route.Home> { home ->
                        when (home.tab) {
                            Tab.Overview -> key(overview) {
                                OverviewScreen(
                                    repository = overview,
                                    announcements = announcements,
                                    snackbar = snackbar,
                                    openWebPage = openWebPage,
                                    onLogin = login,
                                    onAnalytics = { day ->
                                        if (day == null) navigator.select(Tab.Analytics)
                                        else navigator.openLogs(LogQuery.overview(day, Instant.now()))
                                    },
                                    onKeys = { navigator.select(Tab.Keys) },
                                    onStatus = { navigator.select(Tab.Status) },
                                    onPricing = navigator::openPricing,
                                )
                            }
                            Tab.Analytics -> key(overview) {
                                AnalyticsScreen(overview?.analytics, navigator.initialLogs, login)
                            }
                            Tab.Keys -> key(overview) {
                                CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
                                    KeysScreen(
                                        keys, overview?.keys, vault, snackbar, login,
                                        onDetail = { keys.detail = it; navigator.open(Route.KeyDetail) },
                                        onLogs = { navigator.openLogs(LogQuery.today(Instant.now(), it)) },
                                    )
                                }
                            }
                            Tab.Status -> {
                                StatusScreen(status, navigator.initialPricing, copy)
                            }
                            Tab.Profile -> key(overview) {
                                ProfileScreen(
                                    session, overview, login, onSignOut = {
                                        navigator.select(Tab.Overview)
                                        onSignOut()
                                    },
                                    onService = openService, onAbout = about, onPricing = navigator::openPricing,
                                    openWebPage = openWebPage,
                                )
                            }
                        }
                    }
                    entry<Route.Profile> { route ->
                        key(overview) {
                            if (!route.service.personal || overview != null) {
                                val subTab = rememberSaveable {
                                    mutableIntStateOf(if (route.service == Service.Alerts) 2 else 0)
                                }
                                CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
                                    ServiceScreen(
                                        route.service, subTab, overview?.profile, status, appearance, onModeChange,
                                        onDynamicColorChange, openWebPage, copy, openService,
                                        onCreated = {
                                            navigator.back()
                                            navigator.open(Route.Profile(Service.Thread))
                                        },
                                    )
                                }
                            }
                        }
                    }
                    entry<Route.KeyDetail> {
                        val item = keys.detail
                        if (current == Route.KeyDetail && overview != null && item != null) key(overview, item.id) {
                            CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
                                KeyDetailScreen(item.id, overview.keys, overview.analytics, keys.refreshDetail)
                            }
                        }
                    }
                    entry<Route.Announcements> {
                        AnnouncementsScreen(announcements, copy) { openWebPage(WebPage.Announcements) }
                    }
                    entry<Route.Login> {
                        AuthScreen(
                            repository = auth,
                            onWebsite = { openWebPage(WebPage.SignIn) },
                            onContinue = { navigator.select(Tab.Status) },
                        )
                    }
                    entry<Route.About> {
                        AboutScreen(
                            onCopy = copy,
                            onProject = { openWebPage(WebPage.Project) },
                            onLicense = { navigator.open(Route.Document(it)) },
                        )
                    }
                    entry<Route.Document> { LicenseScreen(it.license) }
                },
            )
        }
    }
}

private val Route.title
    get() = when (this) {
        is Route.Home -> tab.label
        is Route.Profile -> if (service == Service.Alerts) R.string.profile_account else service.title
        Route.Login -> R.string.login
        Route.KeyDetail -> R.string.keys_title
        Route.Announcements -> R.string.announcements
        Route.About -> R.string.about
        is Route.Document -> license.title
    }

private val Tab.label
    get() = when (this) {
        Tab.Overview -> R.string.overview
        Tab.Analytics -> R.string.analytics
        Tab.Keys -> R.string.keys
        Tab.Status -> R.string.status
        Tab.Profile -> R.string.profile
    }

private fun Tab.icon(selected: Boolean): ImageVector = when (this) {
    Tab.Overview -> if (selected) Icons.Rounded.SpaceDashboard else Icons.Outlined.SpaceDashboard
    Tab.Analytics -> if (selected) Icons.Rounded.BarChart else Icons.Outlined.BarChart
    Tab.Keys -> if (selected) Icons.Rounded.Key else Icons.Outlined.Key
    Tab.Status -> if (selected) Icons.Rounded.MonitorHeart else Icons.Outlined.MonitorHeart
    Tab.Profile -> if (selected) Icons.Rounded.Person else Icons.Outlined.Person
}
