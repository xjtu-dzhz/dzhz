package com.xjtu.toolbox.ui.components

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.util.singletonState

/**
 * 首页头图此刻的样子：裁剪框和设置里的预览照它来，选好什么样，首页就是什么样。
 * 除了 [aspect]（宽 / 高），都是占头图宽、高的比例。
 */
@Immutable
data class HeroFrame(
    val aspect: Float,
    /** 大卡的上沿、下沿；两个相等 = 这会儿没有大卡。 */
    val cardTop: Float,
    val cardBottom: Float,
    /** 大卡离左右两边各多远。 */
    val cardInset: Float,
    /** 从这里开始往下淡进页面背景。 */
    val fadeStart: Float,
) {
    val hasCard: Boolean get() = cardBottom > cardTop

    companion object {
        /** 首页还没量过时用的，按常见手机、一张大卡的头部估。 */
        val Phone = HeroFrame(aspect = 1f, cardTop = 0.34f, cardBottom = 0.57f, cardInset = 0.04f, fadeStart = 0.72f)

        /** [cardTop]、[cardBottom] 等都是像素；没有大卡时 [cardTop] 传 0。量不出来返回 null。 */
        fun of(width: Float, height: Float, cardLeft: Float, cardTop: Float, cardBottom: Float, fade: Float): HeroFrame? {
            if (width <= 0f || height <= 0f) return null
            val top = (cardTop / height).coerceIn(0f, 1f)
            val bottom = (cardBottom / height).coerceIn(0f, 1f)
            val card = top > 0f && bottom > top
            return HeroFrame(
                aspect = (width / height).coerceIn(0.4f, 5f),
                cardTop = if (card) top else 0f,
                cardBottom = if (card) bottom else 0f,
                cardInset = (cardLeft / width).coerceIn(0f, 0.45f),
                fadeStart = (1f - fade / height).coerceIn(0f, 1f),
            )
        }
    }
}

/** 首页量到的 [HeroFrame]；设置页里的弹窗拿不到首页，从这里读。 */
object HeroFrames {
    var current by singletonState { mutableStateOf(HeroFrame.Phone) }
}

/** 头图底部留下多少：先慢后快，淡到完全是页面背景。 */
private val HeroFadeStops = listOf(0f to 1f, 0.3f to 0.82f, 0.65f to 0.32f, 1f to 0f)

/** 擦淡头图底部用的蒙版（配 `BlendMode.DstIn`）。 */
fun heroFadeMask(startY: Float, endY: Float): Brush = Brush.verticalGradient(
    *HeroFadeStops.map { (at, keep) -> at to Color.Black.copy(alpha = keep) }.toTypedArray(),
    startY = startY, endY = endY,
)

/** 裁剪时盖在图上的示意：底部照首页的样子淡进 [page]，大卡的位置框出来。 */
internal fun DrawScope.drawHeroGuide(frame: HeroFrame, page: Color) {
    val start = size.height * frame.fadeStart
    drawRect(
        Brush.verticalGradient(
            *HeroFadeStops.map { (at, keep) -> at to page.copy(alpha = 1f - keep) }.toTypedArray(),
            startY = start, endY = size.height,
        ),
        topLeft = Offset(0f, start),
        size = Size(size.width, size.height - start),
    )
    drawHeroCard(frame)
}

/** 大卡那一块：一层薄白加一圈细边。 */
internal fun DrawScope.drawHeroCard(frame: HeroFrame) {
    if (!frame.hasCard) return
    val left = size.width * frame.cardInset
    val at = Offset(left, size.height * frame.cardTop)
    val card = Size(size.width - left * 2f, size.height * (frame.cardBottom - frame.cardTop))
    val radius = CornerRadius(minOf(18.dp.toPx(), card.height / 2f))
    drawRoundRect(Color.White.copy(alpha = 0.22f), at, card, radius)
    drawRoundRect(Color.White.copy(alpha = 0.6f), at, card, radius, style = Stroke(1.dp.toPx()))
}
