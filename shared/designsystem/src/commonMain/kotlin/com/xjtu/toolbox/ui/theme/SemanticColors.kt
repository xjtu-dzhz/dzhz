package com.xjtu.toolbox.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/** 状态文字或图标及其容器。 */
@Immutable
data class SemanticColor(val foreground: Color, val container: Color)

/** 成功、提醒、危险和信息状态的配色，跟随应用的深浅主题。 */
@Immutable
class SemanticColors private constructor(
    val success: SemanticColor,
    val warning: SemanticColor,
    val danger: SemanticColor,
    val info: SemanticColor,
) {
    companion object {
        private val light = SemanticColors(
            success = SemanticColor(Color(0xFF206237), Color(0xFFDDEFE2)),
            warning = SemanticColor(Color(0xFF814500), Color(0xFFFFF0DC)),
            danger = SemanticColor(Color(0xFFA52332), Color(0xFFFBE4E6)),
            info = SemanticColor(Color(0xFF1B518C), Color(0xFFE2EEFA)),
        )
        private val dark = SemanticColors(
            success = SemanticColor(Color(0xFF93D8A4), Color(0xFF173A28)),
            warning = SemanticColor(Color(0xFFFFC27D), Color(0xFF473013)),
            danger = SemanticColor(Color(0xFFFFABB2), Color(0xFF482029)),
            info = SemanticColor(Color(0xFF9DC9FF), Color(0xFF173555)),
        )

        val current: SemanticColors
            @Composable get() = forTheme(LocalIsDarkTheme.current)

        internal fun forTheme(darkTheme: Boolean): SemanticColors = if (darkTheme) dark else light
    }
}
