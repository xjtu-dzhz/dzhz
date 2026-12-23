package com.xjtu.toolbox.ui.skin

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.nav.AppRoute

// 内置主题「小猫」：橘猫、奶油底。只有数据——颜色、路径和几个尺寸，画法都在各控件自己那里。

private val Fur = Color(0xFFF3A85C)
private val FurDark = Color(0xFFDB8138)
private val Pink = Color(0xFFF5A8A0)
private val Cream = Color(0xFFFFF6EA)
private val Brown = Color(0xFF4B3529)
private val Nose = Color(0xFFD9685F)
private val Yarn = Color(0xFFE58A7B)
private val YarnLine = Color(0xFFC96A5C)

/** 椭圆写成路径。 */
private fun oval(cx: Float, cy: Float, rx: Float, ry: Float): String =
    "M${cx - rx} ${cy}a$rx $ry 0 1 0 ${rx * 2} 0a$rx $ry 0 1 0 ${-rx * 2} 0Z"

private val CatEars = listOf(
    SkinShape("M-36 -14L-33 -44C-32 -48 -28 -48 -25 -45L-8 -29ZM36 -14L33 -44C32 -48 28 -48 25 -45L8 -29Z", fill = Fur),
    SkinShape("M-31 -24L-29 -39L-17 -30ZM31 -24L29 -39L17 -30Z", fill = Pink),
)

/** 猫头，中心在原点。[eyes] 是两只眼睛的弧线。 */
private fun catFace(eyes: String): List<SkinShape> = CatEars + listOf(
    SkinShape(oval(0f, 0f, 42f, 33f), fill = Fur),
    SkinShape(
        "M0 -31V-20M-11 -30L-9 -21M11 -30L9 -21M-40 -2L-31 -1M40 -2L31 -1M-38 8L-30 6M38 8L30 6",
        stroke = FurDark, width = 4f,
    ),
    SkinShape(oval(0f, 13f, 17f, 12f), fill = Cream),
    SkinShape(eyes, stroke = Brown, width = 3.4f),
    SkinShape("M-4 7H4L0 11.5Z", fill = Nose),
    SkinShape("M0 11.5q-4 6 -8 2M0 11.5q4 6 8 2", stroke = Brown, width = 2f),
)

private const val HAPPY = "M-23 0q6 -8 12 0M11 0q6 -8 12 0"
private const val ASLEEP = "M-23 -2q6 6 12 0M11 -2q6 6 12 0"

private val FaceBox = Rect(-44f, -49f, 44f, 34f)
private val CatHappy = SkinArt(FaceBox, catFace(HAPPY))

/** 夜里的猫闭着眼，头顶飘着 z。 */
private val CatAsleep = SkinArt(
    Rect(-44f, -70f, 66f, 34f),
    catFace(ASLEEP) + listOf(
        SkinShape("M46 -40h8l-8 10h8", stroke = Cream, width = 2.4f, alpha = 0.75f),
        SkinShape("M55 -60h7l-7 8h7", stroke = Cream, width = 2f, alpha = 0.45f),
    ),
)

/** 只有一对耳朵，底边平：贴在底栏选中块、搜索框的上沿。 */
private val Ears = SkinArt(
    Rect(-38f, -31f, 38f, 1f),
    listOf(
        SkinShape("M-37 1L-33 -27C-32 -31 -28 -31 -25 -28L-7 1ZM37 1L33 -27C32 -31 28 -31 25 -28L7 1Z", fill = Fur),
        SkinShape("M-31 -3L-29 -20L-17 -3ZM31 -3L29 -20L17 -3Z", fill = Pink),
    ),
)

/** 爪印，中心在原点。 */
private fun paw(color: Color, alpha: Float = 1f): List<SkinShape> = listOf(
    oval(0f, 4f, 6.2f, 5f), oval(-7f, -2.5f, 2.3f, 3f), oval(-2.7f, -6f, 2.3f, 3f), oval(2.7f, -6f, 2.3f, 3f), oval(7f, -2.5f, 2.3f, 3f),
).map { SkinShape(it, fill = color, alpha = alpha) }

private val PawBox = Rect(-10f, -10f, 10f, 10f)

private val YarnBall = SkinArt(
    Rect(-14f, -14f, 14f, 14f),
    listOf(
        SkinShape(oval(0f, 0f, 13f, 13f), fill = Yarn),
        SkinShape("M-11 -6c8 -3 16 0 22 9M-12 1c8 -2 14 1 18 10M-2 -13c5 5 7 14 4 25", stroke = YarnLine, width = 1.6f),
    ),
)

/** 趴着打盹的猫。 */
private val CatLoaf = SkinArt(
    Rect(0f, 0f, 114f, 50f),
    listOf(
        SkinShape("M10 48C8 24 34 14 60 16S104 28 102 48Z", fill = Fur),
        SkinShape("M56 17v9M68 17v9M80 20l-1 8", stroke = FurDark, width = 3.5f),
        SkinShape("M100 45c10 0 8 -14 2 -16", stroke = Fur, width = 7f),
    ) + catFace(ASLEEP).placed(28f, 32f, 0.5f),
)

/** 追毛线球的猫：猫和线头不动，球单独滚。 */
private val CatWithThread = SkinArt(
    Rect(0f, 0f, 92f, 60f),
    listOf(SkinShape("M52 53c-14 4 -26 0 -46 2", stroke = Yarn, width = 2f)) + catFace(HAPPY).placed(30f, 30f, 0.5f),
)

internal val CatSkin: AppSkin = AppSkin(
    id = "cat",
    name = "小猫",
    pidai = "kitten",
    light = SkinSeed(accent = Fur, background = Color(0xFFFBF4EA)),
    dark = SkinSeed(accent = Fur, background = Color(0xFF1C1713)),
    hero = SkinHero(
        sky = listOf(Color(0xFFFFDDB8), Color(0xFFFFE6CC), Color(0xFFFFEAD4)),
        skyDark = listOf(Color(0xFF2A1F1A), Color(0xFF3A2A21), Color(0xFF2E221B)),
        subject = CatHappy,
        subjectDark = CatAsleep,
        subjectWidth = 90.dp,
        subjectEnd = 76.dp,
        sink = 13.dp,
        pattern = SkinPattern(SkinArt(PawBox, paw(Color(0xFFF6C38E), alpha = 0.55f)), size = 15.dp, gapX = 58.dp, gapY = 46.dp),
        patternDark = SkinPattern(SkinArt(PawBox, paw(Fur, alpha = 0.10f)), size = 15.dp, gapX = 58.dp, gapY = 46.dp),
    ),
    icons = catIcons(),
    scenes = CatScenes,
    tiles = SkinTiles(
        light = listOf(Color(0xFFC46A1B), Color(0xFF2F8573), Color(0xFFC25565), Color(0xFF7A5A46), Color(0xFF8A5FB0)),
        dark = listOf(Color(0xFFF3A85C), Color(0xFF7CC9B6), Color(0xFFF09AA4), Color(0xFFCDB09B), Color(0xFFC3A2E3)),
    ),
    card = SkinCard(outlineWidth = 1.4.dp, chipRadius = 16.dp),
    perch = Ears,
    loader = SkinLoader(still = CatWithThread, spin = YarnBall, center = Offset(66f, 41f), spinWidth = 27f, travel = 7f),
    empty = CatLoaf,
    progressTip = CatHappy,
    switchThumb = SkinThumb(on = SkinArt(PawBox, paw(FurDark)), off = SkinArt(PawBox, paw(Color(0xFFBFAE9C)))),
)

private const val BOOK = "M12 7c-2 -1.7 -5 -2.3 -8.5 -2v13.5c3.500 -.3 6.500 .3 8.500 2 2 -1.7 5 -2.300 8.500 -2V5C17 4.700 14 5.300 12 7zM12 7v13.500"
private const val CALENDAR = "M4.500 6h15v14h-15zM4.500 10h15M8.500 3.500v4M15.500 3.500v4"

/** 小爪印，画在 24 格图标里，中心 ([x], [y])。 */
private fun smallPaw(x: Float, y: Float): String =
    oval(x, y + 1.4f, 2.1f, 1.7f) + oval(x - 2.4f, y - .7f, .8f, 1f) + oval(x - .9f, y - 1.9f, .8f, 1f) + oval(x + .9f, y - 1.9f, .8f, 1f) + oval(x + 2.4f, y - .7f, .8f, 1f)

/** 功能图标：统一 1.7 粗的圆头线条，几处换成猫的样子（家、我的、日程、公告、小岱）。 */
private fun catIcons(): Map<String, ImageVector> {
    fun dot(x: Float, y: Float, r: Float = 1.1f) = oval(x, y, r, r)
    val catFaceLine = "M4.500 13L5.500 4L10 7.500h4L18.500 4l1 9a7.500 6.800 0 0 1 -15 0z"
    return mapOf(
        "HOME" to ("M4 11L5.500 4L10 7.500h4L18.500 4L20 11v9H4zM10 20v-4a2 2 0 0 1 4 0v4" to ""),
        "PROFILE" to ("$catFaceLine M10.800 15.600l1.200 .9l1.200 -.9" to dot(9.2f, 12.4f, 1f) + dot(14.8f, 12.4f, 1f)),
        "PIDAI" to ("M7 18c-2.500 0 -4 -1.600 -4 -3.700c0 -1.900 1.300 -3.200 3 -3.500C6 7.500 8 5.500 10.700 5.500c1.300 0 2.400 .5 3.200 1.300c3 -.6 5 1.300 4.800 3.900c1.500 .5 2.300 1.800 2.300 3.400c0 2.300 -1.700 3.900 -4 3.900c-1.500 1 -3.300 1 -5 .3c-1.700 .7 -3.500 .6 -5 -.3zM10 11v2M14 11v2" to ""),
        // 教务
        AppRoute.Schedule.id to (CALENDAR to smallPaw(12f, 15.2f)),
        AppRoute.Lms().id to ("M2.500 9.500L12 5l9.500 4.500L12 14zM6.500 11.500v5c1.500 1.500 3.300 2.200 5.500 2.200s4 -.7 5.500 -2.200v-5M21.500 9.500v5" to ""),
        AppRoute.SchoolCourse.id to ("M4 6h9M4 11h4.500M4 16h5M20.500 20.500l-3.200 -3.200M18.500 13.500a4.500 4.500 0 1 1 -9 0a4.500 4.500 0 0 1 9 0z" to ""),
        AppRoute.Attendance.id to ("M6.500 4.500h11a2 2 0 0 1 2 2v11a2 2 0 0 1 -2 2h-11a2 2 0 0 1 -2 -2v-11a2 2 0 0 1 2 -2zM8.500 12l2.500 2.500l4.800 -5" to ""),
        AppRoute.Iclassface.id to (catFaceLine to dot(9.2f, 12.4f, 1f) + dot(14.8f, 12.4f, 1f)),
        AppRoute.JwappScore.id to ("M4 20.500h16M6.500 20v-6M12 20V7.500M17.500 20v-9" to dot(17.5f, 7.6f)),
        AppRoute.Judge.id to ("M4 5h16v11h-9l-4 3.500V16H4zM9 10.500h6" to ""),
        AppRoute.DegreeProgress.id to ("M3.500 18.500L9 12l4 3.500l7 -9" to dot(20.3f, 6.1f, 1.3f)),
        AppRoute.Transcript.id to ("M6 3.500h9l3.500 3.500v13.500H6zM15 3.500V7h3.500M9 12h6M9 16h3" to ""),
        AppRoute.Certificates.id to ("M4.500 5h15v11h-15zM8 9h8M8 12h4M14 16v4.500l2 -1.500l2 1.500V16" to ""),
        AppRoute.StudentInfo.id to ("M5.500 5h13a1.500 1.500 0 0 1 1.500 1.500v12a1.500 1.500 0 0 1 -1.500 1.500h-13A1.500 1.500 0 0 1 4 18.500v-12A1.500 1.500 0 0 1 5.500 5zM10 3.500h4M12 12.500a2.200 2.200 0 1 0 0 -4.400a2.200 2.200 0 0 0 0 4.400zM8 17c.4 -1.700 2 -2.500 4 -2.500s3.600 .8 4 2.500" to ""),
        AppRoute.TermReport.id to ("M6 4h12v16H6zM9 4v16M13 9c1 -1.500 3 0 1.500 1.700L13 12l-1.500 -1.300C10 9 12 7.500 13 9z" to ""),
        AppRoute.SsActivity.id to ("M5 20l3.500 -10l6.500 6.500zM14 5c0 2 1 3 3 3M18 12c1 -1 2 -1 3 0M10.500 4v2" to dot(18.5f, 4.5f, 1f)),
        // 学习
        AppRoute.EmptyRoom.id to ("M6 20.500V4.500l9 -1.500v17.500M3 20.500h18M15 6h3.500v14.500" to dot(12f, 12.4f, 1f)),
        AppRoute.Jiaocai.id to (BOOK to ""),
        AppRoute.Jiaocai1.id to (BOOK to ""),
        AppRoute.Library.id to ("$BOOK M15 9.500h2.500M15 12.500h2.500" to ""),
        AppRoute.Zyxf.id to ("M4 5.500h5v14H4zM9 5.500h4.500v14H9zM14.500 7l4 -1.200l3 13l-4 1.200z" to ""),
        AppRoute.Faculty.id to ("M10 11.500a3.500 3.500 0 1 0 0 -7a3.500 3.500 0 0 0 0 7zM3.500 19.500c.5 -3.200 3 -4.800 6.500 -4.800M20.500 20.500l-2 -2M19 16.300a2.900 2.900 0 1 1 -5.800 0a2.900 2.900 0 0 1 5.800 0z" to ""),
        // 生活
        AppRoute.Notification.id to ("M12 3.500c-3.400 0 -5.300 2.500 -5.300 5.700c0 5 -2.200 6.300 -2.200 7.800h15c0 -1.500 -2.200 -2.800 -2.200 -7.800c0 -3.200 -1.900 -5.700 -5.300 -5.700zM10.500 20.300h3" to ""),
        AppRoute.CampusCard.id to ("M5.200 5.800h13.600c1 0 1.700 .8 1.700 1.700v9c0 1 -.8 1.700 -1.700 1.700H5.200c-1 0 -1.700 -.8 -1.700 -1.700v-9c0 -1 .8 -1.700 1.700 -1.700zM3.500 10.200h17M15 14.500h2.500" to ""),
        AppRoute.PaymentCode.id to ("M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14v2.500M20 14v6M14 20h2.500" to dot(17.2f, 17.2f, 1f)),
        AppRoute.Coupon.id to ("M3.500 11h17c0 5 -3.500 8.500 -8.500 8.500S3.500 16 3.500 11zM9 7.500c0 -1.500 1.500 -1.500 1.500 -3M13.500 7.500c0 -1.500 1.500 -1.500 1.500 -3" to ""),
        AppRoute.SchoolCalendar.id to ("$CALENDAR M8 13.500h3M8 16.700h6.500" to ""),
        AppRoute.Venue.id to ("M12 20a8 8 0 1 0 0 -16a8 8 0 0 0 0 16zM6.300 6.500c3.500 3 3.500 8 0 11M17.700 6.500c-3.500 3 -3.500 8 0 11" to ""),
        AppRoute.Fitness.id to ("M8 9.500l4 -2.500l3.500 3h3M12 7l-1.500 6l4 2.500V20.500M10.500 13L7 16.500H4" to dot(14.2f, 4.4f, 1.6f)),
        AppRoute.YellowPage.id to ("M5 4.500h3.500l1.500 4l-2 1.500c1 2.500 2.800 4.300 5.500 5.500l1.500 -2l4 1.500V19c0 1 -.8 1.600 -1.700 1.500C10.500 20 4 13.500 3.500 6.200C3.400 5.300 4 4.500 5 4.500z" to ""),
        AppRoute.CampusBus.id to ("M6.500 4.500h11a2 2 0 0 1 2 2V17h-15V6.500a2 2 0 0 1 2 -2zM4.500 11.500h15M6.500 17v2.500M17.500 17v2.500" to dot(8f, 14.3f, 1f) + dot(16f, 14.3f, 1f)),
        // 工具
        AppRoute.Agent.id to ("M7 18c-2.500 0 -4 -1.600 -4 -3.700c0 -1.900 1.300 -3.200 3 -3.500C6 7.500 8 5.500 10.700 5.500c1.300 0 2.400 .5 3.200 1.300c3 -.6 5 1.300 4.800 3.900c1.500 .5 2.300 1.800 2.300 3.400c0 2.300 -1.700 3.900 -4 3.900c-1.500 1 -3.300 1 -5 .3c-1.700 .7 -3.500 .6 -5 -.3zM10 11v2M14 11v2" to ""),
        AppRoute.WebVpnConverter.id to ("M6 11h12v9H6zM8.500 11V8a3.500 3.500 0 0 1 7 0v3M12 14.500v2" to ""),
        AppRoute.SchoolLinks.id to ("M10 14a3.800 3.800 0 0 0 5.400 0l3.200 -3.200a3.800 3.800 0 0 0 -5.400 -5.400L12 6.600M14 10a3.800 3.800 0 0 0 -5.400 0l-3.200 3.200a3.800 3.800 0 0 0 5.400 5.400l1.200 -1.200" to ""),
        AppRoute.OfficialServices.id to ("M3.500 9.500L12 4l8.500 5.500zM5.500 12.500v5M10 12.500v5M14 12.500v5M18.500 12.500v5M3.500 20.500h17" to ""),
        "xjtu_links" to ("M12 20.500a8.500 8.500 0 1 0 0 -17a8.500 8.500 0 0 0 0 17zM15.500 8.500l-2 5l-5 2l2 -5z" to ""),
        AppRoute.Community.id to ("M3.500 5h12v8.500H9l-3 2.500v-2.500H3.500zM18 9h2.500v8.500H18V20l-3 -2.500h-4.500" to ""),
        AppRoute.Settings.id to ("M12 15a3 3 0 1 0 0 -6a3 3 0 0 0 0 6zM12 3.500v2.500M12 18v2.500M3.500 12H6M18 12h2.500M6 6l1.800 1.800M16.200 16.200L18 18M18 6l-1.800 1.800M7.800 16.200L6 18" to ""),
        // 娱乐
        AppRoute.Games.id to ("M8 7.500h8a5 5 0 0 1 5 5c0 5 -3.500 6 -5 3h-8c-1.500 3 -5 2 -5 -3a5 5 0 0 1 5 -5zM8.500 10.500v3M7 12h3" to dot(15.3f, 11f, .9f) + dot(17f, 13f, .9f)),
        AppRoute.Match.id to ("M12 19.500C5 15 3.500 11.500 3.500 9a4.300 4.300 0 0 1 8.500 -1.200A4.300 4.300 0 0 1 20.500 9c0 2.500 -1.500 6 -8.500 10.500z" to ""),
    ).mapValues { (key, art) -> skinIcon(key, art.first, art.second) }
}
