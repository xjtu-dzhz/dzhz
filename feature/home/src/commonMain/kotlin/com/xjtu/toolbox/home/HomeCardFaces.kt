package com.xjtu.toolbox.home

import com.xjtu.toolbox.home.l10n.HomeStrings
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.ui.PrivateThings
import com.xjtu.toolbox.ui.skin.AppSkins
import io.github.dzhz.ui.board.CardFace
import io.github.dzhz.ui.board.CardLine
import io.github.dzhz.ui.board.CardTone
import io.github.dzhz.ui.board.CardVeil
import io.github.dzhz.ui.nav.ZoomOrigin

/** 一个功能入口换成卡片板上的卡面。 */
internal fun HomeServiceRow.toFace(openCard: (ZoomOrigin) -> Unit): CardFace {
    // 「课程 · 截止时间」：放不下时截课程名，截止时间总要看全
    val cut = if (key in TITLED_TILES) statDetail.orEmpty().lastIndexOf(" · ") else -1
    return CardFace(
        key = key, icon = icon, title = title, subtitle = subtitle,
        colors = homeCardColors(key, color),
        onClick = onClick,
        onOpenFrom = openCard,
        stat = stat,
        statDetail = if (cut > 0) statDetail?.substring(0, cut) else statDetail,
        statDetailEnd = if (cut > 0) statDetail?.substring(cut) else null,
        tone = when (tone) {
            HomeTone.NORMAL -> CardTone.NORMAL
            HomeTone.ACCENT -> CardTone.ACCENT
            HomeTone.ALERT -> CardTone.ALERT
            HomeTone.MUTED -> CardTone.MUTED
        },
        lines = lines.map { CardLine(it.text, it.link, it.detail, it.badge, if (it.sensitive) recentVeil else null) },
        onLink = onLink,
        heroIsTitle = heroIsTitle,
        sentence = key in LIST_TILES,
        scene = AppSkins.scene(key),
        statVeil = statVeil,
        detailVeil = detailVeil,
        art = art,
    )
}

/** 大字、说明要遮时怎么遮，两种首页共用；读屏念「校园卡余额，已隐藏」。 */
internal val HomeServiceRow.statVeil: CardVeil?
    get() = if (sensitive) CardVeil(PrivateThings.Amounts, if (key == AppRoute.CampusCard.id) HomeStrings.current.summaryCardBalance else title) else null
internal val HomeServiceRow.detailVeil: CardVeil? get() = if (detailSensitive) recentVeil else null

/** 说明和明细写的都是最近几条：校园卡是消费，成绩是分数。 */
private val HomeServiceRow.recentVeil: CardVeil
    get() = CardVeil(
        PrivateThings.Amounts,
        when (key) {
            AppRoute.CampusCard.id -> HomeStrings.current.summaryRecentSpend
            AppRoute.JwappScore.id -> HomeStrings.current.summaryRecentGrades
            else -> title
        },
    )

/** 速览格的内容按状态排进卡片、分类行。 */
internal fun HomeGlanceItem.toStat() =
    HomeStat(number?.let { yuanText(it.toFloat()) } ?: value, caption, sensitive = sensitive, detailSensitive = captionSensitive)

/**
 * 状态天生是一句话、不适合当大字数字排的功能（空教室「今日暂无空教室」、通知「3 条未读」）。
 *
 * 名单与「小组件模式」那一套保持一致；用路由 id 而不是字符串字面量，改名时会一起变。
 */
internal val LIST_TILES = setOf(
    AppRoute.Lms().id,
    AppRoute.Community.id,
    AppRoute.Games.id,
    AppRoute.Agent.id,
    AppRoute.Notification.id,
    AppRoute.YellowPage.id,
)

/** 大字是一条标题、说明写它属于谁和什么时候截止的功能。 */
internal val TITLED_TILES = setOf(AppRoute.Lms().id)
