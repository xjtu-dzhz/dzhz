package com.xjtu.toolbox.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private enum class ServiceAccent(val light: Color, val dark: Color) {
    Blue(Color(0xFF2450B2), Color(0xFFA8C3FF)),
    Teal(Color(0xFF08675F), Color(0xFF71D5C7)),
    Green(Color(0xFF25653B), Color(0xFF8CD7A4)),
    Purple(Color(0xFF653E9F), Color(0xFFC7ADFF)),
    Rose(Color(0xFF913B5D), Color(0xFFFFA9C5)),
    Amber(Color(0xFF81500C), Color(0xFFF5C77B)),
    Slate(Color(0xFF465667), Color(0xFFB6C7DA)),
}

/**
 * 插件页自己声明的颜色（清单里的 `pages[].iconColor`，`#RRGGBB`）。
 * 解析不了就返回 null，调用方退回默认色。
 */
fun serviceColorOverride(hex: String): Color? {
    val text = hex.trim().removePrefix("#")
    if (text.length != 6) return null
    val rgb = text.toLongOrNull(16) ?: return null
    return Color(0xFF000000L or rgb)
}

/** 功能入口的分组配色。通知公告使用语义红色。 */
@Composable
fun serviceColor(key: String): Color = serviceColor(key, LocalIsDarkTheme.current)

internal fun serviceColor(key: String, darkTheme: Boolean): Color {
    if (key == "notification") return SemanticColors.forTheme(darkTheme).danger.foreground
    val accent = when {
        key.startsWith("plugin-web/") -> ServiceAccent.Blue
        key.startsWith("plugin/") -> ServiceAccent.Amber
        else -> when (key) {
            "schedule", "empty_room", "lms", "transcript", "yellow_page" -> ServiceAccent.Blue
            "school_course", "iclassface", "payment_code", "school_calendar", "venue", "fitness", "agent" ->
                ServiceAccent.Teal
            "campus_card" -> ServiceAccent.Green
            "jwapp_score", "judge" -> ServiceAccent.Purple
            "jiaocai", "jiaocai1", "schedule_match" -> ServiceAccent.Rose
            "library", "coupon", "community", "games" -> ServiceAccent.Amber
            else -> ServiceAccent.Slate
        }
    }
    return if (darkTheme) accent.dark else accent.light
}
