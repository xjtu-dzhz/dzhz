package com.xjtu.toolbox.ui.skin

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import kotlin.math.pow

/**
 * 首页一张功能卡的画面。作者只画一幅主体（方框里，脚踩底边），给底色和地面两个颜色；
 * 卡片有多大、画放哪、字往哪让都归 App（见 [sceneLayout]），所以任何尺寸、拖着改大小都不会乱。
 */
@Immutable
class SkinScene(
    val back: Color,
    val ground: Color,
    val figure: SkinArt,
    /** 出事时换上的主体（余额不多了、有异常）；没画就还用 [figure]。 */
    val alert: SkinArt? = null,
    /** 画的右边和底边是切断的（露半个身子、一段台阶）：贴着卡片边放，不留缝。 */
    val bleed: Boolean = false,
    /** 主体后面的场所（书架、山坡、墙）和地面上的纹理，从后往前。 */
    val layers: List<SkinLayer> = emptyList(),
)

/** 场景里的一层。只说画什么、多高、贴哪条边、要不要横着接着铺，卡片多宽都不会断。 */
@Immutable
class SkinLayer(
    val art: SkinArt,
    /** 高多少 dp；宽按画的比例。[LayerEdge.BESIDE] 的摆件按主体的大小算，主体的宽是 100。 */
    val height: Float,
    val at: LayerEdge = LayerEdge.FLOOR,
    /** 横着接着铺满；false 就只画一份。都从 [x]（卡片宽度的几成）开始。 */
    val repeat: Boolean = true,
    val x: Float = 0f,
    /** 往上接着摞（书架一层层），铺到顶。 */
    val stack: Boolean = false,
    /** 离贴着的那条边多少 dp。 */
    val lift: Float = 0f,
    /** 短边小于这么多 dp 的卡不画：1×1 上细节只会糊成一团。 */
    val minSide: Float = 60f,
    /** 卡片至少这么宽才画，给零星的云、挂画用。 */
    val minWidth: Float = 0f,
    /** 只在深色（true）或只在浅色（false）时画：白天的云、夜里的月亮。 */
    val night: Boolean? = null,
)

/** 层贴着哪条边：地面线（往上长）、地面里（铺在地上）、卡片顶（往下垂）、和主体并排站在地上（摆件）。 */
enum class LayerEdge { FLOOR, GROUND, TOP, BESIDE }

/** 画和字各占哪儿，单位和传进来的宽高一致。 */
data class SceneLayout(
    /** 主体的方框。 */
    val figure: Rect,
    /** 字右边、下边要让开多少。 */
    val endReserve: Float,
    val bottomReserve: Float,
    /** 地面有多高。 */
    val ground: Float,
)

/**
 * 按卡片实际宽高摆。[dp] 是一个 dp 有多少单位；[crowded] 表示卡里有明细列表，画缩小、先保字；
 * [fontScale] 大时字要的地方多，画也跟着缩。
 *
 * - 小方块（1×1）：画在右下角，名字在左上，互不让。
 * - 横的（2×1、3×1、3×2）：画站右边，字往左让。3×2 有明细时右半边是列表，画改站到下面。
 * - 竖的和方的（1×2、2×2、2×3、3×3 以上）：画站下面，字往上让。
 */
fun sceneLayout(w: Float, h: Float, dp: Float, crowded: Boolean, bleed: Boolean = false, fontScale: Float = 1f): SceneLayout {
    val ground = (h * 0.16f).coerceIn(9f * dp, 26f * dp)
    val floor = if (bleed) h else h - ground * 0.42f
    val shrink = 1f / fontScale.coerceIn(1f, 1.6f)
    fun box(side: Float, right: Float) = Rect(right - side, floor - side, right, floor)
    val short = minOf(w, h)
    if (w < 130f * dp && h < 130f * dp) return SceneLayout(box(short * 0.6f, if (bleed) w else w - 4f * dp), 0f, 0f, ground)
    val ratio = w / h
    if (ratio >= 1.45f && (!crowded || h < 130f * dp)) {
        val side = minOf(h * 0.79f, w * 0.40f) * shrink
        val right = if (bleed) w else w - 5f * dp
        return SceneLayout(box(side, right), endReserve = w - (right - side) - side * 0.12f, bottomReserve = 0f, ground = ground)
    }
    val side = when {
        ratio <= 0.7f -> minOf(w * 0.84f, h * if (crowded) 0.32f else 0.48f)
        else -> short * if (crowded) 0.27f else 0.42f
    } * if (crowded) shrink else shrink.pow(1.3f) // 没有明细时大字占的地方多，字号大了画多让一点
    // 窄条里居中，宽一些的靠右
    val right = if (bleed) w else if (w < 130f * dp) (w + side) / 2f else w - 10f * dp
    return SceneLayout(box(side, right), endReserve = 0f, bottomReserve = (h - (floor - side) - 2f * dp - TEXT_PADDING * dp).coerceAtLeast(0f), ground = ground)
}

/** 卡面上的字自己带着这么多下边距，让开画面时扣掉，不重复留。 */
private const val TEXT_PADDING = 10f

/** 画底色、地面和主体。[solid] 为 false（卡片是透着壁纸的玻璃）时只画主体。 */
fun DrawScope.drawSkinScene(scene: SkinScene, tone: SkinTone, layout: SceneLayout, alert: Boolean, solid: Boolean) {
    if (solid) {
        drawRect(scene.backOn(tone))
        val line = size.height - layout.ground
        val back = scene.backOn(tone)
        val ground = scene.groundOn(tone)
        fun layers(vararg at: LayerEdge, onto: Color) = scene.layers.filter { it.at in at && (it.night == null || it.night == tone.dark) }.forEach { drawLayer(it, line, layout, onto, tone) }
        layers(LayerEdge.FLOOR, LayerEdge.TOP, onto = back)
        // 字在左上角：那一片的场所淡下去，字才清楚，也像有光照进来
        if (scene.layers.isNotEmpty()) {
            val reach = maxOf(size.width, size.height) * 0.78f
            drawRect(Brush.radialGradient(0f to back.copy(alpha = 0.86f), 0.5f to back.copy(alpha = 0.62f), 1f to back.copy(alpha = 0f), center = Offset(size.width * 0.12f, size.height * 0.16f), radius = reach), size = Size(size.width, line))
        }
        drawRect(ground, Offset(0f, line), Size(size.width, layout.ground))
        // 地面上沿一道亮边，有了厚度，不再是一条平色
        drawRect(Color.White.copy(alpha = if (tone.dark) 0.06f else 0.34f), Offset(0f, line), Size(size.width, 1.4f * density))
        layers(LayerEdge.GROUND, onto = ground)
        layers(LayerEdge.BESIDE, onto = tone.background)
        // 主体脚下的影子
        if (!scene.bleed) drawOval(
            Color.Black.copy(alpha = if (tone.dark) 0.28f else 0.10f),
            topLeft = Offset(layout.figure.left + layout.figure.width * 0.08f, layout.figure.bottom - layout.figure.width * 0.045f),
            size = Size(layout.figure.width * 0.84f, layout.figure.width * 0.09f),
        )
    }
    val art = scene.alert?.takeIf { alert } ?: scene.figure
    // 深色档把画压暗一点，不在黑底上发亮
    drawSkinArt(art, layout.figure.topLeft, layout.figure.width, dim = tone.background.takeIf { tone.dark })
}

/** 整屏背景里的景：地面线就是屏幕底。 */
internal fun DrawScope.drawWallpaperLayers(wallpaper: SkinWallpaper, tone: SkinTone) {
    val screen = SceneLayout(Rect.Zero, endReserve = 0f, bottomReserve = 0f, ground = 0f)
    wallpaper.layers.filter { it.at != LayerEdge.BESIDE && (it.night == null || it.night == tone.dark) }
        .forEach { drawLayer(it, size.height, screen, tone.background, tone) }
}

private fun DrawScope.drawLayer(layer: SkinLayer, line: Float, layout: SceneLayout, onto: Color, tone: SkinTone) {
    if (minOf(size.width, size.height) < layer.minSide * density || size.width < layer.minWidth * density) return
    val dim = onto.takeIf { tone.dark }
    if (layer.at == LayerEdge.BESIDE) {
        val h = layout.figure.width * layer.height / 100f
        val w = h * layer.art.aspect
        val at = Offset(size.width * layer.x, layout.figure.bottom - h)
        drawOval(Color.Black.copy(alpha = if (tone.dark) 0.28f else 0.10f), Offset(at.x - w * 0.04f, at.y + h - w * 0.06f), Size(w * 1.08f, w * 0.12f))
        drawSkinArt(layer.art, at, w, dim = dim)
        return
    }
    val h = layer.height * density
    val w = h * layer.art.aspect
    val lift = layer.lift * density
    val ground = layout.ground
    val (top, bottom) = if (layer.at == LayerEdge.GROUND) line to line + ground else 0f to line
    // 深色底上场所只留个轮廓，往底色里收
    val dimBy = if (layer.night == true) 0.1f else if (layer.at == LayerEdge.GROUND) 0.74f else 0.86f
    clipRect(top = top, bottom = bottom) {
        var y = when (layer.at) {
            LayerEdge.FLOOR -> line - h - lift
            LayerEdge.GROUND -> line + (ground - h) / 2f + lift
            LayerEdge.TOP -> lift
        }
        do {
            if (layer.repeat) {
                var x = if (layer.x > 0f) size.width * layer.x else -w * 0.3f
                while (x < size.width) {
                    drawSkinArt(layer.art, Offset(x, y), w, dim = dim, dimBy = dimBy)
                    // 压半个像素，接缝不露底
                    x += w - 0.5f
                }
            } else drawSkinArt(layer.art, Offset(size.width * layer.x, y), w, dim = dim, dimBy = dimBy)
            y -= h
        } while (layer.stack && y + h > 0f)
    }
}

/** 深色档不用作者另外配：把底色提浓、压暗，再掺进页面底色。直接掺浅色只会得到一片灰，几张卡就分不出来了。 */
fun SkinScene.backOn(tone: SkinTone): Color = if (tone.dark) {
    val (hue, saturation, _) = back.toHsv()
    lerp(tone.background, Color.hsv(hue, (saturation * 4f).coerceAtMost(0.55f), 0.62f), 0.32f)
} else back

private fun SkinScene.groundOn(tone: SkinTone): Color = if (tone.dark) lerp(tone.background, ground, 0.34f) else ground
