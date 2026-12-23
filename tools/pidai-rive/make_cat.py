#!/usr/bin/env python3
"""生成「小猫」主题自带的小岱：一只橘猫，全部是本脚本里写的矢量路径，不含第三方素材，随仓库同一许可证。

长相和主题卡片里那只一样（CatScenes.kt 的 cat()）。三套身子按动作换：
  front  趴在栏上，下巴搁着爪子
  side   侧身，四条腿走路，朝向跟着 gazeX 翻
  air    被拎起来或扒着边，抻成长长一条

用法：python make_cat.py <输出目录>    只用标准库
看效果用 preview.html（见 docs/pidai-rive.md）。
"""
import math
import re
import sys
from pathlib import Path

import make_riv as rive
from make_riv import NAME, OPACITY, PARENT, ROT, SX, SY, X, Y, color, f, obj, s, u

FUR, STRIPE, MUZZLE, PINK = 0xFFF3A85C, 0xFFDB8138, 0xFFFFF6EA, 0xFFF5A8A0
LINE, RED, DEEP, WHITE = 0xFF4B3529, 0xFFD9685F, 0xFFB84C46, 0xFFFFFFFF
GOLD, BLUE, STEEL, STEEL_DARK = 0xFFF2C14E, 0xFF7FA9BF, 0xFFB9C3CC, 0xFF93A0AB

FLOOR = 512  # 画布底边就是栏
HEAD = (236, 352)
CHIN = (236, 478)
AIR_HEAD, AIR_SCALE = (256, 158), 0.64  # 悬空时头挪到上面、缩小，给长身子腾地方

# 骨头：名字 → (挂在哪, 支点, 缩放)。支点是画布坐标
BONES = {
    "spin": (None, (246, 330), 1), "hop": ("spin", (256, FLOOR), 1), "squash": ("hop", (256, FLOOR), 1),
    "bob": ("squash", (256, FLOOR), 1),
    "front": ("squash", (256, FLOOR), 1), "air": ("bob", (256, 200), 1), "side": ("squash", (256, FLOOR), 1),
    "neck": ("bob", HEAD, 1), "tilt": ("neck", CHIN, 1),
    "earL": ("tilt", (148, 268), 1), "earR": ("tilt", (324, 268), 1),
    # 五官跟着视线挪一点，头就像转了过去；眼睛再多挪一点
    "faceIn": ("tilt", HEAD, 0.34), "face": ("faceIn", HEAD, 1), "faceOut": ("face", HEAD, 1 / 0.34),
    "pawL": ("front", (172, FLOOR), 1), "pawR": ("front", (300, FLOOR), 1),
    "upL": ("squash", (96, 520), 1), "upR": ("squash", (384, 520), 1),
    "laptop": ("squash", (236, FLOOR), 1),
    "armL": ("air", (206, 262), 1), "armR": ("air", (306, 262), 1),
    "legL": ("air", (218, 418), 1), "legR": ("air", (294, 418), 1),
    "flip": ("side", (245, FLOOR), 1), "trot": ("flip", (245, FLOOR), 1), "nod": ("trot", (356, 330), 1),
    "hindN": ("trot", (131, 416), 1), "foreN": ("trot", (300, 416), 1),
    "hindF": ("trot", (165, 416), 1), "foreF": ("trot", (330, 416), 1),
}
for _side, _x in (("L", 168), ("R", 304)):
    BONES.update({
        "lid" + _side: ("faceOut", (_x, 348), 1), "eye" + _side: ("lid" + _side, (_x, 348), 1),
        "gazeIn" + _side: ("eye" + _side, (_x, 348), 0.26), "gaze" + _side: ("gazeIn" + _side, (_x, 348), 1),
        "iris" + _side: ("gaze" + _side, (_x, 348), 1 / 0.26), "dizzy" + _side: ("faceOut", (_x, 348), 1),
    })
EYES = ["happy", "squint", "shiny"]
MOUTHS = ["mouth", "grin", "grump", "wail"]
for _n in EYES + MOUTHS:
    BONES[_n] = ("faceOut", HEAD, 1)
MARKS = {"ex": (70, 176), "q": (72, 170), "qq": (128, 92), "anger": (392, 214), "sweat": (404, 232),
         "spark0": (236, 100), "spark1": (236, 100), "spark2": (236, 100)}
for _n, _at in MARKS.items():
    BONES[_n] = ("tilt", _at, 1)
HIDDEN = {*EYES, "grin", "grump", "wail", *MARKS, "dizzyL", "dizzyR", "upL", "upR", "laptop", "air", "side"}

# 尾巴：根部、伸出去的走向、粗细。画成一串点连成的粗线，动的时候从根往外一节比一节慢
TAILS = {
    "tailF": ("front", [(400, 486), (456, 470), (470, 408), (446, 350), (448, 286)], 36),
    "tailA": ("air", [(268, 420), (330, 452), (372, 424), (366, 372), (392, 334)], 28),
    "tailS": ("trot", [(104, 352), (44, 334), (22, 282), (34, 226), (66, 196)], 32),
}
TAIL_POINTS = 13


def curve(points, n):
    """过这几个点的顺滑曲线上均匀取 n 个点（Catmull-Rom）。"""
    p = [points[0], *points, points[-1]]
    out = []
    for i in range(n):
        t = i / (n - 1) * (len(points) - 1)
        k = min(int(t), len(points) - 2)
        t -= k
        a, b, c, d = p[k:k + 4]
        out.append(tuple(0.5 * (2 * b[j] + (c[j] - a[j]) * t + (2 * a[j] - 5 * b[j] + 4 * c[j] - d[j]) * t * t
                                + (3 * b[j] - a[j] - 3 * c[j] + d[j]) * t ** 3) for j in (0, 1)))
    return out


def parse(d):
    """SVG 路径（只认大写 M L C Q Z）→ [(闭合, [(点, 进手柄, 出手柄)])]，手柄是相对点的偏移。"""
    out, points, closed = [], [], False
    tokens = re.findall(r"[MLCQZ]|-?[\d.]+", d)
    i, cmd = 0, None

    def finish():
        nonlocal points, closed
        if points:
            if closed and len(points) > 1 and math.dist(points[0][0], points[-1][0]) < 0.01:
                points[0][1] = points[-1][1]
                points.pop()
            out.append((closed, points))
        points, closed = [], False

    def take(n):
        nonlocal i
        v = [float(t) for t in tokens[i:i + 2 * n]]
        i += 2 * n
        return list(zip(v[::2], v[1::2]))

    while i < len(tokens):
        if tokens[i].isalpha():
            cmd = tokens[i]
            i += 1
        if cmd == "Z":
            closed = True
            finish()
        elif cmd == "M":
            finish()
            points.append([take(1)[0], (0, 0), (0, 0)])
            cmd = "L"
        elif cmd == "L":
            points.append([take(1)[0], (0, 0), (0, 0)])
        else:
            start = points[-1][0]
            if cmd == "C":
                a, b, end = take(3)
            else:
                m, end = take(2)
                a, b = [tuple(e[j] + (m[j] - e[j]) * 2 / 3 for j in (0, 1)) for e in (start, end)]
            points[-1][2] = (a[0] - start[0], a[1] - start[1])
            points.append([end, (b[0] - end[0], b[1] - end[1]), (0, 0)])
    finish()
    return out


def oval(x, y, rx, ry=None):
    k, ry = 0.5523, rx if ry is None else ry
    return (f"M{x - rx} {y}C{x - rx} {y - ry * k} {x - rx * k} {y - ry} {x} {y - ry}C{x + rx * k} {y - ry} {x + rx} {y - ry * k} {x + rx} {y}"
            f"C{x + rx} {y + ry * k} {x + rx * k} {y + ry} {x} {y + ry}C{x - rx * k} {y + ry} {x - rx} {y + ry * k} {x - rx} {y}Z")


def move(d, dx, dy, k=1.0):
    """整条路径放大 [k] 倍再平移。"""
    n = iter(range(10 ** 6))
    return re.sub(r"-?\d+\.?\d*", lambda m: f"{float(m[0]) * k + (dx if next(n) % 2 == 0 else dy):.3f}", d)


def star(x, y, r, waist=0.3):
    """四角星。"""
    w = r * waist
    return (f"M{x} {y - r}Q{x + w * .4} {y - w * .4} {x + r} {y}Q{x + w * .4} {y + w * .4} {x} {y + r}"
            f"Q{x - w * .4} {y + w * .4} {x - r} {y}Q{x - w * .4} {y - w * .4} {x} {y - r}Z")


def spiral(x, y, r):
    pts = [(x + r * t / 26 * math.cos(t * 0.6), y + r * t / 26 * math.sin(t * 0.6)) for t in range(2, 27)]
    return "M" + "L".join(f"{a:.1f} {b:.1f}" for a, b in pts)


def pad(x, y, k):
    return oval(x, y + 5 * k, 8 * k, 6.5 * k) + "".join(oval(x + dx * k, y + dy * k, 2.9 * k, 3.6 * k) for dx, dy in ((-9.5, -3), (-3.6, -8), (3.6, -8), (9.5, -3)))


def parts():
    """从后到前：(挂在哪, 路径, 填色, 描边色, 粗细)。"""
    out = []

    def fill(bone, d, c):
        out.append((bone, d, c, None, 0))

    def line(bone, d, c, w):
        out.append((bone, d, None, c, w))

    def tail(name):
        out.append((name, None, None, FUR, TAILS[name][2]))
        out.append((name, "tip", None, STRIPE, TAILS[name][2]))

    # ── 趴着 ──
    tail("tailF")
    fill("front", "M190 512C176 412 262 344 346 358C428 372 456 430 450 484Q448 512 420 512Z", FUR)
    line("front", "M384 374Q392 392 384 414M414 394Q420 412 411 432M436 424Q438 440 429 454", STRIPE, 13)
    # ── 侧身 ──
    tail("tailS")

    def leg(bone, x, c, w=42, top=404, bottom=490):
        line(bone, f"M{x} {top}L{x} {bottom}", c, w)
        fill(bone, oval(x + 6, 496, 27, 16), c)

    leg("hindF", 165, STRIPE)
    leg("foreF", 330, STRIPE)
    fill("trot", "M76 372C76 312 140 300 246 304C340 300 402 314 402 384C402 440 352 458 246 458C130 458 76 444 76 372Z", FUR)
    line("trot", "M150 306L150 344M200 303L200 346M250 303L250 340", STRIPE, 14)
    leg("hindN", 131, FUR)
    leg("foreN", 300, FUR)
    line("hindN", "M126 500L126 508M140 500L140 508", STRIPE, 4)
    line("foreN", "M295 500L295 508M309 500L309 508", STRIPE, 4)
    # 侧身的头：同一张脸，五官往前挪
    q = 2.62
    hx, hy = 378, 282

    def face(d, dx=0.0):
        return move(d, hx + dx, hy, q)

    fill("nod", face("M-36 -14L-33 -44C-32 -48 -28 -48 -25 -45L-8 -29ZM36 -14L33 -44C32 -48 28 -48 25 -45L8 -29Z"), FUR)
    fill("nod", face("M-31 -24L-29 -39L-17 -30ZM31 -24L29 -39L17 -30Z"), PINK)
    fill("nod", face(oval(0, 0, 42, 33)), FUR)
    line("nod", face("M4 -31L4 -20M-7 -30L-5 -21M15 -29L13 -20M-40 -2L-31 -1M-38 8L-30 6"), STRIPE, 4 * q)
    fill("nod", face(oval(0, 13, 17, 12), 20), MUZZLE)
    fill("nod", face(oval(-15, -1, 5.4, 6.6) + oval(18, -1, 5.2, 6.6), 16), LINE)
    fill("nod", face(oval(-17, -4, 2.1) + oval(16, -4, 2.1), 16), WHITE)
    fill("nod", face("M-4 7L4 7L0 11.5Z", 20), RED)
    line("nod", face("M0 11.5Q-4 17.5 -8 13.5M0 11.5Q4 17.5 8 13.5", 20), LINE, 2.3 * q)
    # ── 悬空的长身子 ──
    tail("tailA")
    line("legL", "M218 418L212 474", FUR, 44)
    line("legR", "M294 418L300 474", FUR, 44)
    fill("legL", oval(210, 484, 27, 19), FUR)
    fill("legR", oval(302, 484, 27, 19), FUR)
    fill("legL", pad(210, 484, 1.3), PINK)
    fill("legR", pad(302, 484, 1.3), PINK)
    fill("air", "M194 226C182 300 180 380 190 424C196 456 220 462 256 462C292 462 316 456 322 424C332 380 330 300 318 226Z", FUR)
    fill("air", "M224 232C214 300 212 380 220 416C226 438 240 444 256 444C272 444 286 438 292 416C300 380 298 300 288 232Z", MUZZLE)
    line("air", "M190 304L204 306M186 342L201 343M187 380L202 379M322 304L308 306M326 342L311 343M325 380L310 379", STRIPE, 10)
    line("armL", "M206 262L186 326", FUR, 40)
    line("armR", "M306 262L326 326", FUR, 40)
    fill("armL", oval(183, 338, 25, 21), FUR)
    fill("armR", oval(329, 338, 25, 21), FUR)
    line("armL", "M176 344L175 354M188 346L189 356", STRIPE, 4)
    line("armR", "M324 346L323 356M336 344L337 354", STRIPE, 4)
    # ── 头 ──
    k = 4.0
    cx, cy = HEAD

    def at(d):
        return move(d, cx, cy, k)

    for side, m in (("L", 1), ("R", -1)):
        fill("ear" + side, at(f"M{-37 * m} -10L{-33 * m} -44C{-32 * m} -48 {-28 * m} -48 {-25 * m} -45L{-6 * m} -28Z"), FUR)
        fill("ear" + side, at(f"M{-31 * m} -22L{-29 * m} -39L{-16 * m} -29Z"), PINK)
    fill("tilt", at(oval(0, 0, 42, 33)), FUR)
    line("tilt", at("M0 -31L0 -20M-11 -30L-9 -21M11 -30L9 -21M-40 -2L-31 -1M40 -2L31 -1M-38 8L-30 6M38 8L30 6"), STRIPE, 4 * k)
    fill("faceOut", at(oval(0, 13, 17, 12)), MUZZLE)
    for side, x in (("L", 168), ("R", 304)):
        fill("iris" + side, oval(x, 348, 22, 27), LINE)
        fill("iris" + side, oval(x - 8, 337, 8.5) + oval(x + 8, 359, 4), WHITE)
        line("dizzy" + side, spiral(x, 348, 30), LINE, 7.5)
    line("happy", at("M-23 2Q-17 -8 -11 2M11 2Q17 -8 23 2"), LINE, 14)
    line("squint", at("M-23 -7L-12 -1L-23 5M23 -7L12 -1L23 5"), LINE, 14)
    fill("shiny", oval(168, 348, 29, 35) + oval(304, 348, 29, 35), LINE)
    fill("shiny", star(162, 338, 18) + star(298, 338, 18), GOLD)
    fill("shiny", oval(178, 364, 6) + oval(314, 364, 6), WHITE)
    fill("grin", at("M-7 13Q0 15.500 7 13Q6.500 24 0 24Q-6.500 24 -7 13Z"), DEEP)
    fill("grin", at(oval(0, 20.8, 4, 2.6)), PINK)
    fill("wail", at(oval(0, 18.5, 5, 6)), DEEP)
    fill("wail", at(oval(0, 21.5, 3.4, 2.4)), PINK)
    line("mouth", at("M0 11.500Q-4 17.500 -8 13.500M0 11.500Q4 17.500 8 13.500"), LINE, 9)
    line("grump", at("M-6 18Q0 12 6 18"), LINE, 9)
    fill("faceOut", at("M-4 7L4 7L0 11.5Z"), RED)
    # ── 记号 ──
    fill("ex", "M54 104Q70 92 86 104L78 176Q70 184 62 176Z" + oval(70, 206, 11), RED)
    line("q", "M46 132C46 92 104 92 104 132C104 158 74 156 74 180", GOLD, 15)
    fill("q", oval(74, 206, 10), GOLD)
    line("qq", "M112 66C112 42 148 42 148 66C148 82 130 82 130 96", BLUE, 10)
    fill("qq", oval(130, 113, 6.5), BLUE)
    line("anger", "M372 200Q386 202 386 186M400 186Q400 202 414 200M414 228Q400 226 400 242M386 242Q386 226 372 228", RED, 9)
    fill("sweat", "M404 200C420 226 428 238 428 248C428 262 417 270 404 270C391 270 380 262 380 248C380 238 388 226 404 200Z", BLUE)
    fill("sweat", oval(394, 246, 5, 9), WHITE)
    fill("spark0", star(236, 100, 34), GOLD)
    # 绕着头转的一条小鱼
    fill("spark1", "M206 100C216 78 246 78 256 98L272 84L272 116L256 102C246 122 216 122 206 100Z", BLUE)
    fill("spark1", oval(220, 97, 3.6), WHITE)
    fill("spark2", star(236, 100, 26), RED)
    # ── 前爪和电脑，压在下巴前面 ──
    fill("laptop", "M136 444Q136 430 150 430L322 430Q336 430 336 444L344 520L128 520Z", STEEL)
    fill("laptop", "M124 504L348 504L352 520L120 520Z", STEEL_DARK)
    fill("laptop", pad(236, 468, 1.7), WHITE)
    for side, x in (("L", 172), ("R", 300)):
        fill("paw" + side, f"M{x - 24} 512C{x - 62} 512 {x - 52} 462 {x} 462C{x + 52} 462 {x + 62} 512 {x + 24} 512Z", FUR)
        line("paw" + side, f"M{x - 43} 492C{x - 38} 470 {x - 20} 463 {x} 463C{x + 20} 463 {x + 38} 470 {x + 43} 492", STRIPE, 5)
        line("paw" + side, f"M{x - 13} 494L{x - 13} 508M{x + 13} 494L{x + 13} 508", STRIPE, 6)
    # 举起来的爪子露出肉垫
    for side, x in (("L", 96), ("R", 384)):
        line("up" + side, f"M{x} 540L{x} 428", STRIPE, 66)
        line("up" + side, f"M{x} 540L{x} 428", FUR, 58)
        fill("up" + side, oval(x, 408, 45, 40), STRIPE)
        fill("up" + side, oval(x, 408, 41, 36), FUR)
        fill("up" + side, pad(x, 408, 2.3), PINK)
    return out


class Cat:
    def scene(self):
        rig = rive.Rig()
        rig.node("ringScale", None, 236, 330)
        for name, (parent, (x, y), scale) in BONES.items():
            px, py = BONES[parent][1] if parent else (0, 0)
            rig.add(name, obj(2, (NAME, s(name)), (PARENT, u(rig.pid(parent))), (X, f(x - px)), (Y, f(y - py)),
                              (SX, f(scale)), (SY, f(scale)), (OPACITY, f(0.0 if name in HIDDEN else 1.0))))
        for name in ("gazeL", "gazeR", "face"):
            rig.bind(name, X, "gazeX", 0)
            rig.bind(name, Y, "gazeY", 1)
        rig.bind("flip", SX, "gazeX", 3)
        # 文件里靠前的画在上面
        for bone, d, fill, stroke, width in reversed(parts()):
            tail = TAILS.get(bone)
            owner = tail[0] if tail else bone
            px, py = BONES[owner][1]
            shape = rig.add(None, obj(3, (PARENT, u(rig.pid(owner))), (X, f(0.0)), (Y, f(0.0))))
            if tail:
                points = [((x - px, y - py), (0, 0), (0, 0)) for x, y in curve(tail[1], TAIL_POINTS)]
                first = TAIL_POINTS - 4 if d == "tip" else 0
                self.path(rig, shape, False, points[first:], [f"{bone}{'t' if d else 'b'}{i}" for i in range(first, TAIL_POINTS)])
            else:
                for closed, points in parse(d):
                    self.path(rig, shape, closed, [((x - px, y - py), a, b) for (x, y), a, b in points])
            if fill is not None:
                paint = rig.add(None, obj(20, (PARENT, u(shape))))
            else:
                paint = rig.add(None, obj(24, (PARENT, u(shape)), (47, f(width)), (48, u(1)), (49, u(1))))
            rig.add(None, obj(18, (PARENT, u(paint)), (37, color(fill if fill is not None else stroke))))
        rig.shape("ring", "ringScale", "ellipse", 0, 0, 356, 356, STRIPE, stroke=9)
        ring = rig.ids["ring"] - 1
        rig.objects[ring] = rig.objects[ring][:-1] + bytes([OPACITY]) + f(0.0) + b"\0"
        rig.bind("ringScale", SX, "voice", 2)
        rig.bind("ringScale", SY, "voice", 2)
        return rig

    @staticmethod
    def path(rig, shape, closed, points, names=None):
        path = rig.add(None, obj(16, (PARENT, u(shape)), (32, u(int(closed)))))
        for i, ((x, y), a, b) in enumerate(points):
            at = [(PARENT, u(path)), (24, f(x)), (25, f(y))]
            if a == b == (0, 0):
                data = obj(5, *at)
            else:
                data = obj(6, *at, (84, f(math.atan2(a[1], a[0]))), (85, f(math.hypot(*a))), (86, f(math.atan2(b[1], b[0]))), (87, f(math.hypot(*b))))
            rig.add(names[i] if names else None, data)

    @staticmethod
    def wag(name, frames=1, cycles=1, amount=0.0, lag=1.6, lean=0.0):
        """尾巴每一节绕根部转，离根越远转得越多、慢半拍。[lean] 是整条往外歪多少。"""
        owner, route, _ = TAILS[name]
        px, py = BONES[owner][1]
        points = curve(route, TAIL_POINTS)
        steps = min(frames, 12 * cycles) if amount else 0
        out = {}
        for i, (x, y) in enumerate(points):
            dx, dy, reach = x - points[0][0], y - points[0][1], i / (TAIL_POINTS - 1)
            keys = []
            for j in range(steps + 1):
                a = (amount * math.sin(2 * math.pi * cycles * j / max(steps, 1) - lag * reach) + lean) * reach ** 1.3
                keys.append((round(frames * j / max(steps, 1)), points[0][0] + dx * math.cos(a) - dy * math.sin(a) - px, points[0][1] + dx * math.sin(a) + dy * math.cos(a) - py))
            for part in ["b"] + ["t"] * (i >= TAIL_POINTS - 4):
                out[(f"{name}{part}{i}", 24)] = [(t, v) for t, v, _ in keys]
                out[(f"{name}{part}{i}", 25)] = [(t, v) for t, _, v in keys]
        return out

    def beats(self, _breathe):
        out = {}

        def swing(frames, amount, cycles=1, base=0.0):
            quarter = frames / (4 * cycles)
            return [(round(quarter * i), base + amount * (0, 1, 0, -1)[i % 4]) for i in range(4 * cycles)] + [(frames, base)]

        def show(frames, *spans):
            """在这几段里显示，其余时间不显示。两头各用一帧硬切。"""
            keys = [] if spans[0][0] == 0 else [(0, 0)]
            for a, b in spans:
                keys += ([(a - 1, 0)] if a > 1 else []) + [(a, 1)] + ([(b, 1), (b + 1, 0)] if b < frames else [])
            return keys

        def eyes(name, keys=((0, 1),)):
            off = [(t, 1 - v) for t, v in keys]
            return {(name, OPACITY): list(keys), ("eyeL", OPACITY): off, ("eyeR", OPACITY): off}

        def mouth(name, keys=((0, 1),)):
            return {(name, OPACITY): list(keys), ("mouth", OPACITY): [(t, 1 - v) for t, v in keys]}

        def pop(name, *keys):
            return {(name, SX): list(keys), (name, SY): list(keys)}

        def jump(*keys):
            """(帧, 高度, 高矮)：压扁时变宽，抻长时变窄。"""
            return {("hop", Y): [(t, FLOOR - 330 - h) for t, h, _ in keys], ("hop", SY): [(t, v) for t, _, v in keys],
                    ("hop", SX): [(t, 1 + (1 - v) * 0.4) for t, _, v in keys]}

        def ears(frames, amount, cycles=1, base=0.0):
            return {("earL", ROT): swing(frames, amount, cycles, base), ("earR", ROT): swing(frames, -amount, cycles, -base)}

        def raised(frames, side, start, end, keys):
            """[start] 到 [end] 举起这只爪子，[keys] 是往外歪的角度；从栏下面伸上来再收回去。"""
            sign, on = (-1 if side == "L" else 1), show(frames, (start, end))
            y = BONES["up" + side][1][1] - FLOOR
            return {("up" + side, OPACITY): on, ("paw" + side, OPACITY): [(t, 1 - v) for t, v in on],
                    ("up" + side, Y): [(0, y + 110)] * (start > 0) + [(start, y + 110), (start + 8, y), (end - 8, y), (end, y + 110)],
                    ("up" + side, ROT): [(t, sign * v) for t, v in keys]}

        def aloft(left=((0, 0),), right=((0, 0),), legs=((0, 0),), stretch=((0, 1),)):
            """换上长身子。[left]、[right] 是胳膊往外往上转多少，[legs] 是两条腿一前一后蹬。"""
            return {("front", OPACITY): [(0, 0)], ("air", OPACITY): [(0, 1)],
                    ("neck", X): [(0, AIR_HEAD[0] - 256)], ("neck", Y): [(0, AIR_HEAD[1] - FLOOR)], **pop("neck", (0, AIR_SCALE)),
                    ("armL", ROT): [(t, v) for t, v in left], ("armR", ROT): [(t, -v) for t, v in right],
                    ("legL", ROT): [(t, v) for t, v in legs], ("legR", ROT): [(t, v) for t, v in legs],
                    ("air", SY): [(t, v) for t, v in stretch]}

        def beat(name, frames, loop, *tracks):
            moving = {}
            for extra in tracks:
                moving.update(extra)
            out[name] = (frames, loop, moving)

        # 待命和探头会一直挂着：只有一个静止姿势，状态机才能停帧
        beat("REST", 1, 0)
        # 被拎着：认命了，身子不动，只有腿和尾巴慢慢晃。手一松就结束，不怕它一直播
        beat("DANGLE", 120, 1, aloft(left=swing(120, 0.05, base=0.12), right=swing(120, -0.05, base=0.12), legs=swing(120, 0.1)), ears(120, 0.03, base=-0.12),
             {("eyeL", SY): [(0, 0.8)], ("eyeR", SY): [(0, 0.8)]}, self.wag("tailA", 120, 1, 0.3))
        beat("PEEK", 1, 0, aloft(left=[(0, 1.9)], right=[(0, 1.9)]), {("tilt", ROT): [(0, 0.08)], ("eyeL", SY): [(0, 1.08)], ("eyeR", SY): [(0, 1.08)]})
        # 打招呼：直起来，眯眼笑，举着肉垫挥
        beat("IDLE", 96, 0, jump((0, 0, 1), (7, 0, 0.9), (17, 34, 1.06), (27, 0, 0.92), (37, 0, 1.02), (46, 0, 1), (96, 0, 1)),
             eyes("happy", show(96, (8, 86))), mouth("grin", show(96, (8, 86))),
             raised(96, "R", 10, 90, [(0, 0.1), (20, 0.1), (30, 0.42), (40, 0), (50, 0.42), (60, 0), (70, 0.42), (80, 0.1), (96, 0.1)]),
             ears(96, 0.1, 2), {("tilt", ROT): [(0, 0), (22, -0.1), (50, -0.05), (76, -0.1), (96, 0)]}, self.wag("tailF", 96, 2, 0.22, lean=-0.16))
        # 有新消息：耳朵竖直，连着蹦，感叹号跟着弹
        beat("ALERT", 60, 1, jump((0, 0, 0.9), (12, 40, 1.07), (24, 0, 0.9), (36, 24, 1.04), (48, 0, 0.93), (60, 0, 0.9)),
             {("ex", OPACITY): [(0, 1)], ("eyeL", SY): [(0, 1.16)], ("eyeR", SY): [(0, 1.16)], ("tilt", ROT): swing(60, 0.05), ("ex", ROT): swing(60, 0.12, 2)},
             pop("ex", (0, 0.85), (12, 1.15), (24, 0.92), (36, 1.08), (60, 0.85)), ears(60, 0.16, 2, 0.06), self.wag("tailF", 60, 1, 0.27, lean=-0.16))
        # 被戳：拍成饼，弹起来，落地撇嘴生气
        beat("TAP", 60, 0, jump((0, 0, 1), (4, 0, 0.58), (11, 0, 0.58), (20, 46, 1.1), (29, 0, 0.84), (37, 10, 1.03), (45, 0, 0.97), (60, 0, 1)),
             eyes("squint", show(60, (1, 42))), mouth("grump", show(60, (1, 56))),
             {("anger", OPACITY): show(60, (24, 56)), ("tilt", ROT): [(0, 0), (30, 0), (34, 0.05), (38, -0.05), (42, 0.04), (46, -0.03), (52, 0), (60, 0)]},
             pop("anger", (0, 0.2), (24, 0.2), (31, 1.25), (38, 0.95), (44, 1.1), (56, 0.8), (60, 0.8)),
             {("earL", ROT): [(0, 0), (5, -0.5), (30, -0.4), (52, 0), (60, 0)], ("earR", ROT): [(0, 0), (5, 0.5), (30, 0.4), (52, 0), (60, 0)]},
             self.wag("tailF", 60, 2, 0.30, lean=-0.16))
        # 彩蛋：缩成一团翻个跟头，落地转晕眼，小鱼和星星绕着头飞
        orbit = {}
        for i in range(3):
            xs, ys, size = [], [], []
            for step in range(25):
                a = 2 * math.pi * (step / 24 * 2.5 + i / 3)
                x, y = self.near(236 + 170 * math.cos(a), 176 + 40 * math.sin(a))
                frame = 56 + round(84 * step / 24)
                xs.append((frame, x)), ys.append((frame, y)), size.append((frame, 0.8 + 0.3 * math.sin(a)))
            orbit.update({(f"spark{i}", X): xs, (f"spark{i}", Y): ys, (f"spark{i}", OPACITY): show(150, (56, 140)), **pop(f"spark{i}", *size)})
        spun = [(0, 1), (2, 1), (3, 0), (142, 0), (143, 1), (150, 1)]
        beat("COMET", 150, 0, jump((0, 0, 1), (10, 0, 0.74), (18, 30, 1.06), (30, 40, 1), (42, 30, 1.04), (50, 0, 0.7), (60, 10, 1.05), (68, 0, 0.95), (76, 0, 1), (150, 0, 1)),
             {("squint", OPACITY): show(150, (3, 49)), ("eyeL", OPACITY): spun, ("eyeR", OPACITY): spun, **mouth("wail", show(150, (3, 142))),
              ("spin", ROT): [(0, 0), (12, 0), (46, 2 * math.pi), (47, 0), (150, 0)], **pop("spin", (0, 1), (12, 1), (20, 0.68), (38, 0.68), (48, 1), (150, 1)),
              ("dizzyL", OPACITY): show(150, (50, 142)), ("dizzyR", OPACITY): show(150, (50, 142)),
              ("dizzyL", ROT): [(0, 0), (50, 0), (142, 12.6), (150, 12.6)], ("dizzyR", ROT): [(0, 0), (50, 0), (142, 12.6), (150, 12.6)],
              ("tilt", ROT): [(0, 0), (60, 0), (74, 0.15), (92, -0.15), (110, 0.12), (128, -0.08), (142, 0), (150, 0)],
              ("bob", X): [(0, 0), (60, 0), (74, 14), (92, -14), (110, 11), (128, -7), (142, 0), (150, 0)]},
             orbit, self.wag("tailF", 150, 3, 0.22, lean=-0.16))
        # 想事情：一只爪子托着脸，头慢慢换边歪，眼睛往上瞟，问号轮流冒
        beat("THINKING", 168, 1,
             {("tilt", ROT): [(0, 0.1), (62, 0.1), (84, -0.07), (146, -0.07), (168, 0.1)], ("bob", Y): [(0, 0), (73, -6), (84, 0), (157, -6), (168, 0)],
              ("eyeL", SY): [(0, 0.9)], ("eyeR", SY): [(0, 0.9)],
              ("q", OPACITY): [(0, 1), (62, 1), (72, 0), (146, 0), (156, 1), (168, 1)], ("qq", OPACITY): [(0, 0), (30, 0), (40, 1), (130, 1), (140, 0), (168, 0)],
              ("irisL", Y): [(0, -40)], ("irisR", Y): [(0, -40)], ("irisL", X): [(0, -24), (62, -24), (84, 24), (146, 24), (168, -24)], ("irisR", X): [(0, -24), (62, -24), (84, 24), (146, 24), (168, -24)],
              ("upR", OPACITY): [(0, 1)], ("pawR", OPACITY): [(0, 0)], ("upR", ROT): [(0, -0.12), (62, -0.12), (84, -0.02), (146, -0.02), (168, -0.12)], ("upR", Y): [(0, 26)]},
             pop("q", (0, 1), (31, 1.08), (62, 1), (72, 0.3), (146, 0.3), (158, 1.15), (168, 1)),
             pop("qq", (0, 0.3), (30, 0.3), (42, 1.2), (52, 1), (90, 1.08), (130, 1), (140, 0.3), (168, 0.3)), ears(168, 0.06, 2), self.wag("tailF", 168, 2, 0.18, lean=-0.16))
        # 听你说：眼睛发亮，耳朵一扇一扇，跟着左右摇
        beat("LISTEN", 84, 1, jump((0, 0, 1), (10, 0, 0.95), (21, 8, 1.03), (42, 0, 1), (52, 0, 0.95), (63, 8, 1.03), (84, 0, 1)),
             eyes("shiny"), {("ring", OPACITY): [(0, 1)], ("tilt", ROT): swing(84, 0.1)}, ears(84, 0.2, 2, 0.04), self.wag("tailF", 84, 1, 0.22, lean=-0.16))
        # 记下来：盯着小电脑，两只爪子轮流敲；写一段抬头看一眼
        y = 0.0
        beat("TRANSCRIBE", 120, 1,
             {("laptop", OPACITY): [(0, 1)],
              ("pawL", Y): [(0, y)] + [(t, v) for n in range(6) for t, v in ((n * 12 + 3, y - 24), (n * 12 + 7, y))] + [(120, y)],
              ("pawR", Y): [(0, y)] + [(t, v) for n in range(6) for t, v in ((n * 12 + 5, y), (n * 12 + 9, y - 24), (n * 12 + 13, y))] + [(120, y)],
              ("pawL", X): [(0, -154)], ("pawR", X): [(0, 114)],
              ("neck", Y): [(0, 0)] and [(0, HEAD[1] - FLOOR - 26)],
              ("bob", Y): [(0, 0)] + [(n * 6 + 3, 5 if n % 2 == 0 else 1) for n in range(12)] + [(80, -8), (104, -8), (120, 0)],
              ("eyeL", SY): [(0, 0.76), (74, 0.76), (82, 1.05), (104, 1.05), (112, 0.76), (120, 0.76)], ("eyeR", SY): [(0, 0.76), (74, 0.76), (82, 1.05), (104, 1.05), (112, 0.76), (120, 0.76)],
              ("irisL", Y): [(0, 36), (74, 36), (82, 0), (104, 0), (112, 36), (120, 36)], ("irisR", Y): [(0, 36), (74, 36), (82, 0), (104, 0), (112, 36), (120, 36)],
              ("tilt", ROT): [(0, -0.03), (36, 0.03), (74, -0.03), (84, 0.05), (104, 0.05), (120, -0.03)]}, ears(120, 0.06, 2), self.wag("tailF", 120, 2, 0.17, lean=-0.16))
        # 走路：侧着身，对角的两条腿一起迈。一步 0.3 秒，两步一个循环
        gait = {("front", OPACITY): [(0, 0)], ("neck", OPACITY): [(0, 0)], ("side", OPACITY): [(0, 1)],
                ("trot", Y): [(0, 0), (9, -9), (18, 0), (27, -9), (36, 0)], ("nod", ROT): swing(36, 0.04, 2), ("trot", ROT): swing(36, 0.018)}
        for bones, first in ((("foreN", "hindF"), 1), (("foreF", "hindN"), -1)):
            for bone in bones:
                gait[(bone, ROT)] = [(0, 0.42 * first), (18, -0.42 * first), (36, 0.42 * first)]
                gait[(bone, SY)] = [(0, 1), (18, 1), (27, 0.78), (36, 1)] if first > 0 else [(0, 1), (9, 0.78), (18, 1), (36, 1)]
        beat("WALK", 36, 1, gait, self.wag("tailS", 36, 1, 0.24))
        # 刚被拎起来：一下一下使劲，缩起来、猛地举手蹬腿、撑一会儿、泄劲。两下正好 0.9 秒，左右轮着领头，第二下弱些
        def heave(peak, late=0, low=0.5):
            """一只胳膊举多高。[peak] 是两下各举到哪，[late] 是比领头的慢几帧。"""
            keys = [(0, low)]
            for start, top in zip((0, 27), peak):
                keys += [(start + 7 + late, 0.2), (start + 12 + late, top * 1.1), (start + 15 + late, top), (start + 19, top * 0.96), (start + 27, low)]
            return keys

        beat("STRUGGLE", 54, 1, eyes("squint", show(54, (1, 18), (28, 44))), mouth("wail", show(54, (8, 22), (35, 48))),
             aloft(left=heave((1.95, 1.3)), right=heave((1.4, 1.85), late=2),
                   legs=[(0, 0), (7, -0.12), (12, 0.5), (19, 0.42), (27, 0), (34, 0.1), (39, -0.4), (46, -0.32), (54, 0)],
                   stretch=[(0, 1), (7, 0.9), (12, 1.07), (19, 1.04), (27, 1), (34, 0.93), (39, 1.05), (46, 1.03), (54, 1)]),
             {("tilt", ROT): [(0, 0), (7, 0), (12, -0.13), (19, -0.1), (27, 0), (34, 0), (39, 0.1), (46, 0.08), (54, 0)],
              ("sweat", OPACITY): show(54, (12, 32)), ("sweat", Y): [(0, self.near(0, 200)[1]), (12, self.near(0, 200)[1]), (32, self.near(0, 280)[1]), (54, self.near(0, 280)[1])]},
             {("earL", ROT): [(0, -0.1), (8, -0.45), (20, -0.4), (27, -0.1), (35, -0.4), (47, -0.35), (54, -0.1)], ("earR", ROT): [(0, 0.1), (8, 0.45), (20, 0.4), (27, 0.1), (35, 0.4), (47, 0.35), (54, 0.1)]},
             self.wag("tailA", 54, 2, 0.45))
        return out

    @staticmethod
    def near(x, y):
        return x - CHIN[0], y - CHIN[1]

    @staticmethod
    def animation(rig, name, duration, loop, tracks, ease):
        """同 make_riv.animation；尾巴的点用直线插值（关键帧已经很密），转满一圈后直接归零。"""
        out = obj(31, (55, s(name)), (56, u(rive.FPS)), (57, u(duration)), (59, u(loop)))
        by_node = {}
        for (node, prop), keys in tracks.items():
            by_node.setdefault(node, []).append((prop, keys))
        for node, props in by_node.items():
            out += obj(25, (51, u(rig.ids[node])))
            for prop, keys in props:
                out += obj(26, (53, u(prop)))
                for i, (frame, value) in enumerate(keys):
                    turned = prop == ROT and i + 1 < len(keys) and abs(value - keys[i + 1][1]) > 6 and keys[i + 1][0] == frame + 1
                    kind = [(68, u(0))] if turned else [(68, u(1))] if prop in (24, 25) else [(68, u(2)), (69, u(ease))]
                    out += obj(30, (67, u(frame)), *kind, (70, f(value)))
        return out

    def build(self) -> bytes:
        rive.build_scene, rive.beat_tracks, rive.animation = self.scene, self.beats, self.animation
        # 侧身时朝哪边：视线刚偏过去就翻
        rive.EXTRA_RANGES[:] = [(-0.06, 0.06, -1.0, 1.0)]
        rive.TRIGGERS, rive.NUMBERS = list(rive.TRIGGERS), list(rive.NUMBERS)
        pose = rive.POSE
        pose.clear()
        moved = {}
        tracks = self.beats(True)
        for _, _, beat in tracks.values():
            moved.update(dict.fromkeys(beat))
        for name, prop in moved:
            if prop in (24, 25):
                continue
            if name == "ring":
                pose[(name, prop)] = 0.0
                continue
            parent, (x, y), scale = BONES[name]
            px, py = BONES[parent][1] if parent else (0, 0)
            pose[(name, prop)] = {X: x - px, Y: y - py, ROT: 0.0, SX: scale, SY: scale, OPACITY: 0.0 if name in HIDDEN else 1.0}[prop]
        for name in TAILS:
            pose.update({key: keys[0][1] for key, keys in self.wag(name).items()})
        return rive.build(True)


if __name__ == "__main__":
    target = Path(sys.argv[1] if len(sys.argv) > 1 else ".")
    target.mkdir(parents=True, exist_ok=True)
    data = Cat().build()
    (target / "pidai_cat.riv").write_bytes(data)
    print(f"pidai_cat.riv {len(data)} bytes")
