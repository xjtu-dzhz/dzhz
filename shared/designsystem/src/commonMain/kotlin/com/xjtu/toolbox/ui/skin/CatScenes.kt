package com.xjtu.toolbox.ui.skin

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import com.xjtu.toolbox.nav.AppRoute

// 「小猫」每个功能的卡片画面。画布一律 100×100，脚踩 y=100；猫头、爪子、尾巴是公用零件，
// 每张只另画一两件道具。

private val Orange = Color(0xFFF3A85C)
private val OrangeDark = Color(0xFFDB8138)
private val Gray = Color(0xFF868DA0)
private val GrayDark = Color(0xFF646B80)
private val White = Color(0xFFFFF3E2)
private val WhiteDark = Color(0xFFE3C9A6)
private val Pink = Color(0xFFF5A8A0)
private val Muzzle = Color(0xFFFFF6EA)
private val Line = Color(0xFF4B3529)
private val Red = Color(0xFFD9685F)
private val Rose = Color(0xFFE58A7B)
private val Paper = Color(0xFFFFFDF8)
private val PaperEdge = Color(0xFFE2CDB4)
private val Wood = Color(0xFFD9A66C)
private val WoodDark = Color(0xFFBF8547)
private val Blue = Color(0xFF7FA9BF)
private val BlueDark = Color(0xFF56809A)
private val Green = Color(0xFF7DB89E)
private val GreenDark = Color(0xFF4F8F75)
private val Gold = Color(0xFFF2C14E)

private enum class Coat(val fur: Color, val stripe: Color) { ORANGE(Orange, OrangeDark), GRAY(Gray, GrayDark), WHITE(White, WhiteDark) }

private enum class Look { HAPPY, OPEN, ASLEEP, SAD }

private fun oval(cx: Float, cy: Float, rx: Float, ry: Float = rx): String =
    "M${cx - rx} ${cy}a$rx $ry 0 1 0 ${rx * 2} 0a$rx $ry 0 1 0 ${-rx * 2} 0Z"

private fun rect(x: Float, y: Float, w: Float, h: Float, r: Float = 0f): String =
    if (r <= 0f) "M$x ${y}h${w}v${h}h${-w}Z"
    else "M${x + r} ${y}h${w - 2 * r}a$r $r 0 0 1 $r ${r}v${h - 2 * r}a$r $r 0 0 1 ${-r} ${r}h${-(w - 2 * r)}a$r $r 0 0 1 ${-r} ${-r}v${-(h - 2 * r)}a$r $r 0 0 1 $r ${-r}Z"

private fun fill(d: String, color: Color, alpha: Float = 1f) = SkinShape(d, fill = color, alpha = alpha)
private fun line(d: String, color: Color, width: Float, alpha: Float = 1f) = SkinShape(d, stroke = color, width = width, alpha = alpha)

/** 猫头，中心 ([x], [y])，[s]=1 时宽约 88。 */
private fun cat(x: Float, y: Float, s: Float, look: Look = Look.HAPPY, coat: Coat = Coat.ORANGE): List<SkinShape> = buildList {
    add(fill("M-36 -14L-33 -44C-32 -48 -28 -48 -25 -45L-8 -29ZM36 -14L33 -44C32 -48 28 -48 25 -45L8 -29Z", coat.fur))
    add(fill("M-31 -24L-29 -39L-17 -30ZM31 -24L29 -39L17 -30Z", Pink))
    add(fill(oval(0f, 0f, 42f, 33f), coat.fur))
    add(line("M0 -31V-20M-11 -30L-9 -21M11 -30L9 -21M-40 -2L-31 -1M40 -2L31 -1M-38 8L-30 6M38 8L30 6", coat.stripe, 4f))
    add(fill(oval(0f, 13f, 17f, 12f), Muzzle))
    when (look) {
        Look.HAPPY -> add(line("M-23 0q6 -8 12 0M11 0q6 -8 12 0", Line, 3.4f))
        Look.ASLEEP -> add(line("M-23 -2q6 6 12 0M11 -2q6 6 12 0", Line, 3.4f))
        Look.OPEN, Look.SAD -> {
            val r = if (look == Look.SAD) 7f else 5f
            add(fill(oval(-17f, -1f, r, r + 1f) + oval(17f, -1f, r, r + 1f), Line))
            add(fill(oval(-19f, -4f, 2f) + oval(15f, -4f, 2f), Color.White))
            if (look == Look.SAD) add(line("M-28 -13l13 -3M28 -13l-13 -3", Line, 2.8f))
        }
    }
    add(fill("M-4 7H4L0 11.5Z", Red))
    add(line(if (look == Look.SAD) "M-6 18q6 -6 12 0" else "M0 11.5q-4 6 -8 2M0 11.5q4 6 8 2", Line, 2.2f))
}.placed(x, y, s)

/** 搭在东西边上的两只前爪。 */
private fun paws(x1: Float, x2: Float, y: Float, coat: Coat = Coat.ORANGE): List<SkinShape> = listOf(
    fill(oval(x1, y, 7f, 5f) + oval(x2, y, 7f, 5f), coat.fur),
    line("M${x1 - 2} ${y}v3M${x1 + 2} ${y}v3M${x2 - 2} ${y}v3M${x2 + 2} ${y}v3", coat.stripe, 1.4f),
)

private fun print(x: Float, y: Float, s: Float, color: Color, alpha: Float = 1f): List<SkinShape> = listOf(
    fill(oval(0f, 4f, 6.2f, 5f) + oval(-7f, -2.5f, 2.3f, 3f) + oval(-2.7f, -6f, 2.3f, 3f) + oval(2.7f, -6f, 2.3f, 3f) + oval(7f, -2.5f, 2.3f, 3f), color, alpha),
).placed(x, y, s)

private val Sheet = Rect(0f, 0f, 100f, 100f)
private fun art(vararg parts: List<SkinShape>) = SkinArt(Sheet, parts.toList().flatten())
private operator fun SkinShape.unaryPlus() = listOf(this)

// 底色与地面的几组搭配，同一类功能里换着用，整页不至于一个色
private class Mat(val back: Color, val ground: Color)

/** 场所层用的淡色：比底色深一点点，字压在上面照样清楚。 */
private fun box(w: Float, h: Float, vararg parts: List<SkinShape>) = SkinArt(Rect(0f, 0f, w, h), parts.toList().flatten())

private val Peach = Mat(Color(0xFFFFE8D2), Color(0xFFF2BE8C))
private val Blush = Mat(Color(0xFFFBE0DC), Color(0xFFE98F86))
private val Mint = Mat(Color(0xFFDCEFE6), Color(0xFF8CC2AF))
private val Sky = Mat(Color(0xFFD7EBEE), Color(0xFF8CC0BF))
private val Butter = Mat(Color(0xFFFFF1CC), Color(0xFFEBC77A))
private val Lilac = Mat(Color(0xFFEBE3F4), Color(0xFFBBA4D6))
private val Latte = Mat(Color(0xFFF1E6DA), Color(0xFFCDB299))

private fun on(mat: Mat, vararg parts: List<SkinShape>, bleed: Boolean = false) = SkinScene(mat.back, mat.ground, art(*parts), bleed = bleed)

internal val CatScenes: Map<String, SkinScene> by lazy {
    mapOf(
        AppRoute.Library.id to LibraryScene,
        AppRoute.CampusCard.id to CanteenScene,
        AppRoute.CampusBus.id to BusScene,
        AppRoute.Schedule.id to ScheduleScene,
        // ── 教务 ──
        AppRoute.Lms().id to on(
            Sky,
            cat(50f, 68f, .8f, Look.OPEN), +fill("M50 14L92 30L50 46L8 30Z", Line), +fill("M28 38v8c10 8 34 8 44 0v-8L50 46Z", Color(0xFF6A4D3C)),
            +line("M88 31v18", Gold, 2.6f), +fill(oval(88f, 52f, 3.6f), Gold),
        ),
        AppRoute.SchoolCourse.id to on(
            Lilac,
            cat(46f, 66f, .82f, Look.OPEN), +fill(oval(62f, 62f, 17f), Color(0xFFDFF1F5), .72f), +fill(oval(61f, 64f, 8f, 9f), Line),
            +fill(oval(58f, 60f, 3f), Color.White), +line(oval(62f, 62f, 17f), WoodDark, 4.5f), +line("M75 75L90 92", WoodDark, 7f),
        ),
        AppRoute.Attendance.id to on(
            Blush,
            print(12f, 84f, .8f, Rose), print(27f, 72f, .8f, Rose), print(41f, 85f, .8f, Rose),
            +line("M66 78C54 70 50 50 62 44", Orange, 9f), +fill("M100 48C82 44 66 58 66 80V100H100Z", Orange), +line("M82 52l4 10M92 49l3 11", OrangeDark, 4f), bleed = true,
        ),
        AppRoute.JwappScore.id to on(
            Peach,
            +fill(rect(8f, 74f, 24f, 26f, 4f), Gold), +fill(rect(38f, 58f, 24f, 42f, 4f), Orange), +fill(rect(68f, 42f, 24f, 58f, 4f), Rose),
            cat(80f, 26f, .44f), paws(72f, 88f, 42f), +line("M20 74V56", Line, 2.6f), +fill("M20 55l13 5l-13 5Z", Red),
        ),
        AppRoute.Judge.id to on(
            Peach,
            cat(38f, 74f, .66f), +fill(rect(48f, 10f, 46f, 32f, 9f), Paper), +fill("M58 40l-4 12l14 -11Z", Paper),
            +fill("M71 15l3.400 7l7.600 1l-5.500 5.300l1.400 7.600L71 32.200l-6.900 3.700l1.400 -7.600L60 23l7.600 -1Z", Gold),
        ),
        AppRoute.DegreeProgress.id to on(
            Mint,
            +fill("M4 100V82H28V66H52V50H76V34H100V100Z", Green), +line("M4 82H28V66H52V50H76V34H100", GreenDark, 2.6f),
            cat(40f, 48f, .42f, Look.OPEN), paws(33f, 47f, 65f), +line("M88 34V8", Line, 2.8f), +fill("M88 8l-17 6l17 6Z", Red), bleed = true,
        ),
        AppRoute.Transcript.id to on(
            Sky,
            cat(50f, 34f, .52f), +fill(rect(18f, 44f, 64f, 56f, 5f), Paper), +line("M28 58h30M28 68h38M28 78h24", PaperEdge, 4f),
            +fill("M66 84l-5 16l7 -4l7 4l-5 -16Z", BlueDark), +fill(oval(68f, 80f, 9f), Gold), print(68f, 80f, .55f, WoodDark), paws(28f, 58f, 45f),
        ),
        AppRoute.Certificates.id to on(
            Latte,
            +fill(rect(10f, 46f, 62f, 54f, 5f), Paper), +line("M20 60h30M20 70h38", PaperEdge, 4f), print(33f, 86f, 1f, Red, .8f),
            +fill("M62 100C62 78 72 66 88 64H100V100Z", Orange), +fill(oval(64f, 84f, 11f, 8f), Orange), +line("M60 84v5M66 85v5", OrangeDark, 2f), +line("M84 72l4 9M93 69l3 9", OrangeDark, 4f), bleed = true,
        ),
        AppRoute.StudentInfo.id to on(
            Butter,
            +line("M40 6L50 24L60 6", BlueDark, 5f), +fill(rect(16f, 24f, 68f, 76f, 8f), Paper), +fill(rect(42f, 20f, 16f, 8f, 3f), Line),
            +fill(rect(26f, 36f, 48f, 40f, 6f), Color(0xFFCFE6EC)), cat(50f, 60f, .46f, Look.OPEN), +line("M32 86h36M40 93h20", PaperEdge, 4f),
        ),
        // ── 学习 ──
        AppRoute.EmptyRoom.id to on(
            Sky,
            +fill(rect(22f, 8f, 56f, 92f, 4f), WoodDark), +fill(rect(28f, 14f, 44f, 86f, 2f), Color(0xFF6E5342)), cat(56f, 60f, .5f, Look.OPEN),
            +fill("M28 14L48 22V100H28Z", Wood), +fill(oval(43f, 62f, 2.6f), Gold), paws(49f, 62f, 84f),
        ),
        AppRoute.Jiaocai.id to on(
            Butter,
            cat(48f, 38f, .54f, Look.ASLEEP), +fill(rect(12f, 60f, 70f, 13f, 3f), Rose), +fill(rect(18f, 73f, 70f, 13f, 3f), Green), +fill(rect(10f, 86f, 72f, 14f, 3f), Blue),
            +line("M20 66.500h30M26 79.500h30M18 93h30", Color.White, 2.4f, .7f), paws(30f, 66f, 60f),
        ),
        AppRoute.Zyxf.id to on(
            Peach,
            +fill("M58 20l22 6l-8 32l-22 -6Z", Paper), +line("M62 29l12 3M60 37l12 3", PaperEdge, 2.6f), cat(38f, 44f, .56f),
            +fill(rect(10f, 60f, 80f, 40f, 3f), Wood), +fill("M10 60h80l6 -9H4Z", WoodDark), +fill(rect(44f, 60f, 12f, 40f), Color(0xFFEBCB9C)), paws(26f, 50f, 60f), print(74f, 82f, .9f, WoodDark, .8f),
        ),
        AppRoute.Faculty.id to on(
            Latte,
            cat(50f, 62f, .86f, Look.OPEN, Coat.GRAY), +line(oval(35.4f, 61f, 11f) + oval(64.6f, 61f, 11f) + "M46.400 60q3.600 -3 7.200 0", Line, 2.8f),
            +fill("M50 92l-13 -6v13ZM50 92l13 -6v13Z", Red), +fill(oval(50f, 92f, 3.6f), Line),
        ),
        // ── 生活 ──
        AppRoute.Notification.id to on(
            Butter,
            +fill("M34 30L32 10C32 6 36 5 39 8L50 20L61 8C64 5 68 6 68 10L66 30Z", Orange), +fill("M50 18C28 18 22 36 22 54C22 72 14 78 14 84H86C86 78 78 72 78 54C78 36 72 18 50 18Z", Gold),
            +fill(oval(50f, 90f, 9f, 8f), WoodDark), +line("M35 52q6 -8 12 0M53 52q6 -8 12 0", Line, 3f), +fill("M46 60h8l-4 4.500Z", Red), +line("M50 64q-4 5 -8 1M50 64q4 5 8 1", Line, 2f),
        ),
        AppRoute.PaymentCode.id to on(
            Mint,
            +fill(rect(24f, 6f, 52f, 94f, 9f), Line), +fill(rect(29f, 13f, 42f, 80f, 4f), Paper),
            +fill(rect(34f, 22f, 12f, 12f, 2f) + rect(54f, 22f, 12f, 12f, 2f) + rect(34f, 42f, 12f, 12f, 2f) + rect(54f, 42f, 5f, 5f) + rect(61f, 49f, 5f, 5f), Line), print(50f, 74f, 1.2f, Orange), paws(24f, 76f, 62f),
        ),
        AppRoute.Coupon.id to on(
            Blush,
            cat(50f, 44f, .72f), +fill(oval(50f, 86f, 44f, 13f), Paper), +fill(oval(50f, 84f, 33f, 8f), Color(0xFFF3E4D0)),
            +fill("M26 82C36 70 58 70 68 82L80 74V92L68 84C58 94 36 94 26 82Z", Blue), +fill(oval(36f, 81f, 2f), Line),
        ),
        AppRoute.SchoolCalendar.id to on(
            Lilac,
            +fill(oval(74f, 22f, 13f), Gold), +fill("M10 100C8 72 32 58 56 60S94 74 92 100Z", Orange), +line("M56 62v10M68 64v10M80 70l-2 9", OrangeDark, 4f), cat(30f, 76f, .54f, Look.ASLEEP),
        ),
        AppRoute.Venue.id to on(
            Mint,
            +line("M78 100L66 62", WoodDark, 7f), +line(oval(58f, 34f, 21f, 27f), WoodDark, 5f), +line("M44 20l30 26M40 34l30 24M60 8l16 14M74 20L42 48M78 34L52 58M64 10L40 30", Color.White, 1.8f, .9f),
            cat(30f, 76f, .56f, Look.OPEN), +fill(oval(84f, 88f, 10f), Color(0xFFD6E36B)), +line("M76 83q8 5 16 0M76 93q8 -5 16 0", Color.White, 2f),
        ),
        AppRoute.Fitness.id to on(
            Sky,
            +line("M2 48h18M0 62h14M4 76h16", Color.White, 4f), cat(60f, 60f, .82f, Look.OPEN), +fill("M27 42C40 32 80 32 93 42L92 51C80 41 40 41 28 51Z", Red), +line("M27 46l-13 -8M27 48l-14 3", Red, 5f),
        ),
        AppRoute.YellowPage.id to on(
            Butter,
            cat(50f, 40f, .66f), +fill("M18 100C18 78 30 72 50 72S82 78 82 100Z", Red), +fill(oval(50f, 88f, 10f), Paper), +line(oval(50f, 88f, 4f), Red, 2f),
            +fill("M10 74C10 58 90 58 90 74C90 80 74 80 74 74C74 68 26 68 26 74C26 80 10 80 10 74Z", Color(0xFFB84C46)), paws(16f, 84f, 68f),
        ),
        // ── 工具 ──
        AppRoute.Agent.id to on(
            Lilac,
            +fill("M30 34L28 12C28 8 32 7 35 10L48 26ZM70 34L72 12C72 8 68 7 65 10L52 26Z", Orange), +fill("M32 26L32 15L40 23ZM68 26L68 15L60 23Z", Pink),
            +fill("M24 92C8 92 2 82 4 70C5 60 12 55 18 54C16 38 30 26 46 30C56 20 78 24 80 42C92 44 98 54 96 68C95 84 84 94 70 90C60 96 38 97 24 92Z", Line),
            +fill(rect(38f, 52f, 7f, 18f, 3.5f) + rect(55f, 52f, 7f, 18f, 3.5f), Color.White),
        ),
        AppRoute.WebVpnConverter.id to on(
            Latte,
            +line("M30 52V38C30 10 70 10 70 38V52", GrayDark, 9f), +fill(rect(16f, 48f, 68f, 52f, 10f), Gold), cat(50f, 78f, .5f, Look.OPEN),
        ),
        "xjtu_links" to on(
            Sky,
            +fill("M26 34L22 10C22 6 26 5 29 8L46 22ZM74 34L78 10C78 6 74 5 71 8L54 22Z", Orange), +fill(oval(50f, 60f, 38f), Blue),
            +fill("M22 44C32 36 46 42 40 54S24 64 18 58ZM58 32C72 34 80 44 80 54C72 58 60 52 58 44ZM46 74C56 68 70 72 68 82C62 92 48 94 46 86Z", Green), +line("M36 60q6 -8 12 0M54 60q6 -8 12 0M50 68q-4 5 -8 1M50 68q4 5 8 1", Line, 3f),
        ),
        AppRoute.OfficialServices.id to on(
            Latte,
            +fill("M22 40L20 18C20 14 24 13 27 16L40 28ZM78 40L80 18C80 14 76 13 73 16L60 28Z", Orange), +fill("M8 46L50 20L92 46Z", OrangeDark), +fill(rect(14f, 46f, 72f, 54f), Paper),
            +fill(rect(20f, 52f, 9f, 40f, 2f) + rect(71f, 52f, 9f, 40f, 2f), PaperEdge), +fill("M38 100V74C38 58 62 58 62 74V100Z", Color(0xFF6E5342)), cat(50f, 84f, .24f, Look.OPEN), print(50f, 39f, .8f, Muzzle),
        ),
        AppRoute.SchoolLinks.id to on(
            Mint,
            cat(24f, 70f, .5f), cat(76f, 70f, .5f, Look.HAPPY, Coat.WHITE), +line("M34 86C44 100 56 100 66 86", Rose, 3f), +fill(oval(50f, 34f, 15f), Rose), +line("M38 28c10 -3 20 1 25 11M37 37c9 -2 17 2 21 10", Color(0xFFC96A5C), 2f), +line("M60 46C74 50 78 56 76 60", Rose, 2.6f),
        ),
        AppRoute.Community.id to on(
            Blush,
            cat(28f, 78f, .5f), cat(74f, 78f, .5f, Look.OPEN, Coat.GRAY), +fill(rect(6f, 14f, 42f, 26f, 9f) + "M20 39l-2 11l12 -11Z", Paper), +fill(rect(54f, 22f, 40f, 24f, 9f) + "M80 45l2 10l-12 -10Z", Gold),
            +fill(oval(18f, 27f, 2.6f) + oval(27f, 27f, 2.6f) + oval(36f, 27f, 2.6f), Rose), print(74f, 34f, .7f, Line),
        ),
        // ── 娱乐 ──
        AppRoute.Games.id to on(
            Lilac,
            cat(50f, 42f, .7f), +fill("M22 66H78C92 66 98 80 94 92C90 102 78 98 74 90H26C22 98 10 102 6 92C2 80 8 66 22 66Z", Line), +line("M24 74v12M18 80h12", Color.White, 4f), +fill(oval(74f, 76f, 4f), Red), +fill(oval(82f, 83f, 4f), Gold), paws(14f, 86f, 70f),
        ),
        AppRoute.Match.id to on(
            Blush,
            +fill("M50 40C34 28 30 20 33 12C37 4 47 6 50 14C53 6 63 4 67 12C70 20 66 28 50 40Z", Red), cat(29f, 74f, .58f), cat(72f, 74f, .58f, Look.HAPPY, Coat.WHITE),
        ),
        AppRoute.SsActivity.id to on(
            Butter,
            cat(50f, 68f, .82f), +fill("M34 40L52 2L68 40C58 45 44 45 34 40Z", BlueDark), +line("M42 24l18 5M38 34l27 6", Gold, 3.4f), +fill(oval(52f, 4f, 5f), Red),
            +fill(rect(8f, 20f, 5f, 5f), Rose), +fill(rect(84f, 14f, 5f, 5f), Green), +fill(oval(20f, 40f, 2.4f) + oval(90f, 38f, 2.4f), Gold),
        ),
        AppRoute.TermReport.id to on(
            Latte,
            +fill(rect(10f, 22f, 80f, 78f, 6f), Rose), +fill(rect(20f, 22f, 70f, 78f, 4f), Paper), +fill(rect(30f, 34f, 44f, 42f, 3f), Color(0xFFCFE6EC)), cat(52f, 60f, .42f), +line("M32 86h34", PaperEdge, 4f), +fill("M66 26l16 8l-3 6l-16 -8Z", Gold, .85f),
        ),
    )
}

// ── 场景 ──
// 主体仍画在 100×100 里、脚踩 y=100；场所是另外几层，由 App 横着接、往上摞。

/** 图书馆：一层层书架，猫坐在台灯下看书。 */
private val LibraryScene: SkinScene = run {
    val shelf = Color(0xFFC3E0D3)
    val spines = listOf(4f to 22f, 12f to 17f, 19f to 24f, 29f to 20f, 36f to 25f, 52f to 21f, 60f to 24f, 68f to 18f, 84f to 23f, 92f to 19f)
    SkinScene(
        back = Mint.back, ground = Color(0xFFC98F55),
        layers = listOf(
            SkinLayer(
                box(
                    104f, 34f,
                    +fill(spines.joinToString("") { (x, h) -> rect(x, 30f - h, 6.4f, h, 1f) }, shelf),
                    +fill("M43 30L47 9L52 10L49 30Z", shelf), +fill(rect(0f, 30f, 104f, 2.6f), Color(0xFFB2D6C6)),
                ),
                height = 27f, stack = true, lift = 4f,
            ),
            SkinLayer(box(60f, 10f, +line("M6 5h20M36 7h16", Color(0xFFB57B43), 1.4f)), height = 10f, at = LayerEdge.GROUND),
            // 桌上一摞书和一杯热茶
            SkinLayer(
                box(
                    70f, 62f,
                    +fill(rect(2f, 48f, 62f, 14f, 3f), Rose), +fill(rect(8f, 35f, 56f, 13f, 3f), Blue), +fill(rect(4f, 24f, 50f, 11f, 3f), Gold),
                    +fill(rect(54f, 50.5f, 10f, 9f, 1f) + rect(54f, 37f, 10f, 9f, 1f) + rect(45f, 26f, 9f, 7f, 1f), Paper), +line("M9 52v6M14 39v5M10 27.500v4", Color.White, 1.8f, .7f),
                    +line("M40 12q7 0 6 5t-7 4", Paper, 2.6f), +fill("M20 9H41L39 22Q38 24 36 24H25Q23 24 22 22Z", Paper), print(30.5f, 16.5f, .5f, Rose), +line("M27 5q-2 -2 0 -5M34 5q2 -2 0 -5", Color.White, 1.8f, .8f),
                ),
                height = 46f, at = LayerEdge.BESIDE, repeat = false, x = .09f, minSide = 130f,
            ),
        ),
        figure = art(
            // 台灯与光
            +fill("M6 34L30 34L46 92H-8Z", Color(0xFFFFE9A8), .5f), +line("M18 98V52Q18 36 22 34", Line, 3f), +fill("M6 36Q8 20 20 20T34 36Z", Gold), +fill(rect(9f, 95f, 18f, 5f, 2f), Line),
            // 身子
            +fill("M36 100C31 74 44 52 63 52S95 74 90 100Z", Orange), +fill("M50 100C48 84 54 74 63 74S78 84 76 100Z", Muzzle), +line("M38 84l7 -2M37 91l7 -1M88 84l-7 -2M89 91l-7 -1", OrangeDark, 2.4f),
            +line("M88 97C102 98 100 82 95 80", Orange, 6f),
            cat(63f, 42f, .6f, Look.OPEN),
            // 摊开的书
            +fill("M63 84C54 77 42 76 32 79V98C42 95 54 96 63 100C72 96 84 95 94 98V79C84 76 72 77 63 84Z", Paper), +fill("M63 84C72 77 84 76 94 79V98C84 95 72 96 63 100Z", Color(0xFFF6ECDD)),
            +line("M63 84V100M39 84q9 -1 18 4M39 90q9 -1 18 4M87 84q-9 -1 -18 4M87 90q-9 -1 -18 4", PaperEdge, 1.6f), paws(36f, 90f, 82f),
        ),
    )
}

/** 食堂餐桌：格子桌布，猫捧着碗等饭；余额不多时碗里只剩水。 */
private val CanteenScene: SkinScene = run {
    fun seated(look: Look, full: Boolean) = art(
        +fill("M20 100C16 74 30 58 50 58S84 74 80 100Z", Orange), +fill("M36 100C34 82 40 70 50 70S66 82 64 100Z", Muzzle),
        cat(50f, 40f, .78f, look),
        // 围兜
        +fill("M36 62Q50 72 64 62L60 78Q50 86 40 78Z", Paper), print(50f, 71f, .42f, Red),
        if (full) +line("M34 70q-3 -4 0 -8t0 -8M66 70q3 -4 0 -8t0 -8", Color.White, 2.2f, .85f) else emptyList(),
        bowl(full), paws(17f, 83f, 84f),
    )
    SkinScene(
        back = Peach.back, ground = Color(0xFFE98F86),
        layers = listOf(
            // 墙上一排小吊灯
            SkinLayer(box(70f, 30f, +line("M35 0V12", Color(0xFFE8BE97), 1.6f), +fill("M26 21Q27 12 35 12T44 21Z", Color(0xFFF3CBA2)), +fill(oval(35f, 22.5f, 3f, 2.4f), Color(0xFFFFF7DC))), height = 26f, at = LayerEdge.TOP, x = .42f, minSide = 130f),
            // 墙裙：一圈木条
            SkinLayer(box(16f, 40f, +fill(rect(0f, 0f, 16f, 40f), Color(0xFFFBDCBE)), +fill(rect(0f, 0f, 16f, 3f), Color(0xFFF3CBA2)), +line("M8 8V40", Color(0xFFF3CBA2), 1.2f)), height = 34f),
            SkinLayer(box(20f, 20f, +fill(rect(0f, 0f, 10f, 10f) + rect(10f, 10f, 10f, 10f), Color(0xFFF3ACA4))), height = 22f, at = LayerEdge.GROUND),
            // 筷子筒和酱油瓶
            SkinLayer(
                box(
                    62f, 64f,
                    +line("M12 26L8 4M19 26L20 1M26 26L31 5", WoodDark, 2.8f), +fill("M4 24H34L31 62Q31 64 28 64H10Q7 64 7 62Z", Blue), +fill("M4 24H34L33.500 30H4.500Z", BlueDark), print(19f, 46f, .8f, Muzzle),
                    +fill("M44 34V26H52V34Q58 38 58 46V61Q58 64 55 64H41Q38 64 38 61V46Q38 38 44 34Z", Color(0xFF7A4A34)), +fill(rect(43f, 20f, 10f, 7f, 2f), Red), +fill(rect(38f, 46f, 20f, 11f), Paper), +line("M43 51.500h10", Red, 2.2f),
                ),
                height = 50f, at = LayerEdge.BESIDE, repeat = false, x = .1f, minSide = 130f,
            ),
        ),
        figure = seated(Look.HAPPY, full = true),
        alert = seated(Look.SAD, full = false),
    )
}

/** 山坡公路：纸箱车载着两只猫。 */
private val BusScene: SkinScene = SkinScene(
    back = Sky.back, ground = Color(0xFF6F9F92),
    layers = listOf(
        SkinLayer(box(80f, 26f, +fill(oval(22f, 16f, 11f, 6f) + oval(32f, 12f, 11f, 8f) + oval(43f, 16f, 10f, 6f), Color(0xFFF2FAFB))), height = 24f, at = LayerEdge.TOP, repeat = false, x = .62f, lift = 12f, minSide = 130f, night = false),
        SkinLayer(box(90f, 40f, +fill("M66 4a13 13 0 1 0 12 19a11 11 0 0 1 -12 -19Z", Color(0xFFF6DF9B)), +fill(oval(12f, 14f, 1.4f) + oval(34f, 7f, 1f) + oval(44f, 24f, 1.4f) + oval(86f, 36f, 1f) + oval(24f, 32f, 1f), Color(0xFFF6EBCB))), height = 36f, at = LayerEdge.TOP, repeat = false, x = .46f, lift = 6f, minSide = 130f, night = true),
        SkinLayer(box(150f, 40f, +fill("M0 22C20 8 40 8 62 20S118 38 150 22V40H0Z", Color(0xFFBFDFD6))), height = 36f),
        SkinLayer(box(110f, 26f, +fill("M0 14C20 4 44 6 62 14S94 22 110 14V26H0Z", Color(0xFFA3CDBF)), +fill("M20 10l4 -9l4 9ZM30 10l3.500 -8l3.500 8Z", Color(0xFF86B9A8))), height = 22f),
        SkinLayer(box(26f, 4f, +fill(rect(4f, 1f, 14f, 2.2f, 1f), Color(0xFFE9F3EF))), height = 4f, at = LayerEdge.GROUND, lift = 1f),
        // 站牌
        SkinLayer(
            box(34f, 90f, +line("M17 88V30", Line, 3.4f), +fill(rect(9f, 85f, 16f, 5f, 2f), Line), +fill(oval(17f, 16f, 15f), Rose), +fill(oval(17f, 16f, 11.5f), Paper), print(17f, 17f, .95f, Rose), +fill(rect(5f, 38f, 24f, 22f, 3f), Paper), +line("M10 44.500h14M10 49h14M10 53.500h9", Blue, 1.8f)),
            height = 82f, at = LayerEdge.BESIDE, repeat = false, x = .12f, minSide = 130f,
        ),
    ),
    figure = art(
        // 尾气
        +fill(oval(4f, 86f, 4f) + oval(-4f, 82f, 3f), Color.White, .75f),
        cat(34f, 46f, .42f), cat(66f, 47f, .42f, Look.OPEN, Coat.GRAY),
        +fill("M8 58H94L90 90H13Z", Wood), +fill("M8 58H94L93 65H9Z", WoodDark), +fill("M46 58h13l-1.200 32h-10.600Z", Color(0xFFEBCB9C)),
        +fill("M90 66l6 1v8l-7 -1Z", Gold), +line("M20 74h16M20 80h11", WoodDark, 2f), print(75f, 78f, .7f, WoodDark, .85f), paws(24f, 44f, 58f), paws(58f, 76f, 58f, Coat.GRAY),
        +fill(oval(29f, 90f, 10f) + oval(73f, 90f, 10f), Line), +fill(oval(29f, 90f, 4.6f) + oval(73f, 90f, 4.6f), Muzzle), +line("M29 86v8M25 90h8M73 86v8M69 90h8", Line, 1.4f),
    ),
)

/** 窗边的墙：猫扒着挂历荡来荡去。 */
private val ScheduleScene: SkinScene = SkinScene(
    back = Butter.back, ground = Butter.ground,
    layers = listOf(
        SkinLayer(box(64f, 14f, +line("M0 2Q32 16 64 2", Color(0xFFE9CF93), 1.4f), +fill("M10 6l8 2l-5 7ZM40 9l8 -2l-3 8Z", Color(0xFFF5C7A6)), +fill("M25 9l9 1l-5 7Z", Color(0xFFBFDCCB))), height = 18f, at = LayerEdge.TOP, x = .4f, minSide = 130f),
        SkinLayer(box(40f, 40f, +line("M8 0V40M28 0V40", Color(0xFFF8E6B4), 3f)), height = 34f, stack = true),
        // 一盆猫草
        SkinLayer(
            box(
                50f, 64f,
                +line("M25 44C24 30 20 22 10 16M25 44C25 26 25 16 27 6M25 44C27 32 33 24 42 20M25 44C22 36 14 32 6 32M25 44C30 36 38 34 45 35", Green, 4.4f), +line("M25 44C25 34 20 24 16 9M25 44C27 30 32 20 36 11", GreenDark, 3.6f),
                +fill("M10 42H40L37 61Q36 64 33 64H17Q14 64 13 61Z", Rose), +fill(rect(7f, 38f, 36f, 8f, 3f), Color(0xFFD0705F)), print(25f, 55f, .7f, Muzzle),
            ),
            height = 56f, at = LayerEdge.BESIDE, repeat = false, x = .11f, minSide = 130f,
        ),
    ),
    figure = art(
        +line("M84 50C98 56 98 74 86 76", Orange, 6f),
        +fill(rect(18f, 36f, 64f, 64f, 7f), Color(0xFFE2C48B), .55f), +fill(rect(16f, 33f, 64f, 64f, 7f), Paper), +fill("M23 33h50a7 7 0 0 1 7 7v9H16v-9a7 7 0 0 1 7 -7Z", Rose),
        +line("M22 29v8M74 29v8", Line, 3f),
        +fill((0..2).joinToString("") { row -> (0..4).joinToString("") { col -> rect(22f + col * 11f, 56f + row * 12f, 8f, 8f, 2f) } }, Color(0xFFF3E7D6)),
        +fill(rect(44f, 68f, 8f, 8f, 2f), Rose), print(48f, 72.5f, .38f, Color.White),
        cat(48f, 20f, .5f), paws(30f, 66f, 34f),
    ),
)

/** 猫饭碗：有钱时两条鱼，没钱时只剩一层水。 */
private fun bowl(full: Boolean): List<SkinShape> = buildList {
    if (full) {
        add(fill("M26 84C34 74 52 74 60 83L68 76V90L60 87C52 92 34 94 26 84Z", BlueDark))
        add(fill("M38 83C46 72 62 72 70 81L80 75V89L70 85C62 90 46 92 38 83Z", Blue))
        add(fill(oval(46f, 80f, 1.8f), Line))
        add(line("M54 78q3 3 0 6", BlueDark, 1.4f))
    } else add(fill(oval(50f, 85f, 25f, 3.4f), Color(0xFFB9D9E0)))
    add(fill("M22 85H78L73 98C72 100 71 100 69 100H31C29 100 28 100 27 98Z", Muzzle))
    add(fill("M22 85H78L77 88.500H23Z", Color(0xFFEFDCC4)))
    addAll(print(50f, 94f, .62f, Pink))
}
