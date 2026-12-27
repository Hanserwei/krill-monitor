package com.hanserwei.krill_monitor.feature.profile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableIntState
import com.hanserwei.krill_monitor.core.designsystem.Appearance
import com.hanserwei.krill_monitor.core.designsystem.ThemeMode
import com.hanserwei.krill_monitor.core.ui.WebPage
import com.hanserwei.krill_monitor.feature.status.StatusRepository

@Composable
internal fun ServiceScreen(
    page: Service, subTab: MutableIntState, repo: ProfileRepository?, status: StatusRepository, appearance: Appearance,
    mode: (ThemeMode) -> Unit, dynamic: (Boolean) -> Unit, web: (WebPage) -> Unit, copy: (String) -> Unit,
    navigate: (Service) -> Unit, onCreated: () -> Unit,
) {
    when (page) {
        Service.Appearance -> AppearanceScreen(appearance, mode, dynamic)
        Service.Vault -> VaultInfo()
        Service.Community -> CommunityScreen(web)
        Service.Tutorial -> TutorialScreen(repo?.tutorial, status, web, copy)
        Service.Account, Service.Alerts -> AccountScreen(requireNotNull(repo), subTab, web)
        Service.Tickets -> TicketsScreen(requireNotNull(repo).tickets, web, navigate)
        Service.NewTicket -> NewTicketScreen(requireNotNull(repo).tickets, web, onCreated)
        Service.Thread -> ThreadScreen(requireNotNull(repo).tickets, web)
        Service.Orders -> OrdersScreen(requireNotNull(repo).shop, subTab, web, copy)
        Service.Hall -> GroupList(requireNotNull(repo).shop, true, web, copy)
        Service.Family -> FamilyScreen(requireNotNull(repo).benefits, web)
        Service.Rebate -> RebateScreen(requireNotNull(repo).benefits, subTab, web, copy)
        Service.Wheel -> WheelScreen(requireNotNull(repo).benefits, web)
    }
}
