#!/usr/bin/env python3
"""生成小岱的「大肥鱼」角色：把上游 Live2D 模型的贴图切成零件，重新摆成适合小尺寸的半身，再绑上骨骼和动作。

贴图来自 https://github.com/A8Chann/dsh-pet-live2d 的
dsh-live2d-pet/pets/ds-whale-girl/textures/texture_00.png，CC BY-NC-SA 4.0。
产物是它的改编，沿用同一许可，署名见 THIRD_PARTY_NOTICES.md；不属于本仓库的 GPL-3.0。

用法：python make_whale.py <texture_00.png> <输出目录>    依赖 numpy、Pillow、scipy
  pidai_whale.riv   App 里用的角色
  pidai_whale.webp  静态图：设置页缩略图，加载好之前和加载失败时也显示它
"""
import io
import math
import sys
from pathlib import Path

import numpy as np
from PIL import Image
from scipy import ndimage

import make_riv as rive
from make_riv import NAME, OPACITY, PARENT, ROT, SX, SY, X, Y, blob, f, obj, s, u, varuint

# 零件，从后到前：(名字, 在贴图里的 x y 宽 高, 中心 x, 中心 y, 横向倍数, 纵向倍数, 逆时针角度, 左右翻转)
LAYERS = [
    ("back", (12, 12, 580, 631), 618, 777, 2.07, 2.1, 0, 0),
    ("tail", (15, 663, 420, 423), 792.34, 1173.34, 1.83, 1.83, -14.11, 0),
    ("frillL", (382, 1503, 261, 111), 105.55, 777.96, 1.09, 1.09, -5.26, 0),
    ("earL", (754, 1454, 246, 146), 79.07, 686.41, 1.14, 1.14, 0.01, 0),
    ("frillR", (1580, 652, 196, 106), 1075.58, 793.29, 1.43, 1.43, -1.22, 0),
    ("earR", (1396, 835, 188, 142), 1077.01, 691.34, 1.7, 1.7, -2.59, 0),
    ("face", (1077, 9, 372, 385), 535, 672, 1.72, 1.72, 0, 0),
    ("outline", (604, 462, 378, 390), 535, 672, 1.72, 1.72, 0, 0),
    ("cheekL", (1866, 1892, 79, 63), 345, 912, 1.9, 1.9, 0, 0),
    ("cheekR", (1866, 1892, 79, 63), 652, 893, 1.9, 1.9, 0, 0),
    ("whiteL", (991, 726, 73, 83), 325, 805, 1.9, 1.9, 0, 1),
    ("whiteR", (991, 726, 73, 83), 690, 795, 1.9, 1.9, 0, 0),
    ("irisL", (709, 985, 61, 79), 350, 797, 1.75, 2.05, 0, 0),
    ("irisR", (709, 985, 61, 79), 660, 785, 1.95, 2.05, 0, 0),
    ("shineL", (1879, 457, 19, 19), 345, 747, 1.45, 1.8, 0, 0),
    ("shineR", (1879, 457, 19, 19), 657, 731, 1.45, 1.8, 0, 0),
    ("lashL", (1233, 1906, 88, 47), 316, 742, 2.25, 2.2, 0, 0),
    ("lashR", (1197, 1327, 102, 45), 690, 730, 2.2, 2.3, 0, 0),
    ("outL", (571, 685, 20, 31), 252, 785, 2.2, 2.5, 0, 0),
    ("outR", (571, 722, 18, 32), 768, 775, 2.2, 2.5, 0, 0),
    ("tipL1", (1541, 880, 25, 14), 246, 826, 1.9, 1.9, 0, 0),
    ("tipR1", (1541, 880, 25, 14), 756, 822, 1.9, 1.9, 0, 1),
    ("mouth", (978, 2003, 42, 6), 503, 945, 1.65, 1.9, 0, 0),
    ("bowLa", (1977, 1721, 45, 76), 20, 585, 1.75, 1.75, 0, 0),
    ("bowLb", (1978, 1633, 45, 76), 100, 585, 1.75, 1.75, 0, 0),
    ("bowLk", (575, 795, 17, 22), 60, 582, 1.7, 1.7, 0, 0),
    ("winkArc", (372, 1964, 64, 23), 335, 810, 2.3, 2.3, 0, 0),
    ("tongue", (1971, 536, 63, 25), 515, 945, 2.0, 2.0, 0, 0),
    ("tapL", (1908, 305, 82, 97), 325, 800, 2.0, 2.0, 0, 0),
    ("tapR", (1651, 1702, 93, 102), 680, 800, 2.0, 2.0, 0, 0),
    ("dizL", (1370, 393, 78, 95), 340, 800, 2.1, 2.1, 0, 0),
    ("dizR", (1148, 1908, 75, 79), 672, 795, 2.1, 2.1, 0, 0),
    ("starL", (309, 1925, 55, 54), 345, 800, 2.3, 2.3, 0, 0),
    ("starR", (309, 1925, 55, 54), 665, 790, 2.3, 2.3, 0, 0),
    ("lockL", (510, 1138, 220, 345), 243, 585, 1.95, 1.95, 0, 0),
    ("lockR", (13, 1393, 344, 228), 752, 585, 1.95, 1.95, 90, 0),
    ("bangs", (1005, 845, 375, 296), 508, 476, 1.7, 1.95, 0, 0),
    ("browL", (939, 1667, 46, 13), 303, 580, 1.95, 1.9, 0, 0),
    ("browR", (1676, 1412, 46, 14), 638, 558, 2.3, 1.6, 0, 0),
    ("band", (507, 865, 464, 253), 537, 300, 2.08, 2.08, 0, 0),
    ("ahoge", (831, 1732, 93, 102), 496.49, 91.78, 2.12, 2.12, 0, 0),
    ("bowRa", (1977, 1721, 45, 76), 955, 572, 2.05, 1.95, 0, 0),
    ("bowRb", (1978, 1633, 45, 76), 1048, 585, 1.95, 1.95, 0, 0),
    ("bowRk", (575, 795, 17, 22), 1002, 577, 1.5, 1.7, 0, 0),
    ("handL", (1706, 1905, 75, 76), 300, 1215, 2.9, 2.9, 0, 0),
    ("board", (1645, 333, 139, 139), 590, 1240, 4.6, 3.3, 0, 0),
    ("clip", (185, 2008, 44, 32), 590, 1035, 3.4, 3.4, 0, 0),
    ("handR", (1328, 1904, 71, 80), 890, 1215, 2.9, 2.9, 0, 1),
    ("parfait", (448, 653, 118, 194), 30, 1070, 2.9, 2.9, 0, 0),
    ("ex1", (1639, 9, 123, 144), 15, 185, 2.1, 2.1, 0, 0),
    ("ex2", (1743, 28, 51, 99), 195, 110, 1.6, 1.6, 0, 0),
    ("q1", (941, 1693, 117, 116), 45, 160, 2.2, 2.2, 0, 0),
    ("q2", (1050, 1716, 45, 66), 225, 75, 2.1, 2.1, 0, 0),
]

# 取景：画板 512，对应布局坐标里以 (CX, CY) 为中心的 1390 见方
CX, CY, SPAN = 535, 650, 1390
K = 512 / SPAN
# 存图的清晰度：72dp 的画布在 3.5 倍屏上是 252 像素，存到约 310 足够
Q = 0.6

HEAD = (520, 1010)
PIVOT = {
    "tail": (960, 1240), "back": (560, 300), "ahoge": (515, 190), "earL": (110, 650), "earR": (960, 640),
    "lockL": (330, 300), "lockR": (700, 300), "eyeL": (335, 860), "eyeR": (675, 860), "mouth": (503, 946),
    "handL": (300, 1215), "handR": (890, 1215), "spinL": (340, 800), "spinR": (672, 795),
}
# 零件挂在哪根骨头上；没写的挂 tilt（头）
OWNER = {
    "tail": "tail", "back": "back", "ahoge": "ahoge", "earL": "earL", "frillL": "earL", "earR": "earR", "frillR": "earR",
    "lockL": "lockL", "lockR": "lockR", "mouth": "mouth", "handL": "handL", "handR": "handR",
    "board": "squash", "clip": "squash", "parfait": "squash", "dizL": "spinL", "dizR": "spinR",
    "winkArc": "wink", "tongue": "wink", "tapL": "tap", "tapR": "tap", "starL": "star", "starR": "star",
    "ex1": "ex", "ex2": "ex", "q1": "q", "q2": "q",
}
for side in "LR":
    OWNER.update({f"iris{side}": f"iris{side}", f"shine{side}": f"iris{side}"})
    OWNER.update({part + side: "eye" + side for part in ("white", "lash", "out")})
    OWNER[f"tip{side}1"] = "eye" + side
# 平时不显示、某个动作里才换上的表情
SWAPS = ["wink", "tap", "star", "ex", "q"]
HIDDEN = {*SWAPS, "spinL", "spinR"}
# 会弯的零件：网格 (列, 行)
MESHES = {"tail": (5, 5), "ahoge": (4, 5), "lockL": (3, 7), "lockR": (3, 7)}


def cut(texture: np.ndarray, box) -> Image.Image:
    """贴图里零件挨得近，框里会带进邻居：只留框里最大的那一块。"""
    x, y, w, h = box
    region = texture[y:y + h, x:x + w].copy()
    labels, n = ndimage.label(region[..., 3] > 24, structure=np.ones((3, 3)))
    sizes = np.bincount(labels.ravel())
    sizes[0] = 0
    region[labels != sizes.argmax()] = 0
    return Image.fromarray(region)


def baked(texture, layer, scale=1.0) -> Image.Image:
    _, box, _, _, sx, sy, angle, flip = layer
    im = cut(texture, box)
    if flip:
        im = im.transpose(Image.Transpose.FLIP_LEFT_RIGHT)

    def resize(p):
        return p.resize((max(1, round(p.width * sx * scale)), max(1, round(p.height * sy * scale))), Image.Resampling.BICUBIC)

    if angle % 90:
        return resize(im).rotate(angle, expand=True, resample=Image.Resampling.BICUBIC)
    return resize(im.rotate(angle, expand=True) if angle else im)


def still(texture) -> Image.Image:
    canvas = Image.new("RGBA", (SPAN, SPAN))
    for layer in LAYERS:
        if OWNER.get(layer[0]) in HIDDEN:
            continue
        im = baked(texture, layer)
        sheet = Image.new("RGBA", canvas.size)
        sheet.paste(im, (round(layer[2] - CX + SPAN / 2 - im.width / 2), round(layer[3] - CY + SPAN / 2 - im.height / 2)))
        canvas.alpha_composite(sheet)
    return canvas.resize((384, 384), Image.Resampling.LANCZOS)


class Whale:
    def __init__(self, texture):
        self.images = []  # (名字, 尺寸, PNG)
        self.vertices = {}  # 零件 → (根部, 最远距离, [(顶点, x, y)])
        self.texture = texture

    def scene(self):
        rig, at = rive.Rig(), {}

        def bone(name, parent, x, y, scale=1.0):
            at[name] = (x, y)
            px, py = at.get(parent, (CX, CY))
            rig.add(name, obj(2, (NAME, s(name)), (PARENT, u(rig.pid(parent))), (X, f((x - px) * K)), (Y, f((y - py) * K)),
                              (SX, f(scale)), (SY, f(scale)), (OPACITY, f(0.0 if name in HIDDEN else 1.0))))

        rig.node("ringScale", None, 256 + (520 - CX) * K, 256 + (600 - CY) * K)
        rig.node("spin", None, 256, 256)
        rig.node("squash", "spin")
        at["squash"] = (CX, CY)
        bone("bob", "squash", CX, CY)
        bone("tilt", "bob", *HEAD)
        for name in ("tail", "handL", "handR"):
            bone(name, "squash", *PIVOT[name])
        for name in ("back", "ahoge", "earL", "earR", "lockL", "lockR", "mouth", "spinL", "spinR"):
            bone(name, "tilt", *PIVOT[name])
        for name in (*SWAPS, "alertDot", "think0", "think1", "think2"):
            bone(name, "tilt", *HEAD)
        for side in "LR":
            pivot = PIVOT["eye" + side]
            bone("lid" + side, "tilt", *pivot)
            bone("eye" + side, "lid" + side, *pivot)
            # 视线属性是按 ±30 像素映射的，眼珠只该动几像素：缩小一层再放回来
            bone("gazeIn" + side, "eye" + side, *pivot, scale=0.16)
            bone("gaze" + side, "gazeIn" + side, *pivot)
            bone("iris" + side, "gaze" + side, *pivot, scale=1 / 0.16)
            rig.bind("gaze" + side, X, "gazeX", 0)
            rig.bind("gaze" + side, Y, "gazeY", 1)
        # 文件里靠前的画在上面
        for layer in reversed(LAYERS):
            name = layer[0]
            owner = OWNER.get(name, "tilt")
            px, py = at[owner]
            im = baked(self.texture, layer, Q)
            data = io.BytesIO()
            im.save(data, "PNG", optimize=True)
            asset = len(self.images)
            self.images.append((name, im.size, data.getvalue()))
            image = rig.add(None, obj(100, (NAME, s(name)), (PARENT, u(rig.pid(owner))), (X, f((layer[2] - px) * K)), (Y, f((layer[3] - py) * K)),
                                      (SX, f(K / Q)), (SY, f(K / Q)), (206, u(asset))))
            if name in MESHES:
                self.mesh(rig, name, image, im.size, layer[2:4])
        rig.shape("ring", "ringScale", "ellipse", 0, 0, 344, 344, rive.BLUE, stroke=9)
        ring = rig.ids["ring"] - 1
        rig.objects[ring] = rig.objects[ring][:-1] + varuint(OPACITY) + f(0.0) + b"\0"
        rig.bind("ringScale", SX, "voice", 2)
        rig.bind("ringScale", SY, "voice", 2)
        return rig

    def mesh(self, rig, name, image, size, center):
        cols, rows = MESHES[name]
        triangles = []
        for j in range(rows - 1):
            for i in range(cols - 1):
                a = j * cols + i
                triangles += [a, a + 1, a + cols, a + 1, a + cols + 1, a + cols]
        mesh = rig.add(None, obj(109, (PARENT, u(image)), (223, blob(b"".join(map(varuint, triangles))))))
        root = ((PIVOT[name][0] - center[0]) * Q, (PIVOT[name][1] - center[1]) * Q)
        points = []
        for j in range(rows):
            for i in range(cols):
                x, y = (i / (cols - 1) - 0.5) * size[0], (j / (rows - 1) - 0.5) * size[1]
                key = f"v_{name}_{len(points)}"
                rig.add(key, obj(108, (PARENT, u(mesh)), (24, f(x)), (25, f(y)), (215, f(i / (cols - 1))), (216, f(j / (rows - 1)))))
                points.append((key, x, y))
        far = max(math.hypot(x - root[0], y - root[1]) for _, x, y in points)
        self.vertices[name] = (root, far, points)

    def bend(self, name, frames, cycles, swing, lag=1.5):
        """每个顶点绕根部转：离根越远转得越多，并且慢半拍，看起来是一道波往外传。[swing] 为 0 就是原样。"""
        root, far, points = self.vertices[name]
        steps = min(frames, 12 * cycles) if swing else 0
        out = {}
        for key, x, y in points:
            dx, dy = x - root[0], y - root[1]
            reach = min(1.0, math.hypot(dx, dy) / far)
            xs, ys = [], []
            for i in range(steps + 1):
                a = swing * math.sin(2 * math.pi * cycles * i / max(steps, 1) - lag * reach) * reach ** 1.4 if steps else 0.0
                frame = round(frames * i / max(steps, 1))
                xs.append((frame, root[0] + dx * math.cos(a) - dy * math.sin(a)))
                ys.append((frame, root[1] + dx * math.sin(a) + dy * math.cos(a)))
            out[(key, 24)], out[(key, 25)] = xs, ys
        return out

    def beats(self, _breathe):
        hand = {side: tuple((PIVOT["hand" + side][i] - (CX, CY)[i]) * K for i in (0, 1)) for side in "LR"}
        hide_eyes = {("eyeL", OPACITY): [(0, 0)], ("eyeR", OPACITY): [(0, 0)]}
        out = {}

        def swing(frames, amount, cycles=1, base=0.0):
            quarter = frames / (4 * cycles)
            return [(round(quarter * i), base + amount * (0, 1, 0, -1)[i % 4]) for i in range(4 * cycles)] + [(frames, base)]

        def beat(name, frames, loop, tracks, tail=0.07, ear=0.05, cycles=1):
            moving = {
                **self.bend("tail", frames, cycles, tail * 4.2), **self.bend("ahoge", frames, cycles, 0.42 if tail else 0),
                **self.bend("lockL", frames, cycles, 0.12 if tail else 0, 2), **self.bend("lockR", frames, cycles, 0.12 if tail else 0, 2),
            }
            if tail:
                moving.update({("earL", ROT): swing(frames, ear, cycles), ("earR", ROT): swing(frames, -ear, cycles),
                               ("back", ROT): swing(frames, -0.015), ("bob", Y): [(0, 0), (frames // 2, 2.5), (frames, 0)]})
            out[name] = (frames, loop, {**moving, **tracks})

        def writing(frames, cycles):
            return {("handL", X): swing(frames, 2.6, cycles, hand["L"][0]), ("handL", Y): swing(frames, 1.6, max(1, cycles // 2), hand["L"][1])}

        # 待命和探头会一直挂着：只有一个静止姿势，状态机才能停帧。活气由应用隔一阵插播的微动给
        beat("REST", 1, 0, {}, tail=0)
        beat("PEEK", 1, 0, {("tilt", ROT): [(0, 0.06)], ("eyeL", SY): [(0, 1.06)], ("eyeR", SY): [(0, 1.06)],
                            ("handL", Y): [(0, hand["L"][1] - 26)], ("handR", Y): [(0, hand["R"][1] - 26)]}, tail=0)
        beat("IDLE", 96, 0, {("eyeL", OPACITY): [(0, 0)], ("wink", OPACITY): [(0, 1)], ("mouth", OPACITY): [(0, 0)],
                             ("tilt", ROT): [(0, 0), (18, 0.09), (76, 0.09), (96, 0)]}, tail=0.12)
        beat("ALERT", 60, 1, {("ex", OPACITY): [(0, 1)], ("ex", SX): [(0, 1), (30, 1.07), (60, 1)], ("ex", SY): [(0, 1), (30, 1.07), (60, 1)],
                              ("bob", Y): [(0, 0), (15, -5), (30, 0), (45, -5), (60, 0)]}, tail=0.13, ear=0.13)
        beat("TAP", 48, 0, {**hide_eyes, ("tap", OPACITY): [(0, 1)],
                            ("bob", Y): [(0, 0), (8, -7), (16, 0), (24, -4), (32, 0), (48, 0)]}, tail=0.16, ear=0.18, cycles=2)
        beat("COMET", 150, 0, {**hide_eyes, ("spinL", OPACITY): [(0, 1)], ("spinR", OPACITY): [(0, 1)],
                               ("spinL", ROT): [(0, 0), (150, -15.7)], ("spinR", ROT): [(0, 0), (150, -15.7)],
                               ("tilt", ROT): swing(150, 0.12, 2)}, tail=0.1)
        beat("THINKING", 120, 1, {("q", OPACITY): [(0, 1)], ("q", SY): [(0, 1), (60, 1.05), (120, 1)],
                                  ("tilt", ROT): [(0, -0.05), (60, -0.09), (120, -0.05)]})
        beat("LISTEN", 90, 1, {**hide_eyes, ("star", OPACITY): [(0, 1)], ("ring", OPACITY): [(0, 1)], ("tilt", ROT): [(0, 0.08)]}, ear=0.14)
        beat("TRANSCRIBE", 60, 1, {**writing(60, 4), ("eyeL", SY): [(0, 0.72)], ("eyeR", SY): [(0, 0.72)],
                                   ("tilt", ROT): [(0, -0.04), (30, -0.015), (60, -0.04)]})
        # 她没有脚：一步一拱，身子左右倒，尾巴反着甩。一步 0.3 秒，两步一个循环
        beat("WALK", 36, 1, {("bob", Y): [(0, 0), (9, -11), (18, 0), (27, -11), (36, 0)],
                             ("tilt", ROT): [(0, 0), (9, 0.07), (18, 0), (27, -0.07), (36, 0)],
                             ("handL", Y): [(0, hand["L"][1]), (9, hand["L"][1] - 14), (18, hand["L"][1]), (36, hand["L"][1])],
                             ("handR", Y): [(0, hand["R"][1]), (18, hand["R"][1]), (27, hand["R"][1] - 14), (36, hand["R"][1])]},
             tail=0.13, ear=0.12)
        # 被拎起来：眼睛挤成一团，两手轮流扑腾，尾巴猛甩
        beat("STRUGGLE", 30, 1, {**hide_eyes, ("tap", OPACITY): [(0, 1)], ("tilt", ROT): swing(30, 0.09),
                                 ("handL", Y): [(0, hand["L"][1]), (8, hand["L"][1] - 46), (15, hand["L"][1]), (30, hand["L"][1])],
                                 ("handR", Y): [(0, hand["R"][1]), (15, hand["R"][1]), (23, hand["R"][1] - 46), (30, hand["R"][1])]},
             tail=0.2, ear=0.22)
        return out

    @staticmethod
    def animation(rig, name, duration, loop, tracks, ease):
        """同 make_riv.animation，只是网格顶点用直线插值：关键帧已经很密，再缓动反而一顿一顿。"""
        out = obj(31, (55, s(name)), (56, u(rive.FPS)), (57, u(duration)), (59, u(loop)))
        by_node = {}
        for (node, prop), keys in tracks.items():
            by_node.setdefault(node, []).append((prop, keys))
        for node, props in by_node.items():
            out += obj(25, (51, u(rig.ids[node])))
            for prop, keys in props:
                out += obj(26, (53, u(prop)))
                for frame, value in keys:
                    kind = [(68, u(1))] if prop in (24, 25) else [(68, u(2)), (69, u(ease))]
                    out += obj(30, (67, u(frame)), *kind, (70, f(value)))
        return out

    def build(self) -> bytes:
        rive.build_scene, rive.beat_tracks, rive.animation = self.scene, self.beats, self.animation
        pose = rive.POSE
        for side in "LR":
            for axis, prop in enumerate((X, Y)):
                pose[("hand" + side, prop)] = (PIVOT["hand" + side][axis] - (CX, CY)[axis]) * K
            pose[("eye" + side, OPACITY)] = 1.0
        for name in ("tail", "back", "ahoge", "earL", "earR", "lockL", "lockR", "spinL", "spinR"):
            pose[(name, ROT)] = 0.0
        for name in HIDDEN:
            pose[(name, OPACITY)] = 0.0
        pose[("mouth", OPACITY)] = 1.0
        for name in ("ex", "q"):
            pose[(name, SX)] = pose[(name, SY)] = 1.0
        data = rive.build(True)
        # 图片放在文件头和 backboard 之后
        head = 8 + len(obj(23))
        assets = b"".join(
            obj(105, (203, s(name)), (204, u(i)), (207, f(size[1])), (208, f(size[0]))) + obj(106, (212, blob(png)))
            for i, (name, size, png) in enumerate(self.images))
        return data[:head] + assets + data[head:]


if __name__ == "__main__":
    atlas = np.array(Image.open(sys.argv[1]).convert("RGBA"))
    target = Path(sys.argv[2])
    data = Whale(atlas).build()
    (target / "pidai_whale.riv").write_bytes(data)
    still(atlas).save(target / "pidai_whale.webp", quality=88, method=6)
    print(f"pidai_whale.riv {len(data)} bytes")
