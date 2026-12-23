package com.xjtu.toolbox.ui.skin

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope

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
)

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
        else -> short * if (crowded) 0.27f else 0.47f
    } * shrink
    // 窄条里居中，宽一些的靠右
    val right = if (bleed) w else if (w < 130f * dp) (w + side) / 2f else w - 10f * dp
    return SceneLayout(box(side, right), endReserve = 0f, bottomReserve = (h - (floor - side) - minOf(side * 0.06f, 5f * dp) - TEXT_PADDING * dp).coerceAtLeast(0f), ground = ground)
}

/** 卡面上的字自己带着这么多下边距，让开画面时扣掉，不重复留。 */
private const val TEXT_PADDING = 10f

/** 画底色、地面和主体。[solid] 为 false（卡片是透着壁纸的玻璃）时只画主体。 */
fun DrawScope.drawSkinScene(scene: SkinScene, tone: SkinTone, layout: SceneLayout, alert: Boolean, solid: Boolean) {
    if (solid) {
        drawRect(scene.backOn(tone))
        drawRect(scene.groundOn(tone), Offset(0f, size.height - layout.ground), Size(size.width, layout.ground))
    }
    val art = scene.alert?.takeIf { alert } ?: scene.figure
    // 深色档把画压暗一点，不在黑底上发亮
    drawSkinArt(art, layout.figure.topLeft, layout.figure.width, dim = tone.background.takeIf { tone.dark })
}

/** 深色档不用作者另外配：在页面底色上掺一点原色。 */
fun SkinScene.backOn(tone: SkinTone): Color = if (tone.dark) androidx.compose.ui.graphics.lerp(tone.background, back, 0.15f) else back

private fun SkinScene.groundOn(tone: SkinTone): Color = if (tone.dark) androidx.compose.ui.graphics.lerp(tone.background, ground, 0.34f) else ground
