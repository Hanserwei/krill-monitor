package com.hanserwei.krill_monitor.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSerializable
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import com.hanserwei.krill_monitor.AccountViewModel.AccountState
import com.hanserwei.krill_monitor.core.ui.LocalPageActions
import com.hanserwei.krill_monitor.core.ui.PageActions
import com.hanserwei.krill_monitor.feature.analytics.LogQuery
import com.hanserwei.krill_monitor.feature.keys.KeysUiState
import com.hanserwei.krill_monitor.feature.profile.License
import com.hanserwei.krill_monitor.feature.profile.Service
import kotlinx.serialization.Serializable

@Serializable
internal enum class Tab { Overview, Analytics, Keys, Status, Profile }

// These are screen names only. Identifiers, queries and drafts never appear in keys or metadata.
@Serializable
internal sealed interface Route : NavKey {
    @Serializable data class Home(val tab: Tab) : Route
    @Serializable data class Profile(val service: Service) : Route
    @Serializable data object KeyDetail : Route
    @Serializable data object Logs : Route
    @Serializable data class Login(val redirectTo: Service? = null) : Route
    @Serializable data object Announcements : Route
    @Serializable data object About : Route
    @Serializable data class Document(val license: License) : Route
}

internal class Handoffs : ViewModel() {
    var initialLogs by mutableStateOf<LogQuery?>(null)
    var initialPricing by mutableStateOf(false)
    // A local sequence, unrelated to any account/key/ticket identifier.
    var logsRevision by mutableIntStateOf(0)
    var keyRevision by mutableIntStateOf(0)
    var threadRevision by mutableIntStateOf(0)

    fun revision(route: Route) = when (route) {
        Route.Logs -> logsRevision
        Route.KeyDetail -> keyRevision
        Route.Profile(Service.Thread) -> threadRevision
        else -> 0
    }

    override fun onCleared() { initialLogs = null }
}

// The reference changes only at a session boundary. NavBackStack itself is snapshot-backed.
@Serializable
internal class TabHistory(var routes: NavBackStack<Route>)

@Composable
internal fun rememberNavigationState(account: AccountState, keys: KeysUiState): NavigationState {
    val active = rememberSaveable { mutableStateOf(Tab.Overview) }
    val handoffs = viewModel { Handoffs() }
    val stacks = Tab.entries.associateWith { tab ->
        key(tab) {
            // Register even while restoring. Never prune a restored stack until authentication settles.
            val saved = rememberSerializable(serializer = TabHistory.serializer()) {
                TabHistory(NavBackStack<Route>(Route.Home(tab)))
            }
            val visible = remember(account) {
                val stack = saved.routes
                val overview = account.signedIn?.overview
                if (account.restoring) stack else stack.forSession(
                    overview != null, keys.detail != null, overview?.profile?.tickets?.selectedId != null,
                )
            }
            SideEffect(visible) { saved.routes = visible }
            visible
        }
    }
    SideEffect(account) {
        if (!account.restoring && account.signedIn == null) {
            keys.clear()
            handoffs.initialLogs = null
        }
    }
    return remember(account) { NavigationState(active, stacks, handoffs) }
}

// Project the safe entries synchronously, before composing either the app bars or NavDisplay.
// If a process died the route names can outlive the in-memory selections.
private fun NavBackStack<Route>.forSession(signedIn: Boolean, hasKey: Boolean, hasThread: Boolean): NavBackStack<Route> {
    val valid = filterNot { route ->
        when (route) {
            Route.KeyDetail -> !signedIn || !hasKey
            Route.Logs -> !signedIn
            is Route.Profile -> route.service.personal && !signedIn || route.service == Service.Thread && !hasThread
            is Route.Login -> signedIn
            else -> false
        }
    }
    if (valid.size == size) return this
    val stack = NavBackStack(*valid.toTypedArray())
    if (signedIn) (last() as? Route.Login)?.redirectTo?.let { service ->
        val destination = Route.Profile(service)
        if (stack.first() == Route.Home(Tab.Profile)) {
            while (stack.size > 1) stack.removeAt(stack.lastIndex)
        }
        if (stack.last() != destination) stack.add(destination)
    }
    return stack
}

internal class NavigationState(
    active: MutableState<Tab> = mutableStateOf(Tab.Overview),
    val stacks: Map<Tab, NavBackStack<Route>> = Tab.entries.associateWith { NavBackStack(Route.Home(it)) },
    val handoffs: Handoffs = Handoffs(),
) {
    var selected by active
        private set
    private val stack get() = stacks.getValue(selected)
    val current get() = stack.last()
    val paired get() = current.listRoute()?.let { it == stack.getOrNull(stack.lastIndex - 1) } == true
    val canGoBack get() = stack.size > 1 || selected != Tab.Overview

    fun select(tab: Tab) {
        if (tab != Tab.Analytics) handoffs.initialLogs = null
        if (tab != Tab.Status) handoffs.initialPricing = false
        selected = tab
    }

    fun openPricing() {
        select(Tab.Status)
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
        handoffs.initialPricing = true
    }

    fun openLogs(query: LogQuery) {
        select(Tab.Analytics)
        while (stack.size > 1 && current != Route.Logs) stack.removeAt(stack.lastIndex)
        handoffs.logsRevision++
        handoffs.initialLogs = query
        open(Route.Logs)
    }

    fun showKey() {
        handoffs.keyRevision++
        open(Route.KeyDetail)
    }

    fun openService(service: Service) {
        if (service == Service.Thread) handoffs.threadRevision++
        // Selecting a sibling from the still-visible list replaces its current detail.
        if (selected == Tab.Profile && service != Service.Thread && service != Service.NewTicket) {
            while (stack.size > 1) stack.removeAt(stack.lastIndex)
        }
        if (service == Service.Thread || service == Service.NewTicket) {
            while (stack.size > 1 && current != Route.Profile(Service.Tickets)) stack.removeAt(stack.lastIndex)
        }
        open(Route.Profile(service))
    }

    fun open(route: Route) {
        if (route is Route.Home) return select(route.tab)
        if (route is Route.Document && current is Route.Document) {
            stack[stack.lastIndex] = route
            return
        }
        val index = stack.indexOf(route)
        if (index < 0) stack.add(route)
        else while (stack.lastIndex > index) stack.removeAt(stack.lastIndex)
    }

    fun back() {
        if (current == Route.Logs) handoffs.initialLogs = null
        if (stack.size > 1) stack.removeAt(stack.lastIndex) else select(Tab.Overview)
    }

    fun reconcile(signedIn: Boolean, hasKey: Boolean, hasThread: Boolean) {
        if (!signedIn) handoffs.initialLogs = null
        stacks.values.forEach { routes ->
            val valid = routes.forSession(signedIn, hasKey, hasThread)
            if (routes !== valid) {
                routes.clear()
                routes.addAll(valid)
            }
        }
    }

    @Composable
    fun entries(signedIn: Boolean, actions: PageActions, provider: (Route) -> NavEntry<Route>): List<NavEntry<Route>> {
        val decorated = stacks.mapValues { (tab, stack) ->
            key(tab) {
                val decorators = listOf(
                    rememberSaveableStateHolderNavEntryDecorator<Route>(),
                    rememberViewModelStoreNavEntryDecorator<Route>(),
                )
                // Prefix shared destinations (e.g. About) with their owning tab. Replace
                // account home entries on logout so their ViewModelStores get cleared too.
                val detail = stack.last()
                val list = detail.listRoute()?.takeIf { it == stack.getOrNull(stack.lastIndex - 1) }
                val entries = stack.map { route ->
                    val entry = provider(route)
                    val accountHome = route is Route.Home && tab != Tab.Status && signedIn
                    val id = "$tab/${entry.contentKey}/$accountHome/" + handoffs.revision(route)
                    val metadata = entry.metadata + paneMetadata(tab, list, detail, route)
                    val activeActions = actions.takeIf { selected == tab && detail == route }
                    NavEntry(route, contentKey = id, metadata = metadata) {
                        CompositionLocalProvider(LocalPageActions provides activeActions) { entry.Content() }
                    }
                }
                rememberDecoratedNavEntries(entries, decorators)
            }
        }
        val home = decorated.getValue(Tab.Overview)
        return if (selected == Tab.Overview) home else home + decorated.getValue(selected)
    }
}
