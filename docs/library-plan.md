# 图书馆座位图重绘：标注规则

座位图有标注的区域按 App 风格重绘，没有标注、或标注和学校当前底图对不上的区域照旧显示学校原图。
标注数据一个区域一份 JSON，放在 `tools/library-plan/<区域码>.json`。

## 现状

| 校区 | 区域 | 状态 |
|---|---|---|
| 兴庆 | north2east north2elian north2west south2 west3B east3A south3middle north4west north4middle north4east north4southwest north4southeast | 桌子、房间由脚本从底图提取；出入口、厕所、书架等按底图补了；**插座、窗、底图外的设施都还缺** |
| 兴庆 | eastnorthda（大屏辅学空间） | 未做：环形桌，底图不是木纹，要手标 |
| 创新港 | inno2west | 桌子、书架、柱子手标了；**出入口、插座、窗都缺** |
| 创新港 | 其余 12 个 | 未做：CAD 底图，桌子要手标 |
| 雁塔 | 7 个 | 未做 |

## 去现场要看什么（每个区域 5 件事）

不用逐个座位标，记规律就行。拍一张照片或者在打印的底图上画都可以，交给维护者转成坐标。

1. **插座**：全都有 / 只有某几排 / 只有靠墙台面 / 没有。有例外的写清楚是哪几张桌子（写座位号最方便，例如「Y001–Y027 那条长台有」）。
2. **窗**：在底图的哪一侧（上 / 下 / 左 / 右，以学校底图的方向为准），从哪到哪。
3. **出入口**：几个、各在哪，哪个是主入口（大多数人进来的那个）。
4. **最近的卫生间、开水间**：在区域里就标位置；在区域外就写往哪个方向走。
5. （可选）明显的噪声源：空调出风口、打印机、门口人流大的地方。

## 坐标

一律用**学校底图的原始像素**，左上角是 (0, 0)，和座位接口 `qseatuist` 给的座位矩形同一套坐标。底图地址：
`http://rg.lib.xjtu.edu.cn:8086/static/images/ui10/<区域码>.jpg`（校外走 WebVPN）。
`w` / `h` 要等于底图尺寸，学校换了底图 App 会自动退回原图。

## 字段

```jsonc
{
  "area": "west3B", "w": 1366, "h": 768,
  "socket": "all",                 // 全区插座规律：all 每张桌都有 / none 没有；不填 = 不知道（不画插座）
  "rooms":   [[x,y, x,y, ...]],    // 房间外轮廓，多边形，可以有多个
  "walls":   [[x,y, x,y, ...]],    // 室内隔墙，折线
  "windows": [[x1,y1, x2,y2]],     // 窗，一条线段，贴在房间边上
  "voids":   [[x,y, ...]],         // 中庭、天井等不可走区域
  "tables": [
    {"r": [cx, cy, w, h, 角度]},    // 矩形桌：中心、宽高、顺时针旋转角（度）
    {"p": [x,y, x,y, ...]},        // 异形桌（L 形台、V 形沙发座、十字桌）
    {"a": [cx, cy, 内径, 外径, 起始角, 扫过角]},  // 环形桌
    {"r": [...], "socket": "all"}  // 单张桌覆盖全区插座规律
  ],
  "objects": [                     // 只用来画背景：shelf 书架 / pillar 柱子 / sofa 沙发 / stairs 楼梯 / toilet / water / room
    {"k": "shelf", "r": [cx, cy, w, h, 0], "label": "书架"}
  ],
  "pois": [                        // 设施点，推荐座位会算离它们多远
    {"k": "entrance", "x": 1200, "y": 342, "dir": "right", "main": true},
    {"k": "toilet", "x": 165, "y": 355, "dir": "left", "off": true, "label": "卫生间 · 开水间"}
  ]
}
```

- `pois.k`：entrance 入口 / door 侧门 / toilet / water / stairs / elevator。
- `dir`：门朝哪边开；`off: true` 的设施不在本图里，`x,y` 是箭头的位置，`dir` 是它在哪个方向。
- `main: true` 的入口在竖屏自动转 90° 时会被转到屏幕下方。
- 座位**不用标**：哪个座位属于哪张桌、椅背朝哪边，App 按距离自动算。

## 工具

```bash
# 兴庆这种木纹底图：从底图提取房间和桌子（只覆盖 rooms / tables，人工标的其他字段保留）
python tools/gen-library-plan.py extract <区域码> <底图.jpg> <lib_seats.json>
# 改完 JSON 后打包进 App
python tools/gen-library-plan.py build
```

`lib_seats.json` 是全部区域的座位坐标快照。登录座位系统后在浏览器控制台按区域码逐个请求
`/qspace?lang=zh&floor=<楼层码>`、再请求 `/qseatuist?sp=<区域码>`（带 `X-Requested-With: XMLHttpRequest`）即可导出；
区域码和楼层码见 `shared/model/.../LibrarySeatQr.kt`。

## App 里怎么画

- 分层：房间 → 窗、墙、书架等背景 → 桌子 → 座位；座号、设施图标、推荐气泡在屏幕空间画，大小不随缩放变、始终正向。
- 缩放分层按座位在屏幕上的实际大小切换：全景（座位不到 8dp）只画点、桌子按上座率从绿到红；
  细看（18dp 以上）出座号、椅背朝向、插座、收藏星标。全景下点一下先放大到那张桌子。
- 竖屏看横长图（或横屏看竖长图）自动转 90°，主入口转到下方；地图角上可以关掉旋转、切回学校原图。
