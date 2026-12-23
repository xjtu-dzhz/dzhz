// 首页头部（两种首页布局共用）：铺满顶端的头图、问好那一行、大卡加小行、点开的「接下来」弹层。
// 显示什么由 HomeHeadline.kt 的规则定，这里只管画。
package com.xjtu.toolbox.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.outlined.Place
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.xjtu.toolbox.bulletin.BulletinNoticePanel
import com.xjtu.toolbox.bulletin.bulletinLevelLabel
import com.xjtu.toolbox.inbox.InboxCategories
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.nav.appRouteOf
import com.xjtu.toolbox.tips.HomeTipPanel
import com.xjtu.toolbox.tips.Tip
import com.xjtu.toolbox.ui.LocalShellChromeHidden
import com.xjtu.toolbox.ui.components.LiquidMood
import com.xjtu.toolbox.ui.components.LocalPageVisible
import com.xjtu.toolbox.ui.components.LocalWallpaperGlass
import com.xjtu.toolbox.ui.components.TextLink
import com.xjtu.toolbox.ui.components.WallpaperGlass
import com.xjtu.toolbox.ui.components.cardFrostRadius
import com.xjtu.toolbox.ui.components.liquidGlass
import com.xjtu.toolbox.ui.components.liquidGlassFill
import com.xjtu.toolbox.ui.components.rememberLiquidMood
import com.xjtu.toolbox.ui.components.rememberWallpaperGlass
import com.xjtu.toolbox.ui.components.rememberWallpaperGlassLight
import com.xjtu.toolbox.ui.components.softGlass
import com.xjtu.toolbox.ui.components.tabTitleSwipe
import com.xjtu.toolbox.ui.components.wallpaperGlassRimAlpha
import com.xjtu.toolbox.ui.components.wallpaperGlassSupported
import com.xjtu.toolbox.ui.input.appCombinedClickable
import com.xjtu.toolbox.ui.input.appSinkFeedback
import com.xjtu.toolbox.ui.overlay.MorphSheet
import com.xjtu.toolbox.ui.overlay.morphSource
import com.xjtu.toolbox.ui.overlay.rememberElementAnchor
import com.xjtu.toolbox.ui.theme.AppFontFamily
import com.xjtu.toolbox.ui.theme.Editorial
import com.xjtu.toolbox.ui.theme.LightStatusBarIcons
import com.xjtu.toolbox.ui.theme.LocalIsDarkTheme
import com.xjtu.toolbox.util.WEEKDAY_NAMES_ZH
import com.xjtu.toolbox.util.todayOnCampus
import kotlinx.datetime.LocalDateTime
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 头图比头部内容多画出来的一截，淡进页面背景。 */
private val HEAD_BLEED = 40.dp

/** 头图底部开始变淡的高度。 */
private val HEAD_FADE = 64.dp

/** 大卡（含小行）平常的高度：内容少时大卡变矮，省下的留给头图，功能区不跟着上下跳。 */
private val HEAD_CARD_HEIGHT = 126.dp

/**
 * 大卡离问好那一行多远，头图的主体就露在这一段里。按窗口高度取：手机竖屏约 100dp，
 * 横屏、小窗收窄，不把功能区挤出首屏。
 */
@Composable
private fun headGap(): Dp {
    val window = LocalWindowInfo.current.containerSize.height
    return with(LocalDensity.current) { (window * 0.11f).toDp() }.coerceIn(24.dp, 104.dp)
}

/** 会动的头图糊多少：液体的折痕、像素的格子透过来像脏东西，要糊到只剩颜色。 */
private val HEAD_LIVE_BLUR = 20.dp

private val HEAD_CARD_RADIUS = 24.dp

/** 大卡、小行右端的箭头离卡边都是这么远。 */
private val HEAD_CARD_END = 14.dp

/**
 * 头部的共享状态：头图画在滚动内容**后面**，靠这里的量跟着内容走——
 * 往上滑时一起滚走；下拉时从顶边中点等比放大，正好补上内容让出来的那一截。
 */
@Stable
internal class HeadStage(val scroll: ScrollState) {
    /** 头部内容（含状态栏留白）的高度。 */
    var heightPx by mutableIntStateOf(0)

    /** 问好那一行的高度：大字号时会超过一栏，头部跟着多让一截。 */
    var greetingPx by mutableIntStateOf(0)

    /** 整页内容此刻被下拉推下去多少。 */
    var pullPx by mutableFloatStateOf(0f)
        private set

    private var root: LayoutCoordinates? = null

    /** 挂在不随下拉移动的外层。 */
    val rootModifier: Modifier = Modifier.onGloballyPositioned { root = it }

    /** 挂在下拉容器里、会被推下去的那一层。 */
    val pulledModifier: Modifier = Modifier.onGloballyPositioned { node ->
        val base = root?.takeIf { it.isAttached && node.isAttached } ?: return@onGloballyPositioned
        val next = base.localPositionOf(node, Offset.Zero).y.coerceAtLeast(0f)
        if (kotlin.math.abs(next - pullPx) > 0.5f || (next == 0f && pullPx != 0f)) pullPx = next
    }
}

/** 头部的外观：铺不铺头图、字用什么颜色、大卡用哪种玻璃。 */
internal class HeadLook(
    val hero: HeroLook,
    /** 铺头图；false = 页面自己有壁纸，头部直接露出壁纸。 */
    val picture: Boolean,
    val ink: Color,
    val muted: Color,
    /** 头图是静止的图片：抓一张快照给玻璃取样。 */
    val still: Boolean,
    /** 头图会动（液体、像素）：快照跟不上，玻璃贴现糊的那一层。 */
    val live: Boolean,
) {
    /** 字是浅色的：状态栏图标也要跟着变浅。 */
    val lightInk: Boolean get() = picture && ink == Color.White
}

/** [wallpaper]：页面铺着用户选的壁纸。头图还是默认的液体时让给壁纸，自己挑过头图的照样显示。 */
@Composable
private fun rememberHeadLook(wallpaper: Boolean): HeadLook {
    val hero = rememberHeroLook()
    val picture = !wallpaper || hero.appearance.background != "liquid"
    val onSurface = MiuixTheme.colorScheme.onSurface
    val summary = MiuixTheme.colorScheme.onSurfaceVariantSummary
    return HeadLook(
        hero = hero,
        picture = picture,
        ink = if (picture) hero.ink else onSurface,
        muted = if (picture) hero.muted else summary,
        still = picture && hero.appearance.background in setOf("custom", "forest"),
        live = picture && hero.appearance.background !in setOf("custom", "forest", "solid"),
    )
}

/** 头图给玻璃的两种采样源：静止的图用快照 [glass]，会动的用糊好的那一层 [frost]；纯色都没有。 */
internal class HeadGlass(val glass: WallpaperGlass?, val frost: Backdrop?, val capture: Modifier, val refraction: Boolean)

@Composable
private fun rememberHeadGlass(look: HeadLook, refraction: Boolean): HeadGlass {
    val layer = rememberGraphicsLayer()
    val glass = rememberWallpaperGlass(layer, enabled = look.still, frostRadius = cardFrostRadius(refraction))
    val source = rememberLayerBackdrop(layer, onDraw = glass.recordBackground).also { it.onRecorded = glass::markDirty }
    val frostLayer = rememberGraphicsLayer()
    val radius = with(LocalDensity.current) { HEAD_LIVE_BLUR.toPx() }
    remember(frostLayer, radius) { frostLayer.renderEffect = BlurEffect(radius, radius, TileMode.Clamp) }
    val frost = rememberLayerBackdrop(frostLayer, onDraw = RecordHead)
    val capture = remember(source, frost, glass, look.still, look.live) {
        when {
            look.still -> Modifier.layerBackdrop(source).onGloballyPositioned { glass.coordinates = it }
            look.live -> Modifier.layerBackdrop(frost)
            else -> Modifier
        }
    }
    return HeadGlass(glass.takeIf { look.still }, frost.takeIf { look.live }, capture, refraction)
}

private val RecordHead: ContentDrawScope.() -> Unit = { drawContent() }

/** 一页首页的头部：滚动联动、外观、玻璃，以及「设置卡片外观」弹窗开没开。 */
@Stable
internal class HomeHeadState(val stage: HeadStage, val look: HeadLook, val glass: HeadGlass, val mood: LiquidMood, private val appearance: MutableState<Boolean>) {
    var showAppearance by appearance
}

/** [wallpaper] 见 [rememberHeadLook]；[refraction] 是用户的「液态折射」开关。 */
@Composable
internal fun rememberHomeHead(host: HomeHost, scroll: ScrollState, wallpaper: Boolean, refraction: Boolean): HomeHeadState {
    val stage = remember(scroll) { HeadStage(scroll) }
    val look = rememberHeadLook(wallpaper)
    val glass = rememberHeadGlass(look, refraction)
    val mood = rememberLiquidMood(host.nextUp?.startAt, examSoon = host.exam != null, appearance = look.hero.appearance)
    return HomeHeadState(stage, look, glass, mood, remember { mutableStateOf(false) })
}

/** 「设置卡片外观」弹窗，长按大卡打开。 */
@Composable
internal fun HomeHeadAppearance(host: HomeHost, head: HomeHeadState) {
    if (!head.showAppearance) return
    HeroAppearanceDialogHost(
        host, head.look.hero, host.nextUp?.startAt, examSoon = host.exam != null,
        onDismiss = { head.showAppearance = false },
    )
}

/** 头图：铺满顶端，往下淡进页面背景。放在滚动容器后面，撑满同一块区域。 */
@Composable
internal fun HeadPicture(head: HomeHeadState, alpha: () -> Float = { 1f }) {
    val stage = head.stage
    val look = head.look
    val glass = head.glass
    val covered by remember(stage) { derivedStateOf { stage.scroll.value > stage.heightPx / 3 } }
    LightStatusBarIcons(look.lightInk && !covered && LocalPageVisible.current.value && LocalShellChromeHidden.current?.value != true)
    if (!look.picture || stage.heightPx == 0) return
    val height = with(LocalDensity.current) { stage.heightPx.toDp() } + HEAD_BLEED
    Box(
        Modifier
            .fillMaxWidth()
            .height(height)
            .graphicsLayer {
                this.alpha = alpha()
                val pull = stage.pullPx
                transformOrigin = TransformOrigin(0.5f, 0f)
                val s = if (size.height > 0f) (size.height + pull) / size.height else 1f
                scaleX = s
                scaleY = s
                translationY = -stage.scroll.value.toFloat()
                // 底部的渐隐要把头图连同罩层一起擦淡
                compositingStrategy = CompositingStrategy.Offscreen
            }
            .drawWithCache {
                val fade = Brush.verticalGradient(
                    0f to Color.Black,
                    0.35f to Color.Black.copy(alpha = 0.86f),
                    0.7f to Color.Black.copy(alpha = 0.4f),
                    1f to Color.Transparent,
                    startY = size.height - HEAD_FADE.toPx(),
                    endY = size.height,
                )
                onDrawWithContent {
                    drawContent()
                    drawRect(fade, blendMode = BlendMode.DstIn)
                }
            },
    ) {
        HeroWallpaper(look.hero.appearance, head.mood, animated = !head.showAppearance, modifier = Modifier.matchParentSize().then(glass.capture))
    }
}

/** 问好与下面那行周次、网络。有顶栏时它就在顶栏那一排里，下拉、按钮都不碰它。 */
@Composable
internal fun HomeGreeting(host: HomeHost, look: HeadLook, modifier: Modifier = Modifier) {
    val name = host.greetingName
    val greeting = Greeting.of()
    Column(modifier.tabTitleSwipe()) {
        Text(
            if (name.isBlank()) greeting else "$greeting，$name",
            style = Editorial.masthead.copy(fontSize = 21.sp, lineHeight = 27.sp, letterSpacing = 0.sp),
            color = look.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val bright = look.lightInk || LocalIsDarkTheme.current
        Row(Modifier.heightIn(min = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            val today = todayOnCampus()
            val week = host.weekNumber.takeIf { HomeCard.WEEK_NUMBER in host.honoredCards && it in 1..MAX_TEACHING_WEEK }
            Text(
                listOfNotNull(
                    if (week != null) "第 $week 周 · ${WEEKDAY_NAMES_ZH[today.dayOfWeek.ordinal]}" else host.dateLabel,
                    SolarTerms.today(),
                ).joinToString(" · "),
                fontSize = 12.sp,
                color = look.muted,
                maxLines = 1,
                softWrap = false,
            )
            host.channelBadge?.let {
                Spacer(Modifier.width(6.dp))
                HomeChannelBadgePill(it, host.onChannelBadgeTap, compact = true, dark = bright)
            }
            host.statusLine?.let {
                Spacer(Modifier.width(9.dp))
                HeroStatusLine(it, look.muted, Modifier.weight(1f, fill = false), bright = bright, busy = host.pullRefreshing)
            }
        }
    }
}

/** 滚动内容最上面那一段：让出状态栏和问好那一行，下面是大卡。 */
@Composable
internal fun HeadSection(
    host: HomeHost,
    state: HomeHeadState,
    contentTopPadding: Dp,
    /** 有折叠顶栏：问好画在顶栏里，这里只留出一栏的高度；没有顶栏的端问好就画在这里。 */
    hasBar: Boolean,
    contentMaxWidth: Dp,
    modifier: Modifier = Modifier,
) {
    val stage = state.stage
    val look = state.look
    val headline = rememberHeadline(host)
    Box(Modifier.fillMaxWidth().onSizeChanged { stage.heightPx = it.height }, contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = contentMaxWidth).fillMaxWidth().then(modifier)) {
            Spacer(Modifier.height(contentTopPadding))
            when {
                hasBar -> {
                    val greeting = with(LocalDensity.current) { stage.greetingPx.toDp() }
                    Spacer(Modifier.height(maxOf(BAR_HEIGHT, greeting)))
                }
                HomeCard.GREETING in host.honoredCards ->
                    HomeGreeting(host, look, Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 10.dp))
            }
            val head = headline.head
            if (head.lead != null || head.line != null) {
                val gap = headGap()
                Column(
                    Modifier.fillMaxWidth().heightIn(min = gap + HEAD_CARD_HEIGHT).padding(start = 16.dp, end = 16.dp, top = gap),
                    verticalArrangement = Arrangement.Bottom,
                ) { HeadCard(host, head, headline.tip, headline.now, look, state.glass, onConfigure = { state.showAppearance = true }) }
            }
        }
    }
}

private class HeadContent(val head: HomeHeadline, val tip: Tip?, val now: LocalDateTime)

@Composable
private fun rememberHeadline(host: HomeHost): HeadContent {
    val honored = host.honoredCards
    // 倒计时按分钟走：跨过截止、开课的那一刻自己换下一件
    val now = com.xjtu.toolbox.ui.rememberCampusNow()
    val notices = host.bulletins.takeIf { HomeCard.BULLETIN_BAR in honored }.orEmpty()
    val tip = if (HomeCard.TIPS in honored) {
        remember(com.xjtu.toolbox.tips.TipsStore.revision, host.openableRouteIds) {
            com.xjtu.toolbox.tips.TipsStore.today(openableRouteIds = host.openableRouteIds)
        }
    } else null
    val scheduled = host.nextUp.takeIf { HomeCard.NEXT_UP in honored }
    val todos = host.inbox.takeIf { HomeCard.INBOX in honored }?.todos.orEmpty()
    val exam = host.exam.takeIf { HomeCard.GLANCE in honored }
    val hint = host.hint
    val head = remember(scheduled, todos, exam, notices, hint, tip, now) {
        HomeHeadlines.of(scheduled, todos, exam, notices, hint, hasTip = tip != null, now = now)
    }
    return HeadContent(head, tip, now)
}

/** 大卡加小行：同一块玻璃，小行没有内容时不占高度。 */
@Composable
private fun HeadCard(
    host: HomeHost,
    head: HomeHeadline,
    tip: Tip?,
    now: LocalDateTime,
    look: HeadLook,
    glass: HeadGlass,
    onConfigure: () -> Unit,
) {
    val anchor = rememberElementAnchor()
    var sheet by remember { mutableStateOf(false) }
    var sheetShown by remember { mutableStateOf(false) }
    val openSheet = { sheet = true; sheetShown = true }
    Box(Modifier.fillMaxWidth()) {
        CompositionLocalProvider(LocalWallpaperGlass provides (if (look.picture) glass.glass else LocalWallpaperGlass.current)) {
            Box(Modifier.matchParentSize().headGlass(look, glass))
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(HEAD_CARD_RADIUS))) {
            head.lead?.let { lead ->
                HeadLead(lead, look, onLongClick = onConfigure) { lead.route?.let(host::onRoute) ?: host.onProfile() }
            }
            head.line?.let { line ->
                if (head.lead != null) {
                    Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp).height(0.7.dp).background(look.ink.copy(alpha = 0.18f)))
                }
                HeadLine(
                    line, head.more, tip, now, look,
                    modifier = Modifier.morphSource(anchor),
                    onClick = when (line) {
                        is HeadItem.Todo -> ({ host.openTodo(line) })
                        is HeadItem.Exam -> ({ host.onRoute(AppRoute.Schedule) })
                        // 公告、小贴士要看正文、要能关掉，都在弹层里做
                        is HeadItem.Notice, HeadItem.Tip -> openSheet
                        is HeadItem.Hint -> null
                    },
                    onMore = openSheet,
                )
            }
        }
    }
    if (sheetShown) {
        HeadSheet(
            host, head, tip, now,
            visible = sheet,
            anchor = anchor,
            onClose = { sheet = false },
            onGone = { sheetShown = false },
        )
    }
}

private fun HomeHost.openTodo(todo: HeadItem.Todo) {
    val target = todo.item.route?.let(::appRouteOf)?.takeIf { openableRouteIds?.contains(it.id) != false }
    onRoute(target ?: AppRoute.Inbox)
}

/**
 * 大卡的玻璃，和首页卡片同一套：头图是静止图片时贴它的快照（设备支持且开了折射就带折射），
 * 头图会动时贴现糊的那一层，纯色头图只铺薄色；页面有壁纸时贴壁纸的快照。
 */
@Composable
private fun Modifier.headGlass(look: HeadLook, glass: HeadGlass): Modifier {
    val source = LocalWallpaperGlass.current
    // 头图上的字恒为浅色时玻璃按深色那一档配，不然白字压在白玻璃上
    val dark = if (look.picture) look.ink == Color.White else LocalIsDarkTheme.current
    val light = rememberWallpaperGlassLight(dark)
    return if (source != null && source.ready && glass.refraction && wallpaperGlassSupported) {
        liquidGlass(source, HEAD_CARD_RADIUS, tint = liquidGlassFill(dark), rimAlpha = wallpaperGlassRimAlpha(dark))
    } else {
        val fill = when {
            source != null && source.ready -> Color.White.copy(alpha = if (dark) 0.08f else 0.34f)
            dark -> Color.White.copy(alpha = 0.12f)
            else -> Color.White.copy(alpha = 0.62f)
        }
        // 没有快照可贴时 softGlass 只画薄色、柔光和细边
        softGlass(source?.takeIf { it.ready }?.let { SnapshotOnly } ?: glass.frost, HEAD_CARD_RADIUS, fill = fill, softLight = light, dark = dark)
    }
}

/** 只用快照、没有现糊的背景层可退：快照没到时 [softGlass] 不会走到它。 */
private val SnapshotOnly = com.kyant.backdrop.backdrops.emptyBackdrop()

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun HeadLead(lead: HomeNextUp, look: HeadLook, onLongClick: () -> Unit, onClick: () -> Unit) {
    val ink = look.ink
    val muted = look.muted
    // 两周都空着：一行说完，不拿一整张卡讲「没有」
    val nothing = lead.title == HomeHero.NOTHING_TITLE
    Row(
        Modifier
            .fillMaxWidth()
            .appCombinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = appSinkFeedback(),
                onClick = onClick,
                onLongClick = onLongClick,
                onLongClickLabel = "设置卡片外观",
            )
            .heightIn(min = if (nothing) 48.dp else 84.dp)
            .padding(start = 18.dp, end = HEAD_CARD_END, top = if (nothing) 11.dp else 14.dp, bottom = if (nothing) 11.dp else 14.dp)
            .height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val time = lead.timeLabel
        if (time != null) {
            Column {
                Text(
                    time,
                    style = Editorial.figure.copy(fontSize = 34.sp, lineHeight = 38.sp, fontWeight = FontWeight.Light),
                    color = ink,
                    maxLines = 1,
                    softWrap = false,
                )
                lead.timeCaption?.takeIf { it.isNotBlank() }?.let {
                    Text(it, fontSize = 12.sp, lineHeight = 16.sp, color = muted, maxLines = 1, softWrap = false)
                }
            }
            Box(
                Modifier.padding(horizontal = 14.dp).width(0.7.dp).fillMaxHeight().padding(vertical = 5.dp)
                    .background(ink.copy(alpha = 0.2f)),
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                lead.title,
                style = TextStyle(fontFamily = AppFontFamily, fontWeight = if (nothing) FontWeight.Medium else FontWeight.SemiBold, fontSize = if (nothing) 15.sp else 17.sp, lineHeight = 23.sp),
                color = ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val detail = lead.detail?.takeIf { it.isNotBlank() && !nothing }
            val eta = lead.eta?.takeIf { it.isNotBlank() }
            if (detail != null || eta != null || lead.quiet) {
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (detail != null) {
                        if (time != null && lead.route == AppRoute.Schedule) {
                            Icon(Icons.Outlined.Place, contentDescription = null, tint = muted, modifier = Modifier.size(13.dp))
                            Spacer(Modifier.width(3.dp))
                        }
                        Text(
                            detail,
                            fontSize = 12.5.sp,
                            lineHeight = 17.sp,
                            color = muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                    if (lead.quiet) {
                        Spacer(Modifier.width(5.dp))
                        Icon(Icons.Default.DarkMode, contentDescription = "上课勿扰已开", tint = muted, modifier = Modifier.size(12.dp))
                    }
                    if (eta != null) {
                        Text(
                            if (detail != null) " · $eta" else eta,
                            fontSize = 12.5.sp,
                            lineHeight = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = ink,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
        if (time == null && lead.route != null) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = muted, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun HeadLine(
    line: HeadItem,
    more: Int,
    tip: Tip?,
    now: LocalDateTime,
    look: HeadLook,
    modifier: Modifier,
    onClick: (() -> Unit)?,
    onMore: () -> Unit,
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 40.dp).height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .then(
                    if (onClick == null) Modifier
                    else Modifier.clickable(remember { MutableInteractionSource() }, appSinkFeedback(), onClick = onClick),
                )
                // 暖色条站在字的左边，字仍和上面的时间、标题对齐
                .padding(start = if (line.urgentAt(now)) 9.dp else 18.dp, end = 8.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (line.urgentAt(now)) {
                Box(Modifier.size(3.dp, 13.dp).clip(RoundedCornerShape(2.dp)).background(if (look.lightInk) LiquidCardAccent else MiuixTheme.colorScheme.error))
                Spacer(Modifier.width(6.dp))
            }
            Text(
                line.text(tip, now),
                fontSize = 13.sp,
                lineHeight = 18.sp,
                color = look.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (more > 0 || onClick != null) {
            Row(
                Modifier
                    .fillMaxHeight()
                    .clickable(remember { MutableInteractionSource() }, appSinkFeedback(), onClick = if (more > 0) onMore else onClick ?: onMore)
                    .padding(start = 6.dp, end = HEAD_CARD_END),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (more > 0) Text("还有 $more 件", fontSize = 12.5.sp, lineHeight = 18.sp, color = look.muted, maxLines = 1, softWrap = false)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = look.muted, modifier = Modifier.size(16.dp))
            }
        }
    }
}

/** 小行前面画不画那道暖色：重要公告、今天就到点的事。 */
private fun HeadItem.urgentAt(now: LocalDateTime): Boolean = when (this) {
    is HeadItem.Notice -> urgent
    is HeadItem.Todo -> at != null && at.date <= now.date
    is HeadItem.Exam -> exam.startAt.date.toEpochDays() - now.date.toEpochDays() <= 1
    else -> false
}

private fun HeadItem.text(tip: Tip?, now: LocalDateTime): String = when (this) {
    is HeadItem.Todo -> {
        val prefix = when {
            at == null -> "待办"
            at <= now -> "已逾期"
            at.date == now.date -> if (at.hour >= 18) "今晚截止" else "今天截止"
            else -> HomeHero.dateLabel(at.date, now.date) + "截止"
        }
        "$prefix：${item.title}"
    }
    is HeadItem.Exam -> when (val days = (exam.startAt.date.toEpochDays() - now.date.toEpochDays()).toInt()) {
        0, 1, 2 -> HomeHero.dateLabel(exam.startAt.date, now.date)
        else -> "$days 天后"
    } + "考${exam.title}"
    is HeadItem.Notice -> (if (bulletin.isPoll) "调查" else if (urgent) bulletinLevelLabel(bulletin.level) else "公告") + "：${bulletin.title}"
    is HeadItem.Hint -> text
    HeadItem.Tip -> "小贴士：${tip?.title.orEmpty()}"
}

/** 「还有 N 件」点开的弹层：待办和考试按时间排，公告在它们后面（重要的在最前），最后进收纳。 */
@Composable
private fun HeadSheet(
    host: HomeHost,
    head: HomeHeadline,
    tip: Tip?,
    now: LocalDateTime,
    visible: Boolean,
    anchor: com.xjtu.toolbox.ui.overlay.ElementAnchor,
    onClose: () -> Unit,
    onGone: () -> Unit,
) {
    val leave: (() -> Unit) -> Unit = { action -> onGone(); action() }
    val notices = head.rest.filterIsInstance<HeadItem.Notice>()
    val dated = head.rest.filter { it is HeadItem.Todo || it is HeadItem.Exam }
    val panel: @Composable (List<HeadItem.Notice>) -> Unit = { list ->
        BulletinNoticePanel(
            bulletins = list.map { it.bulletin },
            onTap = { leave { host.onBulletinTap(it) } },
            onDetail = { bulletin, _ -> leave { host.onBulletinDetail(bulletin, null) } },
            onDismiss = host::onBulletinDismiss,
        )
    }
    MorphSheet(
        visible = visible,
        onDismissRequest = onClose,
        onDismissed = onGone,
        anchor = anchor,
        title = if (head.rest.isEmpty()) "小贴士" else "接下来 ${head.rest.size} 件",
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            notices.filter { it.urgent }.takeIf { it.isNotEmpty() }?.let { panel(it) }
            if (dated.isNotEmpty()) {
                Column(Modifier.fillMaxWidth()) {
                    dated.forEach { item ->
                        DatedRow(item, now) {
                            leave {
                                if (item is HeadItem.Todo) host.openTodo(item) else host.onRoute(AppRoute.Schedule)
                            }
                        }
                    }
                }
            }
            notices.filterNot { it.urgent }.takeIf { it.isNotEmpty() }?.let { panel(it) }
            if (head.line == HeadItem.Tip && tip != null) {
                HomeTipPanel(onRoute = { leave { host.onRoute(it) } }, bottomGap = 0.dp, openableRouteIds = host.openableRouteIds)
            }
            if (HomeCard.INBOX in host.honoredCards) {
                TextLink(
                    text = "打开收纳",
                    chevron = true,
                    onClick = { leave { host.onRoute(AppRoute.Inbox) } },
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
            }
        }
    }
}

@Composable
private fun DatedRow(item: HeadItem, now: LocalDateTime, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val bar: Color
    val title: String
    val from: String
    val time: String?
    when (item) {
        is HeadItem.Todo -> {
            bar = Color(item.item.colorArgb ?: InboxCategories.argb(item.item.category))
            title = item.item.title
            from = item.item.source
            time = HomeHeadlines.whenText(item.at, now)
        }
        is HeadItem.Exam -> {
            bar = colors.error
            title = item.exam.title
            from = listOfNotNull("考试", item.exam.place).joinToString(" · ")
            // 正在考的那场还没结束，不能说「已逾期」
            time = if (item.exam.startAt.date <= now.date) item.exam.label else HomeHeadlines.whenText(item.exam.startAt, now, item.exam.hasClock)
        }
        else -> return
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(remember { MutableInteractionSource() }, appSinkFeedback(), onClick = onClick)
            .heightIn(min = 52.dp)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(3.dp, 26.dp).clip(RoundedCornerShape(2.dp)).background(bar))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MiuixTheme.textStyles.body2, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (from.isNotBlank()) {
                Text(from, style = MiuixTheme.textStyles.footnote1, color = colors.onSurfaceVariantSummary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (time != null) {
            Spacer(Modifier.width(10.dp))
            Text(
                time,
                style = MiuixTheme.textStyles.footnote1,
                fontWeight = if (item.urgentAt(now)) FontWeight.SemiBold else FontWeight.Normal,
                color = if (item.urgentAt(now)) colors.error else colors.onSurfaceVariantSummary,
                maxLines = 1,
            )
        }
    }
}
