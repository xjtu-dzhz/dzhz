# 版本号与发版

面向维护者。改动这里的规则时，同一个 PR 里更新对应的 CI、测试或脚本。

## 版本号

| 类型 | 格式 |
|---|---|
| 正式版 | `X.Y.Z` |
| 测试版 | `X.Y.Z-beta.N` |
| 开发版 | `X.Y.Z-dev.N` |

- 默认递增 `PATCH`，功能里程碑递增 `MINOR`，不兼容的改动递增 `MAJOR`。发过测试版后不再更换核心版本号。
- `N` 由 CI 生成。

### 更新顺序

客户端先比 `versionCode`，相同再按 SemVer 比 `versionName`：

```text
6.7.0-beta.1 < 6.7.0-beta.2 < … < 6.7.0 < 6.7.1-beta.1
```

- 测试版用户会升到对应的正式版，没选测试版的用户不会收到测试版。
- `versionCode` 只增不减：新正式版必须大于上一个正式版，且不低于同一核心版本的测试版。
- `versionName` 定高了可以改回来，只要 `versionCode` 继续递增。

### 写在哪里

| 位置 | 内容 |
|---|---|
| `app/build.gradle.kts` | `versionName`（不带后缀）、`versionCode` |
| `desktop/build.gradle.kts` | `desktopPackageVersion`，与 `versionName` 相同 |
| `shared/model/src/commonMain/resources/content/changelog.json` | 最上方加新版本的条目，测试版与正式版共用。平时只写 `groups`，`items` 留空数组，发版前补上 |

## 发版步骤

**正式版**

1. 必须在这一版解决的问题，提 issue 并标 P1；崩溃、数据丢失和账号、隐私问题标 P0。全部关闭后再发版，期间 `dev` 只收与本次发版有关的修复。
2. 在 `dev` 上手动运行 `Build & Release`，勾选 `release_preview`，出测试版并在真机上验证主要流程。开发版和 PR 包不开 R8，混淆问题只能在这一步发现。
3. 补全 `changelog.json`：按[下文](#更新日志的重点)挑选重点，`issues` 只写发版时仍存在的问题。确认 `main` 上独有的改动都已合回 `dev`：`git log --no-merges --cherry-pick --right-only dev...main`。
4. 通过 PR 把 `dev` 合入 `main`，CI 自动发布。版本号没有提升时 CI 会拒绝发布。上传安装包前会先创建标签，此后该版本号只能由同一个提交重跑；需要改代码的，提升版本号再发。
5. 在 `dev` 上提升版本号，加入新的更新日志条目，否则 `dev` 无法出包。

**热修复**

仅用于安全漏洞、隐私泄露、严重数据损坏或大面积无法使用。

1. 从 `main` 拉 `hotfix/*`，只带必要的修复和测试，提升版本号，补上更新日志，通过 PR 合入 `main`。
2. 发布后把 `main` 合回 `dev`，并确保 `dev` 的版本号和 `versionCode` 都高于热修复版。

**撤回测试版**

优先修复后发布更高的测试版。来不及时，把 R2 的 `preview.json` 换回上一版，并将 GitHub 上的 Pre-release 转为草稿；不要删除，否则版本号会被重用。

## 更新日志的重点

`items` 直接显示在更新弹窗和更新日志的最上方，`groups` 中的全部改动按组折叠。发版前从各组挑出 8 到 12 条写入 `items`，原条目保留在组里。没有重点时，合入 `main` 的 PR 和正式版构建都会失败。

- 选多数人用得上的新功能、一打开就会发现的变化，以及需要用户操作的事项。修复一般不选，影响面很大的除外。
- 每条一句话，写清具体变化，相关的改动可以合并。不写「优化体验」这类概括。
- 更新后的弹窗只有安卓显示，只涉及其他平台的改动不选。
- 引言用 🪶 写在第一条，不计入条数。
- 改动少的版本（如热修复）可以不分组，全部写在 `items`。

## 渠道

安卓端有三个应用，数据和登录各自独立：

| 应用 | 包名 | 签名 | 用途 |
|---|---|---|---|
| 岱宗盒子 | `com.xjtu.toolbox` | 官方签名 | 正式版、测试版 |
| 岱宗盒子 Dev | `com.xjtu.toolbox.dev` | 官方签名 | 开发版 |
| 岱宗盒子 PR | `com.xjtu.toolbox.pr` | 公开的测试签名 | [PR 测试包](#pr-测试包)，所有 PR 共用 |

| 轨道 | 何时发布 | 发布到 |
|---|---|---|
| 正式版 | 推送 `main` | GitHub Release、R2 `stable.json`；附桌面安装包和未签名的鸿蒙包，鸿蒙版自动提交华为审核 |
| 测试版 | `dev` 有新提交时每 2 天一次，可手动触发 | GitHub Pre-release、R2 `preview.json`；保留 5 个 |
| 开发版 | 推送 `dev` | GitHub Pre-release、R2 `dev.json`（仅清单）；保留 3 个 |

- 只改文档或 CI 配置时不发布。跳过开发版：在 PR 标题里加 `[skip dev]`。
- 本地构建 Dev 应用加 `-PdevApp`。
- 还原崩溃堆栈用对应版本的 `mapping.txt`：正式版附在 GitHub Release，测试版在 Actions 产物里保留 90 天。
- 客户端依赖以下内容，**严禁删改**：Release 正文里的 `<!-- versionCode: N -->`、开发版 Release 名的 `Dev-` 前缀、过渡包 `legacy-dev-transition`。
- 鸿蒙见 [`harmony/RELEASE.md`](../harmony/RELEASE.md)，iOS 见 [`ios.md`](ios.md)。

## 分发

R2（`https://dl.dzhz.top`）是默认更新渠道，由 [`r2_publish.py`](../.github/scripts/r2_publish.py) 写入，上传失败时重跑 CI。

| 对象键 | 内容 |
|---|---|
| `stable.json`、`preview.json`、`dev.json` | 各轨道的更新清单 |
| `history/stable-<版本>.json` | 历次正式版的清单 |
| `apk/<版本>/app-release.apk` | 正式版安装包 |
| `apk/preview/<版本>/app-preview.apk` | 测试版安装包，保留 5 个 |
| `apk/latest/app-release.apk` | 最新正式版的固定地址，官网和二维码使用 |
| `project_story.json` | 学期札记「关于岱宗盒子」的数据 |

- R2 清单里的更新说明来自 `changelog.json`，各组写成 `<details>`，安卓 6.3.0 起可以折叠显示；GitHub Release 的说明按 PR 自动生成。
- 凭据在仓库 secrets 的 `R2_*`，API Token 只授予桶 `dzhz-releases` 的对象读写权限。

## 签名与发布校验

- 正式版、测试版和开发版共用官方签名证书，CI 每次出包都会核对指纹，不符就不发布。指纹见 [`install.md`](install.md#核对安卓安装包)。
- 从 6.7.0 起，正式版附 `SHA256SUMS.txt` 和 GitHub 构建溯源证明。桌面端任务失败时不会生成，需重跑；鸿蒙任务失败时照常生成，但不含鸿蒙包，重跑失败的任务后补上。

## PR 测试包

- 在 Dev 应用的「设置 → 开发者选项 → PR 与 CI」里安装，需登录 GitHub。
- 草稿 PR 需贴 `ci/apk` 标签并再推送一次。安装包保留 7 天。
- PR 正文末尾 `dzhz-pr-build` 标记之间的内容由 CI 更新，不要手改。
- 测试签名 `app/pr-test.keystore` 是公开的，包里写的编号不能证明来源。Dev 应用下载前按 GitHub 的运行记录核对来源，下载后核对 SHA-256、包名、编号和提交号。这只说明安装包来自哪个 PR，不说明代码没有问题：外部贡献者的 PR，先看代码再安装。
- **严禁**把正式签名用于 PR 构建，或用测试签名签其他应用。
