package com.xjtu.toolbox.ui.glass.overlay

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.xjtu.toolbox.ui.overlay.ElementSurface
import com.xjtu.toolbox.ui.overlay.SurfaceFrame
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.DpSize
import com.xjtu.toolbox.ui.glass.coui.CouiBackdrop
import com.xjtu.toolbox.ui.glass.coui.CouiFloatingMaterial
import com.xjtu.toolbox.ui.glass.coui.CouiFloatingRenderer
import com.xjtu.toolbox.ui.glass.coui.CouiFloatingShadow
import com.xjtu.toolbox.ui.glass.coui.CouiFloatingSurface
import com.xjtu.toolbox.ui.glass.coui.couiFloatingSurface
import com.xjtu.toolbox.ui.overlay.ElementTransform

/**
 * COUI 玻璃元素（顶栏圆钮、文字胶囊……）交出来的外观：它画自己用的**同一个采样源、同一套材质、
 * 同一份投影、同一个形状**，外加此刻的跟手 / 按压形变、跟手光和内容。
 *
 * 接手方用 [GlassAnchorFace] 照它画：画到元素表面的矩形上、不透明时，和元素本身逐像素一样
 * （采样源按窗口坐标换算，在覆盖层里采到的和元素采到的是同一片内容）。
 * 交接时只需把元素藏起来，不用交叉淡化两份投影。
 */
@Immutable
class GlassAnchorSurface(
    val backdrop: CouiBackdrop,
    val material: CouiFloatingMaterial,
    val shadow: CouiFloatingShadow,
    val shape: Shape,
    /** [CouiFloatingSurface.cornerWeight]：圆钮 2、胶囊 1。 */
    val cornerWeight: Float,
    val contourGlowEnabled: Boolean,
    /** 元素此刻的跟手 / 按压形变（读状态）：刚点完还在回弹时，接手方的起点跟着它一起弹。 */
    override val transform: () -> ElementTransform,
    /** 元素上的跟手光，在元素表面的本地坐标里画（DrawScope 尺寸就是表面尺寸，形变由调用方套上）。 */
    val drawLight: DrawScope.() -> Unit,
    /** 元素里的内容（图标 / 文字），按表面尺寸铺满、居中，和元素里的排版一致。 */
    override val content: @Composable () -> Unit,
) : ElementSurface {
    @Composable
    override fun Surface(size: Size, frame: () -> SurfaceFrame?) = GlassAnchorFace(this, size, frame = frame)
}

/**
 * 在覆盖层里照 [surface] 画一份元素的玻璃表面（投影、材质、边缘光、跟手光；不含内容，内容由接手方自己带着走）。
 *
 * 节点铺满覆盖层、排在原点，表面画在 [frame] 给的矩形上，和元素用同一条绘制链：给了圆角就按矩形的实际大小画，
 * 没给就按 [surfaceSize] 画好再缩放过去。不透明时直接画在覆盖层上（和元素一样）；淡出途中整份进离屏层再统一淡，
 * 跟手光仍然是对着同一份表面混合的。[frame] 在绘制阶段读，返回 null 时不画。
 */
@Composable
fun GlassAnchorFace(
    surface: GlassAnchorSurface,
    surfaceSize: Size,
    modifier: Modifier = Modifier,
    frame: () -> SurfaceFrame?,
) {
    val renderer = remember { CouiFloatingRenderer.standalone() }
    val contentLayer = rememberGraphicsLayer()
    val density = LocalDensity.current
    val sizeDp = with(density) { DpSize(surfaceSize.width.toDp(), surfaceSize.height.toDp()) }
    val shape = remember(surface) { MorphingShape(surface.shape) { frame()?.corner } }
    Box(
        modifier
            .fillMaxSize()
            .clearAndSetSemantics {}
            .graphicsLayer {
                val alpha = frame()?.alpha?.coerceIn(0f, 1f) ?: 0f
                this.alpha = alpha
                compositingStrategy = if (alpha < 1f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
            }
            .drawWithCache {
                val lightClip = Path().apply { addOutline(surface.shape.createOutline(surfaceSize, layoutDirection, this@drawWithCache)) }
                onDrawWithContent {
                    drawContent()
                    val face = frame() ?: return@onDrawWithContent
                    if (face.alpha <= 0f || surfaceSize.width <= 0f || surfaceSize.height <= 0f) return@onDrawWithContent
                    // 和元素画跟手光一样：表面本地坐标、套上此刻的形变、裁到表面形状
                    val left = face.rect.center.x - surfaceSize.width / 2f
                    val top = face.rect.center.y - surfaceSize.height / 2f
                    inset(left, top, size.width - left - surfaceSize.width, size.height - top - surfaceSize.height) {
                        scale(face.rect.width / surfaceSize.width, face.rect.height / surfaceSize.height, center) {
                            clipPath(lightClip) { surface.drawLight(this) }
                        }
                    }
                }
            }
            .couiFloatingSurface(
                backdrop = surface.backdrop,
                renderer = renderer,
                material = surface.material,
                shadow = surface.shadow,
                shape = shape,
                contentLayer = contentLayer,
                contourGlowEnabled = surface.contourGlowEnabled,
                foregroundComposition = true,
                beforeContent = null,
                useMenuLightEdge = false,
                backing = { frame()?.backing ?: Color.Transparent },
            ) {
                val face = frame()
                val rect = face?.rect ?: Rect(Offset.Zero, surfaceSize)
                val visible = face != null && face.alpha > 0.004f
                val corner = face?.corner
                if (corner != null) {
                    CouiFloatingSurface(rect, cornerWeight = surface.cornerWeight, visible = visible, cornerRadius = corner)
                } else {
                    val w = surfaceSize.width
                    val h = surfaceSize.height
                    CouiFloatingSurface(
                        bounds = Rect(Offset(rect.center.x - w / 2f, rect.center.y - h / 2f), surfaceSize),
                        scaleX = if (w > 0f) rect.width / w else 1f,
                        scaleY = if (h > 0f) rect.height / h else 1f,
                        cornerWeight = surface.cornerWeight,
                        visible = visible,
                    )
                }
            },
    ) {
        // 材质链要一层内容；内容由接手方另外带着走，这里录一层空的
        Box(Modifier.size(sizeDp).drawWithContent { contentLayer.record { this@drawWithContent.drawContent() } })
    }
}

/** 还是整圆、整胶囊时用元素自己的形状；圆角跟不上短边的一半了，换成那么大的圆角矩形。 */
private class MorphingShape(private val whole: Shape, private val corner: () -> Float?) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = corner()
        return if (r == null || r >= size.minDimension / 2f - 0.5f) whole.createOutline(size, layoutDirection, density)
        else Outline.Rounded(RoundRect(Rect(Offset.Zero, size), CornerRadius(r)))
    }
}
