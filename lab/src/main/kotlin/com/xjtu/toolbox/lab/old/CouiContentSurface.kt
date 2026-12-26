// 上一版的按钮（整圈 COUI 亮边），只给试验场对比，定了就删。
@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")
package com.xjtu.toolbox.lab.old

import com.xjtu.toolbox.ui.components.*
import com.xjtu.toolbox.ui.glass.coui.CouiContour
import com.xjtu.toolbox.ui.glass.coui.CouiContourStyle
import com.xjtu.toolbox.ui.glass.coui.*

import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color

/** 实色内容按钮边缘的玻璃亮边，数值同 COUI 的内容按钮。[line] 描边、[glow] 内晕的不透明度。 */
enum class CouiContentEdge(private val lineLight: Float, private val lineDark: Float, private val glowLight: Float, private val glowDark: Float) {
    Primary(0.3f, 0.26f, 0.1f, 0.08f),
    Secondary(0.5f, 0.5f, 0.1f, 0.05f);

    internal fun line(dark: Boolean) = if (dark) lineDark else lineLight
    internal fun glow(dark: Boolean) = if (dark) glowDark else glowLight
}

/** 胶囊形的实色表面，边缘带一圈很淡的玻璃亮边；画不了着色器的设备上就是纯色。形状由调用方裁。 */
@Composable
fun Modifier.couiContentSurface(color: Color, edge: CouiContentEdge, dark: Boolean): Modifier {
    if (!couiEffectsSupported) return background(color)
    val contour = remember { CouiContour(style = CouiContourStyle.Button) }
    return drawBehind {
        contour.draw(this, size.minDimension / 2f, color, edge.line(dark), edge.glow(dark), lineWidthPx = 2.8f * density)
    }
}
