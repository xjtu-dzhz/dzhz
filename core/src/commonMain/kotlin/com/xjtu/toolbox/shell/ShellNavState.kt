package com.xjtu.toolbox.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import top.yukonga.miuix.kmp.basic.Badge
import top.yukonga.miuix.kmp.basic.Text

/**
 * 底栏 / 侧栏共用的状态：当前在哪一页、哪一格该高亮、有没有账号角标、点了怎么办。
 *
 * 当前页与「是不是返回」按需读取（[targetOf] / [returningOf] 可以读快照状态）：切页时只有读它的
 * 底栏和页面容器重组，持有这份状态的宿主不必跟着重组。
 */
@Stable
class ShellNavState(
    val tabs: ShellTabs,
    private val targetOf: () -> ShellTarget,
    val onSelect: (ShellTab) -> Unit,
    val accountBadge: ShellAccountBadge? = null,
    private val returningOf: () -> Boolean = { false },
    /** 当前页该算作哪一格：从某一格进去的子页仍让那一格高亮（默认就是页面自己）。 */
    private val highlightOf: (ShellTarget) -> ShellTarget = { it },
) {

    constructor(
        tabs: ShellTabs,
        target: ShellTarget,
        onSelect: (ShellTab) -> Unit,
        accountBadge: ShellAccountBadge? = null,
        returning: Boolean = false,
        highlightOf: (ShellTarget) -> ShellTarget = { it },
    ) : this(tabs, { target }, onSelect, accountBadge, { returning }, highlightOf)

    val target: ShellTarget get() = targetOf()

    internal fun withVisibleTabs(ids: List<String>): ShellNavState = ShellNavState(
        ShellTabs(tabs.tabs.filter { it.id in ids }), targetOf, onSelect, accountBadge, returningOf, highlightOf,
    )

    /** 这次选中变化是返回键退回来的：切页时当前页缩回自己的按钮（见 `ShellTabZoom`）。 */
    val returning: Boolean get() = returningOf()

    /** [target] 落在的那一格；null = 不属于任何一格 ⇒ 底栏 / 侧栏一格都不高亮。 */
    val selected: ShellTab? get() = highlightOf(target).let { t -> tabs.tabs.firstOrNull { it.target == t } }

    /** [tab] 这一格上的角标；null = 不画。 */
    fun badge(tab: ShellTab): (@Composable () -> Unit)? {
        val badge = accountBadge ?: return null
        if (!tab.showsAccountBadge) return null
        val count = badge.count
        return if (count != null) {
            { Badge { Text(count.coerceAtMost(99).toString()) } }
        } else {
            { Badge() }
        }
    }
}

/** 账号角标的内容：数字（多账号，最多画到 99）或一个红点（未登录）。 */
class ShellAccountBadge private constructor(val count: Int?) {

    companion object {

        /** 多账号 → 数字；未登录 → 红点；其余（单账号且已登录）→ null（**不画角标**）。 */
        fun of(accountCount: Int, isLoggedIn: Boolean): ShellAccountBadge? = when {
            accountCount > 1 -> ShellAccountBadge(accountCount)
            !isLoggedIn -> ShellAccountBadge(null)
            else -> null
        }
    }
}
