package com.hanserwei.krill_monitor.navigation

import androidx.navigation3.runtime.NavKey
import com.hanserwei.krill_monitor.feature.analytics.LogQuery
import com.hanserwei.krill_monitor.feature.profile.License
import com.hanserwei.krill_monitor.feature.profile.Service
import kotlinx.serialization.Serializable

@Serializable
internal enum class Tab { Overview, Analytics, Keys, Status, Profile }

@Serializable
internal sealed interface Route : NavKey {
    @Serializable data class Home(val tab: Tab) : Route
    @Serializable data class Profile(val service: Service) : Route
    @Serializable data object KeyDetail : Route
    @Serializable data object Login : Route
    @Serializable data object Announcements : Route
    @Serializable data object About : Route
    @Serializable data class Document(val license: License) : Route
}

/** Root is always Overview. A tab is a sibling, while login and documents stack above it. */
internal class Navigator(private val stack: MutableList<Route>) {
    // A login-scoped handoff only. Neither the ID nor any filters enter the serialized stack.
    var initialLogs: LogQuery? = null
        private set

    var initialPricing = false
        private set

    fun openPricing() {
        select(Tab.Status)
        initialPricing = true
    }

    fun openLogs(query: LogQuery) {
        select(Tab.Analytics)
        initialLogs = query
    }

    fun select(tab: Tab) {
        val target = Route.Home(tab)
        if (stack.last() == target) return
        initialLogs = null
        initialPricing = false
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
        if (tab != Tab.Overview) stack.add(target)
    }

    fun open(route: Route) {
        if (route is Route.Home) select(route.tab)
        else if (stack.last() != route) stack.add(route)
    }

    fun back() {
        if (stack.last() == Route.Home(Tab.Status)) initialPricing = false
        if (stack.last() == Route.Home(Tab.Analytics)) initialLogs = null
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }
}
