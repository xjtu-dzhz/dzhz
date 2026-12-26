package com.xjtu.toolbox.shell

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 导航画成哪一种：屏形状 × 界面风格的结论（纯枚举，可单测）。 */
enum class ShellForm {
    /** 经典底栏（`NavigationBar`）：界面风格选「经典」，或画不出玻璃时。 */
    CLASSIC_BAR,

    /** 玻璃胶囊底栏。 */
    GLASS_BAR,

    /** 停在一侧下角的竖向胶囊，宽屏用；选「经典」时同一个胶囊画实底。 */
    SIDE_BAR,
}

/** 玻璃底栏胶囊的高度。 */
val GLASS_BAR_HEIGHT = 56.dp

fun shellForm(isWide: Boolean, glass: Boolean): ShellForm = when {
    isWide -> ShellForm.SIDE_BAR
    glass -> ShellForm.GLASS_BAR
    else -> ShellForm.CLASSIC_BAR
}

/** 浮着的底栏一共占掉多少高度：各页滚动内容末尾要留出这么多，否则最后一行被压住。经典底栏自己占地方，侧栏不在底下。 */
fun ShellForm.bottomReserve(bottomInset: Dp): Dp = when (this) {
    // 底栏的下空隙是 16dp + tappableElement（无导航条时 24dp），再叠导航条取上限，末尾内容一定滚得到胶囊之上
    ShellForm.GLASS_BAR -> GLASS_BAR_HEIGHT + 24.dp + bottomInset
    ShellForm.CLASSIC_BAR, ShellForm.SIDE_BAR -> 0.dp
}
