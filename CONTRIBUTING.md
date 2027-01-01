# 开发规范

欢迎参与岱宗盒子的开发。本文说明分支、提交、测试和代码组织的约定，适用于所有向本仓库提交代码的同学。

「必须」「严禁」是硬性要求；「应当」是默认做法，确有理由时可以不同，请在 PR 中说明。遇到不清楚的地方，欢迎在 [社区](https://github.com/xjtu-dzhz/dzhz/discussions) 或 PR 里提问。

## 1. 版本号

- 普通 PR 不需要改版本号，`-beta.N`、`-dev.N` 后缀由 CI 生成。
- 用户能感受到的改动，请在 `shared/model/src/commonMain/resources/content/changelog.json` 最上方的版本里加一条，写用户看到的变化，不要另建新版本。重构、测试等不必写。
- 合入 `dev` 后会自动发布开发版，只改文档时除外。不需要出包时，在 PR 标题里加 `[skip dev]`，测试照常运行。
- 版本号如何确定、如何发版和热修复，见 [`docs/release.md`](docs/release.md)。

## 2. 分支与发布

| 分支 | 用途 | 规则 |
|---|---|---|
| `main` | 正式版，推送即发布 | **严禁直接推送。** PR 只收 `dev`、`hotfix/*` 和只改 `.github/` 的 `ci/*`。独有的改动当天合回 `dev`，合不了的开 Issue 说明 |
| `dev` | 日常开发，推送发布开发版，测试版每 2 天一次 | 从这里拉分支，通过 PR 合回，一律 squash。PR 标题会成为提交信息，按[提交规范](#3-提交与-pr)填写 |
| `hotfix/*` | 正式版的紧急修复 | 从 `main` 拉出，通过 PR 合入 `main`，见 [`docs/release.md`](docs/release.md#发版步骤) |

### 应用内公告

公告和投票在[管理后台](https://admin.dzhz.top/announcements)发布，欢迎帮忙拟稿。`announce` 分支由服务端生成，勿手改。

- **重要**：影响使用、账号或数据安全，或需要用户限期操作。同时不超过 2 条。
- **必须更新**：旧版本无法使用、有安全问题，或即将停止支持。因重大改进使用的，先由开发组商定。
- **通知**：其他面向用户的内容。
- 标题 20 字、正文 120 字以内。除「必须更新」外都要设截止时间，一般 7 天，最长 30 天。

## 3. 提交与 PR

- 提交信息使用 Conventional Commits：`feat(scope): …`、`fix(scope): …`、`refactor`、`chore`、`docs`、`test`、`ci`。`scope` 写模块或功能名，没有明确范围时可以省略。
- 一个提交只做一件事。格式化、重命名与行为修改分开。
- PR 按模板填写。涉及更新与发版的，另外写明版本号与升级路径。
- **严禁**在提交、Issue、PR 或截图中包含账号、密码、Cookie、API Key、签名口令等凭据。

### 合并前的真机检验

影响运行或界面的 PR，合并前**应当**在受影响的平台上完整走一遍改动涉及的流程，并在 PR 模板中填写平台、机型和系统。之后又改了运行逻辑的，再测一次。

- **只改某个平台的**，在该平台验证。**改公共层的**，至少在一个手机平台验证。没有覆盖的平台和场景在 PR 中写明。
- **没有设备**：先用模拟器自测，再在 PR 中 `@xjtu-dzhz/dzhz-dev` 请人代验，安卓可用[「岱宗盒子 PR」](docs/release.md#pr-测试包)。
- **不需要真机检验**：文档、注释、单元测试、Issue 模板，以及非构建类脚本和 workflow。会打进安装包的 `resources/content/`、依赖升级和构建脚本仍需检验。

### 审查与合并

合并条件：

1. 编译和测试通过。
2. 已完成真机检验。
3. 涉及代码的 PR，最新提交已经他人审查。

审查意见：

- 影响正确性、稳定性或安全的问题，**必须**修改。
- 其他意见由作者决定是否采纳，不采纳的说明理由。
- 与本 PR 关联较弱，或难以在本 PR 内完成的，可另开 Issue、PR 或讨论跟进。
- CodeRabbit 仅在 PR 创建时自动审查一次。确需重审的，请评论 `@coderabbitai review`。

## 4. 构建与测试

需要 JDK 21、Android SDK 37。

```bash
git clone --recurse-submodules https://github.com/xjtu-dzhz/dzhz.git
cd dzhz
./gradlew :app:assembleDebug        # 产物在 app/build/outputs/apk/debug/
./gradlew :app:testDebugUnitTest    # 安卓单元测试
```

**本机环境**

- 缺少组件库时运行 `git submodule update --init`。
- 只开发安卓时，可在 `~/.gradle/gradle.properties` 写 `toolbox.ios=false`，跳过 iOS 工具链。
- 没有正式签名时，本机打的包无法覆盖安装正式版。加 `-PdebugSuffix` 可与正式版并存，包名为 `com.xjtu.toolbox.debug`。
- 正式版构建（`assembleRelease`）默认不签名。需要签名时，用环境变量 `KEYSTORE_PATH`、`STORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`，或在本地放 `release.jks` 与 `keystore.properties`。

**提交前**

- 运行与改动相关的测试，桌面端用 `./gradlew :desktop:test`。修改构建配置时，再运行一次 `./gradlew :app:assemblePreview`，检查混淆是否正常。
- 修复缺陷须附测试，且撤去修复后该测试会失败。只有行为有意变更时才修改既有测试，并在提交说明中写明。
- 会编译到网页端的公共层代码，不能使用 `String.format`、`toSortedMap`、`java.time`、`Dispatchers.IO`：安卓上能编译，网页端不能。
- 新增 `expect` 时在 `iosMain` 补上 `actual`，暂时做不了的可以返回空值并写明原因。
- `pr-gate` 会编译并测试受影响的模块，包括网页端和 iOS，不通过不能合并。需要全量检查时贴 `ci/full` 标签。

**修改 CI 或检查规则时**

- 全仓库的规则检查在 [`guard/`](guard)，用 `./gradlew -p guard test` 运行。新增规则时加一个 `*GuardTest`，并附上能识别违规写法的用例；例外写进名单并注明原因。
- 定时 workflow 的分钟避开 0 和 30，并保留 `workflow_dispatch`：GitHub 的定时任务常会延迟，甚至漏跑。
- 讨论区命令、插件市场和投票统计的实现在 [automation](https://github.com/xjtu-dzhz/automation) 仓库，本仓库只保留按 SHA 固定的入口，那边合入后需更新 SHA。

各平台的运行和打包方法：[桌面端](docs/desktop.md)、[iOS](iosApp/README.md)、[鸿蒙](harmony/README.md)、[网页端](docs/api-contract.md#运行)。

## 5. 代码放在哪

### 新功能

- 新功能**必须**写在公共层（`commonMain`），包括页面、ViewModel、取数和解析、文案、各种判断规则。
- 只有必须调用系统接口的部分才写在 `app` 或 `androidMain`，例如通知、后台任务、系统日历、定位、蓝牙、相机、录音和桌面小组件，以及应用内更新、自动勿扰这类安卓独有的功能。什么时候提醒、提醒什么这类规则仍写在公共层，留接口给各平台实现。
- 公共层不使用没有鸿蒙（`ohosArm64`）版本的库，也不使用 Compose 1.13 才有的接口。鸿蒙端直接编译公共层源码，目前是 Compose 1.12。
- 新页面要在各平台登记，位置见 [`docs/mobile-shell.md`](docs/mobile-shell.md#加一个页面)。

### 模块

| 模块 | 放什么 | 注意 |
|---|---|---|
| `:shared:model` | 数据模型、功能模块需要的数据接口（`*Source` 等） | 接口不放 `:shared:data`，因为那里没有网页端目标；实现由各平台注入 |
| `:shared:data` | 直连学校的取数实现 | 没有网页端目标 |
| `:shared:network` | 网络基础，网页端的取数客户端 | |
| `:shared:navigation` | 路由与服务目录 | |
| `:shared:designsystem` | 盒子自己的界面：主题包、课程颜色、小岱卡片等 | 通用控件放组件库 |
| `:feature:*` | 各项功能的页面与逻辑 | 只依赖上述 `:shared:{model,navigation,designsystem,network}`，互不依赖 |
| `:data` | 同时用到 `:shared:data` 和功能模块的代码，如后台提醒、小岱工具 | 不依赖平台的放 `commonMain`，用到 OkHttp、`java.*` 的放 `jvmAndAndroidMain`。没有网页端目标；只依赖其中一边的放回对应模块 |
| `:core` | 各平台共用的应用外壳与演示模式 | 不放功能代码，不引入安卓或 JVM 专属依赖 |
| `:app`、`:desktop`、`:web`、`:ios`、`harmony/` | 各平台的壳 | `:ios` 直连学校，不连 `:server` |
| `:server` | 自行部署网页端时的服务 | 接口约定见 [`docs/api-contract.md`](docs/api-contract.md) |
| `:plugin:api` | 插件使用的接口 | 改名或删除会使已有插件失效，见 [`docs/plugins.md`](docs/plugins.md) |
| `:testkit` | 测试用的模拟学校网站 | 登录时接受任何密码，**严禁打进安装包** |

`:feature:*` 互不依赖有两个例外：`:feature:agent-rive` 依赖 `:feature:agent`，它带有原生库，`:core` 和 `:server` 不引用；`:feature:termreport` 要汇总多项数据，依赖相关功能模块和 `:shared:data`。

**组件库**：通用控件、玻璃和转场在 [compose-dzhz-ui](https://github.com/xjtu-dzhz/compose-dzhz-ui)，以子模块引入。修改控件请先在组件库合入，再回到盒子更新子模块。需要同时改两边时，在 `local.properties` 写 `dzhz.ui.dir=本机的库目录`。

### 数据

- **缓存**是重新联网就能取到的内容。更新应用时会清空，不需要兼容旧格式。
- **记录**是用户自己产生或无法重新取得的内容，**严禁**放进缓存，否则更新应用时会丢失。一般用 `keyValueStore` 保存；会不断增多、又常常只改一条的，在安卓上交给 `RecordStorage` 的数据库；大段内容和图片存成文件。
- 修改记录的存储格式时，**必须**能读取旧数据，并附上从旧格式升级的测试。
- 新增存储时按账号隔离，在 `ArchiveRegistry` 登记是否存档和同步，并在 `AccountPreferences` 登记，以便删除账号时一并清理。

### 文案与静态内容

- 界面文案写在模块的 `l10n/zh-CN.json` 和 `en.json`，用 `XxxStrings.current.键名` 读取，两种语言的参数要一致。译法不确定时在英文后加 `(?)`。不需要翻译的中文在行尾标 `// l10n-ignore`。
- 大段文字和静态数据放成单独的文件，见 [`docs/bundled-content.md`](docs/bundled-content.md)。
- 界面写法见 [`docs/ui-guidelines.md`](docs/ui-guidelines.md)。

## 6. 凭据与本地文件

以下文件已被 `.gitignore` 忽略，只能保存在本地或 CI Secrets，**严禁提交**：`release.jks`、`keystore.properties`、`feedback.properties`、`leaderboard.properties`、`local.properties`。

- 其他签名文件同样**严禁提交**，唯一的例外是特意公开的测试签名 `app/pr-test.keystore`，只用于 PR 测试包。构建产物和安装包也不入库。
- 新增本地配置时，请同时更新 `.gitignore`，并在文档中说明配置项和获取方式。示例中**严禁**写真实凭据。

## 7. 维护本文与文档

- 修改规则时，在同一个 PR 中更新对应的 CI 检查、测试或脚本。规则与实现不一致时以本文为准，并尽快修正实现。
- 同一条规则只写在一处。各模块的设计与细节放在 `docs/`，只写现状与约束，过时的内容直接删除。

| 文档 | 内容 |
|---|---|
| [`docs/install.md`](docs/install.md) | 安装：macOS 首次打开、走代理、核对签名 |
| [`docs/ios.md`](docs/ios.md) | 在 iPhone、iPad 上安装 |
| [`docs/release.md`](docs/release.md) | 版本号、发版、渠道、PR 测试包 |
| [`docs/desktop.md`](docs/desktop.md) | 桌面端打包、凭据、更新 |
| [`iosApp/README.md`](iosApp/README.md) | iOS 端开发 |
| [`harmony/README.md`](harmony/README.md) | 鸿蒙端开发 |
| [`docs/api-contract.md`](docs/api-contract.md) | 网页端部署与接口 |
| [`docs/mobile-shell.md`](docs/mobile-shell.md) | 手机外壳、怎么加页面 |
| [`docs/ui-guidelines.md`](docs/ui-guidelines.md) | 界面约定 |
| [`docs/themes.md`](docs/themes.md) | 主题包 |
| [`docs/plugins.md`](docs/plugins.md) | 插件 |
| [`docs/pidai.md`](docs/pidai.md) | 小岱 |
| [`docs/pidai-rive.md`](docs/pidai-rive.md) | 小岱的骨骼角色 |
| [`docs/archive-format.md`](docs/archive-format.md) | 存档与同步格式 |
| [`docs/bundled-content.md`](docs/bundled-content.md) | 校园指南等随包文本 |
| [`docs/library-plan.md`](docs/library-plan.md) | 图书馆座位图 |
| [`docs/campus-sports.md`](docs/campus-sports.md) | 校园体育 |
| [`docs/one-take-sharedview-kit.md`](docs/one-take-sharedview-kit.md) | 一镜到底（安卓实验功能） |
| [`skills/`](skills)、[`docs/skills/`](docs/skills) | 供 AI 助手使用的 Skill |
