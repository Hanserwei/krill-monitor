package com.hanserwei.krill_monitor.navigation

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fitInside
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SpaceDashboard
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRailDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteItem
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldState
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldValue
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.material3.adaptive.navigationsuite.rememberNavigationSuiteScaffoldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.WindowInsetsRulers
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import androidx.navigationevent.NavigationEvent
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.designsystem.Appearance
import com.hanserwei.krill_monitor.core.designsystem.ThemeMode
import com.hanserwei.krill_monitor.core.security.LocalKeyVault
import com.hanserwei.krill_monitor.core.security.SessionState
import com.hanserwei.krill_monitor.core.ui.ActionHint
import com.hanserwei.krill_monitor.core.ui.ActionIcon
import com.hanserwei.krill_monitor.core.ui.ClipboardNotice
import com.hanserwei.krill_monitor.core.ui.LocalPageActions
import com.hanserwei.krill_monitor.core.ui.LocalPageInsets
import com.hanserwei.krill_monitor.core.ui.PageAction
import com.hanserwei.krill_monitor.core.ui.PageActions
import com.hanserwei.krill_monitor.core.ui.PrivateContent
import com.hanserwei.krill_monitor.core.ui.WebPage
import com.hanserwei.krill_monitor.core.ui.actionCursor
import com.hanserwei.krill_monitor.core.ui.rememberCopyText
import com.hanserwei.krill_monitor.core.ui.rememberOpenWebPage
import com.hanserwei.krill_monitor.feature.analytics.AnalyticsScreen
import com.hanserwei.krill_monitor.feature.analytics.LogQuery
import com.hanserwei.krill_monitor.feature.analytics.LogsScreen
import com.hanserwei.krill_monitor.feature.announcements.AnnouncementRepository
import com.hanserwei.krill_monitor.feature.announcements.AnnouncementsScreen
import com.hanserwei.krill_monitor.feature.auth.AuthRepository
import com.hanserwei.krill_monitor.feature.auth.AuthScreen
import com.hanserwei.krill_monitor.feature.keys.CreateKeyFab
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
import com.hanserwei.krill_monitor.feature.profile.TicketRepository
import com.hanserwei.krill_monitor.feature.status.StatusRepository
import com.hanserwei.krill_monitor.feature.status.StatusScreen
import java.time.Instant

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
internal fun KrillApp(
    navigator: NavigationState,
    pane: Pane,
    keys: KeysUiState,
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
    val current = navigator.current
    val tab = (current as? Route.Home)?.tab
    val back = dropUnlessResumed { if (navigator.current == current) navigator.back() }
    SideEffect(current, vault) {
        if (current != Route.Home(Tab.Keys)) vault.lock()
    }
    val openWebPage = rememberOpenWebPage(snackbar)
    val copy = rememberCopyText(snackbar)
    val login = dropUnlessResumed { navigator.open(Route.Login()) }
    val about = dropUnlessResumed { navigator.open(Route.About) }
    val fade = MaterialTheme.motionScheme.fastEffectsSpec<Float>()

    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val slide = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.IntOffset>()
    val scale = LocalDensity.current.fontScale
    val compact = pane.compact(scale)
    val rail = pane.rail
    val ime = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val dual = navigator.paired && if (pane.hinge == null) pane.directive.maxHorizontalPartitions > 1
        else pane.contentDirective(TopAppBarDefaults.TopAppBarExpandedHeight, ime).maxVerticalPartitions > 1
    val scroll = key(current) {
        if (compact || tab == Tab.Keys) TopAppBarDefaults.enterAlwaysScrollBehavior()
        else TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    }
    val showNav = rail || tab != null
    val type = if (rail) NavigationSuiteType.NavigationRail else NavigationSuiteType.ShortNavigationBarCompact
    val suite: NavigationSuiteScaffoldState = rememberNavigationSuiteScaffoldState(
        if (showNav) NavigationSuiteScaffoldValue.Visible else NavigationSuiteScaffoldValue.Hidden,
    )
    LaunchedEffect(suite, showNav, rail) {
        if (rail) suite.snapTo(NavigationSuiteScaffoldValue.Visible)
        else if (showNav) suite.show() else suite.hide()
    }
    val openService: (Service) -> Unit = {
        if (it.personal && overview == null) {
            navigator.open(Route.Login(it))
        } else navigator.openService(it)
    }

    val commands = remember(current, navigator.selected, overview, navigator.handoffs.revision(current)) { PageActions() }
    NavigationSuiteScaffold(
        modifier = Modifier.fillMaxSize().shortcuts(navigator, commands),
        state = suite,
        navigationSuiteType = type,
        navigationItems = {
            if (rail) {
                Column(
                    Modifier.widthIn(min = 88.dp, max = 128.dp).verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    NavigationItems(navigator, type, showLabels = pane.height >= 480.dp && scale < 1.5f)
                }
            } else NavigationItems(navigator, type, showLabels = true)
        },
    ) {
        Scaffold(
            modifier = Modifier
                .then(if (rail) Modifier.consumeWindowInsets(
                    NavigationRailDefaults.windowInsets.only(WindowInsetsSides.Start),
                ) else Modifier)
                .then(if (tab != null || compact) Modifier.nestedScroll(scroll.nestedScrollConnection) else Modifier),
            topBar = {
                if (tab == Tab.Keys && overview != null) {
                    CompositionLocalProvider(LocalPageActions provides commands) {
                        PrivateContent { KeysTopBar(keys, about, scroll) }
                    }
                } else if (current == Route.KeyDetail) {
                    KeyDetailTopBar(keys, if (dual) null else back, scroll)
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
                        RefreshAction(commands)
                        if (tab == Tab.Overview) {
                            val unread by announcements.unread.collectAsStateWithLifecycle(false)
                            val notice = stringResource(if (unread) R.string.announcements_unread else R.string.announcements)
                            BadgedBox(badge = { if (unread) Badge() }) {
                                ActionIcon(Icons.Outlined.Notifications, notice, dropUnlessResumed { navigator.open(Route.Announcements) })
                            }
                        }
                        ActionIcon(Icons.Outlined.Info, stringResource(R.string.about), about)
                    }
                    if (compact) TopAppBar(title = title, navigationIcon = logo, actions = actions, scrollBehavior = scroll)
                    else LargeTopAppBar(title = title, navigationIcon = logo, actions = actions, scrollBehavior = scroll)
                } else {
                    TopAppBar(
                        title = { Text(stringResource(current.title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        navigationIcon = {
                            if (!dual) ActionIcon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back), back)
                        },
                        actions = { RefreshAction(commands, current == Route.Profile(Service.Thread)) },
                        scrollBehavior = if (compact) scroll else null,
                    )
                }
            },
            floatingActionButton = {
                if (WindowInsets.ime.getBottom(LocalDensity.current) == 0) {
                    if (tab == Tab.Keys && overview != null) CreateKeyFab(keys, overview.keys)
                    if (current == Route.Profile(Service.Tickets)) {
                        val label = stringResource(R.string.profile_new_ticket)
                        ActionHint(label) {
                            FloatingActionButton(
                                onClick = dropUnlessResumed { openService(Service.NewTicket) },
                                modifier = Modifier.actionCursor(),
                            ) { Icon(Icons.Rounded.Add, label) }
                        }
                    }
                }
            },
            snackbarHost = {
                SnackbarHost(
                    snackbar,
                    Modifier.consumeWindowInsets(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
                        .windowInsetsPadding(WindowInsets.ime),
                ) { data ->
                    // Leave room for the system clipboard preview above the gesture inset.
                    val gap = if (data.visuals is ClipboardNotice) 112.dp else 0.dp
                    Snackbar(snackbarData = data, modifier = Modifier.padding(bottom = gap))
                }
            },
        ) { padding ->
            val direction = LocalLayoutDirection.current
            val frame = PaddingValues(
                start = padding.calculateStartPadding(direction), end = padding.calculateEndPadding(direction),
                top = padding.calculateTopPadding(),
            )
            val strategy = pane.sceneStrategy(frame.calculateTopPadding(), ime)
            val bottom = PaddingValues(bottom = if (ime) 0.dp else padding.calculateBottomPadding())
            CompositionLocalProvider(LocalPageInsets provides bottom) {
                NavDisplay(
                    modifier = Modifier.fillMaxSize().padding(frame).consumeWindowInsets(frame)
                        .fitInside(WindowInsetsRulers.Ime.current),
                    onBack = navigator::back,
                    sceneStrategies = listOf(strategy),
                    transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) },
                    popTransitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) },
                    predictivePopTransitionSpec = { swipeEdge ->
                        val direction = if (swipeEdge == NavigationEvent.EDGE_RIGHT) -1 else 1
                        fadeIn(fade) togetherWith (fadeOut(fade) + scaleOut(spatial, targetScale = 0.92f) +
                            slideOutHorizontally(slide) { direction * it / 8 })
                    },
                    entries = navigator.entries(overview != null, commands, entryProvider {
                        entry<Route.Home> { home ->
                            when (home.tab) {
                                Tab.Overview -> key(overview != null) {
                                    OverviewScreen(
                                        repository = overview,
                                        announcements = announcements,
                                        snackbar = snackbar,
                                        openWebPage = openWebPage,
                                        onLogin = dropUnlessResumed(block = login),
                                        onAnalytics = whenResumed { day ->
                                            if (day == null) navigator.select(Tab.Analytics)
                                            else navigator.openLogs(LogQuery.overview(day, Instant.now()))
                                        },
                                        onKeys = dropUnlessResumed { navigator.select(Tab.Keys) },
                                        onStatus = dropUnlessResumed { navigator.select(Tab.Status) },
                                        onPricing = dropUnlessResumed { navigator.openPricing() },
                                    )
                                }
                                Tab.Analytics -> key(overview != null) {
                                    AnalyticsScreen(overview?.analytics, dropUnlessResumed(block = login), whenResumed(navigator::openLogs))
                                }
                                Tab.Keys -> key(overview != null) {
                                    PrivateContent(overview != null) {
                                        KeysScreen(
                                            keys, overview?.keys, vault, snackbar, login,
                                            onDetail = whenResumed {
                                                if (keys.detail?.id != it.id || navigator.current != Route.KeyDetail) {
                                                    keys.detail = it
                                                    keys.refreshDetail = 0
                                                    navigator.showKey()
                                                }
                                            },
                                            onLogs = whenResumed { navigator.openLogs(LogQuery.today(Instant.now(), it)) },
                                        )
                                    }
                                }
                                Tab.Status -> {
                                    val handoffs = navigator.handoffs
                                    StatusScreen(status, handoffs.initialPricing, { handoffs.initialPricing = false }, copy)
                                }
                                Tab.Profile -> key(overview != null) {
                                    ProfileScreen(
                                        session, overview, dropUnlessResumed(block = login), onSignOut = dropUnlessResumed {
                                            keys.clear()
                                            navigator.reconcile(false, false, false)
                                            navigator.select(Tab.Overview)
                                            onSignOut()
                                        },
                                        onService = whenResumed(openService),
                                        onAbout = dropUnlessResumed(block = about),
                                        onPricing = dropUnlessResumed { navigator.openPricing() },
                                        openWebPage = openWebPage,
                                    )
                                }
                            }
                        }
                        entry<Route.Profile> { route ->
                            key(overview != null) {
                                if (!route.service.personal || overview != null) {
                                    val subTab = rememberSaveable {
                                        mutableIntStateOf(if (route.service == Service.Alerts) 2 else 0)
                                    }
                                    if (route.service == Service.Thread && overview != null) {
                                        viewModel { ThreadLifetime(overview.profile.tickets, navigator.handoffs) }
                                    }
                                    PrivateContent(route.service.personal) {
                                        ServiceScreen(
                                            route.service, subTab, overview?.profile, status, appearance, onModeChange,
                                            onDynamicColorChange, openWebPage, copy, whenResumed(openService),
                                            onCreated = {
                                                if (navigator.current == route) navigator.openService(Service.Thread)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                        entry<Route.KeyDetail> {
                            val item = remember { keys.detail }
                            if (overview != null && item != null) key(overview, item.id) {
                                viewModel { DetailLifetime(keys, navigator.handoffs) }
                                PrivateContent {
                                    KeyDetailScreen(item.id, overview.keys, overview.analytics, keys.refreshDetail)
                                }
                            }
                        }
                        entry<Route.Announcements> {
                            AnnouncementsScreen(announcements, copy) { openWebPage(WebPage.Announcements) }
                        }
                        entry<Route.Logs> {
                            if (overview != null) PrivateContent {
                                val handoffs = navigator.handoffs
                                LogsScreen(overview.analytics, handoffs.initialLogs, { handoffs.initialLogs = null },
                                    dropUnlessResumed(block = back))
                            }
                        }
                        entry<Route.Login> {
                            PrivateContent {
                                AuthScreen(
                                    repository = auth,
                                    onWebsite = { openWebPage(WebPage.SignIn) },
                                    onContinue = dropUnlessResumed {
                                        navigator.back()
                                        navigator.select(Tab.Status)
                                    },
                                )
                            }
                        }
                        entry<Route.About> {
                            AboutScreen(
                                onCopy = copy,
                                onProject = { openWebPage(WebPage.Project) },
                                onLicense = whenResumed { navigator.open(Route.Document(it)) },
                            )
                        }
                        entry<Route.Document> { LicenseScreen(it.license) }
                    }),
                )
            }
        }
    }
}

// The list and top bar share a selection. Release it only when NavDisplay finishes
// removing the detail entry, including its exit animation, never during a rotation.
private class DetailLifetime(private val keys: KeysUiState, private val handoffs: Handoffs) : ViewModel() {
    private val revision = handoffs.keyRevision
    override fun onCleared() {
        if (revision == handoffs.keyRevision) keys.detail = null
    }
}

private class ThreadLifetime(private val tickets: TicketRepository, private val handoffs: Handoffs) : ViewModel() {
    private val revision = handoffs.threadRevision
    override fun onCleared() {
        if (revision == handoffs.threadRevision) tickets.selectedId = null
    }
}

@Composable
private fun <T> whenResumed(block: (T) -> Unit): (T) -> Unit {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    return { if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) block(it) }
}

private val Route.title
    get() = when (this) {
        is Route.Home -> tab.label
        is Route.Profile -> if (service == Service.Alerts) R.string.profile_account else service.title
        Route.Logs -> R.string.request_logs
        is Route.Login -> R.string.login
        Route.KeyDetail -> R.string.keys_title
        Route.Announcements -> R.string.announcements
        Route.About -> R.string.about
        is Route.Document -> license.title
    }

internal val Tab.label
    get() = when (this) {
        Tab.Overview -> R.string.overview
        Tab.Analytics -> R.string.analytics
        Tab.Keys -> R.string.keys
        Tab.Status -> R.string.status
        Tab.Profile -> R.string.profile
    }

@Composable
private fun RefreshAction(actions: PageActions, thread: Boolean = false) {
    if (PageAction.Refresh in actions.handlers) {
        ActionIcon(Icons.Rounded.Refresh, stringResource(if (thread) R.string.reload_ticket else R.string.refresh), { actions.run(PageAction.Refresh) })
    }
}

@Composable
private fun NavigationItems(navigator: NavigationState, type: NavigationSuiteType, showLabels: Boolean) {
    Tab.entries.forEach { tab ->
        val selected = navigator.selected == tab
        val label = stringResource(tab.label)
        val item: @Composable () -> Unit = {
            NavigationSuiteItem(
                navigationSuiteType = type, selected = selected,
                onClick = dropUnlessResumed { navigator.select(tab) },
                icon = { Icon(tab.icon(selected), if (showLabels) null else label) },
                label = if (showLabels) ({ Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }) else null,
                modifier = Modifier.actionCursor(),
            )
        }
        if (showLabels) item() else ActionHint(label, item)
    }
}

private fun Tab.icon(selected: Boolean): ImageVector = when (this) {
    Tab.Overview -> if (selected) Icons.Rounded.SpaceDashboard else Icons.Outlined.SpaceDashboard
    Tab.Analytics -> if (selected) Icons.Rounded.BarChart else Icons.Outlined.BarChart
    Tab.Keys -> if (selected) Icons.Rounded.Key else Icons.Outlined.Key
    Tab.Status -> if (selected) Icons.Rounded.MonitorHeart else Icons.Outlined.MonitorHeart
    Tab.Profile -> if (selected) Icons.Rounded.Person else Icons.Outlined.Person
}
