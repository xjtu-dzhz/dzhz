# 校园体育原生接入

Android 从原「体测查询」入口进入「校园体育」。沿用 `AppRoute.Fitness` 和 `fitness`
业务会话，原来的首页体测摘要、小岱查询、学期总结及桌面/Web 体测成绩页不改取数合同。

## 功能范围

| 分区 | 原生支持 |
| --- | --- |
| 体育课程 | 我的课程、按学期查看、当学期课程、下学期预选、收藏列表、课程详情、学校允许的选退课、收藏/取消收藏、课程总分和加权分项 |
| 乐跑 | 西交定制的学期成绩、A/B 类统计和月/日记录、免跑状态、折算成绩、14 周计次日历与达标预测、学校规则 |
| 体质测试 | 八项功能菜单；原生公告列表/正文/附件入口、预约办理、各学年成绩及分项历史、免测/缓测申请和图片材料/申请记录/撤销、学校毕业分数、体测二维码、评分标准可视化及附加分试算 |

补测查询保留外链图标，打开学校动态下发的正式页面，
尚未实现其原生数据解析。不猜测补测资格，也不把课程评分标准当作体测评分标准。
评分标准本地可用，不依赖学校菜单加载；其他项目的学校禁用说明优先展示。
外部功能入口重新校验学校菜单后签名，
只允许学校自身 HTTPS 地址携带体育会话参数。

实时乐跑通过内嵌学校 H5 完成定位、打卡、抓拍和提交，应用不再提供原生采集与上传链路。
乐跑排行榜、免跑申请，以及体育课程的签到、请假、作业等子业务不在原生接入范围内。

## 模块分工

- `:shared:model` 的 `CampusSportsModels.kt` 定义模型、`CampusSportsSource` 和不确定写入异常。
- `:shared:data` 的 `CampusSportsApi` 解析学校合同，`CampusSportsHttp` 处理会话、加密与请求。
- Android 的 `sports/` 提供页面、状态缓存及确认交互；没有把 Android 类型引入公共模型。
- 已有 `FitnessSource`、`FitnessApi`、`FitnessScreen` 继续负责体测成绩，不增加桌面/Web 的写入入口。

页面按请求条件保留内存缓存。切换栏目返回时复用缓存；下拉刷新期间继续显示原内容，
失败保留缓存并显示错误及重试入口。顶栏不重复放置刷新按钮。
成功写入后清理相关缓存，写入前发出的旧查询不能重新填回缓存。
缓存、ViewModel 和传输实例均按账号切换代数隔离；旧实例收到切换后响应时丢弃结果。
同一账号重新登录复用 ViewModel；待核对写入另按账号同步保存，页面销毁或进程重建不会解除限制。
会话实例变化时更新 ViewModel 的数据源、作废旧读取并重新刷新，保留导航和待核对日志。

## 乐跑查询界面

原生成绩、记录、学校规则和记录详情沿用 MIUIX 玻璃顶栏与主题色，正文使用统一的
分组标题、行间距与分隔线。成绩页集中展示学期进度、A/B 环形统计、达标预测和每周计次；
A 类采用主题主色，B 类采用语义绿色，图表、图例与记录标识一致。学校原始统计按需展开。
计次图按可用宽度与字体大小调整列数，所选周会保留，深浅色和大字体分别适配。

成绩与记录共用紧凑的学期选择行及学校规则入口；选择当前学期或当前标签不重复请求。
记录默认查看全部，可按 A/B 类和月份组合筛选，按日期倒序并将同月记录集中展示；
无法识别类别的记录仅在「全部」显示。筛选无结果时可一次清除筛选。
有学校详情接口的记录进入详情页；只有月/日汇总的记录打开本地摘要，不发送无效详情请求。
成绩页与记录页分别保留滚动位置，返回规则或详情保留类别和月份，换学期及重新进入模块时重置筛选。

成绩接口失败不再阻断读取记录；有完整缓存时，任一接口刷新失败均保留上次完整快照，
避免混合不同批次的成绩和记录。下拉刷新与记录分页使用独立的加载标识，校对弹窗可直接
进入记录或继续加载剩余记录。查询界面与实时乐跑容器分别维护状态。

## 实时乐跑

实时乐跑只保留内嵌学校 H5 的容器（`SportsRunWebScreen`），原生实时跑步实现
（前台定位服务、加密草稿、轨迹上传与 `stopRunV278` 提交）已于 2026-12-02 移除，
旧版本留下的 `files/sports_run` 草稿在首次进入时自动清理。

**容器行为：** 复用当前体育会话，通过 hash query 把 token 交给学校页面完成登录桥接；
只同步体育主机自身未过期的 Cookie，不导入 CAS、WebVPN 或其他校园服务 Cookie。
首次加载等待账号切换的 WebView 存储清理和 Cookie 安装回调完成；离开时删除本次安装的 Cookie。
存储屏障等待 AndroidX WebKit 的浏览数据删除完成回调，不把框架 `deleteAllData()` 返回视为完成。
失败后重试重新执行清理；当前系统 WebView 不支持完成回调时提示更新，不加载下一账号页面。
默认打开学校乐跑首页，不强制跳转、隐藏学校导航或修改页面的主题、提示和地图控件。
首次加载显示无文字动画；学校正文就绪后通过 `postVisualStateCallback` 确认绘制再显示。
就绪检查不依赖任何插件的样式、替换控件或地图对象。15 秒后仍未完全就绪时，
若学校 DOM 已存在则显示学校页面，否则提供超时重试入口。
外层「乐跑成绩」「乐跑记录」仍由原生实现。

**历史真机验证（2026-12-02，迁移插件前）：** WebView 实际尺寸 1440×2560，学校页面高度链为 640 CSS px；
容器内 `navigator.geolocation.getCurrentPosition` 返回真实定位（精度约 30 米）；
学校页面显示本人成绩，深色模式、1.3 倍字体、返回均正常。地图瓦片保持浅色
（高德底图不随系统深色反转），深色模式用滤镜压暗。单指拖动、双指缩放、
定位与刷新按钮均在真机验证；关闭内置缩放后手势交给地图 SDK。

**可选优化：** 原有优化已迁入 [`plugin/sports-run-ui/`](../plugin/sports-run-ui/README.md)，
通过插件管理安装并单独启用。未安装、停用、卸载或文件校验失败时展示原页面；
不在 App 包中内置或自动安装这份脚本。插件启停下次进入生效，不重载正在跑步的页面。
插件接管浅色/深色两套 CSS 变量与 20dp 圆角，禁用本页的 Dark Reader；
开跑倒计时、「距离过短」确认框、成绩合格标准、「自由打卡」提示均按 App 样式重绘，
关闭状态写在学校站点的 localStorage 里，刷新和重启后不再重复弹出。
非计分时段提示仅在文字变化时更新 DOM，避免观察器自触发。
刷新打卡点仅在未开跑且计时为零时显示，点击时再次检查；活动及尚未结束的跑步不重载页面。

**限制：** 纯 WebView 不具备前台服务能力，锁屏或长时间切后台时网页定位可能被系统挂起，
退出确认弹窗会提示「先结束并保存跑步」；不能承诺熄屏整段计分。

**尚未验证：** 真实跑步的轨迹与学校计分（需人工实跑 2 公里并打满打卡点）、
熄屏/后台长时间定位、学校页面后续改版后的选择器适配。

## 本地可视化

评分标准依据用户于 2026-12-01 提供的截图转录：七项权重合计 100%，等级分界为
60/80/90 分，标准分最高 100 分、附加分最高 20 分。男女生、大一/大二与大三/大四
可切换查看力量及耐力附加分门槛，并输入次数、分秒和可选标准分试算。
截图未提供完整的单项标准分表，因此不推算单项标准分。页面不再跳转学校评分网页，
不复制截图中的广告和小程序二维码。

乐跑按用户规则计算：A 类 × 1 + B 类 × 0.5，目标 40 分，第 1–14 周每周 A/B 合计
最多计入 4 次，未用名额不顺延。学校 `total_score_num` 包含 B 类，先减去
`activity_run_nm` 得到 A 类，避免重复计分；缺少任一统计时不以零补齐。
学期第一周周一按所选乐跑学期映射到日程的学期代码，读取日程同一份学期起点缓存；
缓存缺失时通过日程的教务接口补取并写回。历史学期读取对应学期，不能借用本学期日期。
已删除手动日期入口，也不再读取旧版手动日期配置。无法对应学期或取数失败时显示错误，
不猜测开学时间；账号切换后的旧请求不能写回缓存。

14 周日历按学校月/日记录归周。只有所有日期、次数和类别均可解析且 A/B 合计与成绩
一致，才自动核对本周用额；否则标记记录待核对，按本周剩余 0–4 次显示可用名额范围，
已读取的本周次数会扣减剩余名额上限，避免重复占用每周 4 次额度。
本周已计入次数仅由乐跑记录自动汇总，不提供手动输入；刷新记录成功后重新计算。
日历独立显示已解析周次的 A/B 柱状填充；合计不一致或其他记录无法解析时，保留已知
记录，未知周标记待同步，避免整张日历被清空。日期支持月/日及星期后缀；不根据模糊
文字猜测日期，也不把未知周当成零次。查询携带学校页面的 `name=有效次数`，保留
HTML 文本清理后的日期与次数；支持日期后的星期、时分显示。无法识别的条数和原始日期/
次数字段可在「记录校对」核对；接口返回空明细但成绩非零时明确报错，不再统称「待同步」。
记录的 `val` 也可能是 `1次/2.32公里` 这样的「次数/里程」组合显示。
明细专用解析器只提取 `次` 前的整数计次，不把后面的公里数作为次数；
成绩汇总字段仍使用严格的整数解析。回归测试覆盖此组合格式从接口解析到归周、
本周名额扣减和原生周历填充的链路。
预测分别显示已达标、仍可达标、需核对本周或无法达标；
最高分假设后续全部为 A 类。全部预测仅本地计算，不修改学校记录。

首页按课程、乐跑、体质测试分组展示可搜索宫格，体测页分为预约办理、成绩与标准、
体测服务。沿用成长支持的图标配色、间距、COUI 分类控件、圆角卡片和详情弹窗，
大字体下宫格减少每行列数。卡片和弹窗选择行的点击反馈裁剪在圆角内。
长学期名称放进可换行的选择弹窗；乐跑左侧环形图的圆心显示 A/B 次数及分数，右侧显示
是否可达标、差额和剩余名额，大字体下自动纵向排版。学校原始统计默认收起，
记录按月份分隔，精简重复注释。补测查询维持学校页面入口，暂缓原生接入。
课程详情分为课程信息、上课安排、介绍与办理；预约分为预约信息、测试安排与办理，
免测表单分为申请信息、项目和图片材料。各页沿用成长支持的分类标题、图标和分隔信息行。
服务目录按子模块提供统一入口：乐跑默认「乐跑成绩」，课程默认「我的课程」，
不再以目录快捷项直接打开第二个及后续标签。重新进入模块会重置其标签与筛选状态；
模块内切换、查看详情后返回保留当前选择，目录的搜索条件与数据缓存继续保留。
同一模块的标签/学期切换保留同一个页面框架、顶栏采样层和 COUI 分类栏，
采用与成长支持相同的局部内容更新及骨架占位，避免整页卸载造成的闪跳。
乐跑成绩与记录共享一份学期快照，切换不重复请求；刷新和加载更多同步更新两栏。
刷新时若明细读取失败或学校返回空明细但成绩已有计次，保留同学期上次的成绩与明细，
显示失败和重试入口，不将新成绩与旧明细拼成快照；不同学期之间不回退借用数据。
保留的记录继续填充已知周次，但刷新失败或分页尚未完整时不确认本周用额，
即使已读取的 A/B 合计恰好等于学校统计也仍标记待核对。
分页接口反复返回同一页时停止继续翻页并提示重试，不将去重后的列表判为完整。
部分刷新失败不会显示刷新成功提示，也不清理其他已加载栏目的缓存。
默认学期和已解析的具体学期号复用缓存；不同学期、不同课程栏目仍分别缓存。
功能入口、详情页和体测成绩页采用成长支持相同的短距离横向滑动与淡入淡出：
进入时向前、返回时反向，滑动及进入动画 220 ms，退出淡出 150 ms。
动画期间旧页面保持自身目标及保存状态；同一模块内的标签、学期切换不触发整页转场。

## 已核对的公开合同

2026-12-01 读取学校公开 H5 资源，不使用用户凭据或登录数据。入口为
`https://tyxylp.xjtu.edu.cn/bdlp_h5_fitness_test/view/h5xajt/#/pages/index/index`。

- 主包 `index.a950452b.js`：v3 请求封装、模块与路由。
- `pages-course-index.594d168d.js`、`pagesA-pages-course-list.51ad6e2a.js`、
  `pagesA-pages-course-selects.b381e88a.js`、`pagesA-pages-course-detail.70cf43c7.js`、
  `pages-course-score.82f72b44.js`：课程、按钮、口令、成绩。
- `pages_run-record.3386574b.js`、`pages_run-detail.b6de0902.js`、
  `pages-run-index.fc86f57c.js`、`view/kwdl/runscore_xajt.html` 及
  `view/kwdl/scoretab_xajt.html`：乐跑查询；实际记录采用西交定制的 legacy 页面合同。
- `view/fitness/homepage/appo.html`、`appo-detail.html`、`appo-mine.html`：
  预约列表、预检、须知、提交、取消。

- `pages-fit-index.8f1916d9.js`：`Discover/getSubModuleV330(module_id=141)` 动态菜单。
- `view/main/notice/notice.html`、`notice-detail.html`：公告列表、正文和附件。
- `view/fitness/homepage/apply.html`、`apply-records.html`、`apply-detail.html`：
  免测/缓测政策、图片材料、申请及撤销；保留 `Free/getYear` 信封中的政策字段。
- `view/fitness/homepage/item.html`、`graduation.html`：分项历史和毕业分数；
  毕业分数使用学校 `result/msg/data` 响应，不在本地估算。
- `pages_mine-ewm.4b690936.js`：二维码文本是用户 `number`（页面的 `studentNum`），
  不使用旁边未参与渲染的 `qrcode_info`。

脚本哈希是核对时版本，运行时不下载或执行这些脚本；学校升级后须重新检查合同。
原始资源仅保留在本机开发目录，不提交其整份脚本。

### 请求与响应

v3 路径以 `https://tyxylp.xjtu.edu.cn/v3/api.php/` 为前缀，使用已有
`FitnessProtocol` 的 AES/CBC 加密和排序字段签名，表单为 `ostype=5&data=密文`。
解码支持整段密文、`status/data` 信封及列表。不得把失败信封当成空列表或成功写入。

legacy 路径以
`https://tyxylp.xjtu.edu.cn/bdlp_h5_fitness_test/public/index.php/index/`
为前缀，使用体测登录流程建立的 PHP Cookie 会话。

| 业务 | 路径 | 参数/解析要点 |
| --- | --- | --- |
| 课程首页、学期 | v3 `WpCourse/studentCourseHome` | `term_id, course_id`；`all_term[].id/name`，首项为当前学期 |
| 课程列表 | v3 `WpCourse/myCourse`, `listCourse`, `myFavoriteCourse` | `term_id`；可选课列表 `course_type=1/2` 表示本学期/下学期预选 |
| 课程详情 | v3 `WpCourse/courseDetail` | `course_id, term_id, card_id=0`；使用 `button_info` 的 `name/desc/code/is_request` |
| 课程办理 | v3 `WpCourse/taskCourse`, `addFavorite` | 重新核对当前学期和详情；使用学校按钮 code；221 加入课程时按学校页面要求校验口令 |
| 课程成绩 | v3 `WpCourse/getStudentGymScore` | `data.total_score`；`detail[].name/original_score/weight/score` |
| 乐跑成绩学期、成绩 | legacy `extracurricular_activity/getTermList`, `getTermScore` | 除 PHP Cookie 外，还需签名的 `uid/school_id/token/login_type/user_type/timestamp/nonce`；页面在签名之后追加 `mobileDeviceId/ostype/version` 及所选 `term_id`；成绩学期用 `id/name` |
| 乐跑记录 | legacy `extracurricular_activity/getTermScoreDetails` | 与成绩共用 `getTermList` 的 `id/name`；签名认证和 `term_id` 同成绩，携带页面查询的 `name=有效次数`，`type=0` 为 A 类、`type=3` 为 B 类；返回完整 `month/list[].day/desc/val` 分组，无分页、无独立记录详情编号 |
| 乐跑进度提示 | v3 `Run2/beforeRunV260` | 学校返回的统计及 `run_notes/run_tips`，不据此上传记录 |
| 预约计划 | legacy `fitness/getPlan` | `plan_id/plan_name/plan_desc/plan_class/black_status`；无计划不构造时段 |
| 预约时段 | legacy `fitness/getPlanByDate` | `plan_id/location_id/date`；学校使用 `2099-01-01` 查询可预约日期，实际提交必须用返回的原始 `class_time` |
| 我的预约 | legacy `Appoint/getStudentClass` | `data[0]` 列表；日期字段是 `appoint_date`，保留 `appoint_id` |
| 预约详情 | legacy `Appoint/getSchoolFitClassDetail` | `class_id/class_time/test_time`，已有记录可带 `appoint_id`；地点不足时从详情补齐 |
| 预约预检、须知 | legacy `Appoint/checkAppoint`, `appoint/tips` | 预检 `class_id/class_time/location_id`；须知按预检返回的 `school_id` 取 |
| 预约、取消 | legacy `Appoint/setOnAppointment`, `setOffAppointment` | `class_id/class_time/location_id`；不把显示时间范围当作日期 |
| 体测公告 | legacy `News/getSchoolNoticeList`, `getSchoolNoticeDetail` | `page/notice_type/type`、详情 `id`；正文转换为原生文本，附件单列 |
| 免测政策及申请 | legacy `Free/getYear`, `setFree` | 保留 `freeType/miance/hideBmi`；提交前重读政策，`free_type/describe/item/photo[index]`；图片有读取、解码和提交大小限制 |
| 免测记录、撤销 | legacy `Free/getFreeRecord`, `getFreeRecordDetail`, `cancelFreeApply` | `free_id` 查详情，`showCancel` 允许后才发送撤销 `id` |
| 分项历史 | legacy `Report/getItemDetails` | `year_num/item_num`；保留各次 `exam_time/value_1/value_2` |
| 毕业分数 | legacy `fitness/getGraduationScore` | `result/msg/data`；`scoreTotal/scoreGrade`、`allScore` 决定是否显示各学年分数 |
| 体测二维码 | v3 `WpLogin/UserInfo` | 使用 `number` 编码，原样保留学号 |

所有数值保留学校含义：缺失不显示成 0；0 分/0 次正常展示；“免跑”等状态不转换为数字。

## 写入边界

- 列表点击直接进入原生功能/详情；加载、切换、预检和关闭确认框均不执行写入。
- 课程办理前重新读取当前学期及按钮，操作 code、名称或确认说明变化时要求重新确认。
  历史学期只读，口令不进入 UI 详情模型或日志。
- `button_status=1` 且非批量预约才可预约；状态 2、非批量且 `plan_type != 2` 才可取消。
  不认识的状态默认不可写。
- 预约须知必须返回完整内容，用户滚动阅读并勾选后才允许确认。一次性确认句柄绑定
  预约详情与须知；提交前重新检查资格及须知，发生变化就拒绝写入。
- 人脸未注册时显示学校的前置要求，不代为注册、不跳过预检。
- 写入请求关闭连接失败重试和重定向，不自动重登重放。超时、5xx、响应无法解析或缺少
  操作确认时记为结果不确定；明文和加密响应都必须包含成功 `status`。
- 确认提交前同步保存不含口令、原因、图片的业务核对标识，成功或明确拒绝才移除。
  日志写入账号隔离文件，通过临时文件同步后原子替换；清除失败时新旧页面都仍读到原日志。
  旧 SharedPreferences 日志可读取迁移，已清除的文件记录优先于旧偏好，避免记录复活。
  写入开始时作废旧查询并复位加载标识，旧刷新不能解除后来产生的限制。
  新刷新按课程、收藏、预约或申请的业务实体核对变化；取消预约可由“我的预约”确认记录已移除，
  无关页面或未变化记录不会自动解除。学校记录仍未变化时，用户须先成功刷新相关记录，
  再明确确认已核对结果，才可解除限制；该确认不会发送或重试写入。
  日志无法恢复时继续禁止写入，刷新业务列表后提供人工核对课程、收藏、预约和申请的明确确认流程。
  已作废读取的认证异常不会再触发重登录；当前读取的认证异常仍正常处理。
- 只读请求确认认证失效后可重登一次，随后以新 token 重新构造签名或加密请求；
  西交 legacy 返回的“获取登录信息失败!”也识别为认证失效，其他参数错误不因此重登。
- 不使用登录用户的真实数据建立测试夹具，不将 Cookie、token、学号、轨迹或凭据写入文档。

## 验证

`CampusSportsApiTest` 覆盖学校数据结构、西交 A/B 记录合同与统计去重、课程办理、预约预检与须知变更、
一次性确认和批量取消限制；`CampusSportsTransportTest` 覆盖加密请求、legacy 参数、不确定写入、
认证失败不重放写入和账号切换；`CampusSportsViewModelTest` 覆盖缓存、失败刷新、旧响应淘汰、
重复点击与不确定写入恢复、记录失败时保留成绩、离线打开评分标准。
乐跑回归同时覆盖明细刷新失败时保留同学期快照、跨标签重试恢复及不同学期数据隔离。

`CampusSportsUiTest` 在 Robolectric 中实际组合页面、点击课程详情/返回/栏目/成绩，
并检查 360dp 宽度、大字体下分类可滚动、长学期弹窗换行和长确认框按钮可见，
评分标准不打开外部页面，记录缺失时不误判本周零次。
同时检查分类宫格搜索及返回后保留搜索条件、部分记录仍显示周历。
`SportsReviewUiTest` 覆盖申请表失败时读取记录、体测分项返回恢复学年和切换期间禁用旧分项。
`SportsExemptionPhotoTest` 检查八种 EXIF 方向在 JPEG 重编码前正确旋转/镜像；
`SportsWriteStoreTest` 检查持久化核对标识与业务实体匹配。
同时检查原子替换失败时保留日志、重新打开仍受限，以及清除后不复活旧偏好记录；
`SportsWebStorageTest` 检查 Cookie 清除后仍等待存储完成、队列顺序和失败后的实际重试。
可用 Node 和本机 Chromium/Chrome/Edge 运行
`node app/src/test/resources/sports-run-controls-check.mjs`，
通过 `BROWSER_PATH` 指定浏览器可执行文件；该回归用独立无头 profile 和合成页面验证
提示观察器收敛、开跑期间不重载、定位缩放和地图手势设置，不连接学校或使用校园账号。
分页未读完及明细刷新失败时，即使合计一致，周历仍保留已知填充并将本周用额标为待核对。
`SportsScheduleCalendarTest` 验证历史学期缓存、缺失时自动补取、写回与账号切换门禁；
环形图原生渲染测试核对左右布局、已填充的 A/B 周历及旧手动日期无效。
`SportsSelectorRenderingTest` 使用原生图形渲染长按反馈，核对反馈实际生效且卡片
四个圆角以外的背景像素不变；渲染图保存在 `app/build/reports/sports-ui/`。
`SportsRunWebTest` 覆盖学校会话桥接、地址与来源校验、
原页面就绪检查及 WebView 触摸事件。`PluginWebUiTest` 覆盖界面扩展清单、签名及文件摘要、
精确目标限制、默认停用、互斥启用、卸载和进入时快照；插件的深浅色、提示关闭、
定位缩放与地图配置由上述浏览器脚本使用真实 DOM/CSS 验证。
页面渲染图使用无返回按钮的底栏根页模式及既有的 `LocalReducedEffects` 设置，
保留真实分类控件、地图和 SDK 35，仅不渲染 Robolectric 不支持的 GPU Mesh 阴影；
返回按钮及实时乐跑双向转场由 `CampusSportsUiTest`
验证，同时检查成绩接口失败时仍能进入实时乐跑、返回后保留标签和缓存。
`CampusFitnessApiTest` 覆盖政策变化阻止提交、图片数组表单、审核后禁止撤销、
学校毕业分数、二维码文本及外部地址不得获得体育凭据。
`FitnessStandardsTest` 核对权重、等级和男女/年级加分边界；`SportsRunPlanningTest`
覆盖第 1/14/15 周、学期前、半分、周上限、未知用额、跨年日期及不完整记录。

提交前运行 Android 构建和单元测试、相关共享层 JVM 测试及 wasmJs 编译，
以对应提交的构建报告为准。合成数据测试不代表学校真实账号联调通过。
用户已人工确认原生乐跑查询 UI 可用；学校 H5 的真实跑步提交、学校计分及长期后台定位
仍待实际验证。
