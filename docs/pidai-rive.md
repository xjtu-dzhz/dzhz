# 小岱的骨骼角色（Rive）

大肥鱼、橘猫、早八人由 Rive 素材驱动。播放器在组件库的 [`:rive`](https://github.com/xjtu-dzhz/compose-dzhz-ui/tree/main/rive) 模块，各端运行时、版本和宿主接线看那里的 README。盒子只管素材、属性和登记，在 `:feature:agent-rive`。

## 怎么接起来

`BloubBotIcon` 是所有小岱图标的入口，按角色 id 在 `PidaiRigHost.renderers` 里找画法。加载好之前、加载失败和缩略图都显示角色的静态图；这一端没有登记的，画经典小岱。

| 端 | 在哪登记 |
|---|---|
| 安卓 | `app/.../agent/PidaiSetup.kt` |
| 桌面 | `feature/agent-rive/src/jvmMain/.../DesktopRive.kt` |
| 网页 | `feature/agent-rive/src/wasmJsMain/.../WebRive.kt` |
| 鸿蒙 | `harmony/client/src/ohosMain/.../RiveSurface.ohos.kt` |
| iOS | 没有登记，画经典小岱 |

各端都用 `RivePidaiRigRenderer`，只需给它素材来源和静态图。写属性、停帧、页面不可见时暂停由它和组件库处理。

- 素材只有 `feature/agent-rive/res/` 一份：安卓当资源目录编进去，桌面走类路径，网页拷到站点的 `pidai/`，用到才下载，鸿蒙由 `harmony/tools/package.sh` 拷到 `rawfile/rive/`。
- 安卓只带 arm64 的 Rive `.so`，32 位系统显示静态图。
- 升级组件库后跑 `./gradlew :feature:agent-rive:jvmTest`，会用真素材加载一遍。

## 素材要提供的属性

ViewModel 名为 `Pidai`，并有默认实例。缺一个或类型不对就按加载失败处理。定义在 `PidaiRigContract`，改动时同步改 `make_riv.py` 和素材。

| 属性 | 类型 | 含义 |
|---|---|---|
| `beat` | Number | 动作编号：REST 0、IDLE 1、ALERT 2、TAP 3、COMET 4、THINKING 5、LISTEN 6、TRANSCRIBE 7、WALK 8、STRUGGLE 9、PEEK 10、DANGLE 11 |
| `gazeX`、`gazeY` | Number，-1..1 | 视线，右、下为正 |
| `voice` | Number，0..1 | 音量，只在聆听时写 |
| `side` | Number，右 1、左 -1 | 可选。往哪边走、扒在哪一边。左右姿势不同的角色才用，不要拿 `gazeX` 判断朝向 |
| `poke`、`kick` | Trigger | 被戳；彩蛋播放中又被戳 |
| `blink` | Trigger | 待命和探头时由应用定时触发 |

待命和探头必须是静止姿势，眨眼不要做成循环动画，否则状态机停不下来，一直耗电。

## 加一只角色

1. 写生成脚本。照 `tools/pidai-rive/make_cat.py` 改最快：`BONES` 是骨架，`parts()` 是图形，`beats()` 是动作。
2. `.riv` 放进 `feature/agent-rive/res/raw/`，静态图 `.webp` 放进 `res/drawable-nodpi/`。静态图用预览页截：在仓库根目录运行 `python -m http.server`，打开 `tools/pidai-rive/preview.html?still=1&file=/feature/agent-rive/res/raw/<文件名>.riv`，路径以 `/` 开头。
3. 在 `Cast.kt` 加一个 `RigCast`，再到上表各端各登记一行。
4. 用 `tools/pidai-rive/preview.html` 逐帧检查十二个动作和过渡；加 `edges=1` 查有没有画出画布。
5. 素材来自别人的，在 `THIRD_PARTY_NOTICES.md` 写明来源和许可。

素材由脚本直接生成，不经过 Rive 编辑器（免费账号导出的文件带开屏动画）：

```bash
python tools/pidai-rive/make_sleepy.py feature/agent-rive/res/raw
python tools/pidai-rive/make_whale.py texture_00.png 输出目录
```

改的时候注意：

- 步速和贴边位置与应用对应。改了 `PidaiMotion` 的步速，或 `PidaiStage` 的 `HANG_OUT`、`HANG_LEAN`，要同步改 `make_cat.py` 的 `SPEED`、`wall()`，橘猫和早八人一起重新生成。
- 绑定视线、音量的骨头，支点必须和父骨头重合：绑定写的是绝对值，会盖掉原来的位置。
- 大肥鱼的贴图来自 [dsh-pet-live2d](https://github.com/A8Chann/dsh-pet-live2d)，CC BY-NC-SA 4.0，改编素材沿用同一许可，商业分发要移除。
