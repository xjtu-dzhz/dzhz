package com.xjtu.toolbox.shell

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.ui.WindowSize
import com.xjtu.toolbox.ui.glass.GLASS_BAR_HEIGHT
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 壳模型（[ShellTab] / [ShellTabs] / [ShellNavState] / [ShellLayout] / [ShellLaunchLayer]）。 */
class ShellModelTest {

    private fun tab(id: String, target: ShellTarget = ShellTarget.Custom(id), badge: Boolean = false) = ShellTab(
        id = id,
        label = id,
        icon = Icons.Filled.Home,
        target = target,
        showsAccountBadge = badge,
    )

    // 与 `:app` 的 BottomTab 同序：首页 / 日程 / 屁岱 / 学辅 / 我的（角标在最后那一格）
    private val tabs = ShellTabs(
        listOf(
            tab("HOME"),
            tab("COURSES"),
            tab("PIDAI"),
            tab("TOOLS"),
            tab("PROFILE", badge = true),
        ),
    )

    /** 桌面那一份 tab 集合的形状（最后一格是「全部」）：钉「非 tab 路由不高亮任何一格」用它。 */
    private val routeTabs = ShellTabs(
        listOf(
            tab("home", ShellTarget.App(AppRoute.Main)),
            tab("all", ShellTarget.AllPages),
        ),
    )

    // ── tab 集合语义 ──

    @Test
    fun `集合按 id 反查并保住顺序`() {
        assertEquals(listOf("HOME", "COURSES", "PIDAI", "TOOLS", "PROFILE"), tabs.ids)
        assertEquals(5, tabs.size)
        assertEquals("HOME", tabs.first.id)
        assertEquals(2, tabs.indexOf("PIDAI"))
        assertEquals("TOOLS", tabs.byId("TOOLS")?.id)
        assertEquals("TOOLS", tabs[3].id)
    }

    @Test
    fun `认不出的 id 返回 null 与负序号（端上自己决定退到哪一格）`() {
        assertNull(tabs.byId("PIDAI_V2"))
        assertNull(tabs.byId(null))
        assertEquals(-1, tabs.indexOf("PIDAI_V2"))
    }

    @Test
    fun `空集合与重复 id 都是构造错误`() {
        assertFailsWith<IllegalArgumentException> { ShellTabs(emptyList()) }
        assertFailsWith<IllegalArgumentException> { ShellTabs(listOf(tab("A"), tab("A"))) }
    }

    // ── 选中态 ──

    @Test
    fun `当前页落在某一格上就高亮那一格`() {
        val nav = ShellNavState(tabs = tabs, target = ShellTarget.Custom("HOME"), onSelect = {})
        assertEquals("HOME", nav.selected?.id)
        val known = ShellNavState(tabs = tabs, target = ShellTarget.Custom("TOOLS"), onSelect = {})
        assertEquals("TOOLS", known.selected?.id)
    }

    @Test
    fun `非 tab 路由不高亮任何一格`() {
        // 不属于底栏任何一格的路由不能被画成第一格高亮。
        val offTab = ShellNavState(tabs = routeTabs, target = ShellTarget.App(AppRoute.Fitness), onSelect = {})
        assertNull(offTab.selected)
        // 一格都不高亮时序号是 -1（底栏 / 侧栏按它判「没有一格是选中态」）
        assertEquals(-1, routeTabs.indexOf(offTab.selected?.id))

        // 落在某一格上、以及落在「全部」那一格上，高亮的就还是它
        assertEquals("home", ShellNavState(routeTabs, ShellTarget.App(AppRoute.Main), {}).selected?.id)
        assertEquals("all", ShellNavState(routeTabs, ShellTarget.AllPages, {}).selected?.id)
    }

    @Test
    fun `按需读取的当前页随来源变化，同一份状态不必重建`() {
        var current: ShellTarget = ShellTarget.Custom("HOME")
        var back = false
        val nav = ShellNavState(tabs, targetOf = { current }, onSelect = {}, returningOf = { back })
        assertEquals("HOME", nav.selected?.id)
        assertFalse(nav.returning)
        current = ShellTarget.Custom("PIDAI")
        back = true
        assertEquals("PIDAI", nav.selected?.id)
        assertTrue(nav.returning)
    }

    // ── 账号角标（多账号数字 / 未登录红点 / 单账号不画）──

    @Test
    fun `角标内容按账号数与登录态分档`() {
        assertEquals(3, ShellAccountBadge.of(accountCount = 3, isLoggedIn = true)?.count)
        assertNull(ShellAccountBadge.of(accountCount = 1, isLoggedIn = false)?.count)
        assertEquals(2, ShellAccountBadge.of(accountCount = 2, isLoggedIn = false)?.count)
        assertNull(ShellAccountBadge.of(accountCount = 1, isLoggedIn = true))
        assertNull(ShellAccountBadge.of(accountCount = 0, isLoggedIn = true))
    }

    @Test
    fun `只有标了角标的那一格才画`() {
        val badge = ShellAccountBadge.of(accountCount = 2, isLoggedIn = true)
        val nav = ShellNavState(tabs = tabs, target = ShellTarget.Custom("HOME"), onSelect = {}, accountBadge = badge)
        // 没有角标内容时一格都不画
        val bare = ShellNavState(tabs = tabs, target = ShellTarget.Custom("HOME"), onSelect = {})
        assertNull(bare.badge(tabs.byId("PROFILE")!!))
        // 有角标内容时只有那一格画（其余四格仍然不画）
        assertNotNull(nav.badge(tabs.byId("PROFILE")!!))
        tabs.tabs.filter { it.id != "PROFILE" }.forEach { assertNull(nav.badge(it)) }
    }

    // ── 当前页那一层（ShellPage / ShellPageHost）──

    @Test
    fun `当前页不属于任何一格时交给 page 的仍然是当前页`() {
        val nav = ShellNavState(tabs = routeTabs, target = ShellTarget.App(AppRoute.Fitness), onSelect = {})
        assertEquals(ShellTarget.App(AppRoute.Fitness), nav.currentShellPage().target)
        assertNull(nav.currentShellPage().tab)
    }

    @Test
    fun `Custom 页也能进 page`() {
        // 端自己的页（不属于共享路由表、也不落在任何一格上）同样要有渲染入口
        val only = ShellNavState(tabs = routeTabs, target = ShellTarget.Custom("desktop_only"), onSelect = {})
        assertEquals(ShellTarget.Custom("desktop_only"), only.currentShellPage().target)
        assertNull(only.currentShellPage().tab)

        // 落在某一格上时两样都给：`page` 按格认屏（`:app`）或按路由认屏（桌面）都拿得到判据
        val onTab = ShellNavState(tabs = routeTabs, target = ShellTarget.AllPages, onSelect = {})
        assertEquals(ShellTarget.AllPages, onTab.currentShellPage().target)
        assertEquals("all", onTab.currentShellPage().tab?.id)
    }

    @Test
    fun `哪一种摆法由端上说（不属于任何一格时退回只画当前页）`() {
        val onTab = ShellNavState(tabs = routeTabs, target = ShellTarget.App(AppRoute.Main), onSelect = {})
        assertTrue(onTab.keepsVisitedTabPages(ShellPageHost.VISITED_TABS))
        assertFalse(onTab.keepsVisitedTabPages(ShellPageHost.CURRENT_ONLY))

        val offTab = ShellNavState(tabs = routeTabs, target = ShellTarget.App(AppRoute.Fitness), onSelect = {})
        // 不属于任何一格时不能走 tab 宿主：那一档没一格是 active，画出来是一张全空的页
        assertFalse(offTab.keepsVisitedTabPages(ShellPageHost.VISITED_TABS))
        assertFalse(offTab.keepsVisitedTabPages(ShellPageHost.CURRENT_ONLY))
    }

    // ── 形态学（屏形状 × 界面风格）──

    @Test
    fun `形态判据`() {
        // 未启用右下悬浮的宿主继续用左侧栏。
        assertEquals(ShellForm.RAIL, shellForm(isWide = true, windowSize = WindowSize.Compact, glass = true))
        assertEquals(ShellForm.RAIL, shellForm(isWide = true, windowSize = WindowSize.Expanded, glass = false))
        // 手机竖屏 + 玻璃 = 玻璃胶囊；平板竖屏 + 玻璃 = miuix 悬浮胶囊
        assertEquals(ShellForm.GLASS_BAR, shellForm(isWide = false, windowSize = WindowSize.Compact, glass = true))
        assertEquals(ShellForm.FLOATING_PILL, shellForm(isWide = false, windowSize = WindowSize.Medium, glass = true))
        // 经典风格：任何竖屏都是 miuix 经典底栏
        assertEquals(ShellForm.CLASSIC_BAR, shellForm(isWide = false, windowSize = WindowSize.Compact, glass = false))
        assertEquals(ShellForm.CLASSIC_BAR, shellForm(isWide = false, windowSize = WindowSize.Expanded, glass = false))
        assertEquals(ShellForm.GLASS_RAIL, shellForm(true, WindowSize.Medium, true, wideGlassRail = true))
        assertEquals(ShellForm.GLASS_RAIL, shellForm(true, WindowSize.Expanded, false, wideGlassRail = true))
        assertEquals(ShellForm.GLASS_BAR, shellForm(false, WindowSize.Compact, true, wideGlassRail = true))
        assertEquals(ShellForm.FLOATING_PILL, shellForm(false, WindowSize.Medium, true, wideGlassRail = true))
    }

    @Test
    fun `悬浮栏与气泡在同一块安全区域`() {
        val safe = Rect(16f, 24f, 784f, 576f)
        fun pane(fold: Rect?) = floatingRailPane(safe, fold, minWidth = 228f, minHeight = 92f)
        assertEquals(safe, pane(null))
        assertEquals(safe.copy(left = 408f), pane(Rect(392f, 0f, 408f, 600f)))
        assertEquals(
            safe.copy(right = 392f),
            floatingRailPane(safe, Rect(392f, 0f, 408f, 600f), 228f, 92f, onRight = false),
        )
        assertEquals(safe.copy(right = 652f), pane(Rect(652f, 0f, 666f, 600f)))
        assertEquals(safe.copy(top = 310f), pane(Rect(0f, 290f, 800f, 310f)))
        assertEquals(safe.copy(bottom = 520f), pane(Rect(0f, 520f, 800f, 540f)))
        assertEquals(safe.copy(bottom = 560f), pane(Rect(0f, 560f, 800f, 590f)))
    }

    @Test
    fun `滑块松手吸附最近的格子`() {
        assertEquals(0, railIndex(-20f, 60f, 4))
        assertEquals(1, railIndex(70f, 60f, 4))
        assertEquals(2, railIndex(170f, 60f, 4))
        assertEquals(3, railIndex(280f, 60f, 4))
    }

    @Test
    fun `正文避开胶囊和完全探出的小岱`() {
        val direction = LayoutDirection.Ltr
        val safe = PaddingValues.Absolute(left = 7.dp, right = 10.dp, bottom = 24.dp)
        val right = wideRailForegroundPadding(safe, direction, 28.dp, 36.dp, onRight = true, hasAccessory = true)
        assertEquals(7.dp, right.calculateLeftPadding(direction))
        assertEquals(184.dp, right.calculateRightPadding(direction))
        assertEquals(24.dp, right.calculateBottomPadding())

        val left = wideRailForegroundPadding(safe, direction, 28.dp, 36.dp, onRight = false, hasAccessory = true)
        assertEquals(176.dp, left.calculateLeftPadding(direction))
        assertEquals(10.dp, left.calculateRightPadding(direction))
    }

    @Test
    fun `底栏占位与槽位补偿`() {
        val glassBar = ShellLayout(ShellForm.GLASS_BAR, glass = true, bottomInset = 24.dp)
        assertTrue(glassBar.glassBarPresent)
        // 占位取 COUI 下空隙上限 24dp + 导航条
        assertEquals(GLASS_BAR_HEIGHT + 24.dp + 24.dp, glassBar.bottomBarReserve)
        // 塞进 floatingToolbar 槽位时要扣掉 miuix 私有的 4dp
        assertEquals(28.dp, glassBar.glassBarSlotBottomPadding)
        assertEquals(0.dp, glassBar.bottomBarSlotOffsetY)

        // 手势条（量不到导航条）：槽位空隙变成 20dp，占位仍是 24dp
        val noInset = ShellLayout(ShellForm.GLASS_BAR, glass = true, bottomInset = 0.dp)
        assertEquals(GLASS_BAR_HEIGHT + 24.dp, noInset.bottomBarReserve)
        assertEquals(16.dp, noInset.glassBarSlotBottomPadding)

        // 悬浮胶囊：本体 52 + 26 + inset（没有导航条时 36）
        val pill = ShellLayout(ShellForm.FLOATING_PILL, glass = true, bottomInset = 24.dp)
        assertEquals(FLOATING_BAR_HEIGHT + 26.dp + 24.dp, pill.bottomBarReserve)
        assertEquals(4.dp, pill.bottomBarSlotOffsetY)
        assertEquals(FLOATING_BAR_HEIGHT + 36.dp, ShellLayout(ShellForm.FLOATING_PILL, true, 0.dp).bottomBarReserve)

        // 经典底栏由 Scaffold 的 bottomBar 让位、侧栏不吃浮空占位 ⇒ 都是 0
        assertEquals(0.dp, ShellLayout(ShellForm.CLASSIC_BAR, false, 24.dp).bottomBarReserve)
        assertEquals(0.dp, ShellLayout(ShellForm.RAIL, true, 24.dp).bottomBarReserve)
        val wideRail = ShellLayout(ShellForm.GLASS_RAIL, true, 24.dp)
        assertEquals(72.dp, wideRail.bottomBarReserve)
        assertFalse(wideRail.glassBarPresent)
    }

    // ── 冷启动弹层的优先级 ──

    @Test
    fun `冷启动同一刻只弹一层，公告优先`() {
        assertNull(ShellLaunchLayer.layer(bulletin = false, update = false, changelog = false))
        assertEquals(ShellLaunchLayer.CHANGELOG, ShellLaunchLayer.layer(false, false, true))
        assertEquals(ShellLaunchLayer.UPDATE, ShellLaunchLayer.layer(false, true, true))
        assertEquals(ShellLaunchLayer.BULLETIN, ShellLaunchLayer.layer(true, true, true))
    }

    // ── 导航模型 ──

}
