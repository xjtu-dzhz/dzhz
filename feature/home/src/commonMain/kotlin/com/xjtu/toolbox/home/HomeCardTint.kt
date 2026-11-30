package com.xjtu.toolbox.home

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.nav.AppRoute
import top.yukonga.miuix.kmp.squircle.squircleClip

/**
 * 首页板块卡片的「整卡轻着色 + 双层鲜亮辐射晕染 + 放大裁切图标」视觉参数。
 *
 * 相比文字专用暗色，`HomeCardTintOverlay` 搭配高饱和的 [homeCardVividColor] 鲜亮色板，
 * 并通过「外环柔和漫射 + 内核提亮微光」双层径向光晕营造清透、有生命力的视觉层次，
 * 同时兼容实底与自定义壁纸下的玻璃/透明模糊。
 */
internal data class HomeCardTintSpec(
    /** 整卡左上角轻着色透明度。 */
    val tintTopAlpha: Float,
    /** 整卡右下角轻着色透明度。 */
    val tintBottomAlpha: Float,
    /** 外环辐射光晕中心透明度。 */
    val glowCenterAlpha: Float,
    /** 外环辐射光晕中段透明度。 */
    val glowMidAlpha: Float,
    /** 图标背后高明度内核微光透明度（赋予鲜亮生命感）。 */
    val coreGlowAlpha: Float,
    /** 右下角放大裁切图标透明度。 */
    val watermarkAlpha: Float,
    /** 实底模式下的同色细描边透明度；玻璃模式为 0，完整保留玻璃高光描边。 */
    val borderAlpha: Float,
)

/** 根据深浅色与是否处于壁纸玻璃/模糊材质，计算融合层不透明度。 */
internal fun homeCardTintSpec(dark: Boolean, glass: Boolean): HomeCardTintSpec = when {
    glass && dark -> HomeCardTintSpec(
        tintTopAlpha = 0.09f,
        tintBottomAlpha = 0.19f,
        glowCenterAlpha = 0.36f,
        glowMidAlpha = 0.16f,
        coreGlowAlpha = 0.24f,
        watermarkAlpha = 0.36f,
        borderAlpha = 0f,
    )
    glass -> HomeCardTintSpec(
        tintTopAlpha = 0.075f,
        tintBottomAlpha = 0.16f,
        glowCenterAlpha = 0.32f,
        glowMidAlpha = 0.14f,
        coreGlowAlpha = 0.22f,
        watermarkAlpha = 0.32f,
        borderAlpha = 0f,
    )
    dark -> HomeCardTintSpec(
        tintTopAlpha = 0.09f,
        tintBottomAlpha = 0.17f,
        glowCenterAlpha = 0.34f,
        glowMidAlpha = 0.15f,
        coreGlowAlpha = 0.22f,
        watermarkAlpha = 0.34f,
        borderAlpha = 0.26f,
    )
    else -> HomeCardTintSpec(
        tintTopAlpha = 0.06f,
        tintBottomAlpha = 0.135f,
        glowCenterAlpha = 0.28f,
        glowMidAlpha = 0.12f,
        coreGlowAlpha = 0.20f,
        watermarkAlpha = 0.30f,
        borderAlpha = 0.20f,
    )
}

/** 首页板块鲜亮色组：按功能直觉与同组相邻错色设计，避免灰暗与撞色。 */
private data class VividPair(val light: Color, val dark: Color, val labelLight: Color)

private val VIVID_PALETTE: Map<String, VividPair> = mapOf(
    // ── 教务与课程（使用 AppRoute.*.id，确保日程/思源/课程查询/考勤/成绩/评教/学业进度/成绩单零撞色） ──
    AppRoute.Schedule.id to VividPair(Color(0xFF2B76FF), Color(0xFF60A5FA), Color(0xFF1D56C8)),
    AppRoute.Lms().id to VividPair(Color(0xFF5B5FEF), Color(0xFF818CF8), Color(0xFF4346C4)),
    AppRoute.SchoolCourse.id to VividPair(Color(0xFF06B6D4), Color(0xFF22D3EE), Color(0xFF0E7490)),
    AppRoute.Attendance.id to VividPair(Color(0xFF10B981), Color(0xFF34D399), Color(0xFF047857)),
    AppRoute.Iclassface.id to VividPair(Color(0xFF14B8A6), Color(0xFF2DD4BF), Color(0xFF0F766E)),
    AppRoute.JwappScore.id to VividPair(Color(0xFFF59E0B), Color(0xFFFBBF24), Color(0xFFB45309)),
    AppRoute.Judge.id to VividPair(Color(0xFF9333EA), Color(0xFFC084FC), Color(0xFF7E22CE)),
    AppRoute.DegreeProgress.id to VividPair(Color(0xFF0EA5E9), Color(0xFF38BDF8), Color(0xFF0369A1)),
    AppRoute.Transcript.id to VividPair(Color(0xFFF43F5E), Color(0xFFFB7185), Color(0xFFBE123C)),
    AppRoute.TermReport.id to VividPair(Color(0xFFFB923C), Color(0xFFFDBA74), Color(0xFFC2410C)),
    AppRoute.SsActivity.id to VividPair(Color(0xFFEC4899), Color(0xFFF472B6), Color(0xFFBE185D)),

    // ── 资料与自习（空闲教室/教材/学辅资料/图书馆/资源学辅 冷暖交替） ──
    AppRoute.EmptyRoom.id to VividPair(Color(0xFF0891B2), Color(0xFF22D3EE), Color(0xFF0E7490)),
    AppRoute.Jiaocai.id to VividPair(Color(0xFFF97316), Color(0xFFFB923C), Color(0xFFC2410C)),
    AppRoute.Jiaocai1.id to VividPair(Color(0xFF8B5CF6), Color(0xFFA78BFA), Color(0xFF6D28D9)),
    AppRoute.Library.id to VividPair(Color(0xFF059669), Color(0xFF34D399), Color(0xFF047857)),
    AppRoute.Zyxf.id to VividPair(Color(0xFFE11D48), Color(0xFFFB7185), Color(0xFFBE123C)),

    // ── 校园生活（校园卡/通知公告/校车/付款码/加餐券/校历/场馆/体测/黄页/教师） ──
    AppRoute.CampusCard.id to VividPair(Color(0xFF16A34A), Color(0xFF4ADE80), Color(0xFF15803D)),
    AppRoute.PaymentCode.id to VividPair(Color(0xFF0D9488), Color(0xFF2DD4BF), Color(0xFF0F766E)),
    AppRoute.Coupon.id to VividPair(Color(0xFFEA580C), Color(0xFFFB923C), Color(0xFFC2410C)),
    AppRoute.Notification.id to VividPair(Color(0xFFEF4444), Color(0xFFF87171), Color(0xFFDC2626)),
    AppRoute.CampusBus.id to VividPair(Color(0xFF2563EB), Color(0xFF60A5FA), Color(0xFF1D4ED8)),
    AppRoute.SchoolCalendar.id to VividPair(Color(0xFFD946EF), Color(0xFFE879F9), Color(0xFFA21CAF)),
    AppRoute.Venue.id to VividPair(Color(0xFF4F46E5), Color(0xFF818CF8), Color(0xFF4338CA)),
    AppRoute.Fitness.id to VividPair(Color(0xFF65A30D), Color(0xFFA3E635), Color(0xFF4D7C0F)),
    AppRoute.YellowPage.id to VividPair(Color(0xFFD97706), Color(0xFFFBBF24), Color(0xFFB45309)),
    AppRoute.Faculty.id to VividPair(Color(0xFF0284C7), Color(0xFF38BDF8), Color(0xFF0369A1)),

    // ── 工具与娱乐 ──
    AppRoute.Agent.id to VividPair(Color(0xFF7C3AED), Color(0xFFA78BFA), Color(0xFF6D28D9)),
    AppRoute.Community.id to VividPair(Color(0xFFF59E0B), Color(0xFFFBBF24), Color(0xFFB45309)),
    AppRoute.WebVpnConverter.id to VividPair(Color(0xFF06B6D4), Color(0xFF22D3EE), Color(0xFF0E7490)),
    AppRoute.SuperApp.id to VividPair(Color(0xFF3B82F6), Color(0xFF60A5FA), Color(0xFF1D4ED8)),
    AppRoute.Match.id to VividPair(Color(0xFFEC4899), Color(0xFFF472B6), Color(0xFFBE185D)),
    AppRoute.Games.id to VividPair(Color(0xFFFF5722), Color(0xFFFF8A65), Color(0xFFD84315)),
    AppRoute.GameXiangqi.id to VividPair(Color(0xFFDC2626), Color(0xFFF87171), Color(0xFFB91C1C)),
)

/**
 * 为首页卡片着色、光晕与右下角放大图标提供鲜亮主题色。
 * 内置路由取高饱和无撞色色板；插件自定义颜色直接基于 [fallback] 保留并适度提亮，不被固定色覆盖。
 */
internal fun homeCardVividColor(key: String, fallback: Color, dark: Boolean): Color {
    val preset = VIVID_PALETTE[key]
    if (preset != null) return if (dark) preset.dark else preset.light
    return if (dark) lerp(fallback, Color.White, 0.22f) else fallback
}

/** 卡片内小标题与短竖条使用的清晰强调色（浅色略深保对比，深色与鲜亮色一致）。 */
internal fun homeCardLabelColor(key: String, fallback: Color, dark: Boolean): Color {
    val preset = VIVID_PALETTE[key]
    if (preset != null) return if (dark) preset.dark else preset.labelLight
    return if (dark) lerp(fallback, Color.White, 0.30f) else fallback
}

/**
 * 按卡片实际宽高自适应计算右下角大图标尺寸（dp）。
 *
 * - 经典分类卡 2 列按钮（高 ~60dp）→ ~44dp
 * - 自由小组件 1×1 / 2×1 / 3×1 / 1×2（短边 ~76dp）→ ~55dp
 * - 自由小组件 2×2 / 3×2 / 3×3 / 4×3（短边 ≥ 160dp）→ 上限 90dp，避免超大卡喧宾夺主
 */
internal fun homeCardWatermarkSizeDp(widthDp: Float, heightDp: Float): Float {
    val minSide = minOf(widthDp, heightDp)
    if (minSide <= 0f) return 48f
    return (minSide * 0.72f).coerceIn(44f, 90f)
}

/**
 * 整卡轻着色 + 双层鲜亮辐射晕染 + 右下角放大裁切图标叠层。
 *
 * 放在卡片基底材质（实底 / 柔光玻璃 / 液态折射）之上、前景文字之下：
 * 1. 不开额外离屏层，渐变与双层光晕在单趟 `drawBehind` 中完成；
 * 2. 自行按 [cornerRadius] 裁切，不干扰外层阴影（`clip = false`）；
 * 3. 右下角大图标随卡片尺寸自适应缩放，并微倾 `-10°` 溢入圆角边缘。
 */
@Composable
internal fun HomeCardTintOverlay(
    icon: ImageVector,
    color: Color,
    dark: Boolean,
    glass: Boolean,
    cornerRadius: Dp,
    useSquircle: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val spec = homeCardTintSpec(dark = dark, glass = glass)
    // 内核提亮色：往亮色轻混一点，让光晕中心更有通透鲜活的生命感
    val coreHighlight = lerp(color, Color.White, if (dark) 0.24f else 0.16f)
    val painter = rememberVectorPainter(icon)
    val clipModifier = if (useSquircle) {
        Modifier.squircleClip(cornerRadius)
    } else {
        Modifier.clip(RoundedCornerShape(cornerRadius))
    }
    // 用 Spacer + drawBehind + rememberVectorPainter 单趟绘制，避免 BoxWithConstraints（SubcomposeLayout）
    // 在经典分类卡 Row(Modifier.height(IntrinsicSize.Min)) 下触发固有尺寸测量崩溃。
    Spacer(
        modifier = modifier
            .then(clipModifier)
            .drawBehind {
                // 1. 整卡清透轻着色（左上极轻 → 右下明快）
                drawRect(
                    brush = Brush.linearGradient(
                        0f to color.copy(alpha = spec.tintTopAlpha),
                        1f to color.copy(alpha = spec.tintBottomAlpha),
                        start = Offset.Zero,
                        end = Offset(size.width, size.height),
                    ),
                )
                // 2. 外环辐射晕染：以右下角图标附近为圆心柔和漫开
                val minSide = minOf(size.width, size.height)
                val maxSide = maxOf(size.width, size.height)
                val glowCenter = Offset(size.width * 0.90f, size.height * 0.90f)
                val outerRadius = maxOf(minSide * 1.25f, maxSide * 0.68f).coerceAtLeast(1f)
                drawRect(
                    brush = Brush.radialGradient(
                        0f to color.copy(alpha = spec.glowCenterAlpha),
                        0.40f to color.copy(alpha = spec.glowMidAlpha),
                        1f to Color.Transparent,
                        center = glowCenter,
                        radius = outerRadius,
                    ),
                )
                // 3. 生命感内核微光：紧贴右下角图标背后的紧凑亮核，让色彩鲜亮通透
                val coreRadius = (minSide * 0.62f).coerceAtLeast(1f)
                drawRect(
                    brush = Brush.radialGradient(
                        0f to coreHighlight.copy(alpha = spec.coreGlowAlpha),
                        0.55f to color.copy(alpha = spec.coreGlowAlpha * 0.28f),
                        1f to Color.Transparent,
                        center = Offset(size.width * 0.94f, size.height * 0.94f),
                        radius = coreRadius,
                    ),
                )
                // 4. 右下角自适应放大裁切图标（微倾 -10° 溢入圆角边缘）
                val wmPx = homeCardWatermarkSizeDp(
                    widthDp = size.width / density,
                    heightDp = size.height / density,
                ).dp.toPx()
                val left = size.width - wmPx + wmPx * 0.14f
                val top = size.height - wmPx + wmPx * 0.16f
                withTransform({
                    translate(left = left, top = top)
                    rotate(degrees = -10f, pivot = Offset(wmPx / 2f, wmPx / 2f))
                }) {
                    with(painter) {
                        draw(
                            size = Size(wmPx, wmPx),
                            alpha = spec.watermarkAlpha,
                            colorFilter = ColorFilter.tint(color),
                        )
                    }
                }
            },
    )
}
