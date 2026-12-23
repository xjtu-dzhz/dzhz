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
        // ── 教务 ──
        AppRoute.Schedule.id to on(
            Butter,
            cat(50f, 42f, .56f),
            +fill(rect(20f, 54f, 60f, 46f, 6f), Paper), +fill("M26 54h48a6 6 0 0 1 6 6v6H20v-6a6 6 0 0 1 6 -6Z", Rose),
            +line("M34 50v8M66 50v8", Line, 3f), print(50f, 84f, 1f, Rose, .85f), paws(29f, 71f, 55f),
        ),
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
        AppRoute.Library.id to on(
            Mint,
            cat(50f, 42f, .66f, Look.OPEN), +fill("M50 72C38 62 20 60 4 64V96C20 92 38 94 50 100C62 94 80 92 96 96V64C80 60 62 62 50 72Z", Paper),
            +line("M50 72V100M14 73q14 -2 26 4M14 82q14 -2 26 4M86 73q-14 -2 -26 4M86 82q-14 -2 -26 4", PaperEdge, 2.6f), paws(12f, 88f, 68f),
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
        AppRoute.CampusCard.id to SkinScene(
            Peach.back, Blush.ground,
            figure = art(cat(50f, 50f, .92f), bowl(full = true), paws(16f, 84f, 82f)),
            alert = art(cat(50f, 50f, .92f, Look.SAD), bowl(full = false), paws(16f, 84f, 82f)),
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
        AppRoute.CampusBus.id to on(
            Sky,
            cat(32f, 46f, .44f), cat(66f, 46f, .44f, Look.OPEN, Coat.GRAY), +fill("M4 58H96L90 90H10Z", Wood), +fill("M4 58H96L95 64H5Z", WoodDark), +fill("M44 58h14l-1.500 32h-11Z", Color(0xFFEBCB9C)),
            +fill(oval(28f, 90f, 10f) + oval(74f, 90f, 10f), Line), +fill(oval(28f, 90f, 4f) + oval(74f, 90f, 4f), Muzzle),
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

/** 猫饭碗：有钱时两条鱼，没钱时只剩一层水。 */
private fun bowl(full: Boolean): List<SkinShape> = buildList {
    if (full) {
        add(fill("M26 82C34 70 52 70 60 80L68 72V88L60 84C52 90 34 92 26 82Z", BlueDark))
        add(fill("M38 80C46 68 62 68 70 78L80 72V86L70 82C62 88 46 90 38 80Z", Blue))
        add(fill(oval(46f, 77f, 1.8f), Line))
    } else add(fill(oval(50f, 82f, 25f, 4f), Color(0xFFB9D9E0)))
    add(fill("M22 82H78L72 98C71 100 70 100 68 100H32C30 100 29 100 28 98Z", Muzzle))
    addAll(print(50f, 92f, .8f, Pink))
}
