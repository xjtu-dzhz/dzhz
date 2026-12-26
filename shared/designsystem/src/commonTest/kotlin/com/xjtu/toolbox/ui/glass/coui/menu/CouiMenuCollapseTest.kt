package com.xjtu.toolbox.ui.glass.coui.menu

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.ui.geometry.Rect
import kotlin.test.Test
import kotlin.test.assertTrue

/** 菜单收回右上角的按钮：路上是一团比按钮大的水滴，不是缩在角落里，也不是一颗小按钮从远处挪回来。 */
class CouiMenuCollapseTest {
    private val button = Rect(1100f, 100f, 1230f, 230f)

    /** 短菜单和 8 项的长菜单，右上角都和按钮对齐。 */
    private val menus = listOf(Rect(700f, 100f, 1230f, 650f), Rect(650f, 100f, 1230f, 1500f))

    private fun frames(menu: Rect): List<CouiMenuMorphFrame> {
        fun at(spec: AnimationSpec<Float>, ms: Int) =
            if (ms <= 0) 1f else TargetBasedAnimation(spec, Float.VectorConverter, 1f, 0f).getValueFromNanos(ms * 1_000_000L)
        val leave = (0..500).first { at(MorphCloseHeightSpring, it) < MorphLeaveAt }
        val end = (0..1000).first { at(MorphCloseCenterSpring, it - leave) <= 0.002f }
        return (0..end).map { ms ->
            val center = at(MorphCloseCenterSpring, ms - leave)
            val width = at(MorphCloseWidthSpring, ms)
            val height = at(MorphCloseHeightSpring, ms)
            CouiMenuMorphFrame.fromSprings(
                centerProgress = center, sizeProgress = width,
                bounds = CouiMenuMorphBounds(button, menu), contentAlpha = morphContentAlpha(maxOf(center, width, height)),
                iconAlpha = 0f, alpha = 1f, heightProgress = height, collapsing = true, gather = 1f,
            )
        }
    }

    private fun CouiMenuMorphFrame.distance() = (rect.center - button.center).getDistance()

    @Test
    fun neverShrinksToTheButtonWhileFarAway() = menus.forEach { menu ->
        frames(menu).forEach {
            val times = it.rect.minDimension / button.width
            if (it.distance() > button.width / 2f) assertTrue(times > 1.25f, "离 ${it.distance()}，只有按钮的 $times 倍")
            if (it.distance() > button.width) assertTrue(times > 1.5f, "离 ${it.distance()}，只有按钮的 $times 倍")
            if (it.faceAlpha > 0.05f) assertTrue(it.distance() < button.width, "离 ${it.distance()} 就露出按钮")
        }
    }

    @Test
    fun leavesTheCornerInsteadOfShrinkingIntoIt() = menus.forEach { menu ->
        val dip = frames(menu).maxOf { it.rect.top - menu.top }
        assertTrue(dip > button.height * 0.2f, "上边只离开了 $dip")
    }

    /** 离按钮还远时里面一直有内容，不是一块空底板；到了跟前才让给按钮。 */
    @Test
    fun neverTravelsAsAnEmptyPanel() = menus.forEach { menu ->
        val all = frames(menu)
        all.filter { it.distance() > button.width * 1.5f }.forEach {
            assertTrue(it.contentAlpha > 0.3f, "离 ${it.distance()}，内容只剩 ${it.contentAlpha}")
        }
        assertTrue(all.last().contentAlpha == 0f)
    }

    @Test
    fun arrivesWithSpeedAndOnTime() = menus.forEach { menu ->
        val all = frames(menu)
        assertTrue(all.size in 240..380, "用了 ${all.size} 毫秒")
        // 最后 60 毫秒仍走了一段，不是贴着终点慢慢爬
        assertTrue(all[all.size - 60].distance() > 12f, "最后爬了 ${all[all.size - 60].distance()}")
        assertTrue(all.last().rect.width - button.width < 6f)
    }
}
