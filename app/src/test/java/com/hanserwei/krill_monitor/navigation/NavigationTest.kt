package com.hanserwei.krill_monitor.navigation

import androidx.compose.material3.adaptive.layout.PaneScaffoldDirective
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass
import com.hanserwei.krill_monitor.feature.analytics.LogQuery
import com.hanserwei.krill_monitor.feature.profile.License
import com.hanserwei.krill_monitor.feature.profile.Service
import java.time.Instant
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class NavigationTest {
    private val root = Route.Home(Tab.Overview)
    private val navigator = NavigationState()
    private val stack get() = navigator.stacks.getValue(navigator.selected).toList()

    @Test
    fun everyTabRetainsItsRoutesAndBackExitsViaOverview() {
        Tab.entries.forEach { tab ->
            navigator.select(tab)
            navigator.select(tab)
            assertEquals(listOf(Route.Home(tab)), stack)
            repeat(2) { navigator.open(Route.About) }
            navigator.open(Route.Document(License.Mit))
        }
        Tab.entries.reversed().forEach { tab ->
            navigator.select(tab)
            assertEquals(listOf(Route.Home(tab), Route.About, Route.Document(License.Mit)), stack)
            navigator.back()
            assertEquals(Route.About, navigator.current)
            navigator.back()
            assertEquals(Route.Home(tab), navigator.current)
            navigator.back()
            assertEquals(Tab.Overview, navigator.selected)
        }
        assertEquals(listOf(root), stack)
        assertEquals(false, navigator.canGoBack)
    }

    @Test
    fun shortcutsCannotReplayOrSerializeQueries() {
        navigator.openPricing()
        assertEquals(Route.Home(Tab.Status), navigator.current)
        assertEquals(true, navigator.handoffs.initialPricing)
        navigator.back()
        navigator.select(Tab.Status)
        assertEquals(false, navigator.handoffs.initialPricing)
        val query = LogQuery.today(Instant.EPOCH, 123456789L).copy(model = "private-model")
        navigator.openLogs(query)
        assertEquals(query, navigator.handoffs.initialLogs)
        assertEquals(listOf(Route.Home(Tab.Analytics), Route.Logs), stack)
        val encoded = Json.encodeToString(stack)
        assertEquals(false, encoded.contains("123456789") || encoded.contains("private-model"))
        navigator.back()
        assertEquals(null, navigator.handoffs.initialLogs)
        assertEquals(Route.Home(Tab.Analytics), navigator.current)
    }

    @Test
    fun loginRedirectSurvivesRestorationAndIsConsumedOnce() {
        navigator.select(Tab.Profile)
        repeat(2) { navigator.open(Route.Login(Service.Tickets)) }
        assertEquals(stack, Json.decodeFromString<List<Route>>(Json.encodeToString(stack)))
        navigator.reconcile(false, false, false)
        assertEquals(Route.Login(Service.Tickets), navigator.current)
        repeat(2) { navigator.reconcile(true, false, false) }
        assertEquals(listOf(Route.Home(Tab.Profile), Route.Profile(Service.Tickets)), stack)
        navigator.open(Route.Profile(Service.Thread))
        navigator.reconcile(true, false, true)
        assertEquals(Route.Profile(Service.Thread), navigator.current)
        navigator.reconcile(true, false, false)
        assertEquals(Route.Profile(Service.Tickets), navigator.current)
    }

    @Test
    fun keyDetailSurvivesRotationButCannotRestoreWithoutSelection() {
        navigator.select(Tab.Keys)
        repeat(2) { navigator.open(Route.KeyDetail) }
        navigator.reconcile(true, true, false)
        assertEquals(listOf(Route.Home(Tab.Keys), Route.KeyDetail), stack)
        navigator.reconcile(true, false, false)
        assertEquals(listOf(Route.Home(Tab.Keys)), stack)
    }

    @Test
    fun logoutSanitizesInactiveStacksAndKeepsPublicPages() {
        navigator.open(Route.Announcements)
        navigator.select(Tab.Profile)
        navigator.open(Route.Profile(Service.Appearance))
        navigator.open(Route.Profile(Service.Tickets))
        navigator.select(Tab.Keys)
        navigator.open(Route.KeyDetail)
        navigator.openLogs(LogQuery.today(Instant.EPOCH))
        navigator.reconcile(false, true, true)
        assertEquals(null, navigator.handoffs.initialLogs)
        assertEquals(Route.Home(Tab.Analytics), navigator.current)
        navigator.select(Tab.Keys)
        assertEquals(Route.Home(Tab.Keys), navigator.current)
        navigator.select(Tab.Profile)
        assertEquals(Route.Profile(Service.Appearance), navigator.current)
        navigator.select(Tab.Overview)
        assertEquals(Route.Announcements, navigator.current)
    }

    @Test
    fun serviceRoutesOnlySerializeScreenNames() {
        navigator.select(Tab.Profile)
        for (service in Service.entries) {
            navigator.open(Route.Profile(service))
            assertEquals(stack, Json.decodeFromString<List<Route>>(Json.encodeToString(stack)))
            navigator.back()
            assertEquals(Route.Home(Tab.Profile), navigator.current)
        }
    }

    @Test
    fun everyTabHistoryRoundTripsWithoutSerializingTheHandoffs() {
        navigator.open(Route.Announcements)
        navigator.select(Tab.Keys)
        navigator.open(Route.Login())
        navigator.select(Tab.Profile)
        navigator.open(Route.Login(Service.Tickets))
        navigator.openLogs(LogQuery.today(Instant.EPOCH, 9823675L).copy(model = "sensitive"))
        val histories = navigator.stacks.mapValues { TabHistory(it.value) }
        val saved = Json.encodeToString(histories)
        assertEquals(false, saved.contains("9823675") || saved.contains("sensitive"))
        val restored = Json.decodeFromString<Map<Tab, TabHistory>>(saved)
        Tab.entries.forEach { tab ->
            assertEquals(navigator.stacks.getValue(tab).toList(), restored.getValue(tab).routes.toList())
        }
    }

    @Test
    fun changingTheSelectionReplacesTheDetailStoreButNotItsHistory() {
        navigator.select(Tab.Keys)
        navigator.showKey()
        val first = navigator.handoffs.keyRevision
        navigator.showKey()
        assertEquals(first + 1, navigator.handoffs.keyRevision)
        assertEquals(2, stack.size)
        navigator.select(Tab.Profile)
        navigator.openService(Service.Tickets)
        navigator.openService(Service.Thread)
        val previous = navigator.handoffs.threadRevision
        navigator.openService(Service.Thread)
        assertEquals(previous + 1, navigator.handoffs.threadRevision)
        assertEquals(3, stack.size)
        navigator.back()
        assertEquals(Route.Profile(Service.Tickets), navigator.current)
    }

    @Test
    fun horizontalHingeKeepsListBelowTheFoldAndReturnsToOnePaneForTheKeyboard() {
        val directive = PaneScaffoldDirective(
            maxHorizontalPartitions = 2, horizontalPartitionSpacerSize = 12.dp,
            maxVerticalPartitions = 1, verticalPartitionSpacerSize = 0.dp,
            defaultPanePreferredWidth = 360.dp, defaultPanePreferredHeight = 420.dp, excludedBounds = emptyList(),
        )
        val pane = Pane(true, 820.dp, directive, HorizontalHinge(400.dp, 420.dp))
        val content = pane.contentDirective(80.dp, false)
        assertEquals(1, content.maxHorizontalPartitions)
        assertEquals(2, content.maxVerticalPartitions)
        val listTop = 820.dp - content.defaultPanePreferredHeight
        assertEquals(true, listTop >= 420.dp)
        assertEquals(400.dp, listTop - content.verticalPartitionSpacerSize)
        assertEquals(1, pane.contentDirective(80.dp, true).maxVerticalPartitions)
    }

    @Test
    fun mediumAndLargerWindowsKeepTheRail() {
        assertEquals(false, WindowSizeClass(0, 480).useRail())
        assertEquals(true, WindowSizeClass(600, 480).useRail())
        assertEquals(true, WindowSizeClass(840, 0).useRail())
    }

    @Test
    fun adjacentListAndDetailRoutesSupportNestedAndSiblingSelections() {
        navigator.select(Tab.Profile)
        navigator.openService(Service.Account)
        assertEquals(true, navigator.paired)
        navigator.openService(Service.Tickets)
        assertEquals(2, stack.size)
        assertEquals(true, navigator.paired)
        navigator.openService(Service.Thread)
        assertEquals(Route.Profile(Service.Tickets), navigator.current.listRoute())
        assertEquals(true, navigator.paired)
        navigator.back()
        assertEquals(Route.Profile(Service.Tickets), navigator.current)
        navigator.select(Tab.Keys)
        navigator.open(Route.KeyDetail)
        assertEquals(true, navigator.paired)
        navigator.select(Tab.Overview)
        navigator.open(Route.About)
        navigator.open(Route.Document(License.Mit))
        navigator.open(Route.Document(License.Apache))
        assertEquals(true, navigator.paired)
        assertEquals(Route.Document(License.Apache), navigator.current)
        navigator.back()
        assertEquals(Route.About, navigator.current)
    }
}
