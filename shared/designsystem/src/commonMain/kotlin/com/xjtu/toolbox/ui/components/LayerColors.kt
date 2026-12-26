package com.xjtu.toolbox.ui.components

import androidx.compose.foundation.LocalIndication
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.xjtu.toolbox.ui.theme.LocalIsDarkTheme
import top.yukonga.miuix.kmp.theme.Colors
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 一层层往上叠的底色，都取自主题（见 `withClearLight`、`withDeepDark`），在面板、对话框里自动跟着 [OnSheet] 走。 */
object LayerColors {
    /** 面板、对话框的底：浅色和页面同一个浅灰，里面放白卡片；深色和卡片同一级，里面的再亮一级（见 [OnSheet]）。 */
    val sheet: Color
        @Composable get() = if (LocalIsDarkTheme.current) MiuixTheme.colorScheme.background else MiuixTheme.colorScheme.surface

    /** 页面、面板里一块内容的底。 */
    val card: Color
        @Composable get() = MiuixTheme.colorScheme.surfaceContainer

    /** 次要按钮的底。 */
    val button: Color
        @Composable get() = MiuixTheme.colorScheme.secondaryVariant
}

private val LocalOnSheet = staticCompositionLocalOf { false }

/**
 * 面板、对话框里的内容包在里面。深色下面板的底和页面上的卡片是同一级，里面的卡片、按钮、输入框得整体再亮一级才分得开；
 * 浅色的面板和页面同底，不用动。面板里再开对话框不会亮两次。
 */
@Composable
fun OnSheet(content: @Composable () -> Unit) {
    if (LocalOnSheet.current || !LocalIsDarkTheme.current) {
        content()
        return
    }
    val scheme = MiuixTheme.colorScheme
    val sheet = LayerColors.sheet
    val lifted = remember(scheme, sheet) { scheme.lifted(sheet) }
    // MiuixTheme 会把按压反馈一并换回它自己的，接着用外面那份
    val indication = LocalIndication.current
    MiuixTheme(colors = lifted, textStyles = MiuixTheme.textStyles) {
        CompositionLocalProvider(LocalOnSheet provides true, LocalIndication provides indication, content = content)
    }
}

private fun Colors.lifted(sheet: Color): Colors = copy(
    surface = sheet,
    surfaceVariant = surfaceContainerHigh,
    surfaceContainer = surfaceContainerHigh,
    surfaceContainerHigh = surfaceContainerHighest,
    surfaceContainerHighest = lerp(surfaceContainerHighest, onSurface, 0.07f),
    secondaryVariant = surfaceContainerHighest,
    secondaryContainer = surfaceContainerHighest,
    secondaryContainerVariant = lerp(surfaceContainerHighest, onSurface, 0.07f),
)
