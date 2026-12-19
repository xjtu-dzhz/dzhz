"""屁岱角色「小西」的部件图：照应用图标里的女孩画成分部件的矢量稿。

    python tools/pidai-art/xiaoxi.py

产出两份：
- build/pidai-art/xiaoxi.svg：叠原图核对用的静态稿（每个部件一组，data-pivot 是动画支点）；
- feature/agent/.../bot/cast/XiaoxiArt.kt：角色用的路径数据，坐标即原图标的 512 画布。

眼睛、腮红、嘴、耳朵、呆毛、发夹由 Xiaoxi.kt 按动作现画，这里只给静态的头发、脸和身体。
"""
import math, os

C = dict(
    bg='#f3f3f2', faceShadow='#dcaaac', topHi='#2e2d2c', bgCorner='#e5e5e5', neckShade='#efc9c6', redShade='#b8242c', ahoge='#5a4649', bgTint='#e9eef7',
    hairBack='#2b1c21', hair='#3a292d', hairDark='#1f1117', shine='#6e5658',
    skin='#fbebe3', skinShade='#f1d9d1', blush='#f6b6ba', eye='#120c0e',
    red='#dd383f', redDark='#ac1c26', top='#1e1c1e', collar='#fdfefe', collarShade='#d5d9df',
    gold='#d2ac5c', goldHi='#efd48f', pinRed='#d3171b', streak='#f4e374', streakDark='#e2c75a',
)


def leaf(x1, y1, x2, y2, w, bend=0.0):
    """两头尖的一缕：从 (x1,y1) 到 (x2,y2)，最宽处 w，bend 让中线往法线方向弯。"""
    mx, my = (x1 + x2) / 2, (y1 + y2) / 2
    dx, dy = x2 - x1, y2 - y1
    L = math.hypot(dx, dy) or 1
    nx, ny = -dy / L, dx / L
    cx, cy = mx + nx * bend, my + ny * bend
    a = (cx + nx * w, cy + ny * w)
    b = (cx - nx * w, cy - ny * w)
    return (f'M{x1:.1f} {y1:.1f}Q{a[0]:.1f} {a[1]:.1f} {x2:.1f} {y2:.1f}'
            f'Q{b[0]:.1f} {b[1]:.1f} {x1:.1f} {y1:.1f}Z')


def flick(x1, y1, x2, y2, w):
    """高光笔触：从发根 (x1,y1) 到发梢 (x2,y2)，最宽处靠近发根。"""
    dx, dy = x2 - x1, y2 - y1
    L = math.hypot(dx, dy) or 1
    ux, uy = dx / L, dy / L
    nx, ny = -uy, ux
    def p(t, k):
        return (x1 + ux * L * t + nx * w * k, y1 + uy * L * t + ny * w * k)
    a1, a2, b1, b2 = p(.18, 1.25), p(.6, .85), p(.6, -.85), p(.18, -1.25)
    return (f'M{x1:.1f} {y1:.1f}C{a1[0]:.1f} {a1[1]:.1f} {a2[0]:.1f} {a2[1]:.1f} {x2:.1f} {y2:.1f}'
            f'C{b1[0]:.1f} {b1[1]:.1f} {b2[0]:.1f} {b2[1]:.1f} {x1:.1f} {y1:.1f}Z')


def g(id_, body, pivot=None):
    p = f' data-pivot="{pivot[0]} {pivot[1]}"' if pivot else ''
    return f'<g id="{id_}"{p}>{body}</g>'


def clipped(cid, outline, inner):
    """inner 只画在 outline 里面：头发内部的发丝不越界。"""
    return (f'<clipPath id="{cid}"><path d="{outline}"/></clipPath>'
            f'<g clip-path="url(#{cid})">{inner}</g>')


def path(d, fill, extra=''):
    return f'<path d="{d}" fill="{fill}"{extra}/>'


parts = []

# 背景：圆角方块 + 右上一团淡蓝
parts.append(g('bg',
    f'<rect width="512" height="512" fill="{C["bgCorner"]}"/><rect x="0" y="0" width="512" height="512" rx="104" fill="{C["bg"]}"/>'
    f'<ellipse cx="400" cy="120" rx="150" ry="110" fill="{C["bgTint"]}" opacity=".7"/>'))

# 后发：整块头发轮廓，含两侧垂到底的长发
hair_back = (
    'M206 74C176 76 142 89 119 104C99 118 86 134 72 160C58 184 46 214 40 240'
    'C34 266 30 300 28 330C26 370 30 410 36 433L36 512L392 512'
    'C384 470 372 430 372 400C373 368 386 338 394 308C401 280 402 236 393 194'
    'C384 162 372 146 359 131C342 112 316 96 296 87C280 80 266 77 252 75Z'
)
fly_left = 'M40 246C24 276 8 298 0 316L0 352C10 326 24 300 34 282Z'
fly_left2 = 'M30 300C18 330 6 360 0 376L0 464C14 470 26 480 34 494C28 460 22 420 24 380C25 350 27 320 30 300Z'
crown = 'M120 108C150 84 190 74 230 76C275 78 320 98 350 128C330 150 300 160 250 160C190 160 140 150 120 108Z'
back_dark = [
    'M40 250C30 300 30 380 40 440L60 420C52 370 50 310 58 260Z',
    'M380 300C372 350 374 420 392 512L360 512C352 460 352 400 362 340Z',
]
parts.append(g('hair-back',
    path(hair_back, C['hair']) + path(fly_left, C['hair']) + path(fly_left2, C['hair'])
    + ''.join(path(d, C['hairBack']) for d in back_dark),
    pivot=(210, 300)))

# 兜帽上沿（逐列实测）
HOOD = ('M0 466C8 446 16 432 26 424C30 410 36 400 46 398C54 404 58 414 64 422'
        'C84 440 104 456 124 468C136 474 150 475 176 475L200 474C220 472 232 470 240 460C246 460 250 466 256 477')

# 身体：露肩、脖子、黑色内搭、白色翻领、从肩上滑下来的红色兜帽卫衣
body = (
    # 脖子：下巴和领口之间露出的一小截
    path('M128 378L196 394L198 412L150 412L120 396Z', C['skin'])
    # 两侧露肩
    + path('M50 404C54 394 66 388 82 390L92 398C86 410 80 420 76 432C64 426 54 416 50 404Z', C['skin'])
    + path('M52 410C58 420 66 428 76 432L74 438C62 432 54 422 52 410Z', C['neckShade'])
    # 黑色内搭
    + path('M90 396C100 392 108 388 113 386L196 400C210 420 224 442 238 466L234 474L196 478L132 476'
           'C112 462 94 446 78 432C82 420 86 408 90 396Z', C['top'])
    + path('M100 462C112 470 124 475 132 476L196 478L234 472L236 466C220 468 200 470 180 470'
           'C150 470 122 466 100 456Z', C['topHi'])
    # 右肩：在内搭右边露出来，上面压着右鬓发的发梢
    + path('M204 446C210 438 222 438 232 446C238 452 240 462 240 470L204 474Z', C['skin'])
    # 白色翻领：两片斜放的四边形（实测轮廓），下沿压一道细灰边
    + path('M111 396L127 388L150 411L123 439L115 430Z', C['collarShade'])
    + path('M151 409L185 409L191 430L159 454L154 434Z', C['collarShade'])
    + path('M113 394L129 386L152 409L125 437L117 428Z', C['collar'])
    + path('M153 407L187 406L193 428L161 452L156 432Z', C['collar'])
    # 兜帽卫衣
    + path(HOOD + 'L258 512L0 512Z', C['red'])
    + f'<path d="{HOOD}" stroke="{C["redDark"]}" stroke-width="3.5" stroke-linejoin="round" stroke-linecap="round" fill="none"/>'
    + path('M8 448C20 428 32 412 46 404L50 410C38 418 26 432 16 452Z', C['redDark'])
    + path('M96 466C112 474 124 478 132 479L196 482L236 474L236 480L196 487L130 485C116 482 104 476 96 470Z', C['redDark'])
    + path('M3 455C20 470 44 484 66 497C52 478 44 452 46 428C30 442 14 452 3 455Z', C['redShade'])
    + path('M0 462C10 472 22 488 28 512L0 512Z', C['redShade'])
    + '<path d="M64 488L70 512" stroke="#ecd0a8" stroke-width="4" stroke-linecap="round" fill="none"/>'
)
parts.append(g('body', body, pivot=(170, 470)))

# 右耳：藏在右侧鬓发后面
parts.append(g('ear',
    '<g transform="rotate(14 346 348)">'
    f'<ellipse cx="346" cy="348" rx="15" ry="22" fill="{C["skin"]}"/>'
    f'<ellipse cx="342" cy="350" rx="6" ry="11" fill="{C["blush"]}"/></g>',
    pivot=(340, 348)))

# 脸：完整的脸形，额头上半截被刘海盖住
face = ('M150 168C112 186 90 236 85 296C82 330 92 350 118 370C150 392 188 405 220 404'
        'C252 401 272 378 285 336C296 300 296 262 286 226C272 182 204 150 150 168Z')
blush = (f'<ellipse cx="107" cy="313" rx="19" ry="11.5" transform="rotate(20 107 313)" fill="{C["blush"]}"/>'
         f'<ellipse cx="244" cy="367" rx="19" ry="11.5" transform="rotate(20 244 367)" fill="{C["blush"]}"/>')
# 眼睛：细长胶囊 18×47，向右倾 20°（实测）
eyes = (f'<rect id="eye-l" x="128.2" y="255.4" width="18" height="47" rx="9" transform="rotate(20 137.2 278.9)" fill="{C["eye"]}"/>'
        f'<rect id="eye-r" x="231.9" y="299" width="18" height="47" rx="9" transform="rotate(20 240.9 322.5)" fill="{C["eye"]}"/>')
FACE_DEFS = f'<clipPath id="face-clip"><path d="{face}"/></clipPath>'
# 下巴投在脖子上的影子（实测）
NECK_SHADOW = 'M133 385L140 384L156 393L181 401L179 407L153 407Z'
# 右鬓发：从刘海右侧垂下，绕过下巴落到肩上
side_r = ('M300 184C306 220 296 250 276 266C292 290 294 330 278 366C264 396 240 412 224 428'
          'C214 438 207 452 204 472C207 460 210 448 214 441C222 444 230 450 234 458'
          'C236 464 238 468 244 466C250 478 246 496 248 512L330 512'
          'C318 464 322 412 332 366C340 322 342 262 330 214C324 196 314 186 300 184Z')
side_r_dark = [leaf(300, 250, 262, 470, 9, 14), leaf(322, 260, 300, 500, 7, 6)]
over_ear = 'M330 214C344 236 356 262 362 296C364 312 360 326 354 332C350 310 344 290 336 272C330 254 326 236 330 214Z'
parts.append(g('hair-side-r',
    path(side_r, C['hair']) + clipped('clip-side-r', side_r, ''.join(path(d, C['hairDark']) for d in side_r_dark)) + path(over_ear, C['hair']),
    pivot=(300, 200)))

# 左鬓发：贴着左脸垂下，带一缕黄色挑染
side_l = ('M140 150C110 172 86 206 74 248C64 288 62 350 74 396C80 380 86 362 92 346'
          'C86 332 84 318 84 304C86 280 94 258 104 244C118 228 134 218 148 214C150 190 148 166 140 150Z')
streak = 'M90 262C84 288 76 304 72 314C66 334 66 362 75 394C74 370 76 350 79 336C83 312 87 288 90 262Z'
streak_edge = 'M90 262C84 288 76 304 72 314L75 316C80 304 86 288 90 262Z'
parts.append(g('hair-side-l',
    path(side_l, C['hair']) + clipped('clip-side-l', side_l,
        path(leaf(120, 170, 80, 340, 7, -10), C['hairDark'])
        + path(streak, C['streak']) + path(streak_edge, C['streakDark'])),
    pivot=(130, 160)))

# 刘海：下沿是锯齿状的几缕尖
bangs = ('M80 186C96 120 160 88 214 86C270 86 320 120 330 196C322 230 300 252 280 262L275 265'
         'C268 272 260 278 252 282C248 283 244 284 240 285C244 276 250 266 255 258'
         'C240 270 226 278 213 281C214 288 213 295 212 301C202 296 190 284 181 265'
         'C181 270 180 275 180 280C174 272 168 262 164 244C163 248 162 252 161 256'
         'C156 248 152 240 150 232L148 219C140 205 120 196 100 194C92 192 86 190 80 186Z')
bang_dark = [leaf(214, 176, 238, 286, 9, 8), leaf(244, 178, 262, 262, 8, 6),
             leaf(272, 186, 282, 250, 6, 4), leaf(196, 180, 214, 300, 6, -4),
             leaf(150, 150, 162, 254, 6, -6)]
parts.append(g('bangs',
    path(bangs, C['hair']) + clipped('clip-bangs', bangs, ''.join(path(d, C['hairDark'], ' opacity=".85"') for d in bang_dark)),
    pivot=(210, 110)))

# 脸这一组要用到刘海和鬓发的轮廓画投影，所以放在它们定义之后、插回耳朵后面
shadow = (f'<g clip-path="url(#face-clip)" fill="{C["faceShadow"]}">'
          f'<path d="{bangs}" transform="translate(3 5)"/>'
          f'<path d="{side_l}" transform="translate(5 3)"/>'
          f'<path d="{side_r}" transform="translate(-5 3)"/></g>')
face_g = g('face',
    FACE_DEFS + path(face, C['skin']) + g('face-shadow', shadow) + path(NECK_SHADOW, C['faceShadow'])
    + g('blush', blush) + g('eyes', eyes, pivot=(189, 301)),
    pivot=(200, 400))
parts.insert([i for i, p in enumerate(parts) if p.startswith('<g id="ear"')][0] + 1, face_g)

# 头顶高光：一圈短发丝
# 原图逐笔实测：(发根x, 发根y, 发梢x, 发梢y, 最宽)
shines = [(158, 98, 132, 133, 8.8), (179, 127, 153, 153, 4.5), (203, 138, 179, 174, 4.8),
          (209, 153, 202, 170, 3.2), (233, 154, 220, 201, 4.3), (276, 168, 264, 212, 4.4),
          (293, 175, 289, 206, 2.9), (316, 163, 327, 229, 6.0), (333, 186, 337, 216, 3.6),
          (351, 193, 354, 204, 2.6)]
partings = ['M212 94C234 82 258 84 274 100C258 93 236 91 212 94Z',
            'M266 114C294 104 322 112 340 132C320 121 296 116 266 114Z',
            'M148 130C168 113 194 104 216 104C194 111 170 119 148 130Z']
parts.append(g('partings', ''.join(path(d, C['hairDark']) for d in partings)))
parts.append(g('shine', ''.join(path(flick(*s), C['shine']) for s in shines)))

# 呆毛：粗月牙，外圈浅棕、内圈深色
ahoge = ('M203 78C198 56 200 36 212 28C228 20 248 32 258 52C264 66 266 82 268 96L260 90'
         'C256 74 250 60 242 50C234 42 224 40 220 46C214 54 214 66 218 80Z')
ahoge_in = ('M222 33C238 33 252 47 258 63C262 74 264 84 266 94L262 92C258 76 252 62 244 52'
            'C238 44 230 40 222 39Z')
parts.append(g('ahoge',
    path(ahoge, C['ahoge']) + path(ahoge_in, C['hairDark']),
    pivot=(210, 78)))

# 发夹：两根金色细夹，上面一根带两颗红珠
pins = (f'<path d="M281 274L332 272" stroke="{C["gold"]}" stroke-width="6" stroke-linecap="round" fill="none"/>'
        f'<path d="M284 290L343 287" stroke="{C["gold"]}" stroke-width="6" stroke-linecap="round" fill="none"/>'
        f'<path d="M285 272.5L318 271.4" stroke="{C["goldHi"]}" stroke-width="2" stroke-linecap="round" fill="none"/>'
        f'<path d="M288 288.5L322 287" stroke="{C["goldHi"]}" stroke-width="2" stroke-linecap="round" fill="none"/>'
        f'<circle cx="325.5" cy="272" r="5" fill="{C["pinRed"]}"/><circle cx="335.5" cy="272" r="5" fill="{C["pinRed"]}"/>'
        f'<circle cx="329.5" cy="288" r="4" fill="{C["pinRed"]}"/>')
parts.append(g('hairpins', pins, pivot=(300, 280)))

svg = ('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 512 512" width="512" height="512" id="xiaodai">'
       + ''.join(parts) + '</svg>')
import re

ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..'))
os.makedirs(os.path.join(ROOT, 'build', 'pidai-art'), exist_ok=True)
open(os.path.join(ROOT, 'build', 'pidai-art', 'xiaoxi.svg'), 'w', encoding='utf-8').write(svg)

# ---------------------------------------------------------------- Kotlin 数据
# 画布底边：角色在底栏里按圆形裁掉下摆，512 以下画了也看不见，压到 500 免得越界自检报错
FLOOR_Y = 500.0


def clamp_y(d):
    nums = re.findall(r'[MLCQZ]|-?\d+(?:\.\d+)?', d)
    out, cmd, k = [], None, 0
    for t in nums:
        if t in 'MLCQZ':
            cmd, k = t, 0
            out.append(t)
            continue
        v = float(t)
        if k % 2 == 1:
            v = min(v, FLOOR_Y)
        k += 1
        out.append(('%.1f' % v).rstrip('0').rstrip('.'))
    txt = ''
    for t in out:
        if t in 'MLCQZ':
            txt += t
        else:
            txt += (' ' if txt and txt[-1] not in 'MLCQZ' else '') + t
    return txt


def kcolor(hexc):
    return '0xFF' + hexc.lstrip('#').upper()


def piece(d, color, alpha=1.0, stroke=0.0):
    extra = ''
    if alpha != 1.0:
        extra += f', alpha = {alpha}'
    if stroke:
        extra += f', stroke = {stroke}'
    return f'Piece(PathData("{clamp_y(d)}"), {kcolor(color)}{extra})'


def body_pieces():
    out = []
    for m in re.finditer(r'<path d="([^"]+)" (?:fill="(#[0-9a-fA-F]{6})"|stroke="(#[0-9a-fA-F]{6})" stroke-width="([\d.]+)")', body):
        d, fill, stroke, w = m.groups()
        out.append(piece(d, fill) if fill else piece(d, stroke, stroke=float(w)))
    return out


def plist(name, items, doc):
    inner = ',\n        '.join(items)
    return f'    /** {doc} */\n    val {name}: List<Piece> = listOf(\n        {inner},\n    )\n'


def pd(name, d, doc):
    return f'    /** {doc} */\n    val {name} = PathData("{clamp_y(d)}")\n'


kt = [
    'package com.xjtu.toolbox.agent.bot.cast\n',
    '/*',
    ' * 小西的部件路径。由 tools/pidai-art/xiaoxi.py 生成，别手改：改形象改脚本再跑一遍。',
    ' * 坐标是应用图标的 512 画布（y 向下），Xiaoxi.kt 再整体缩放进屁岱的画布。',
    ' */\n',
    'internal object XiaoxiArt {',
    '    class Piece(val path: PathData, val color: Long, val alpha: Double = 1.0, val stroke: Double = 0.0)\n',
    plist('HAIR_BACK', [piece(hair_back, C['hair']), piece(fly_left, C['hair']), piece(fly_left2, C['hair'])]
          + [piece(d, C['hairBack']) for d in back_dark], '后发：整块头发与两侧长发，最先画。'),
    plist('BODY', body_pieces(), '身体：脖子、露肩、黑色内搭、白领、红色兜帽卫衣。'),
    pd('FACE', face, '脸的完整轮廓（额头被刘海盖住）；也是脸上投影的裁剪范围。'),
    pd('NECK_SHADOW', NECK_SHADOW, '下巴投在脖子上的影子。'),
    pd('SIDE_R', side_r, '右鬓发外轮廓：从刘海右侧垂到肩上。'),
    plist('SIDE_R_STRANDS', [piece(d, C['hairDark']) for d in side_r_dark], '右鬓发里的暗发丝，裁在 SIDE_R 里。'),
    pd('OVER_EAR', over_ear, '压在耳朵上沿的一缕。倾听时撩开。'),
    pd('SIDE_L', side_l, '左鬓发外轮廓。'),
    plist('SIDE_L_STRANDS', [piece(leaf(120, 170, 80, 340, 7, -10), C['hairDark']), piece(streak, C['streak']),
                             piece(streak_edge, C['streakDark'])], '左鬓发里的暗发丝和黄色挑染，裁在 SIDE_L 里。'),
    pd('BANGS', bangs, '刘海外轮廓：下沿五个发梢、三个缺口。'),
    plist('BANGS_STRANDS', [piece(d, C['hairDark'], alpha=0.85) for d in bang_dark], '刘海里的暗发丝，裁在 BANGS 里。'),
    plist('PARTINGS', [piece(d, C['hairDark']) for d in partings], '头顶呆毛根部的几道分缝。'),
    plist('SHINE', [piece(flick(*sh), C['shine']) for sh in shines], '头顶一圈高光笔触（原图逐笔实测）。'),
    '}',
]
out = os.path.join(ROOT, 'feature', 'agent', 'src', 'commonMain', 'kotlin', 'com', 'xjtu', 'toolbox', 'agent', 'bot', 'cast', 'XiaoxiArt.kt')
open(out, 'w', encoding='utf-8', newline='\n').write('\n'.join(kt) + '\n')
print('ok', len(svg), 'svg;', os.path.getsize(out), 'bytes kt')
