package com.xjtu.toolbox.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import com.xjtu.toolbox.ui.input.InputProfile
import com.xjtu.toolbox.ui.input.InputScene
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertTrue

class ContinuousCornerTest {
    /** 路径要有图形环境才能建，借离屏场景起一份。 */
    private fun drawing(test: () -> Unit) = InputScene.run(InputProfile.Touch, {}) { test() }

    private fun points(rect: Rect, r: Float): List<Offset> {
        val measure = PathMeasure().apply { setPath(Path().apply { addContinuousRoundRect(rect, r, r) }, false) }
        return (0..2000).map { measure.getPosition(measure.length * it / 2000f) }
    }

    /** 过渡区从离角 1.53 倍半径处开始，比圆弧早。 */
    @Test
    fun edgeStartsBendingEarly() = drawing {
        val top = points(Rect(0f, 0f, 1000f, 1000f), 100f).filter { it.x > 500f && it.y < 0.01f }
        // 刚开始弯得极轻，量得出来时已经过了起点；同半径的圆弧要到 898 才离开直边
        assertTrue(top.maxOf { it.x } in 847f..870f)
    }

    /** 四角对称，不出界。 */
    @Test
    fun staysInsideAndSymmetric() = drawing {
        val all = points(Rect(0f, 0f, 600f, 400f), 90f)
        assertTrue(all.all { it.x in -0.01f..600.01f && it.y in -0.01f..400.01f })
        assertTrue(all.all { p -> all.any { abs(it.x - (600f - p.x)) < 2f && abs(it.y - p.y) < 2f } })
    }

    /** 胶囊两头仍是圆的：最边上那一点在正中，那一侧离圆心恒为半径。 */
    @Test
    fun capsuleKeepsRoundEnds() = drawing {
        val r = 50f
        val end = points(Rect(0f, 0f, 400f, 100f), 10_000f).filter { it.x < r * 0.29f }
        assertTrue(end.isNotEmpty())
        assertTrue(end.all { abs(hypot(it.x - r, it.y - r) - r) < 0.6f })
    }
}
