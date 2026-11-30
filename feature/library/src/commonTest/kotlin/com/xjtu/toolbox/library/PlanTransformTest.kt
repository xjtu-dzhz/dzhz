package com.xjtu.toolbox.library

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlanTransformTest {

    private fun assertNear(expected: Float, actual: Float, eps: Float = 0.5f) {
        assertTrue(abs(expected - actual) <= eps, "期望 $expected，实际 $actual（允许误差 $eps）")
    }

    @Test
    fun unzoomedRotationRefitsHomeToNewViewport() {
        val t = PlanTransform()
        val home = Rect(0f, 0f, 1000f, 600f)
        t.bind("area-1", 1000, 600, home)
        t.updateViewport(IntSize(400, 300))

        assertTrue(t.ready)
        assertFalse(t.zoomedIn)
        assertNear(0.4f, t.scale, 1e-4f)
        assertNear(500f, t.viewCenterInImage.x)
        assertNear(300f, t.viewCenterInImage.y)

        // 切到横屏更大视口：未放大过，应该自动按新视口重新铺满居中
        t.updateViewport(IntSize(800, 480))
        assertFalse(t.zoomedIn)
        assertNear(0.8f, t.scale, 1e-4f)
        assertNear(500f, t.viewCenterInImage.x)
        assertNear(300f, t.viewCenterInImage.y)
    }

    @Test
    fun zoomedRotationPreservesImageCenterAndPhysicalScale() {
        val t = PlanTransform()
        val home = Rect(0f, 0f, 1000f, 600f)
        t.bind("area-1", 1000, 600, home)
        t.updateViewport(IntSize(400, 300))

        // 在竖屏下放大 3 倍，并平移到图像中心点 (620, 260)
        t.zoomAround(t.homeScale * 3f, Offset(200f, 150f))
        val targetCenter = Offset(620f, 260f)
        t.offsetX = 200f - targetCenter.x * t.scale
        t.offsetY = 150f - targetCenter.y * t.scale
        t.clamp()

        val beforeScale = t.scale
        val beforeCenter = t.viewCenterInImage
        assertTrue(t.zoomedIn)

        // 切到横屏视口（仍放不下 1.2f 缩放后的整图）：物理缩放比和视野中心都应保持不变
        t.updateViewport(IntSize(760, 400))
        assertTrue(t.zoomedIn)
        assertNear(beforeScale, t.scale, 1e-4f)
        assertNear(beforeCenter.x, t.viewCenterInImage.x)
        assertNear(beforeCenter.y, t.viewCenterInImage.y)

        // 再切回竖屏：同样保持视野不变
        t.updateViewport(IntSize(400, 300))
        assertNear(beforeScale, t.scale, 1e-4f)
        assertNear(beforeCenter.x, t.viewCenterInImage.x)
        assertNear(beforeCenter.y, t.viewCenterInImage.y)
    }

    @Test
    fun slightlyZoomedPortraitSettlesToHomeWhenLandscapeFitsWholeImage() {
        val t = PlanTransform()
        val home = Rect(0f, 0f, 1000f, 600f)
        t.bind("area-1", 1000, 600, home)
        t.updateViewport(IntSize(400, 300)) // homeScale = 0.4

        // 竖屏轻微放大到 0.6
        t.zoomAround(0.6f, Offset(200f, 150f))
        assertTrue(t.zoomedIn)

        // 横屏后新 homeScale = 0.8 >= 0.6，整图已经直接放得下，应平滑归位到全览居中
        t.updateViewport(IntSize(800, 480))
        assertFalse(t.zoomedIn)
        assertNear(0.8f, t.scale, 1e-4f)
        assertNear(500f, t.viewCenterInImage.x)
        assertNear(300f, t.viewCenterInImage.y)
    }

    @Test
    fun bindSameImageDoesNotResetButNewImageResets() {
        val t = PlanTransform()
        val home = Rect(0f, 0f, 1000f, 600f)
        val imgA = Any()
        val imgB = Any()

        t.updateViewport(IntSize(400, 300))
        t.bind(imgA, 1000, 600, home)
        t.zoomAround(t.homeScale * 2.5f, Offset(200f, 150f))
        val zoomedScale = t.scale

        // 同一张图重复 bind（例如横竖屏组件重组）不重置视野
        t.bind(imgA, 1000, 600, home)
        assertEquals(zoomedScale, t.scale)

        // 切换新区域图片时重置为默认全览
        t.bind(imgB, 1000, 600, home)
        assertFalse(t.zoomedIn)
        assertNear(0.4f, t.scale, 1e-4f)
    }
}
