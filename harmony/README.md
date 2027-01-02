# 鸿蒙端

鸿蒙手机端直接编译公共层的 Kotlin / Compose Multiplatform 源码，由 ArkTS Stage 宿主加载 Kotlin/Native 动态库，宿主提供 ArkWeb、安全存储、文件、日历和窗口等系统能力。应用直接访问学校和公开数据源，不需要电脑、安卓容器或自建服务。

支持 HarmonyOS 5.0.5（API 17）及以上的 ARM64 手机，包名为 `com.xjtu.toolbox.hm`。代码插件（`Plugin`、`PluginTools`）暂不支持，只显示提示。功能与设备验收尚未完成，现状见[边界与待验证](#边界与待验证)、[功能矩阵](FEATURES.md)和[插件兼容性](PLUGIN_COMPATIBILITY.md)。

## 从 GitHub Actions 取包

[HarmonyOS Packaging](../.github/workflows/harmonyos.yml) 构建未签名的 ARM64 手机产物，保留 14 天：

- 修改鸿蒙端或公共代码的 PR 会自动运行，此时（以及未开启 `publish_hapstore` 且 `build_mode=debug` 的手动运行）仅构建未签名的 ARM64 **Debug** HAP，跳过 AppGallery App Pack 打包与上传。
- 推送 `feat/harmony` 与 `feat/harmony/**` 分支、发版调用（`workflow_call`）或 `build_mode=release` 的运行才会同时产出 Release HAP 和 AppGallery App Pack。
- 也可手动运行。GitHub 只允许手动运行默认分支 `main` 上已有的工作流。

### 依赖缓存

Kotlin 插件、编译器和 LLVM 只发布在 CPF Maven，GitHub 的运行机经常连不上它。依赖因此存在 `dev` 的缓存里，提给 `dev` 的 PR 直接读取，不再下载：

- 决定依赖版本的文件在 `dev` 上变化时，由 [HarmonyOS Dependency Cache](../.github/workflows/harmonyos-cache.yml) 完整编译一次并存好。
- PR 只读这些缓存，不保存体积大的几份，否则很快占满仓库 10 GB 的额度，把别的缓存挤掉。修改了依赖版本的 PR 仍需下载变化的部分。
- 鸿蒙打包因 `maven.eazytec-cloud.com` 超时或找不到 `2.4.21-0.1.0` 的插件而失败，说明缓存已失效或还没存好。在 `dev` 上手动运行一次 HarmonyOS Packaging，`build_mode` 选 `debug`，成功后重跑 PR。

在成功的运行页面下载名称含 `arm64-v8a-unsigned` 的产物。解压后的 `source.txt` 记录提交、运行链接、架构、签名状态，以及 `build_type` 与 `hvigor_mode`（`debug` / `release`），用于区分包类型。

手动或推送触发的运行，还可以用脚本下载并校验。脚本核对提交、运行编号、SHA-256 和原生库标识，通过后写入 `harmony/build/actions/<运行编号>/`，已存在时拒绝覆盖。需要已登录的 GitHub CLI、Python 3、Bash 和 GNU coreutils，不需要鸿蒙 SDK：

```bash
gh workflow run harmonyos.yml --repo xjtu-dzhz/dzhz --ref dev
harmony/tools/download.sh <运行编号> xjtu-dzhz/dzhz
```

未签名包需使用与 `com.xjtu.toolbox.hm` 和设备匹配的签名后才能安装，**严禁**作为正式版分发。签名材料不入库，PR 不使用发布凭据。正式版的签名与上架见 [RELEASE.md](RELEASE.md)。

## 在 Linux x86_64 构建

需要 JDK 21、Node.js 24、Bash、Git、curl、Python 3、tar、unzip、GNU coreutils 和 GNU sed，并能访问 Maven Central、CPF Maven、GitHub 和 OHPM。首次构建需下载数 GB 依赖。不需要 Android SDK。

```bash
git clone --recurse-submodules https://github.com/xjtu-dzhz/dzhz.git
cd dzhz
harmony/tools/build.sh test                       # 只运行测试
harmony/tools/build.sh --skip-tests arm64-v8a     # 只构建手机包
```

不带参数时先测试、再构建手机包。构建期间不要修改输入文件。

- **SDK**：使用 DevEco 命令行工具 `commandline-tools-linux-x64-26.0.1.450.zip`，从[华为官网](https://developer.huawei.com/consumer/cn/download/)下载后放在 `~/Downloads`，或用 `HARMONY_TOOLS_ZIP` 指定路径。找不到时，[sdk.sh](tools/sdk.sh) 下载固定版本的社区镜像，并与官方 ZIP 的摘要核对。请遵守工具及镜像的许可。
- **Kotlin/Native**：自动下载 CPF 工具链，也可用 `CPF_KOTLIN_NATIVE_HOME` 指定已安装的版本。
- **组件库**：使用当前提交记录的子模块版本，未初始化时检出到 `harmony/.deps/dzhz-ui`。
- 依赖版本、许可证和校验信息见 [DEPENDENCIES.md](DEPENDENCIES.md)。

| 产物 | 路径 |
| --- | --- |
| ARM64 未签名包 | `harmony/build/artifacts/arm64-v8a/dzhz-arm64-v8a-unsigned.hap` |
| 包校验 | 同目录的 `SHA256SUMS.sha256` 和 `verified.txt` |
| 测试结果 | `harmony/tests/build/test-results/` |
| JVM 测试报告 | `harmony/tests/build/reports/tests/jvmTest/index.html` |
| 构建摘要 | `harmony/build/logs/` |

重新校验已有的包：

```bash
abi=arm64-v8a
(cd "harmony/build/artifacts/$abi" && sha256sum -c SHA256SUMS.sha256)
python3 harmony/tools/verify.py "harmony/build/artifacts/$abi/dzhz-$abi-unsigned.hap" "$abi"
```

[verify.py](tools/verify.py) 检查入口、Ark 字节码、资源、原生库架构（ARM64 须含 `libohos_rive.so`），并比对包内 `libkn.so` 与当次链接文件的代码段、常量段和构建标记。Hvigor 会剥离调试信息，因此不能比较整个动态库的哈希。

### 模拟器包

`harmony/tools/package-simulator.sh x86_64` 构建 x86_64 模拟器包，输出到 `harmony/build/artifacts/x86_64/`，仅供本地验证，不运行完整测试，不用于发布。

`@ohos/rive@1.0.4` 只提供 ARM64 库，模拟器默认显示小岱的静态图，不能据此判断动画是否可用。需要验证动画时，用[社区源码](https://gitcode.com/openharmony-tpc/openharmony_tpc_samples/tree/master/ohos_rive)及其 rive-runtime 子模块编译 x86_64 的 `libohos_rive.so`，再用 `DZHZ_SIMULATOR_RIVE_SO` 指定绝对路径。源码的 `library/src/main/cpp/CMakeLists.txt` 将 `x86_64` 映射为 `x64`，静态库和动态库都须以 OHOS 为目标。

### Release HAP 无损压缩

[repack_hap.py](tools/repack_hap.py) 在签名前重新压缩 ARM64 原生库，比较 libdeflate 12 级与 zlib 9 级，采用较小的结果，不增加手机端依赖。构建机使用 libdeflate 时需要 `libdeflate.so.0`（Ubuntu 包名 `libdeflate0`）。

| 环境变量 | 作用 |
|---|---|
| `DZHZ_HAP_COMPRESSOR` | `auto`（默认）：缺少 libdeflate 时使用 zlib；`zlib`：只用 zlib；`libdeflate`：缺少时报错 |
| `DZHZ_COMPRESS_RAWFILES` | 默认 `false`。设为 `true` 时压缩文本、KaTeX 字体和两份 Rive 数据，仅用于设备验证，须检查冷启动、动画、公式、离线内容、学期札记和许可页 |

## 图标与授权

“交小西”图标受[素材声明](../THIRD_PARTY_NOTICES.md)约束。本仓库的构建使用项目的[图标](../web/src/wasmJsMain/resources/icons/icon-512.png)和头像；其他构建默认使用山形图标。另获授权的 fork 将 Actions 仓库变量 `DZHZ_ARTWORK_AUTHORIZED` 设为 `true`，本地构建设置同名环境变量。构建会核对包内的图标、头像和资源引用，实际选项记录在 `source.txt` 的 `project_artwork`。

## ARM64 手机验收

[smoke.py](tools/smoke.py) 检查未登录状态下的界面，只连接本机回环地址的 HDC 端口。**只在不含个人数据的专用测试环境运行。** `--install` 用于允许安装未签名包的环境，并要求检出与该次构建相同的提交；其他设备先自行签名安装，再省略该参数。

```bash
hdc tconn 127.0.0.1:15555
python3 harmony/tools/smoke.py --install <运行编号> --first-launch
python3 harmony/tools/smoke.py --onboarding       # 本人同意协议后，在首次打开的账号页运行
python3 harmony/tools/smoke.py --schedule-only
python3 harmony/tools/smoke.py --extended
```

| 参数 | 检查内容 |
| --- | --- |
| `--first-launch` | 显示协议页，截图后退出 |
| `--onboarding`、`--login-page` | 首次打开的账号页没有已保存账号，添加账号表单可以打开和取消 |
| `--schedule-only` | 未登录时日程提示登录，可前往账号管理并返回 |
| `--extended` | 搜索与返回、收纳、学辅搜索和排序、日程与日历、首页滚动、小岱草稿、前后台恢复、冷启动与热启动深链、各服务的登录入口、空闲教室和通知 |
| `--webvpn`、`--faculty-sheet` | 分别检查 WebVPN 网址转换、教师选择面板，须单独运行 |

截图保存在 `harmony/build/smoke/`，可用 `--output` 指定其他目录。

脚本不能代替人工验收，还须检查：

- 切换标签后状态保留、从底栏移除日程或学辅后再打开、键盘避让、列表末项可见、玻璃效果、横屏和系统返回。
- 札记音乐：默认开启，两首曲目切换、循环和音量渐入正常；关闭后重新打开从暂停处继续；加载时离开页面、切换账号或退到后台后不会开始播放；播放时退到后台会暂停，回到前台且开关仍开启时才恢复；被系统音频打断后不抢回播放。断网时自动加载失败不提示，手动重试失败才提示，报告正文和打码仍可离线使用。
- 真实账号由本人在应用内登录并完成二次验证，再核对课表、考试、成绩、思源消息、会话过期和退出登录。

验收结果须注明对应的构建：核对 `source.txt`、`verified.txt`、SHA-256 和架构，安装后冷启动再截图。旧包的截图，或脚本找到了文字，都不能证明当前版本正常。

**脚本严禁代替用户接受协议或授权、提交草稿、录入学校账号。** 截图不上传 Actions。日志中**严禁**包含 Cookie、网页内容、签名链接、报告内容或个人账号截图。

## 代码位置

| 位置 | 内容 |
|---|---|
| [HarmonyMobilePlatform.kt](client/src/ohosMain/kotlin/HarmonyMobilePlatform.kt)、[Host.kt](client/src/ohosMain/kotlin/Host.kt) | 系统能力的接入，以及与 ArkTS 宿主的通信 |
| [`host/entry/src/main/ets/`](host/entry/src/main/ets) | ArkTS 宿主：窗口、网页、文件、日历、通知 |
| [KtorMobileApp.kt](../data/src/ktorMain/kotlin/com/xjtu/toolbox/mobile/KtorMobileApp.kt) | 账号、会话与公告 |
| [KtorMobileShell.kt](../data/src/ktorMain/kotlin/com/xjtu/toolbox/mobile/KtorMobileShell.kt)、[KtorMobilePages.kt](../data/src/ktorMain/kotlin/com/xjtu/toolbox/mobile/KtorMobilePages.kt) | 手机外壳的接入、页面登记，见 [`docs/mobile-shell.md`](../docs/mobile-shell.md) |
| [KtorPublicFeeds.kt](../data/src/ktorMain/kotlin/com/xjtu/toolbox/mobile/KtorPublicFeeds.kt) | 公开数据源与教师照片缓存 |
| [PhoneCalendar.kt](client/src/ohosMain/kotlin/PhoneCalendar.kt)、[PhoneInbox.kt](client/src/ohosMain/kotlin/PhoneInbox.kt) | 系统日历的读写、消息收纳的接入 |
| [`tests/`](tests) | 策略检查、JVM 测试、ArkTS 桥接与日历测试 |

- 页面、导航和业务规则写在公共层，鸿蒙端只将系统能力映射到公共层的接口，不为单个页面或业务另建规则。网络使用 Ktor Curl，凭据由系统 Asset Store 保存。切换账号后不复用之前的网络会话，窗口重建不会退出登录。
- [独立的 Gradle 工程](client/build.gradle.kts)使用 CPF 工具链，不改变主工程的 Kotlin、Compose、Ktor 和 AGP 版本。
- 分层与排错示例见[鸿蒙适配 Skill](../skills/dzhz-harmonyos/SKILL.md)。

## 边界与待验证

尚未接入的功能在 [#1617](https://github.com/xjtu-dzhz/dzhz/issues/1617) 跟踪。

**安全与隐私**

- 内置浏览器**严禁**开放通用的跨站 Cookie 导入，并保持隐私模式（`incognitoMode: true`）。统一认证的 `TGC` 只用于原主机，且必须带 `Secure`。
- 存档**严禁**包含凭据，也不包含下载任务，不提供整机镜像恢复。
- 官方服务的图标和原始数据，在删除账号或清除缓存时一并清理。

**暂不实现**

| 内容 | 原因 |
|---|---|
| 安卓 DEX 插件 | 鸿蒙不能执行 |
| 独立的 ArkUI 转场、金标联盟 | 使用公共的 Compose 转场 |
| 系统全局免打扰 | 公开 SDK 没有写接口。应用内可静默自己的通知，并提供跳转到系统情景模式的入口 |
| 删除单条系统日历 | 系统接口只接受事件编号，无法核对内容后再删除 |
| 原生库的 Release 优化（LTO） | 链接需要 32 GB 以上内存，16 GB 的构建机会内存不足。默认使用 Debug 原生库和 Release 的 Hvigor 构建 |

**待真机验证**

- 安装、冷启动，以及压缩原生库（`compressNativeLibs`）后的运行表现。
- 真实学校账号的登录、切换和会话过期。
- 思源回放在锁屏、切换网络和进程结束后的后台下载。
- 离线语音的识别范围、长录音分段和中断处理。
- 课程实况窗的系统权限与锁屏显示。
- 蓝牙和星闪联机的双机互通。
- 小艺场景触发小岱督学：不抢占前台，切出或锁屏后撤回，跨应用保持 5 分钟间隔。手动计时不能代替自动触发。

## 检查与持续集成

- [check_shell.py](tests/policy/check_shell.py) 检查鸿蒙端的 Composable、ArkUI 控件、站点地址和登录入口，并禁止在构建脚本中截取或改写公共源码。现有例外列在 [shell-exceptions.txt](tests/policy/shell-exceptions.txt)，CI 与目标提交的清单比较，新增、更换路径或增加次数都会失败，只修改清单不能放行。代码迁回公共层后，同步删除对应的例外。
- CI 只构建 ARM64 包。正式版由[统一发版流程](../.github/workflows/build.yml)传入版本名和版本号，其他构建读取 `app/build.gradle.kts`。
- HAP Store 发布默认关闭，只能在本仓库的 `main` 手动开启 `publish_hapstore` 并关闭 `hapstore_dry_run`，使用 `harmony-hapstore` 环境。启用前**必须**将该环境的部署分支限制为 `main`，设置审批人，将 `HAPSTORE_API_KEY` 保存为环境密钥，并配置变量 `HAPSTORE_APP_ID`。
- 模拟测试不能代替真机上的授权、同步、撤销授权和多账号验证。主工程的测试由 [PR Gate](../.github/workflows/pr-gate.yml) 负责。
