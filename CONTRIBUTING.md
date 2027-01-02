# 开发规范

欢迎参与岱宗盒子的开发。本文说明分支、提交、测试和代码组织的约定，适用于所有向本仓库提交代码的同学。

「必须」「严禁」是硬性要求；「应当」是默认做法，确有理由时可以不同，请在 PR 中说明。遇到不清楚的地方，欢迎在 [社区](https://github.com/xjtu-dzhz/dzhz/discussions) 或 PR 里提问。

## 1. 版本号

- 普通 PR 不需要改版本号，`-beta.N`、`-dev.N` 后缀由 CI 生成。
- 用户能感受到的改动，请在 `shared/model/src/commonMain/resources/content/changelog.json` 最上方的版本里加一条，写用户看到的变化，不要另建新版本。重构、测试等不必写。条目加在 `groups` 中对应的分组，没有这一组时新建，可用的分组见 [`check_changelog.py`](.github/scripts/check_changelog.py)。`items` 是发版时统一挑选的重点，普通 PR 不改。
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
- Issue 的状态标签按 Awaiting Triage → Awaiting Assignment → In Progress → In Review → Completed 流转，同一时间只保留一个。开始处理时改为 In Progress；不经 PR 直接推送的修复，改为 In Review 并附提交号。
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
4. 相关文档已同步更新，见[第 7 节](#7-文档)。

审查意见：

- 影响正确性、稳定性或安全的问题，**必须**修改。
- 其他意见由作者决定是否采纳，不采纳的说明理由。
- 同一轮意见改完并验证后，一次推送。
- 与本 PR 关联较弱，或难以在本 PR 内完成的，可另开 Issue、PR 或讨论跟进。
- CodeRabbit 仅在 PR 创建时自动审查一次。确需重审的，请评论 `@coderabbitai review`。

## 4. 构建与测试

需要 JDK 21、Android SDK 37。组件库和邮件库是子模块，缺少时运行 `git submodule update --init`。

**构建**

- 只开发安卓时，可在 `~/.gradle/gradle.properties` 写 `toolbox.ios=false`，跳过 iOS 工具链。
- 加 `-PdebugSuffix` 可与正式版并存，包名为 `com.xjtu.toolbox.debug`。
- 签名读取环境变量 `KEYSTORE_PATH`、`STORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`，或本地的 `release.jks` 与 `keystore.properties`。
- 修改构建配置后运行 `./gradlew :app:assemblePreview`，检查混淆是否正常。
- 会编译到网页端的公共层代码，不能使用 `String.format`、`toSortedMap`、`java.time`、`Dispatchers.IO`。

**测试**

- 修复缺陷**必须**附回归测试：修复前失败，修复后通过。
- 测试验证行为，不复述实现，也不以 mock 值断言 mock 值。
- 不为通过而修改既有测试。行为有意变更时除外，并在提交说明中写明。
- 过时、重复或无法发现问题的测试应当删除。

**CI 与规则检查**

- PR 只检查受影响的模块，需要全量时贴 `ci/full` 标签。
- 全仓库的规则检查在 [`guard/`](guard)，用 `./gradlew -p guard test` 运行。新增规则须附违规用例，证明检查有效；例外列入名单并注明原因。
- 定时 workflow 避开整点和半点，并保留 `workflow_dispatch` 以便补跑：GitHub 的定时任务可能延迟或漏跑。
- 讨论区命令、插件市场和投票统计由 [automation](https://github.com/xjtu-dzhz/automation) 仓库实现，本仓库按 SHA 引用，更新后须同步 SHA。

各平台的运行和打包方法：[桌面端](docs/desktop.md)、[iOS](iosApp/README.md)、[鸿蒙](harmony/README.md)、[网页端](docs/web.md)。

## 5. 代码放在哪

### 新功能

- 新功能**必须**写在公共层（`commonMain`），包括页面、ViewModel、取数、解析、文案和业务规则。
- 只有必须调用系统接口的代码才写在平台模块（如 `:app`）或平台源集（如 `androidMain`、`iosMain`），例如通知、后台任务、系统日历、定位、蓝牙、相机、录音和桌面小组件。何时提醒、提醒什么等规则仍写在公共层，公共层定义接口，各平台实现。
- 仅安卓具备的功能写在 `:app`，例如应用内更新和自动勿扰。
- 公共层不能引入没有 `ohosArm64` 版本的库，也不能使用 Compose 1.13 新增的接口：鸿蒙端直接编译公共层源码，使用 Compose 1.12.0，其他平台使用 1.13.0。
- 新页面**必须**在各平台登记，登记位置见 [`docs/mobile-shell.md`](docs/mobile-shell.md#加一个页面)。

### 模块

| 模块 | 内容 | 约束 |
|---|---|---|
| `:shared:model` | 数据类、数据接口（`*Source`）、平台接口（`expect` / `actual`） | 不放 Compose 界面 |
| `:shared:network` | 网页端的取数实现，以及各平台共用的公开接口 | |
| `:shared:data` | 直连学校的登录、会话与取数 | 没有网页端目标，因此数据接口放在 `:shared:model`。OkHttp 实现放 `jvmAndAndroidMain`，供安卓和桌面端使用；Ktor 实现放 `ktorMain`，供 iOS 和鸿蒙使用 |
| `:shared:navigation` | 路由 `AppRoute` 与服务目录 | |
| `:shared:designsystem` | 主题包、课程颜色、小岱卡片等盒子自己的界面 | 通用控件放组件库 |
| `:feature:*` | 各项功能的页面与 ViewModel | 只依赖 `:shared:model`、`:shared:navigation`、`:shared:designsystem`、`:shared:network`，互不依赖 |
| `:data` | 同时依赖 `:shared:data` 和功能模块的代码，如后台提醒、小岱工具 | 没有网页端目标。不依赖平台的放 `commonMain`，OkHttp 实现放 `jvmAndAndroidMain`；Ktor 实现和 iOS、鸿蒙共用的页面放 `ktorMain` |
| `:core` | 应用外壳与演示模式 | 不放功能代码 |
| `:app`、`:desktop`、`:web`、`:ios` | 各平台的入口与平台实现 | |
| `harmony/` | 鸿蒙端 | 独立的 Gradle 工程，直接编译公共层源码 |
| `:server` | 自行部署网页端时的服务 | 接口约定见 [`docs/api-contract.md`](docs/api-contract.md) |
| `:plugin:api` | 插件接口 | 改名或删除会使已有插件失效，见 [`docs/plugins.md`](docs/plugins.md) |
| `:testkit` | 测试用的模拟学校网站 | 登录时接受任何密码，**严禁打进安装包** |

`:feature:*` 有两个例外：

- `:feature:agent-rive` 依赖 `:feature:agent`。它带有 Rive 原生库，`:core` 和 `:server` 不能依赖它。
- `:feature:termreport` 依赖 `:shared:data` 和 `:feature:{agent,campus,game,home}`，没有网页端目标。

**组件库**：通用控件、玻璃和转场在 [compose-dzhz-ui](https://github.com/xjtu-dzhz/compose-dzhz-ui)，以子模块引入。修改控件请先在组件库合入，再回到盒子更新子模块。需要同时改两边时，在 `local.properties` 写 `dzhz.ui.dir=本机的库目录`。

**邮件库**：邮件解析和收发在 [kmp-email](https://github.com/xjtu-dzhz/kmp-email)，同样以子模块引入，本机目录写 `kmp.email.dir`。换个学校、换个应用也会遇到的问题在库里修，绑定、页面和提示在 `:feature:mail` 修。

### 数据

- **缓存**：可以重新取得的内容。课表、成绩等存在 `DataCache`（安卓）或 `schedule_cache`（其他平台）里的，更新应用时由 `UpgradeCaches` 清空，不需要兼容旧格式；图片、校历、图书馆平面图等其他缓存不会清空，改变格式时须处理旧文件。
- **记录**：用户产生或无法重新取得的内容，**严禁**放进缓存。默认用 `keyValueStore` 保存；安卓上持续增长、逐条修改的数据用 `RecordStorage`；大段内容和图片存为文件。
- 修改记录的存储格式**必须**兼容旧数据，并附升级测试。
- 新增存储须按账号隔离，并在 `ArchiveRegistry`（存档与同步）和 `AccountPreferences`（删除账号时清理）中登记。

### 文案与静态内容

- 界面文案**必须**国际化，**严禁**在代码中写死。中文写入模块的 `l10n/zh-CN.json`，英文写入 `en.json`，两者同时提供且参数一致，以 `XxxStrings.current.键名` 读取。译法不确定时在英文后加 `(?)`。
- 解析关键字、日志等不面向用户的中文，在行尾标 `// l10n-ignore`。`L10nGuardTest` 中尚未迁移的模块，新增文案同样写入 `l10n`。
- 界面文案**必须**使用简洁、准确的书面语。**严禁**使用套话、网络用语和刻意卖萌的语气，**严禁**评判用户，或预设其家庭、感情、经济状况和情绪。
- 没有可靠来源的事实**严禁**写入界面。
- 已有文案读来通顺的，不因风格单独改写。
- 大段文字和静态数据放成单独的文件，见 [`docs/bundled-content.md`](docs/bundled-content.md)。
- 界面写法见 [`docs/ui-guidelines.md`](docs/ui-guidelines.md)。

## 6. 凭据与本地文件

参与开发不需要任何密钥。以下文件按需放在仓库根目录，已被 `.gitignore` 忽略：

| 文件 | 用途 | 缺少时 |
|---|---|---|
| `local.properties` | 本机的 SDK 路径、组件库目录 | 使用默认配置 |
| `feedback.properties`、`leaderboard.properties` | 联调反馈或排行榜后端时，用 `baseUrl` 指定服务地址 | 使用线上地址 |
| `release.jks`、`keystore.properties` | 官方签名，仅维护者持有 | 不使用官方签名 |

- **严禁**提交签名文件和任何凭据。唯一的例外是特意公开的测试签名 `app/pr-test.keystore`，只用于 PR 测试包。
- 新增本地配置时，同时更新 `.gitignore` 和上表。示例中**严禁**写真实凭据。
- 构建产物和安装包不入库。

## 7. 文档

- 改动涉及文档中写到的行为、接口、路径、命令或数值时，**必须**在同一个 PR 中更新文档，**严禁**留到以后处理。提交前用改动的类名、文件名或参数名搜索 `*.md`，确认没有遗漏。
- 规则变更时，对应的 CI 检查、测试或脚本**必须**在同一个 PR 中修改。两者不一致时以本文为准。
- 文档只写现状与约束，同一条规则只写一处，过时内容直接删除。新增文档须列入下表。

| 文档 | 内容 |
|---|---|
| **安装** | |
| [`docs/install.md`](docs/install.md) | macOS 首次打开、桌面端经代理访问校园网、核对安装包 |
| [`docs/ios.md`](docs/ios.md) | 在 iPhone、iPad 上安装 |
| **发版与各平台** | |
| [`docs/release.md`](docs/release.md) | 版本号、发版步骤、渠道、PR 测试包 |
| [`docs/mobile-shell.md`](docs/mobile-shell.md) | 新页面的登记位置、手机外壳、平台接口 |
| [`docs/desktop.md`](docs/desktop.md) | 桌面端的打包、凭据存储、更新与提醒 |
| [`docs/web.md`](docs/web.md)、[`docs/api-contract.md`](docs/api-contract.md) | 网页端的部署、`/api/*` 接口 |
| [`iosApp/README.md`](iosApp/README.md) | iOS 端的运行方式与代码位置 |
| [`harmony/README.md`](harmony/README.md)、[`harmony/RELEASE.md`](harmony/RELEASE.md) | 鸿蒙端的构建、签名与上架 |
| **界面与内容** | |
| [`docs/ui-guidelines.md`](docs/ui-guidelines.md) | 首页、页面、隐私遮挡与提示的约定 |
| [`docs/themes.md`](docs/themes.md) | 主题包的格式与制作 |
| [`docs/bundled-content.md`](docs/bundled-content.md) | 校园指南等随包文本 |
| [`docs/one-take-sharedview-kit.md`](docs/one-take-sharedview-kit.md) | 一镜到底（安卓实验功能） |
| **功能** | |
| [`docs/pidai.md`](docs/pidai.md)、[`docs/pidai-rive.md`](docs/pidai-rive.md) | 小岱的对话循环、工具与模型接口，骨骼角色 |
| [`docs/plugins.md`](docs/plugins.md) | 插件的格式、接口、市场与安全模型 |
| [`docs/archive-format.md`](docs/archive-format.md) | 存档格式与 WebDAV 同步 |
| [`docs/library-plan.md`](docs/library-plan.md) | 图书馆座位图的数据与画法 |
| [`docs/campus-sports.md`](docs/campus-sports.md) | 校园体育的接口、计分与写入安全 |
| **AI 辅助开发** | |
| [`skills/`](skills) | 主题制作、界面审查、鸿蒙开发的 Skill |
