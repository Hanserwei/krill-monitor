package com.hanserwei.krill_monitor.navigation

import com.hanserwei.krill_monitor.feature.profile.License
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class NavigationTest {
    private val root = Route.Home(Tab.Overview)
    private val stack = mutableListOf<Route>(root)
    private val navigator = Navigator(stack)

    @Test
    fun tabsAreSiblingsAndBackCannotRemoveTheRoot() {
        Tab.entries.forEach { tab ->
            navigator.select(tab)
            navigator.select(tab)
            assertEquals(Route.Home(tab), stack.last())
            assertEquals(if (tab == Tab.Overview) 1 else 2, stack.size)
        }
        navigator.back()
        navigator.back()
        assertEquals(listOf(root), stack)
    }

    @Test
    fun pricingShortcutOpensThePublicTabAndDoesNotChangeItsDefaultEntry() {
        navigator.openPricing()
        assertEquals(Route.Home(Tab.Status), stack.last())
        assertEquals(true, navigator.initialPricing)
        navigator.back()
        navigator.select(Tab.Status)
        assertEquals(false, navigator.initialPricing)
    }

    @Test
    fun announcementsStackOnceAboveOverviewAndRestore() {
        repeat(2) { navigator.open(Route.Announcements) }
        assertEquals(listOf(root, Route.Announcements), stack)
        assertEquals(stack, Json.decodeFromString<List<Route>>(Json.encodeToString(stack.toList())))
        navigator.back()
        assertEquals(listOf(root), stack)
    }

    @Test
    fun keyDetailStacksOnceAndBackReturnsToTheKeyList() {
        navigator.select(Tab.Keys)
        repeat(2) { navigator.open(Route.KeyDetail) }
        assertEquals(listOf(root, Route.Home(Tab.Keys), Route.KeyDetail), stack)
        navigator.back()
        assertEquals(Route.Home(Tab.Keys), stack.last())
    }

    @Test
    fun loginAndDocumentsReturnToTheirCaller() {
        navigator.select(Tab.Keys)
        navigator.open(Route.Login)
        navigator.open(Route.Login)
        navigator.back()
        assertEquals(Route.Home(Tab.Keys), stack.last())
        navigator.open(Route.About)
        navigator.open(Route.Document(License.Mit))
        val restored = Json.decodeFromString<List<Route>>(Json.encodeToString(stack.toList()))
        assertEquals(stack, restored)
        navigator.back()
        assertEquals(Route.About, stack.last())
        navigator.select(Tab.Overview)
        assertEquals(listOf(root), stack)
    }
}
