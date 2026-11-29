package com.xjtu.toolbox.desktop

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.auth.AccountType
import com.xjtu.toolbox.home.AppService
import com.xjtu.toolbox.home.AppServices
import com.xjtu.toolbox.home.ServiceCategory
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.ui.adaptive.AdaptiveCardGrid
import com.xjtu.toolbox.ui.adaptive.fullLineItem
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.preference.ArrowPreference

internal fun desktopServicesFor(accountType: AccountType): List<AppService> =
    AppServices.visibleFor(accountType).filter { it.route.id in DESKTOP_OPENABLE_ROUTE_IDS }

@Composable
internal fun DesktopServicesScreen(
    accountType: AccountType,
    bottomPadding: Dp,
    onNavigate: (AppRoute) -> Unit,
) {
    val servicesByCategory = remember(accountType) { desktopServicesFor(accountType).groupBy { it.category } }
    AdaptiveCardGrid(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 12.dp + bottomPadding),
        spacing = 4.dp,
        horizontalSpacing = 12.dp,
    ) {
        ServiceCategory.entries.forEach { category ->
            val services = servicesByCategory[category] ?: return@forEach
            fullLineItem(key = category.name, contentType = "category") { SmallTitle(category.title) }
            items(services, key = { it.route.id }, contentType = { "service" }) { service ->
                ArrowPreference(
                    title = service.title,
                    summary = service.subtitle,
                    onClick = { onNavigate(service.route) },
                )
            }
        }
    }
}
