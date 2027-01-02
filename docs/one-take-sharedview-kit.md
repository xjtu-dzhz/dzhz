# 一镜到底（金标联盟 SharedViewKit）

安卓上的实验功能，默认关闭，只在部分国产系统上可用。其余情况以及所有其他平台，都用我们自己的放大转场。**新页面不用为它适配**，有问题时优先保证放大转场。

在「设置 → 外观」打开后，从首页卡片、图标等处点开页面，由系统播放转场。以下情况自动改走放大转场：系统不支持、目标页在底栏上、截图失败；页面必须登录但没有保存账号；页面需要联网但没有网络，可离线查看的页面除外。

代码都在 `app/src/main/java/com/xjtu/toolbox/sharedview/`：能不能走由 `SeamlessOpener.canHost` 判断，页面由独立的 `SeamlessPageActivity` 承载。公共层只有一个接口 `LocalSeamlessOpener`，其他平台不提供。

## 改动时注意

- `SeamlessPageActivity` 与主界面共用 `ProcessLoginState`，不要再用 `viewModel()` 建第二份登录状态，否则会话和 Cookie 会互相覆盖。
- 首帧必须不透明、铺满全屏，不能自定义窗口动画，并关闭系统的预测式返回。
- 底板颜色要取自被点的卡片（`KitMaskColor`），不传时系统会自己挑色，返回时卡片四周会露出杂色。

## 依赖

`gsai.sdk:sharedview-kit` 是闭源库，来自联盟的内测仓库，只有 HTTP 地址，版本固定在 `1.0.0.5`。它与 GPL-3.0 能否一起发行尚未确认。

不再需要时，按下列步骤移除，页面会走放大转场：

1. 删除上述目录、对应的测试、设置开关、这项依赖，以及 `AndroidManifest.xml` 中的 `SeamlessPageActivity`。
2. 去掉 `AppRoot` 中 `LocalSeamlessOpener` 的注入、`AppForeground` 中的 `KitOneTake.prewarm()`，`AppHomeHost` 中的两处调用改为直接打开页面。
3. `AndroidRouterHost` 和 `AppNavHost` 使用的 `isOnline` 也在该目录中，须先移到别处。
