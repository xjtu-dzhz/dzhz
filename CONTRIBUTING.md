# 开发规范

本文件是岱宗盒子（XJTU ToolBox）的开发规范，面向所有向本仓库提交代码、构建安装包或参与发版的开发者。

规范中的「必须」「不得」为强制要求；「应当」「建议」为默认做法，偏离时应当在 PR 中说明理由。

本文件与代码一起接受版本管理。修改规范本身也需要通过 PR，并在同一个 PR 中同步修改负责执行该规则的 CI 检查、单元测试或脚本。

---

## 1. 版本号

- 正式版 `X.Y.Z`，测试版 `X.Y.Z-beta.N`，开发版 `X.Y.Z-dev.N`。后缀由 CI 生成，不得手写。
- 普通 PR 不改版本号。有用户可见的改动时，更新 `shared/model/src/commonMain/resources/content/changelog.json` 里当前版本的条目。
- 合入 `dev` 会自动发布一个开发版。不需要出包时在 PR 标题里加 `[skip dev]`；测试和检查照常运行，不得用它绕过检查。
- 版本号怎么定、发版和热修复的步骤见 [`docs/release.md`](docs/release.md)。

---

## 2. 分支与发布

| 分支 | 用途 | CI 行为 |
|---|---|---|
| `main` | 正式发布分支 | 构建正式版，创建 `vX.Y.Z` Release，更新正式渠道 |
| `dev` | 日常集成分支 | 每次推送发布开发版（head commit 带 `[skip dev]` 时只跑检查）；测试版由 `beta-sync` 定时发布 |
| `feat/*`、`fix/*`、`chore/*` 等 | 功能与修复分支 | 通过 PR 合回 `dev` |

- 功能与修复分支从 `dev` 拉出，默认合回 `dev`；只有发版时才把 `dev` 合入 `main`。
- 应用内公告（含投票）统一在 `dzhz-server` 管理后台 `https://admin.dzhz.top/announcements` 创建、编辑、发布和下线；`announce` 分支的 `bulletin.json` 是服务端为旧版 App 自动导出的兼容产物，不要手改或再用讨论区发公告。
- 不得直接向 `main` 推送日常开发提交；紧急热修复也应当通过分支与 PR 完成。
- 进 `main` 的 PR 只收 `dev`、`hotfix/*` 和只改 `.github/` 的 `ci/*`，由 `main-guard` 检查。
- `main` 上的独有提交当天合回 `dev`；暂时合不了的开 Issue 记录原因。
- 讨论区命令、插件市场、投票统计的实现在 [`xjtu-dzhz/automation`](https://github.com/xjtu-dzhz/automation)，本仓库只留事件入口，按 SHA 固定。改实现去那边，再更新入口的 SHA；应用内公告不再走 `automation`。
- 渠道、止血和分发见 [`docs/release.md`](docs/release.md)。

### 2.1 应用内公告

- 标题不超过 20 字，正文不超过 120 字；详细内容发布于社区，公告附链接。
- 「重要」：影响使用、账号或数据安全，或需用户限期操作。
- 「必须更新」：旧版本无法正常使用或存在安全问题，停用原有更新渠道或服务，或版本有特别重大的改进。因重大改进使用的，须经开发组商定。
- 其他公告使用「通知」；面向开发者的内容发布于社区。
- 除「必须更新」外，均须设置截止时间，一般为 7 天，最长 30 天。
- 同一时间「重要」公告不超过 2 条。
- 发布前须在手机上预览，并由另一名成员复核。
- 下线公告不会清除用户已收到的副本，它仍留在「历史通知」里。要撤回已发出的内容，公告源须持续返回该 ID 并标 `active: false`，客户端下次刷新时删除。

## 3. 提交与 PR

- 提交信息使用 Conventional Commits 风格：`feat(scope): ...`、`fix(scope): ...`、`refactor(scope): ...`、`chore(scope): ...`、`docs: ...`、`test: ...`、`ci: ...`。
- `scope` 使用模块名或功能名，例如 `home`、`schedule`、`update`、`ci`；没有明确范围时可以省略。
- 一个提交只做一件事。格式化、重命名与行为修改尽量分开，便于 review 和回滚。
- 只改 `.github/**`、文档的提交推到 `main` 不会触发正式版构建（`build.yml` 有 paths-ignore），不需要靠 `[skip ci]` 防重发。
- GitHub 的定时（`schedule`）是尽力而为：整点最挤，常晚几小时甚至整次丢掉，cron 分钟别用 0 / 30。要紧的任务别只靠定时，留着 `workflow_dispatch` 手动补跑。
- PR 描述应当说明：改了什么、为什么改、如何验证（命令、测试结果、必要的截图或录屏）。
- 涉及 UI 的改动应当附截图或录屏；涉及更新与发版的改动应当说明版本号与升级路径。
- 不得在提交、Issue、PR 或截图中包含账号、密码、Cookie、API Key、签名口令或其他凭据。

合并前真机检验：

- 涉及 Android 应用运行或界面的 PR，**应当**在最终确认合并前安装本 PR 最新且 `gate` 通过的 CI 构建包，在真机上完整走一遍改动涉及的流程；确有困难（如缺少特定系统环境或校内网络环境）时，至少安装检查相关界面与基础功能可正常打开不崩溃，并在 PR 中注明未覆盖项与原因。
- 获取包时使用本 PR 最新 CI 构建包（如 Actions 运行产物或后续直链 / PR 更新渠道）。PR Gate 只产出 Android 的「岱宗盒子 PR」（包名 `com.xjtu.toolbox.pr`，Debug 编译、公开的测试签名，与正式版 / beta / Dev 数据隔离；在 Dev 应用的开发者选项里可以直接装，见 [`docs/release.md`](docs/release.md)，未开 R8；R8 混淆与资源收缩问题仍由发版前的 `release` 变体测试版兜底），不为每个 PR 全平台打包。草稿 PR 默认不出包，需贴 `ci/apk` 标签。
- 无安卓真机兜底：PR 作者没有安卓真机时，可先使用 **Android 模拟器**安装本 PR 最新 CI 构建包自验改动涉及的界面与流程（在「机型 / 系统」处注明为模拟器及系统版本），同时在 PR 中 `@xjtu-dzhz/dzhz-dev` 或请合并人 / 有真机的协作者下载该 PR 最新 CI 包完成真机代验。
- 豁免范围与非 Android 端：纯文档（`*.md`、`docs/**`，不含打进包的 `resources/content/`）、Issue / Discussion 模板、非构建类脚本与非构建 workflow、仅 `server/` / `desktop/` / `web/` 改动、仅单元测试（`*Test.kt`）、纯注释、仅改 `pr-gate.yml` / `build.yml` 且不影响应用代码，以及公共层中仅限 `jvmMain` / `wasmJsMain`（不影响 Android）的改动可豁免 Android 真机检验；依赖升级与影响打包的 Gradle 构建脚本改动仍需真机启动检查。涉及桌面端、Web 等非 Android 平台特有代码时，按需由对应环境的开发者拉取分支或本地构建验证即可。
- 仅在 CI 排队、故障或下载受阻时允许例外改用本地构建包替代，并在 PR 中注明原因。
- 证据要求：勾选 PR 模板并填写「机型 / 系统」（使用模拟器自验时注明模拟器及系统版本）；涉及 UI 改动所附的截图 / 录屏尽量来自该 CI 构建包。
- 责任人与复测：合并前原则上由 PR 作者自验（无安卓真机时可按上述兜底由模拟器自验 + 协作者/合并人真机代验），且合并人需确认已有一方在真机上验过；合并前修 review 意见推新 commit 后，若影响运行逻辑应当基于新 CI 包复测。

Review 与合并：

- 第一轮 review 意见都要回应：要么修改，要么说明为什么不改。
- 第二轮起只修真问题：会导致行为出错、崩溃、丢数据或有安全隐患的才改；Minor、Trivial、架构建议、代码风格这类回一句「这个 PR 不处理」即可，觉得值得做就另开 Issue 记录。
- 代码风格检查不作为合并门槛：复杂度、多余括号之类，CodeFactor 标红也不挡合并。
- 满足三个条件即可合并：编译和测试通过，review 走完一轮，以及适用 PR 已完成合并前真机检验（豁免项除外）。
- CodeRabbit 仅在开 PR 时自动审一次（配置见根目录 `.coderabbit.yaml`），后续推送不再自动重审，也不把 PR 标为「要求修改」；需要重审时评论 `@coderabbitai review` 手动触发。回应首轮意见后，PR 作者也可以尝试新建一条仅含 `@coderabbitai approve` 的顶层评论关闭其评审讨论（是否允许触发与提交审批取决于仓库配置，不会自动合并 PR，也不会绕过 GitHub 的其他合并要求）。

## 4. 构建、测试与模块边界

- 本地环境：JDK 21、Android SDK 37。首次构建（Windows 把 `./gradlew` 换成 `gradlew.bat`）：

  ```bash
  git clone --recurse-submodules https://github.com/xjtu-dzhz/dzhz.git
  cd dzhz
  ./gradlew :app:assembleDebug   # 产物在 app/build/outputs/apk/debug/
  ```

- 桌面安装包只能在对应系统上打，见 [`docs/desktop.md`](docs/desktop.md)。
- `assembleRelease` 在没有签名配置时生成未签名的包。要签名，用环境变量 `KEYSTORE_PATH`、`STORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`，或在本地放 `release.jks` 与 `keystore.properties`。
- 提交 PR 前至少运行与改动相关的单元测试；涉及构建配置时，再跑一次 `assemblePreview` 或 `minifyReleaseWithR8`。App 模块的基线命令是：

  ```bash
  ./gradlew :app:testDebugUnitTest
  ```

- CI 会运行 `pr-gate`：按模块依赖找出这次改动影响到的模块，它们的编译和测试都要通过；对不上模块的改动（根构建脚本、版本目录等）跑全量。依赖关系从 Gradle 脚本里读，新增模块不用改 CI；要强制全量就贴 `ci/full` 标签。不要把 Android/JVM 专属依赖带进 `:core` 的 `commonMain`。
- 扫描全仓库源码的规则检查在 [`guard/`](guard)，它是独立构建，不依赖业务模块，改了代码的 PR 都会跑，本地用 `./gradlew -p guard test`。新增一条就在里面加一个 `*GuardTest`：用 `Repo` 取源码，用 `KotlinText` 分清代码、注释和字符串；附一条「检查本身认得出违规写法」的用例；例外写进名单并注明原因，名单里用不上的条目会报错。只看一个模块自己的检查仍放在那个模块里。
- `String.format`、`toSortedMap`、`java.time`、`Dispatchers.IO` 在 JVM 上能编译、在 wasmJs 上不能，只看 import 查不出来。改共享层后应当真编一次 wasmJs，例如 `./gradlew :shared:model:compileKotlinWasmJs :feature:home:compileKotlinWasmJs`。
- 共享层（`:shared:{model,navigation,designsystem,network}`、`:feature:*`、`:core`）同时有 iOS 目标（`iosArm64`、`iosSimulatorArm64`）。新增 `expect` 时要在 `iosMain` 补 `actual`，暂时做不了的可以先 `TODO()` 或返回空值并写明原因。iOS 的 klib 在 Windows、Linux 上也能编，例如 `./gradlew :shared:model:compileKotlinIosArm64`；链接与运行要在 Mac 上，见 [`iosApp/README.md`](iosApp/README.md)。`pr-gate` 会把公共层编译到 `iosArm64`，编不过不能合并；链接、模拟器测试和启动验证在 `iOS Build`，只在 iOS 自己的文件变动或手动触发时运行。
- 只做 Android 的开发者可以在用户级 `~/.gradle/gradle.properties`（不进仓库）写 `toolbox.ios=false` 关掉 iOS 目标，省去 Kotlin/Native 工具链下载与同步时间；不得在仓库根的 `gradle.properties` 或 CI 里关掉它。
- 修改桌面端时运行 `./gradlew :desktop:test`；涉及安装包时确认 `desktopPackageVersion` 已同步。

新功能写在哪：

- 新功能**必须**写在公共层（`commonMain`），包括页面、ViewModel、取数和解析、文案、各种判断规则。写在 `app` 里的功能只有 Android 能用，桌面、Web、鸿蒙和 iOS 都要等人再搬一遍；
- 只有必须调各端私有接口的部分才写在 `app` 或 `androidMain`：弹通知、定时唤醒、后台任务，读写系统日历、定位、蓝牙、相机、录音，桌面小组件，以及应用内更新、一镜到底、自动勿扰这类 Android 才有的功能；
- 用到这些接口时，也只把调系统的部分留在 Android。什么时候提醒、提醒什么这类规则写在公共层，留接口给各端实现；
- 需要直连学校的功能代码照旧放 `:data`（见下方模块说明）；
- 公共层不加没有鸿蒙（`ohosArm64`）版本的库，也不用 Compose 1.13 才有的接口：鸿蒙端直接编译公共层源码，目前是 Compose 1.12；
- PR 往 `app` 加了新文件的，必须在描述里说明为什么不能放公共层；
- 加新页面要在各端登记，位置见 [`docs/mobile-shell.md`](docs/mobile-shell.md#加一个页面)。

模块依赖方向：

- `:feature:*` 只依赖 `:shared:{model,navigation,designsystem,network}`，功能模块之间不得互相依赖。例外有两个。`:feature:agent-rive` 是 `:feature:agent` 里骨骼角色的画法，依赖后者，只由 `:app`、`:desktop`、`:web` 引用，`:core` 和 `:server` 不引用（免得把原生库带进去）。`:feature:termreport` 是学期手账和年度手账，要把校园卡、小游戏、小岱、首页的数据放在一起算，所以依赖那几个功能模块和 `:shared:data`；没有 wasmJs 目标；
- 功能模块要的数据接口（`*Source`、`AgentTransport` 等）放 `:shared:model`，因为 `:shared:data` 没有 wasmJs 目标；实现由各平台壳注入（Android、桌面用 `:shared:data`，Web 用 `:shared:network` 的 serve 客户端，iOS 用 `:shared:data` 的 Ktor 实现）；
- 界面文案写在模块的 `l10n/zh-CN.json` 和同目录的 `en.json`，构建时生成 `XxxStrings`，页面里用 `XxxStrings.current.键名`；参数写成 `{name}`，两种语言的参数要一致。译法拿不准的在英文后面加 `(?)`。不用翻译的中文（解析学校页面的关键字、只给模型或日志看的文字）在行尾写 `// l10n-ignore`，`L10nGuardTest` 会查；
- 大段文字和静态数据放成单独的文件，不写成 Kotlin 字符串，见 [`docs/bundled-content.md`](docs/bundled-content.md)；
- 搜索框做本地过滤时用 `String.matchesSearch`（`io.github.xjtudzhz.pinyin`，拼音、首字母都能搜），不再各写 `contains(query, ignoreCase = true)`；只用在名称、标题这类短字段上，正文、描述仍用 `contains`（长文里拼音前缀几乎处处命中）。要按匹配程度排序的列表用 `:shared:model` 的 `searchRanked`（原文 < 全拼 < 首字母）。注意空查询两者都算搜不到，空查询显示什么由调用方先判断。它来自另开的 [xjtu-dzhz/kmp-pinyin](https://github.com/xjtu-dzhz/kmp-pinyin)，暂时 vendor 在 `:thirdparty:pinyin`、经 `:shared:model` 的 `api` 带给各模块；要改匹配规则先改上游再同步过来（见 `thirdparty/pinyin/README.md`）；
- `:core` 只放各端共用的应用壳（`shell/`；手机端再往上一层是 `main/`、`nav/`，见 [`docs/mobile-shell.md`](docs/mobile-shell.md)）与演示模式（`demo/`），不放功能代码；
- `:data` 放同时用到 `:shared:data` 和功能模块的代码，例如后台提醒检查、小岱工具层、学辅资料页、学期手账的联网取数。目标是 jvm、android 和 iOS，网页端用不到：不依赖平台的放 `commonMain`，用到 OkHttp、`java.*` 的放 `jvmAndAndroidMain`；只依赖其中一边的代码仍应放进 `:feature:*` 或 `:shared:*`；
- `:ios` 是 iOS 壳，依赖 `:core`、`:shared:data`、`:data` 与 `:feature:termreport`，在手机上直连学校，不连 `:server`；取数用 `ktorMain` 的公共代码，经 `shared/data/src/iosMain` 的 `campus` 包给 `:ios` 用；
- 通用控件、玻璃、转场和卡片板在独立的组件库 [compose-dzhz-ui](https://github.com/xjtu-dzhz/compose-dzhz-ui)，盒子经子模块 `thirdparty/compose-dzhz-ui` 直接引源码。首次拉取后执行 `git submodule update --init`。改控件先改库，合入后在盒子里把子模块更新到新提交；同时改两边时在 `local.properties` 写 `dzhz.ui.dir=本机的库目录`；`:shared:designsystem` 只留盒子自己的（主题包、课程颜色、小岱卡片、GitHub 帖子）；
- 不得提交构建产物、APK/AAB、`build/` 目录、签名文件或本地配置。唯一的例外是 `app/pr-test.keystore`：它是故意公开的测试签名，只签 PR 测试包。

## 5. 凭据与本地文件

以下文件已被 `.gitignore` 忽略，只能存在于本地或 CI Secrets，不得提交：

- `release.jks`、`keystore.properties`；
- `feedback.properties`；
- `leaderboard.properties`（线上小游戏排行榜服务端在独立仓库 `Guochaoo/dzhz-server` 部署，审核 AK 走 `wrangler secret`，扩展词表走 `BANNED_EXTRA`）；
- `local.properties`。

需要新增本地配置时，应当同时更新 `.gitignore`，并在文档中说明配置项与获取方式；不要把真实凭据写进示例。

## 6. 规范维护

- 本文件是开发规范的唯一入口。新增规则直接追加到对应章节，不要在多个文档里维护互相矛盾的副本。
- 修改规则时，必须在同一个 PR 中更新负责执行该规则的 CI 检查、单元测试或脚本。规则与实现不一致时，以本文件为准，并尽快修正实现。
- 模块专属的设计与实现细节放在 `docs/` 下，只写现行行为与约束，不写开发过程记录；过时内容直接删除。

| 文档 | 内容 |
|---|---|
| [`docs/release.md`](docs/release.md) | 版本号、发版步骤、渠道、止血、分发、PR 测试包 |
| [`docs/desktop.md`](docs/desktop.md) | 桌面端打包、CI、凭据存储 |
| [`docs/api-contract.md`](docs/api-contract.md) | serve 模式运行方式与 `/api/*` 契约 |
| [`docs/archive-format.md`](docs/archive-format.md) | 三端通用的存档格式 |
| [`docs/pidai.md`](docs/pidai.md) | 小岱：中断、结果卡、读文档、语音输入、MCP |
| [`docs/pidai-rive.md`](docs/pidai-rive.md) | 小岱的骨骼角色：怎么登记、素材属性、怎么加一只 |
| [`docs/plugins.md`](docs/plugins.md) | 插件：包格式、API、跨端能力、市场与订阅 |
| [`docs/mobile-shell.md`](docs/mobile-shell.md) | 手机外壳：安卓、iOS、鸿蒙共用哪些，各端要接什么 |
| [`docs/one-take-sharedview-kit.md`](docs/one-take-sharedview-kit.md) | 安卓实验功能「一镜到底」，默认关闭 |
| [`docs/themes.md`](docs/themes.md) | 主题包：格式、能换什么、怎么出图看效果 |
| [`docs/ui-guidelines.md`](docs/ui-guidelines.md) | 界面约定：刻度、颜色、页面骨架、控件怎么选、玻璃件 |
| [`docs/campus-sports.md`](docs/campus-sports.md) | Android 校园体育的接口、缓存和办理边界 |
| [`docs/library-plan.md`](docs/library-plan.md) | 图书馆座位图：标注数据、工具、画法 |
| [`docs/bundled-content.md`](docs/bundled-content.md) | 随包带的文本（校园指南等）：放哪、怎么读、各端怎么带 |
| [`docs/android-record-storage.md`](docs/android-record-storage.md) | 安卓业务记录的存储、迁移与回退 |
| [`docs/install.md`](docs/install.md) | 面向用户：macOS 首次打开、桌面端走代理、核对安装包签名 |
| [`docs/ios.md`](docs/ios.md) | 在 iPhone、iPad 上安装 |
| [`iosApp/README.md`](iosApp/README.md) | iOS 端：现状、运行方式、代码位置、开发提示 |
