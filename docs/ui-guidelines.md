# 界面约定

控件的选择、用法，以及颜色、字号和圆角，以组件库 [compose-dzhz-ui](https://github.com/xjtu-dzhz/compose-dzhz-ui) 的[设计原则](https://xjtu-dzhz.github.io/compose-dzhz-ui/guide/design)、[主题](https://xjtu-dzhz.github.io/compose-dzhz-ui/guide/theme)和各控件页为准。本文只写盒子特有的约定。审查界面时使用 [`skills/dzhz-ui-review`](../skills/dzhz-ui-review/SKILL.md)。

## 控件与颜色

- 优先使用组件库的控件，**严禁**引入 MIUIX 和 Material 的控件。图标优先用 `SoftIcons`，其次用 `androidx.compose.material.icons`。
- 控件本身的问题在组件库修复，合入后更新子模块，不在页面中覆盖、改尺寸或特判。数据或排版的问题在盒子修复。
- 弹层使用组件库的 `RoundDialog`、`RoundSheet`、`ElementSheet` 和 `OverlayLayer`，不直接使用系统的 `Dialog`、`Popup`。扫码、播放器等需要独立窗口的除外。
- 弹层内容可能超过一屏时，只让正文滚动，按钮留在滚动区外面，写法见 `FeedbackPromptSheet`。
- 确认框的说明写在 `summary`，不可恢复的操作用 `danger = true`。删除的标题写「删除 X？」，并说明无法恢复；退出账号统一为「退出当前账号？」和「退出登录」。
- 由胶囊或小按钮打开的菜单用 `MenuMorph.FromTab`，整行的设置项用 `FromRow`。长按列表项用 `PreviewMenu`。
- 颜色、字号和圆角不写死数值。卡片底色用 `AppCardColor`，卡片内再套一层用 `AppInsetColor`，功能入口的分组色用 `serviceColor(key)`。头像底色、书封渐变、奖牌、小游戏皮肤和海报等装饰性颜色可以写色值，但须集中定义。
- 课表格子中的紧凑标签使用 `CompactTypography`（10sp），是字号的唯一例外。

## 主线组合

新功能、视觉调整和截图验收以**卡片组首页 + 悬浮底栏 + 默认五格底栏**为准。

经典首页、经典底栏和自定义底栏格数只保证功能完整、不崩溃、不错位，不单独设计。两种首页共用的头部（`HomeHead.kt`）和外观弹窗只写一份。

## 首页大卡放什么

大卡的外观与交互由组件库的 `HeadCard` 提供，本节只规定显示什么内容。

大卡（`HomeHead.kt`）只显示接下来最先发生的一件事。取舍规则在 `HomeHeadlines.of`（`feature/home/.../HomeHeadline.kt`），各平台共用，页面和平台代码中不另作判断。

| 内容 | 比较的时间 |
|---|---|
| 课、自建日程 | 开始时间 |
| 待办 | 截止时间 |
| 考试 | 开考时间，只有日期的不显示 |
| 自习的教室（「我坐这儿」） | 该教室下一节课的开始时间 |

- 时间早的优先；时间相同时优先显示用户自己的课。登录、同步课表等提示始终优先。
- 没有确切时间的不显示在大卡，例如没有截止时间的待办、之后没有课或未取得课表的教室。不使用「不知道」等占位文字。
- 学校的待办只显示学校提供的截止时间，没有则不写。「没设截止时间」仅用于用户自建的待办，也只有自建待办可以修改截止时间。
- 已过截止的待办不占大卡下方的一行，只在右侧显示「N 件逾期」，没有其他内容时才显示。
- 未显示在大卡的待办和考试，放入大卡下方的一行和展开列表；教室除外，空闲教室页已有对应的卡片。

新功能需要显示在首页时，按类型选择位置：

| 类型 | 位置 |
|---|---|
| 需要用户办理，办完可以划掉 | 待办（`InboxStore`），大卡和小行会自动读取 |
| 当前状态，到时间即失效 | 不放入待办。有确切时间的，在 `HomeHeadlines.of` 中新增一种，一起比较时间 |
| 建议 | `hint`，只显示在小行 |

待办的更新规则：

- 每一类待办只有一处写入（如 `CouponStatus`、`JudgeStatus`、`OwnInbox.publishLibrary`、`LmsDueStore`），每次给出这一类当前的全部待办，由 `InboxStore.setTodos` 整类替换：上次有、这次没有、又未过期的算办完。取数失败时**严禁**写入。
- 在盒子里能办的，页面查到结果就走这一处写入，不等首页定时刷新。在网页里办的，由 `InboxSource.recheck` 在用户返回待办页时重查那一类。
- 同一件事的 `id` 必须固定，不随数量、文案变化。
- 标题写的是「没办」的，须同时给出办完后的说法（`doneTitle`）。

新增类型时，在 `HomeHeadlineTest` 中补上更早、更晚、同时、过期和没有时间五种情况。读取账号数据的，演示账号**严禁**读到真实账号的数据。

## 页面

新页面参照以下样板页：

| 样板页 | 参考内容 |
|---|---|
| `feature/attendance/.../AttendanceScreen.kt` | 列表、下拉刷新、顶栏下的分段条、对话框 |
| `feature/settings/.../SettingsScreen.kt` | 设置行、底部面板 |
| `feature/campus/.../card/CampusCardScreen.kt` | 顶栏菜单（`actions`）、多列表页 |

- 页面使用 [`PageScaffold`](https://xjtu-dzhz.github.io/compose-dzhz-ui/components/page-scaffold)，主列表使用 [`PageList`](https://xjtu-dzhz.github.io/compose-dzhz-ui/components/page-list)。自行使用 `LazyColumn`、`LazyVerticalGrid` 时，须调用 `ReportScrollPosition`，由 `ScrollReportGuardTest` 检查。
- 页面里自己管的下一级（二级设置、列表点进详情），用组件库的 [`PageLevelContent`](https://xjtu-dzhz.github.io/compose-dzhz-ui/components/page-level)、`SharedAnimatedContent`，逐层进入的分类和文件夹用 [`AppDrillContent`](https://xjtu-dzhz.github.io/compose-dzhz-ui/components/switch-content)。**不要**用开关直接换掉整页，否则打开时没有滑动，返回手势也不跟手，由 `PageSwitchGuardTest` 检查。下一级里不再另写 `BackHandler`，它会拦下返回手势。视频和网页占满整屏的除外。
- 固定在顶栏下方的搜索框、分类条和切换条放入 `bottomContent`，否则滚动时会被顶栏的模糊遮住。正文全部位于顶栏下方、不会滚到顶栏后面的页面，用 `BelowTopBar` 包住。
- 边输入边显示结果、搜索框不随列表滚动的页面，在列表前调用 `SearchFromTop`：更换搜索词后从顶部开始显示，同一搜索词的结果更新时不改变用户的滚动位置。
- 本地过滤名称、标题等短字段用 `String.matchesSearch`，支持拼音和首字母；正文和描述用 `contains`。需要按匹配程度排序时用 `searchRanked`。两者对空查询都返回无结果，由调用方决定显示内容。匹配规则来自 [kmp-pinyin](https://github.com/xjtu-dzhz/kmp-pinyin)，修改须先提交到该仓库。
- 在 `forEach`、`repeat` 循环里显示内容时，不同情况写成 `if / else`。显示了内容或 `remember` 之后再 `return@forEach`，Compose 1.13 重组时会崩溃（[#1567](https://github.com/xjtu-dzhz/dzhz/issues/1567)）；需要跳过的项在循环开头就返回。由 `EarlyReturnGuardTest` 检查。
- 列表中每项各有一个操作时，只有当前可用的一项直接显示按钮，其余在展开后显示，放在展开内容的最上方。选定后原处只保留标记，修改和取消集中在列表最前面的卡片中。

## 隐私遮挡

- 用组件库的 [`PrivateContent`](https://xjtu-dzhz.github.io/compose-dzhz-ui/components/privacy-veil) 遮挡。余额和成绩的类别为 `PrivateThings.Amounts`，手机号和证件号为 `PrivateThings.Identity`。
- `color` 传中性色，**严禁**使用分数档位等会透露内容的颜色。
- 余额和成绩的开关只通过 `PrivateThings.hidesAmounts` 修改，桌面小组件才会刷新。小组件中的金额使用 `BalanceCard.money`、`BalanceCard.meal`，并传入 `hidden`。

## 加载、空白与提示

加载、空白、出错和未开放使用组件库的[页面状态](https://xjtu-dzhz.github.io/compose-dzhz-ui/components/page-states)，不自行拼接图标和文字，由 `PageStateGuardTest` 检查。确有理由的例外列入该测试的名单并注明原因。

- 打开过的页面用 `savedPages(source)` 先显示上次的数据，再获取新数据，副标题用 `savedSubtitle`。更新期间副标题不变，更新失败时才注明数据的时间。
- 只保存过时后不影响使用的数据。座位、余量和付款码**严禁**保存；操作按钮须等新数据返回后再启用。演示数据源实现 `DemoData`。
- 因筛选而没有结果时，在 `EmptyState` 的 `action` 中提供「查看全部」。
- 相机、蓝牙、日历等系统权限使用 `rememberPermissionGate`，各平台只实现 `SystemPermission`。被拒绝后，按钮文字和操作取自 `resolveText` 和 `resolve`。
- 短提示使用 `showBriefMessage`，失败使用 `showFailure`，可撤销的操作完成后使用 `showUndo`。不使用系统 Toast。
- 主题可以提供 `AppSkin` 的 `loader`、`empty`、`error` 和 `closed` 图片，缺少时使用默认图，`closed` 缺少时使用 `empty`。

## 玻璃件

使用前先读组件库的[玻璃](https://xjtu-dzhz.github.io/compose-dzhz-ui/guide/glass)。`GlassHostGuardTest` 检查玻璃件外层的透明度、缩放、模糊和裁切，但只能发现同一函数内的写法。跨函数传入的内容、先存入局部变量的修饰符，以及在别处定义的具名转场无法检出，须自行核对。
