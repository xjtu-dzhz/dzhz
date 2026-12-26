package com.xjtu.toolbox.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.xjtu.toolbox.nav.AppPageMotion
import com.xjtu.toolbox.platform.FollowingBackHandler
import kotlin.math.abs
import kotlin.math.roundToInt

/** 页面里自己管的下一级（设置的分类、关于里的各页）：开没开，和此刻盖住了多少。 */
@Stable
class PageLevel internal constructor(open: Boolean) {
    internal var open by mutableStateOf(open)
    internal val slide = Animatable(if (open) 1f else 0f)

    /** 0 = 还没进来，1 = 完全盖住。绘制阶段读。 */
    val cover: Float get() = slide.value
}

@Composable
fun rememberPageLevel(open: Boolean): PageLevel {
    val level = remember { PageLevel(open) }
    level.open = open
    LaunchedEffect(open) { level.settle() }
    return level
}

/** 走完剩下的路：和压栈打开子页同一条曲线，已经被手指拉过一截的按剩下的路程缩短。 */
private suspend fun PageLevel.settle() {
    val target = if (open) 1f else 0f
    val left = abs(target - slide.value)
    if (left == 0f) return
    slide.animateTo(target, tween((AppPageMotion.DurationMillis * left).roundToInt().coerceAtLeast(120), easing = AppPageMotion.Easing))
}

/**
 * 下一级的页面：从右侧整屏滑进来，返回手势拉着时跟着手指走。退场滑完才离开组合，
 * 所以 [content] 要能画出关掉之前的那一页。
 */
@Composable
fun PageLevelContent(level: PageLevel, onBack: () -> Unit, content: @Composable () -> Unit) {
    val present by remember(level) { derivedStateOf { level.open || level.cover > 0f } }
    if (!present) return
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    FollowingBackHandler(
        enabled = level.open,
        onProgress = { level.slide.snapTo(1f - it) },
        onCancel = { level.settle() },
        onBack = onBack,
    )
    Box(Modifier.fillMaxSize().graphicsLayer { translationX = (if (rtl) -1f else 1f) * (1f - level.cover) * size.width }) { content() }
}

/** 被 [levels] 盖住的那一级：往左让开四分之一屏并变淡，和导航里被盖住的页一样。 */
@Composable
fun Modifier.underPageLevel(vararg levels: PageLevel): Modifier {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return coveredPage(levels.any { it.open }).graphicsLayer {
        val cover = levels.maxOf { it.cover }
        translationX = (if (rtl) 1f else -1f) * cover * size.width * 0.25f
        alpha = 1f - cover
    }
}
