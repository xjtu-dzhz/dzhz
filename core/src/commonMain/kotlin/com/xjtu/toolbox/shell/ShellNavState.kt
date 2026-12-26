package com.xjtu.toolbox.shell

import io.github.dzhz.ui.theme.DzhzTheme
import io.github.dzhz.ui.lists.Dot
import io.github.dzhz.ui.controls.CountBadge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable

/**
 * 底栏 / 侧栏共用的状态：当前在哪一页、哪一格该高亮、有没有账号角标、点了怎么办。
 *
 * 当前页按需读取（[targetOf] 可以读快照状态）：切页时只有读它的
 * 底栏和页面容器重组，持有这份状态的宿主不必跟着重组。
 */
@Stable
class ShellNavState(
    val tabs: ShellTabs,
    private val targetOf: () -> ShellTarget,
    val onSelect: (ShellTab) -> Unit,
    val accountBadge: ShellAccountBadge? = null,
    /** 当前页该算作哪一格：从某一格进去的子页仍让那一格高亮（默认就是页面自己）。 */
    private val highlightOf: (ShellTarget) -> ShellTarget = { it },
) {

    constructor(
        tabs: ShellTabs,
        target: ShellTarget,
        onSelect: (ShellTab) -> Unit,
        accountBadge: ShellAccountBadge? = null,
        highlightOf: (ShellTarget) -> ShellTarget = { it },
    ) : this(tabs, { target }, onSelect, accountBadge, highlightOf)

    val target: ShellTarget get() = targetOf()

    /** [target] 落在的那一格；null = 不属于任何一格 ⇒ 底栏 / 侧栏一格都不高亮。 */
    val selected: ShellTab? get() = highlightOf(target).let { t -> tabs.tabs.firstOrNull { it.target == t } }

    /** [tab] 这一格上的角标；null = 不画。 */
    fun badge(tab: ShellTab): (@Composable () -> Unit)? {
        val badge = accountBadge ?: return null
        if (!tab.showsAccountBadge) return null
        val count = badge.count
        return if (count != null) {
            { CountBadge(count, accent = DzhzTheme.colors.danger) }
        } else {
            { Dot(DzhzTheme.colors.danger) }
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
