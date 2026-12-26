// 改动前的样子（取自 3476a2ff2），只给试验场对比，定了就删。要用公共层的内部代码，所以关掉可见性检查。
@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")
package com.xjtu.toolbox.lab.old

import com.xjtu.toolbox.ui.components.*
import com.xjtu.toolbox.ui.glass.*
import com.xjtu.toolbox.ui.glass.coui.*
import com.xjtu.toolbox.ui.glass.coui.menu.*

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import com.xjtu.toolbox.ui.glass.coui.CouiEdge
import com.xjtu.toolbox.ui.glass.coui.CouiEdgeStyle
import com.xjtu.toolbox.ui.glass.coui.LocalCouiContourGlowEnabled

@Composable
internal fun rememberCouiMenuEdge(dark: Boolean, radiusPx: Float, cornerWeight: Float, mix: Color, blend: Color): CouiEdge {
    val contourGlowEnabled = LocalCouiContourGlowEnabled.current
    return remember(dark, radiusPx, cornerWeight, mix, blend, contourGlowEnabled) {
        CouiEdge(
            style = if (dark) CouiEdgeStyle.Dark else CouiEdgeStyle.Light,
            radiusPx = radiusPx,
            cornerWeight = cornerWeight,
            mix = mix,
            blend = blend,
            innerGlowAlpha = 0.6f * if (dark) 0.1f else 0.9f,
            contourGlowEnabled = contourGlowEnabled,
            lineAlpha = if (dark) 0.50f else 0.66f,
            innerGlowScale = 0.55f,
            bottomLineScale = 1.25f,
        )
    }
}
