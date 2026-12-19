package com.xjtu.toolbox.agent.bot.cast

import com.xjtu.toolbox.agent.bot.Easings
import com.xjtu.toolbox.agent.bot.clamp01
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 小西：应用图标里那个女孩。黑长发、头顶一根呆毛、左鬓一缕黄色挑染、右侧两根金发夹，
 * 白色翻领黑内搭，红色兜帽卫衣从肩上滑下来。
 *
 * 和别的角色不同，她不是简笔画：静态的头发、脸、身体是照图标画的矢量部件（[XiaoxiArt]，
 * 坐标就是图标的 512 画布），这里只负责把部件按动作摆好，再现画眼睛、嘴、腮红、呆毛这些会变的东西。
 *
 * 一直在跑的底层：头随呼吸和视线轻摆，各层头发按离头远近慢半拍（刘海几乎跟手、鬓发晃得明显、后发最慢），
 * 视线往哪边看，眼睛腮红挪得多、脸轮廓挪得少、后发反着挪一点，像转头。
 * - 微动（四选一）：歪头甩呆毛 / 发夹「叮」地闪一下 / 单眼 wink 带笑 / 打个小哈欠；
 * - 思考：眼睛往右上瞟、半眯，呆毛慢慢卷成「？」，头跟着来回轻摆；
 * - 提醒：呆毛唰地竖成天线，顶上挂着一跳一跳的蓝点，眼睛睁大；
 * - 被戳：「> <」、脸红加斜线、头往回一缩，头发和呆毛一起弹；
 * - 彩蛋：原地转两圈、长发甩开，落地转晕成「@ @」，头顶绕着小星星，缓过来；
 * - 倾听：头侧过去、撩开耳边那缕，声波从耳边扩出去，呆毛跟着声音抖；
 * - 转写：低头左右扫着看，头一点一点。
 */
object Xiaoxi : CastCharacter("xiaoxi", "小西") {
    override val microSec = 1.6
    override val pokeSec = 1.0
    override val comboSec = 3.0

    /* ---------------------------------------------------------------- 画布 */

    /** 图标 512 画布 → 屁岱单位：整个人放进画布，比别的角色小一号。 */
    private const val K = 0.44
    private const val CX = 205.0
    private const val CY = 268.0

    /** 头的转轴（脖子根）。 */
    private const val NECK_X = 195.0
    private const val NECK_Y = 395.0

    /** 图标里头往右歪了约 20°，静息收回一半，左右都留出歪头的余地。 */
    private const val REST_TILT = -10.0

    /* ---------------------------------------------------------------- 颜色 */

    private const val SKIN = 0xFFFBEBE3
    private const val EYE = 0xFF120C0E
    private const val BLUSH = 0xFFF6B6BA
    private const val BLUSH_HOT = 0xFFF0909A
    private const val HATCH = 0xFFE0707C
    private const val SHADOW = 0xFFDCAAAC
    private const val MOUTH = 0xFF8E3A40
    private const val HAIR = 0xFF3A292D
    private const val HAIR_DARK = 0xFF1F1117
    private const val AHOGE = 0xFF5A4649
    private const val GOLD = 0xFFD2AC5C
    private const val GOLD_HI = 0xFFEFD48F
    private const val PIN_RED = 0xFFD3171B
    private const val STAR = 0xFFF4D864

    /* ---------------------------------------------------------------- 呆毛 */

    /** 呆毛的根，和三种姿势的中线（相对根，9 个点）：静息的月牙、思考的「？」、提醒的天线。 */
    private const val AHOGE_X = 210.0
    private const val AHOGE_Y = 79.0
    private val AHOGE_REST = doubleArrayOf(0.0, 0.0, -4.0, -18.0, -5.0, -35.0, 2.0, -47.0, 16.0, -51.0, 31.0, -45.0, 43.0, -31.0, 49.0, -15.0, 55.0, 13.0)
    private val AHOGE_ASK = doubleArrayOf(0.0, 0.0, 1.0, -12.0, 6.0, -22.0, 14.0, -30.0, 16.0, -42.0, 8.0, -51.0, -4.0, -51.0, -12.0, -44.0, -13.0, -36.0)
    private val AHOGE_UP = doubleArrayOf(0.0, 0.0, 0.0, -6.0, 0.0, -12.0, 0.0, -18.0, -1.0, -24.0, -1.0, -30.0, -1.0, -36.0, -1.0, -41.0, -1.0, -46.0)
    private val AHOGE_W = doubleArrayOf(9.0, 9.5, 10.0, 10.0, 9.5, 8.5, 7.0, 5.0, 1.5)
    private const val AHOGE_N = 9
    private val ahoge = DoubleArray(AHOGE_N * 2)

    /* ---------------------------------------------------------------- 一帧的姿势 */

    private enum class Eyes { OPEN, SQUINT, JOY, SLEEP, DIZZY }
    private enum class Mouth { NONE, O, SMILE, WAVE }

    /** 一帧算出来的全部姿势参数。只在 [draw] 里用，先算后画。 */
    private class Rig {
        var head = 0.0
        var bodyY = 0.0
        var twirl = 1.0
        var hop = 0.0
        var squash = 1.0
        var lookX = 0.0
        var lookY = 0.0
        var turn = 0.0
        var swayBack = 0.0
        var swaySide = 0.0
        var swayBangs = 0.0
        val open = DoubleArray(2)
        var wide = 1.0
        val eyes = arrayOf(Eyes.OPEN, Eyes.OPEN)
        var mouth = Mouth.NONE
        var mouthSize = 1.0
        var blush = 0.0
        var ahogeRot = 0.0
        var ask = 0.0
        var up = 0.0
        var alert = 0.0
        var alertT = 0.0
        var glint = 0.0
        var stars = 0.0
        var listen = 0.0
        var spin = 0.0
        var now = 0.0
    }

    private val r = Rig()

    /** 微动四选一：按这次微动开播的时刻定，同一次微动从头到尾是同一种。 */
    private fun microKind(p: CastPose): Int {
        val start = p.now - p.t(Act.MICRO)
        return abs(floor(start * 1.37).toInt()) % 4
    }

    /** [lag] 秒以前头歪了多少度：头发按它慢半拍。只含随时间走的部分，所以能往回取。 */
    private fun headAt(p: CastPose, lag: Double): Double {
        var h = REST_TILT + p.breath * 0.8 + p.slowX * 3.0
        val m = p.amt(Act.MICRO)
        if (m > 0) {
            val t = p.t(Act.MICRO) - lag
            h += m * when (microKind(p)) {
                0 -> 12.0 * window(t, 0.1, 0.45, 1.0, 1.5)
                1 -> 3.0 * window(t, 0.15, 0.4, 0.9, 1.3)
                2 -> 4.0 * window(t, 0.2, 0.4, 1.0, 1.4)
                else -> -5.0 * window(t, 0.2, 0.5, 1.0, 1.45)
            }
        }
        val th = p.amt(Act.THINK)
        if (th > 0) h += th * (4.0 + 4.0 * sin((p.t(Act.THINK) - lag) * 1.7))
        val pk = p.amt(Act.POKE)
        if (pk > 0) h -= pk * 9.0 * wobble(p.t(Act.POKE) - lag, 15.0, 5.0)
        h += p.amt(Act.LISTEN) * 7.0
        val tr = p.amt(Act.TRANSCRIBE)
        if (tr > 0) h += tr * 2.0 * sin((p.t(Act.TRANSCRIBE) - lag) * 5.5)
        val c = p.amt(Act.COMBO)
        if (c > 0) {
            val t = p.t(Act.COMBO) - lag
            h += c * window(t, 1.3, 1.45, 2.45, 2.95) * 8.0 * sin(t * 7.0)
        }
        return h
    }

    private fun pose(p: CastPose) {
        resetPose(p)
        if (p.amt(Act.MICRO) > 0) micro(p)
        if (p.amt(Act.THINK) > 0) think(p)
        if (p.amt(Act.ALERT) > 0) alert(p)
        if (p.amt(Act.POKE) > 0) poke(p)
        if (p.amt(Act.COMBO) > 0) combo(p)
        if (p.amt(Act.LISTEN) > 0) listen(p)
        if (p.amt(Act.TRANSCRIBE) > 0) transcribe(p)
        r.lookX = r.lookX.coerceIn(-1.2, 1.2)
        r.lookY = r.lookY.coerceIn(-1.2, 1.2)
    }

    private fun bothEyes(e: Eyes) {
        r.eyes[0] = e
        r.eyes[1] = e
    }

    /** 每帧从静息起算：呼吸、视线、眨眼，头发按头慢半拍。 */
    private fun resetPose(p: CastPose) {
        val now = p.now
        r.now = now
        r.head = headAt(p, 0.0)
        r.bodyY = -p.breath * 1.2
        r.lookX = p.lookX
        r.lookY = p.lookY
        r.turn = p.slowX
        r.open[0] = p.eye[0]
        r.open[1] = p.eye[1]
        r.wide = 1.0
        bothEyes(Eyes.OPEN)
        r.mouth = Mouth.NONE
        r.mouthSize = 1.0
        r.blush = 0.0
        r.ahogeRot = 2.5 * sin(now * 0.9) + (headAt(p, 0.12) - r.head) * 1.6
        r.ask = 0.0
        r.up = 0.0
        r.alert = 0.0
        r.glint = 0.0
        r.stars = 0.0
        r.listen = 0.0
        r.twirl = 1.0
        r.hop = 0.0
        r.squash = 1.0
        r.spin = 0.0
        // 头发慢半拍：现在的头和若干秒前的头差多少，下摆就往回甩多少
        r.swayBangs = (headAt(p, 0.06) - r.head) * 0.8
        r.swaySide = (headAt(p, 0.14) - r.head) * 2.2 + 1.2 * sin(now * 1.1)
        r.swayBack = (headAt(p, 0.24) - r.head) * 2.6 + 1.5 * sin(now * 0.8 + 1.0)
    }

    /** 微动四选一：歪头甩呆毛 / 发夹闪光 / wink / 小哈欠。 */
    private fun micro(p: CastPose) {
        val t = p.t(Act.MICRO)
        when (microKind(p)) {
            0 -> {
                r.lookX += 0.4 * window(t, 0.1, 0.4, 1.0, 1.4)
                r.ahogeRot += 10.0 * wobble(t - 0.35, 11.0, 4.0)
            }
            1 -> {
                r.glint = bump(ramp(t, 0.25, 0.9))
                r.lookX += 0.5 * window(t, 0.15, 0.35, 0.9, 1.2)
                r.lookY -= 0.3 * window(t, 0.15, 0.35, 0.9, 1.2)
                if (window(t, 0.35, 0.45, 0.85, 0.95) > 0.5) bothEyes(Eyes.JOY)
            }
            2 -> {
                val w = window(t, 0.25, 0.35, 1.0, 1.15)
                if (w > 0.5) r.eyes[1] = Eyes.JOY
                if (w > 0.3) {
                    r.mouth = Mouth.SMILE
                    r.mouthSize = w
                }
                r.blush = max(r.blush, 0.3 * w)
            }
            else -> {
                if (window(t, 0.2, 0.35, 1.05, 1.25) > 0.5) bothEyes(Eyes.SLEEP)
                val o = window(t, 0.25, 0.45, 0.95, 1.2)
                if (o > 0.05) {
                    r.mouth = Mouth.O
                    r.mouthSize = 0.6 + 1.3 * o
                }
            }
        }
    }

    /** 思考：眼睛往右上瞟、半眯，呆毛卷成问号。 */
    private fun think(p: CastPose) {
        val th = p.amt(Act.THINK)
        val t = p.t(Act.THINK)
        r.lookX += 0.55 * th
        r.lookY -= 0.6 * th
        for (i in 0..1) r.open[i] *= 1 - 0.3 * th
        r.ask = th * ss(ramp(t, 0.0, 0.6))
        r.ahogeRot += th * 5.0 * sin(t * 1.7)
    }

    /** 提醒：呆毛竖成天线，顶上挂蓝点。 */
    private fun alert(p: CastPose) {
        val al = p.amt(Act.ALERT)
        val t = p.t(Act.ALERT)
        r.up = al * overshoot(clamp01(t / 0.25))
        r.ahogeRot += al * (8.0 * wobble(t, 32.0, 5.0) + 1.2 * sin(t * 22.0))
        r.wide = 1.0 + 0.15 * al
        r.alert = al
        r.alertT = t
    }

    /** 被戳：「> <」、脸红、先「o」再波浪嘴，呆毛一弹。 */
    private fun poke(p: CastPose) {
        val t = p.t(Act.POKE)
        if (window(t, 0.0, 0.04, 0.55, 0.7) > 0.5) bothEyes(Eyes.SQUINT)
        r.blush = max(r.blush, window(t, 0.0, 0.08, 0.6, 0.95))
        val o = window(t, 0.0, 0.04, 0.22, 0.32)
        val wv = window(t, 0.28, 0.36, 0.7, 0.9)
        if (o > 0.05) {
            r.mouth = Mouth.O
            r.mouthSize = 0.5 + 0.6 * o
        } else if (wv > 0.05) {
            r.mouth = Mouth.WAVE
            r.mouthSize = wv
        }
        r.ahogeRot += 12.0 * wobble(t - 0.03, 18.0, 5.0)
    }

    /** 彩蛋：转两圈、甩发、转晕。 */
    private fun combo(p: CastPose) {
        val t = p.t(Act.COMBO)
        val u = Easings.easeInOutCubic(ramp(t, 0.2, 1.3))
        r.twirl = cos(u * 4 * PI)
        r.spin = bump(ramp(t, 0.2, 1.3))
        r.hop = 10.0 * r.spin
        r.squash = 1 - 0.06 * window(t, 0.0, 0.1, 0.15, 0.25) - 0.04 * window(t, 1.28, 1.36, 1.4, 1.55)
        // 甩发：转得越快甩得越开，方向跟着转向翻
        val whip = 30.0 * r.spin * sin(u * 4 * PI + PI / 2)
        r.swaySide += whip
        r.swayBack += whip * 1.3
        r.ahogeRot += -14.0 * r.spin
        if (t < 1.35 && window(t, 0.0, 0.05, 1.3, 1.35) > 0.5) bothEyes(Eyes.SQUINT)
        val dizzy = window(t, 1.3, 1.45, 2.45, 2.85)
        if (t !in 0.2..1.3 && dizzy > 0.4) {
            bothEyes(Eyes.DIZZY)
            r.mouth = Mouth.WAVE
            r.mouthSize = dizzy
        }
        r.stars = dizzy
        // 彩蛋里又被戳：挤一下眼
        val kick = p.kick(0.04, 0.15, 0.35)
        if (kick > 0.5) bothEyes(Eyes.SQUINT)
        r.blush = max(r.blush, 0.4 * dizzy + kick * 0.6)
    }

    /** 倾听：头侧过去，撩开耳边那缕，呆毛跟着声音抖。 */
    private fun listen(p: CastPose) {
        val li = p.amt(Act.LISTEN)
        r.listen = li
        r.lookX += 0.45 * li
        r.ahogeRot += li * p.voice * 9.0 * sin(p.t(Act.LISTEN) * 14.0)
    }

    /** 转写：低头扫读。 */
    private fun transcribe(p: CastPose) {
        val tr = p.amt(Act.TRANSCRIBE)
        val t = p.t(Act.TRANSCRIBE)
        r.lookY += 0.65 * tr
        r.lookX += tr * 0.5 * sin(t * 3.2)
        for (i in 0..1) r.open[i] *= 1 - 0.18 * tr
    }

    /* ---------------------------------------------------------------- 作画 */

    override fun draw(s: Sketch, p: CastPose) {
        pose(p)
        s.group {
            scale(K)
            translate(-CX, -CY)
            // 下摆按圆形收掉，整个人像一枚圆形头像贴纸
            clip({ circle(CX, CY, 121.0 / K) }) {
                group {
                    // 彩蛋转圈：以身体中线为轴横向压扁再翻过来；起跳前蹲一下
                    translate(200.0, 500.0)
                    scale(r.twirl.let { if (abs(it) < 0.02) 0.02 * (if (it < 0) -1 else 1) else it }, r.squash)
                    translate(-200.0, -500.0 - r.hop)
                    translate(0.0, r.bodyY)
                    figure()
                }
            }
        }
        listenArcs(s, p)
    }

    /** 整个人：后发 → 身体 → 耳朵 → 脸 → 鬓发 → 刘海 → 头顶 → 呆毛 → 发夹 → 特效。 */
    private fun Sketch.figure() {
        head(-r.turn * 3.0) {
            sway(205.0, 160.0, 340.0, r.swayBack)
            for (pc in XiaoxiArt.HAIR_BACK) piece(pc)
        }
        for (pc in XiaoxiArt.BODY) piece(pc)
        head(-r.turn * 6.0) { ear() }
        head(0.0) {
            path(XiaoxiArt.NECK_SHADOW)
            fill(SHADOW)
        }
        head(r.turn * 4.0) { face() }
        head(r.turn * 4.0) { sideR() }
        head(r.turn * 4.0) { sideL() }
        head(r.turn * 8.0) { bangs() }
        head(r.turn * 6.0) {
            for (pc in XiaoxiArt.PARTINGS) piece(pc)
            for (pc in XiaoxiArt.SHINE) piece(pc)
        }
        head(r.turn * 5.0) { ahoge() }
        head(r.turn * 8.0) { pins() }
        head(0.0) { effects() }
    }

    /** 在头的坐标里画：绕脖子转 [Rig.head]，再横向挪 [dx]（转头的视差，越靠前的层挪得越多）。 */
    private inline fun Sketch.head(dx: Double, block: Sketch.() -> Unit) {
        group {
            translate(NECK_X, NECK_Y)
            rotate(r.head)
            translate(-NECK_X + dx, -NECK_Y)
            block()
        }
    }

    private fun Sketch.piece(pc: XiaoxiArt.Piece) {
        path(pc.path)
        if (pc.stroke > 0) stroke(pc.stroke, pc.color, pc.alpha) else fill(pc.color, pc.alpha)
    }

    /** 带内部发丝的一块头发：外轮廓 + 裁在里面的暗发丝。 */
    private fun Sketch.hairWithStrands(outline: PathData, strands: List<XiaoxiArt.Piece>) {
        path(outline)
        fill(HAIR)
        clip({ path(outline) }) { for (pc in strands) piece(pc) }
    }

    private fun Sketch.sideR() {
        group {
            sway(300.0, 200.0, 300.0, r.swaySide)
            hairWithStrands(XiaoxiArt.SIDE_R, XiaoxiArt.SIDE_R_STRANDS)
            // 倾听时把压着耳朵的那缕往后撩
            group {
                translate(330.0, 214.0)
                rotate(-28.0 * r.listen)
                translate(-330.0 + 10.0 * r.listen, -214.0 - 4.0 * r.listen)
                path(XiaoxiArt.OVER_EAR)
                fill(HAIR, 1.0 - 0.7 * r.listen)
            }
        }
    }

    private fun Sketch.sideL() {
        group {
            sway(130.0, 170.0, 260.0, r.swaySide * 0.9)
            hairWithStrands(XiaoxiArt.SIDE_L, XiaoxiArt.SIDE_L_STRANDS)
        }
    }

    private fun Sketch.bangs() {
        group {
            sway(210.0, 140.0, 170.0, r.swayBangs)
            hairWithStrands(XiaoxiArt.BANGS, XiaoxiArt.BANGS_STRANDS)
        }
    }

    private fun Sketch.ear() {
        group {
            translate(346.0, 348.0)
            rotate(14.0)
            val k = 1.0 + 0.08 * r.listen
            scale(k)
            ellipse(0.0, 0.0, 15.0, 22.0)
            fill(SKIN)
            ellipse(-4.0, 2.0, 6.0, 11.0)
            fill(BLUSH)
        }
    }

    private fun Sketch.face() {
        path(XiaoxiArt.FACE)
        fill(SKIN)
        // 刘海、鬓发投在脸上的影子：就是它们自己的轮廓往下错开一点，裁在脸里
        clip({ path(XiaoxiArt.FACE) }) {
            group {
                translate(r.turn * 4.0, 0.0)
                translate(3.0, 5.0); sway(210.0, 140.0, 170.0, r.swayBangs); path(XiaoxiArt.BANGS); fill(SHADOW)
            }
            group { translate(5.0, 3.0); sway(130.0, 170.0, 260.0, r.swaySide * 0.9); path(XiaoxiArt.SIDE_L); fill(SHADOW) }
            group { translate(-5.0, 3.0); sway(300.0, 200.0, 300.0, r.swaySide); path(XiaoxiArt.SIDE_R); fill(SHADOW) }
        }
        val lx = r.lookX * 6.0
        val ly = r.lookY * 5.0
        // 腮红
        for ((x, y) in listOf(107.0 to 313.0, 244.0 to 367.0)) {
            group {
                translate(x + lx * 0.7, y + ly * 0.5)
                rotate(20.0)
                ellipse(0.0, 0.0, 19.0, 11.5)
                fill(if (r.blush > 0.5) BLUSH_HOT else BLUSH, 1.0)
                if (r.blush > 0.25) {
                    val a = clamp01((r.blush - 0.25) / 0.4)
                    for (k in -1..1) {
                        line(k * 8.0 - 3.0, 5.0, k * 8.0 + 3.0, -5.0)
                        stroke(2.4, HATCH, a)
                    }
                }
            }
        }
        eye(0, 137.2 + lx, 278.9 + ly)
        eye(1, 240.9 + lx, 322.5 + ly)
        mouth(171.0 + lx * 0.8, 349.0 + ly * 0.6)
    }

    /** 一只眼：图标里是 18×47、向右倾 20° 的细胶囊。 */
    private fun Sketch.eye(i: Int, x: Double, y: Double) {
        group {
            translate(x, y)
            rotate(20.0)
            when (r.eyes[i]) {
                Eyes.OPEN -> {
                    val w = 18.0 * r.wide
                    val h = max(47.0 * r.wide * clamp01(r.open[i]), 5.0)
                    rrect(0.0, 0.0, w, h, min(w, h) / 2)
                    fill(EYE)
                }
                Eyes.SQUINT -> {
                    // 「>」「<」：左眼尖朝右、右眼尖朝左
                    val d = if (i == 0) 1.0 else -1.0
                    poly(-d * 11.0, -13.0, d * 9.0, 0.0, -d * 11.0, 13.0, closed = false)
                    stroke(7.0, EYE)
                }
                Eyes.JOY -> {
                    moveTo(-12.0, 6.0)
                    quadTo(0.0, -16.0, 12.0, 6.0)
                    stroke(6.5, EYE)
                }
                Eyes.SLEEP -> {
                    moveTo(-12.0, -2.0)
                    quadTo(0.0, 14.0, 12.0, -2.0)
                    stroke(6.5, EYE)
                }
                Eyes.DIZZY -> {
                    val spin = r.stars * 6.0 + i * 1.3
                    trace(28, false, { u -> spiralR(u) * cos(u * 3.6 * PI + spin) }, { u -> spiralR(u) * sin(u * 3.6 * PI + spin) * 1.25 })
                    stroke(4.5, EYE)
                }
            }
        }
    }

    private fun spiralR(u: Double) = 2.0 + 12.0 * u

    /** 0→1 冲过头一点再回来（easeOutBack）。 */
    private fun overshoot(t: Double): Double {
        val c = 1.70158
        val u = t - 1
        return 1 + (c + 1) * u * u * u + c * u * u
    }

    private fun Sketch.mouth(x: Double, y: Double) {
        if (r.mouth == Mouth.NONE) return
        group {
            translate(x, y)
            rotate(20.0)
            val k = r.mouthSize
            when (r.mouth) {
                Mouth.O -> {
                    ellipse(0.0, 0.0, 5.0 * k, 6.5 * k)
                    fill(MOUTH)
                }
                Mouth.SMILE -> {
                    moveTo(-7.0 * k, -1.0)
                    quadTo(0.0, 7.0 * k, 7.0 * k, -1.0)
                    stroke(3.0, MOUTH)
                }
                Mouth.WAVE -> {
                    trace(9, false, { u -> (u - 0.5) * 20.0 * max(k, 0.4) }, { u -> 2.5 * sin(u * 4 * PI) })
                    stroke(2.8, MOUTH)
                }
                Mouth.NONE -> Unit
            }
        }
    }

    /** 呆毛：一条中线加粗细，三种姿势之间插值，绕根转。外圈浅、内侧一道深色。 */
    private fun Sketch.ahoge() {
        val q = clamp01(r.ask)
        val u = clamp01(r.up) * (1 - q)
        val rest = 1 - q - u
        val rot = r.ahogeRot * PI / 180
        val cr = cos(rot)
        val sr = sin(rot)
        for (k in 0 until AHOGE_N) {
            val x = AHOGE_REST[2 * k] * rest + AHOGE_ASK[2 * k] * q + AHOGE_UP[2 * k] * u
            val y = AHOGE_REST[2 * k + 1] * rest + AHOGE_ASK[2 * k + 1] * q + AHOGE_UP[2 * k + 1] * u
            ahoge[2 * k] = AHOGE_X + x * cr - y * sr
            ahoge[2 * k + 1] = AHOGE_Y + x * sr + y * cr
        }
        ribbon(ahoge, 1.0, 0.0)
        fill(AHOGE)
        ribbon(ahoge, 0.4, 0.26, from = 2)
        fill(HAIR_DARK)
        if (r.alert > 0) {
            // 天线顶上的蓝点：一跳一跳
            val tx = ahoge[2 * (AHOGE_N - 1)]
            val ty = ahoge[2 * (AHOGE_N - 1) + 1]
            val pop = 1.0 + 0.3 * wobble(r.alertT, 14.0, 6.0)
            val bob = -4.0 * abs(sin(r.alertT * 4.5))
            dot(tx, ty - 9.0 + bob, 10.0 * pop * min(1.0, r.alert * 1.5), color = ALERT_BLUE, alpha = r.alert)
        }
    }

    /**
     * 沿中线 [c] 画一条带状：每点宽 [AHOGE_W] × [wk]，整体往右手侧（弯的内侧）挪 [shift] 倍宽。
     * 从第 [from] 个点画起。左边一路过去、右边一路回来，平滑闭合。
     */
    private fun Sketch.ribbon(c: DoubleArray, wk: Double, shift: Double, from: Int = 0) {
        val n = AHOGE_N - from
        for (j in 0 until n) {
            val k = from + j
            val a = max(k - 1, 0)
            val b = min(k + 1, AHOGE_N - 1)
            var tx = c[2 * b] - c[2 * a]
            var ty = c[2 * b + 1] - c[2 * a + 1]
            val len = hypot(tx, ty).coerceAtLeast(1e-6)
            tx /= len
            ty /= len
            val nx = -ty
            val ny = tx
            val w = AHOGE_W[k] * wk / 2
            val ox = c[2 * k] + nx * AHOGE_W[k] * shift
            val oy = c[2 * k + 1] + ny * AHOGE_W[k] * shift
            pts[2 * j] = ox - nx * w
            pts[2 * j + 1] = oy - ny * w
            pts[2 * (2 * n - 1 - j)] = ox + nx * w
            pts[2 * (2 * n - 1 - j) + 1] = oy + ny * w
        }
        smoothPts(2 * n, true)
    }

    private fun Sketch.pins() {
        line(281.0, 274.0, 332.0, 272.0); stroke(6.0, GOLD)
        line(284.0, 290.0, 343.0, 287.0); stroke(6.0, GOLD)
        line(285.0, 272.5, 318.0, 271.4); stroke(2.0, GOLD_HI)
        line(288.0, 288.5, 322.0, 287.0); stroke(2.0, GOLD_HI)
        dot(325.5, 272.0, 5.0, color = PIN_RED)
        dot(335.5, 272.0, 5.0, color = PIN_RED)
        dot(329.5, 288.0, 4.0, color = PIN_RED)
        if (r.glint > 0.01) sparkle(338.0, 264.0, 16.0 * r.glint, r.glint)
    }

    /** 四角星：发夹闪光、转晕时头顶的小星星。 */
    private fun Sketch.sparkle(x: Double, y: Double, size: Double, alpha: Double, color: Long = 0xFFFFFFFF) {
        val w = size * 0.28
        moveTo(x, y - size)
        quadTo(x + w * 0.4, y - w * 0.4, x + size, y)
        quadTo(x + w * 0.4, y + w * 0.4, x, y + size)
        quadTo(x - w * 0.4, y + w * 0.4, x - size, y)
        quadTo(x - w * 0.4, y - w * 0.4, x, y - size)
        close()
        fill(color, alpha)
    }

    private fun Sketch.effects() {
        if (r.stars > 0.01) {
            // 转晕：三颗小星星绕着头顶转
            val t = r.stars
            for (k in 0..2) {
                val a = k * 2 * PI / 3 + r.now * 3.2
                sparkle(205.0 + cos(a) * 75.0, 92.0 + sin(a) * 16.0, 11.0 * t, t * (0.65 + 0.35 * sin(a)), STAR)
            }
        }
    }

    /** 倾听：声波从耳边往外扩。在屁岱单位里画，线宽与别的角色一致。 */
    private fun listenArcs(s: Sketch, p: CastPose) {
        if (r.listen <= 0.01) return
        // 耳朵在图标画布里的位置，跟着头转，再换算到屁岱单位
        val rad = r.head * PI / 180
        val ex = 352.0 - NECK_X
        val ey = 336.0 - NECK_Y
        val x = NECK_X + ex * cos(rad) - ey * sin(rad)
        val y = NECK_Y + ex * sin(rad) + ey * cos(rad) + r.bodyY
        s.soundArcs((x - CX) * K + 4.0, (y - CY) * K, -15.0, r.listen, p.voice, p.now)
    }
}
