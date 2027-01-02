package com.xjtu.toolbox.mobile

import com.xjtu.toolbox.home.AppService
import com.xjtu.toolbox.home.ServiceCategory
import com.xjtu.toolbox.auth.AccountType
import com.xjtu.toolbox.nav.AppRoute
import kotlin.test.Test
import kotlin.test.assertEquals

class MobileQuickRoutesTest {

    @Test
    fun quickPinsPreserveUserOrderAndFilterUnavailableServices() {
        val web = AppService(AppRoute.PluginWeb("enabled"), "web", "", ServiceCategory.TOOL, pluginPage = true)
        val hidden = web.copy(route = AppRoute.PluginWeb("hidden"), showOnHome = false)
        val other = web.copy(route = AppRoute.PluginWeb("other"), audience = AccountType.POSTGRADUATE)
        val blocked = web.copy(route = AppRoute.PluginWeb("blocked"))
        val plugins = listOf(web, hidden, other, blocked)
        val keys = listOf(
            web.route.id, AppRoute.Coupon.id, AppRoute.CampusCard.id, hidden.route.id,
            other.route.id, blocked.route.id, AppRoute.Agent.id,
        )
        val openable = keys.toSet() - blocked.route.id
        fun pins(services: List<AppService>, enabled: Boolean) =
            mobileQuickRoutes(keys, AccountType.UNDERGRADUATE, services, openable, enabled)
        assertEquals(listOf(web.route, AppRoute.CampusCard), pins(plugins, false))
        assertEquals(listOf(AppRoute.CampusCard, AppRoute.Agent), pins(emptyList(), true))
    }

    @Test
    fun editingKeepsPluginPinsThatAreNotShownNow() {
        val page = AppRoute.Plugin("plugin.study", "overview")
        val saved = listOf(AppRoute.CampusCard.id, page.id, AppRoute.Library.id)
        val edit = mergeHomePins(saved, listOf(AppRoute.CampusCard, AppRoute.Library), listOf(AppRoute.Library))
        assertEquals(listOf(AppRoute.Library.id, page.id), edit.ids)
        assertEquals(setOf(AppRoute.CampusCard.id), edit.removedIds)
    }
}
