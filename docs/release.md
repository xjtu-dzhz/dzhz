# 版本号与发版

面向维护者：版本号怎么定、怎么发版、包发到哪里。普通 PR 只需要看 [CONTRIBUTING.md](../CONTRIBUTING.md#1-版本号)。改这里的规则时，同一个 PR 里要改负责执行它的 CI 检查、测试或脚本。

## 版本号

| 类型 | 格式 | 示例 |
|---|---|---|
| 正式版 | `X.Y.Z` | `5.1.2` |
| 测试版 | `X.Y.Z-beta.N` | `5.1.2-beta.1` |
| 开发版（独立的 Dev 应用） | `X.Y.Z-dev.N` | `5.1.2-dev.3` |

遵循 [SemVer 2.0.0](https://semver.org/lang/zh-CN/)。不用两段、四段或带前导零的写法，也不用 `alpha`、`rc` 等其他后缀。`v` 只用于 tag 和展示，不写进 `versionName`。

**核心版本号 `X.Y.Z`**

- 是本轮要发布的正式版号，必须大于最新正式版。默认递增 `PATCH`；功能里程碑递增 `MINOR`；接口、数据格式或行为不兼容时递增 `MAJOR`。
- 迭代开始时定下，发过 beta 后不要更换；确需更换时从新版本的 `beta.1` 重新开始。

**序号 `N`**

- 由 CI 生成（`.github/scripts/prerelease_version.sh`）：查同一核心版本、同一轨道已发布的 tag，取最大值加 1，没有就取 1；同一个 run 重跑时按提交 SHA 找回原号。不要手写，也不要用运行号、日期代替。
- 只在真正发布时递增，换核心版本后从 1 开始。

版本号发布后不可变：同一个号不得对应两份不同的安装包，有问题就发下一个号。

### 更新顺序

客户端先比 `versionCode`，相等或候选缺失时再按 SemVer 比 `versionName`：

```text
5.1.2-beta.1 < 5.1.2-beta.2 < … < 5.1.2 < 5.1.3-beta.1
```

- 测试版用户必须能升到对应的正式版；没选测试版的用户不会收到测试版。发正式版时更新清单要一起更新，Release 不得标成 prerelease。
- `versionCode` 单调不减，正式版不得低于同一核心版本的任何 beta，建议发布前加 1。`versionName` 万一给高了，可以在 `versionCode` 继续递增的前提下改回来。
- Release 正文里的 `<!-- versionCode: N -->` 供客户端读取，不要删。

### 写在哪里

| 位置 | 内容 |
|---|---|
| `app/build.gradle.kts` 的 `versionName` | 只写核心版本号，后缀由 CI 加 |
| `app/build.gradle.kts` 的 `versionCode` | 整数，按上面的规则递增 |
| `desktop/build.gradle.kts` 的 `desktopPackageVersion` | 与 `versionName` 逐字相同，`PackagingConsistencyGuardTest` 会查 |
| `shared/model/src/commonMain/resources/content/changelog.json` | 顶部加该核心版本的条目，beta 与正式版共用 |

CI 和脚本从 `app/build.gradle.kts` 读版本号，不得写死。

### CI 拦下的情况

- `dev` 的核心版本号不大于最新正式版，或 `versionName` 格式不对；
- 新版本的 `versionCode` 不大于上一个正式版，或低于同核心版本的 beta（`Validate versionCode`）；
- 预发布 tag 不是 CI 生成的，或同一个序号对应不同内容；
- `changelog.json` 缺当前版本的条目，或 `desktopPackageVersion` 不一致。

## 发版步骤

**开始新版本**（上一个正式版发布后立即做，否则 `dev` 下次构建会被 CI 拒绝）

1. 在 `dev` 上提升 `versionName`，递增 `versionCode`，同步 `desktopPackageVersion`。
2. 在 `changelog.json` 顶部加新版本的条目，内容可以先占位。

**发正式版**

每周评估一次；不发就记下原因和下次要解决的问题。决定发版后 `dev` 只收与本次有关的修复。

1. 确认已知的崩溃、数据丢失、账号与隐私问题都已解决，`release` 变体的测试版在真机上跑过主要流程，`git log dev..main` 为空。
2. 补全 `changelog.json`，`issues` 只写发版时仍存在的问题；确认 `versionCode`。
3. 通过 PR 把 `dev` 合入 `main`，这一步不改核心版本号。CI 构建并发布，Release 说明由 `changelog.json` 生成。
4. 回到 `dev` 开始新版本。

**热修复**

用于安全漏洞、隐私泄露、严重数据损坏或大面积无法使用。从 `main` 拉 `hotfix/*`，只带必要的修复和测试，递增 `PATCH`，通过 PR 合入 `main`。发布后把 `main` 合回 `dev`，版本号保留 `dev` 上较高的那个。

不要手动创建、删除或修改 CI 生成的 Release 和 tag，止血时除外。

## 渠道

| 轨道 | 何时发布 | 构建 | 发布到 |
|---|---|---|---|
| 正式版 | 推送 `main` | `release` 变体 | `vX.Y.Z` tag、GitHub Latest Release、R2 `stable.json`，附桌面安装包 |
| 测试版 | `beta-sync` 每 2 天（北京时间 00:17）检查，`dev` 比最近一个 `v*-beta.*` tag 有新提交时触发 `build.yml`（`track=beta`） | `preview` 变体 | `vX.Y.Z-beta.N` tag、GitHub Pre-release、R2 `preview.json`；只保留最近 5 个 |
| 开发版 | 每次推送 `dev`；head commit 带 `[skip dev]` 或 `[skip preview]` 时不发 | `assembleDebug -PdevApp`（独立应用「岱宗盒子 Dev」） | `vX.Y.Z-dev.N` tag、名为 `Dev-X.Y.Z-dev.N` 的 GitHub Pre-release，R2 仅传 `dev.json`；保留清单指向的版本和其余最新的 2 个 |

主应用只在正式版与测试版之间切换；Dev 应用固定开发版，与主应用的「安装开发版」一样，优先读 `dev.json`，清单不可用时查 GitHub Releases API。清单里的版本发布满 6 小时，或发布时间异常时，再向 GitHub 核对，限流或断网时仍用有效清单。APK 始终从 GitHub 下载。

`preview` 构建类型 `initWith(release)`：混淆、资源收缩与正式版同一套，能提前暴露只在 R8 后才出现的 keep / 序列化问题；非 debuggable；正式签名、同包名，可与正式版互相覆盖安装。堆栈是混淆过的，CI 按版本上传 `mapping.txt` 供 retrace。

Dev 应用（`com.xjtu.toolbox.dev`）与主应用并存，数据和登录各自独立：

- Release 名里的 `Dev-` 前缀不能去掉，客户端靠它认出 Dev 应用的包。
- 固定 tag `legacy-dev-transition` 是给同包名旧开发版的过渡包，不要删除，也不要让清理步骤匹配到它。
- 本地构建：`./gradlew :app:assembleDebug -PdevApp`。

### 跳过开发版

在 head commit 里写 `[skip dev]`（`[skip preview]` 同效）；经 PR 合并时写在 PR 标题里。测试和版本号检查照常运行，只是不出包。测试版不受影响，仍由 `beta-sync` 决定。

### 手动触发

在 Actions 运行 `Build & Release` 并选 `dev`：

- `track`：`beta` 发测试版，`dev` 发开发版。
- `publish_preview`：关掉时只跑检查不发布。
- `release_preview`（仅测试版）：改用 `release` 变体构建，用于正式版上线前连验几轮。仍只写 `preview.json`、发 Pre-release，不动 `stable.json` 和 `latest` 别名。

`beta-sync` 也可手动运行，勾 `force` 时即使没有新提交也发布。

## 止血

测试版出现严重问题时：

1. 首选立即合入修复，手动发布更高版本号的测试版；
2. 修复还没准备好时，先把有问题的 Pre-release 转为 draft 或删除，阻止未更新的用户继续拉取；
3. 不要靠在 Release 说明里加 `rollout` 止血，新客户端不解析它。

## 分发

阿里云 OSS / ESA 已下线（`dzhz.zyxf.top` 不再可用），发版只传 Cloudflare R2 与 GitHub Release。

客户端更新渠道可选 `Cloudflare`（默认）、`GitHub`（Gitee、阿里云已下线，旧设置自动落到 Cloudflare）。`Cloudflare` 渠道读 R2 自定义域名 `https://dl.dzhz.top`（桶 `dzhz-releases`）。CI 通过 [`.github/scripts/r2_publish.py`](../.github/scripts/r2_publish.py) 写入：

| 对象键 | 用途 |
|---|---|
| `apk/<versionName>/app-release.apk` | 正式版按版本归档，`immutable` 长缓存，`stable.json` 的 `apkUrl` 指向这里 |
| `apk/latest/app-release.apk` | 正式版固定别名，每次发版覆盖，`Cache-Control: no-cache`；CI 核对它的大小与本次 APK 一致 |
| `stable.json`、`history/stable-<versionName>.json` | 更新清单（`no-cache`）与历史清单 |
| `apk/preview/<version>/app-preview.apk`、`preview.json` | 预览版，不写别名，只保留最近 5 个版本目录 |
| `dev.json` | Dev 独立应用的更新清单（`no-cache`），版本码、下载地址和 SHA-256 来自 GitHub Pre-release。GitHub 发布完成后写入并回读校验，失败时停止清理旧包，重跑失败的构建即可。 |
| `project_story.json` | 学期手账「关于岱宗盒子」的线上数据，失败不影响发版 |

固定下载链接（官网、二维码等长期入口使用）：

```
https://dl.dzhz.top/apk/latest/app-release.apk
```

主应用检查更新时读 `stable.json` / `preview.json`，按 `publishedAt` / `versionName` 比对版本，再从清单里的 `apkUrl` 下载。安装包按版本归档、内容不变，长缓存不会读到旧包；清单带 `no-cache`，版本号一变客户端立刻能看到。

R2 是默认渠道：正式版（`main`）或预览版的 R2 发布失败时，`build.yml` 最后的 `Fail if R2 publish failed` 会判红，提示重跑。凭据放在仓库 secrets：

| Secret | 用途 |
|---|---|
| `R2_ACCOUNT_ID` | Cloudflare Account ID |
| `R2_ACCESS_KEY_ID` / `R2_SECRET_ACCESS_KEY` | 仅授桶 `dzhz-releases` Object Read & Write 的 R2 API Token（S3 凭据） |
| `R2_BUCKET` | 桶名，当前为 `dzhz-releases` |
| `R2_PUBLIC_BASE` | 可选，自定义下载基址，默认 `https://dl.dzhz.top` |

## 签名与发布校验

- **共用官方签名证书**：`com.xjtu.toolbox`（正式版 / 测试版）与 `com.xjtu.toolbox.dev`（独立 Dev 应用）共用同一套官方签名证书（APK Signature Scheme v3，RSA 2048-bit，SHA-256：`ff178f0a0bb0b129950ebf21743fe7990297200422d2d1753ca3f8b39f532a8d` / `FF:17:8F:0A:0B:B0:B1:29:95:0E:BF:21:74:3F:E7:99:02:97:20:04:22:D2:D1:75:3C:A3:F8:B3:9F:53:2A:8D`）。
- **CI 签名校验**：每次签名构建（`main` 正式版、`beta` 测试版与 `dev` 开发版）都会运行 `apksigner verify --print-certs` 核对证书指纹，不是官方证书就不发布。指纹写在 [`install.md`](install.md)，不放进发布说明：App 的更新弹窗会原样显示发布说明。
- **正式版校验和与构建溯源**：6.7.0 起，`main` 分支正式版发布完成各平台产物上传后，会生成并上传覆盖所有 Release 资产（`.apk`、`.exe`、`.deb`、`.dmg`、`.tar.gz` 等）的 `SHA256SUMS.txt`，并通过 `actions/attest-build-provenance` 为所有发布产物生成 GitHub Artifact Attestations。鸿蒙包没打成时不影响其他端，校验和中不含鸿蒙包，重跑失败的任务后补上。

## PR 测试包

`PR Gate` 给每个 PR 打一个独立应用「岱宗盒子 PR」，和正式版、测试版、Dev 应用同时装着，数据和登录各自独立。草稿 PR 要贴 `ci/apk` 标签、再推送一次才出包。

| 应用 | 包名 | 签名 | 更新来源 |
|---|---|---|---|
| 正式版、测试版 | `com.xjtu.toolbox` | 正式签名 | R2、GitHub Releases |
| 岱宗盒子 Dev | `com.xjtu.toolbox.dev` | 正式签名 | GitHub Releases |
| 岱宗盒子 PR | `com.xjtu.toolbox.pr` | 仓库里公开的测试签名 `app/pr-test.keystore` | 该 PR 的 Actions 产物 |

- 产物名是 `dzhz-pr-<编号>.apk`，不套压缩包，保留 7 天，过期要重跑 CI。所有 PR 共用这一个应用，换着测直接覆盖安装；内部版本号固定为 100000，免得从新的换到旧的被当成降级。
- 版本名形如 `6.7.0-pr.1134.5678.1a2b3c4`（PR 编号、运行序号、提交号）。打包时三样缺一样就失败；本地打包不传这些参数，不冒用这个应用（想和正式版并存就加 `-PdebugSuffix`，包名是 `.debug`）。
- 怎么装：在 Dev 应用的 设置 → 开发者选项 → PR 与 CI 里选一个 PR。登录 GitHub 账号后直接下载安装，没登录就跳到浏览器（浏览器里也要登录过 GitHub）。追踪某个 PR 后，每次启动查一次，有新包就提示。PR 包自己也会查，只收本 PR 的新包。
- 直接下载要求 GitHub 应用 `dzhz-community` 有 Actions 只读权限；查询不用登录，但每个网络地址每小时只有 60 次。
- 正文徽标：[`pr-preview.yml`](../.github/workflows/pr-preview.yml) 在 `PR Gate` 跑完后更新 PR 正文末尾 `<!-- dzhz-pr-build:start -->` 与 `<!-- dzhz-pr-build:end -->` 之间的内容，不要手改。它由 `workflow_run` 触发，只认 `main` 上的版本。
- 安全：测试签名是公开的，PR 也能改自己的打包流程，所以包里写的编号不能证明来源。Dev 应用下载前按 GitHub 的运行记录核对它来自本仓库的 `pr-gate.yml` 和这个 PR 的分支，下载后核对 SHA-256、包名、编号和提交号。这只说明来自哪个 PR，不说明代码没问题：外部贡献者的 PR 先看代码再装。
- 不得把正式签名给 PR 构建用，也不得用测试签名签其他应用。
