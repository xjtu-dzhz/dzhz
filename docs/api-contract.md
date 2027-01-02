# 网页端接口

`:server` 以 `/api/*` 向 `:web` 提供数据，部署方法见 [web.md](web.md)。安卓、iOS、鸿蒙和桌面端直接调用数据层，不使用这些接口。

每个接口只封装对应的 `*Api` 或 `*Source`，模型与解析由数据层定义，同一字段不另起名称。各字段以 `server/src/main/kotlin/.../*Routes.kt` 和 `server/src/test` 的接口测试为准。

## 访问控制

- 除 `/api/status` 外，所有接口都需要访问令牌：`Authorization: Bearer <token>`，或由 `GET /api/session` 换取的 cookie `serve_token`（`Path=/; HttpOnly; SameSite=Lax`，HTTPS 时另加 `Secure`）。浏览器先用 Bearer 换取 cookie，之后只带 cookie。
- `/api/status` 只返回服务是否运行、有无会话，**严禁**包含身份信息。
- HTTPS 模式下，内部明文监听只绑定回环地址，令牌要求不变。

## 通用格式

- **信封**：`{ "code": 0, "data": <T|null>, "message": "…" }`。`code` 与 HTTP 状态码逐位相同，成功为 `0` + 200。失败时 `message` 为可直接展示给用户的中文说明（见 `FriendlyError`）。
- **错误码**：`400` 参数或请求体格式错误 · `401` 无令牌、未登录、凭据被拒或学校会话过期 · `403` 明文 HTTP 下调用账号写接口（需 `--https`）· `404` 接口不存在 · `409` 已有登录在进行，或上游明确拒绝一次写操作 · `502` 上游或网络故障。
- **不使用信封的接口**（仅限成功时，失败仍返回信封）：
  - `GET /api/venue/pay`：`302` 跳到场馆支付页；
  - `GET /api/dzpz/transcript/download?ticket=`：`application/pdf`；
  - `GET /api/jiaocai1/page`、`/api/jiaocai1/cover`：`image/jpeg`；
  - `GET /api/status`：裸对象；
  - `POST /api/agent/chat`：`text/event-stream`。
- **时间**：ISO-8601 带时区字符串（服务端系统时区），不使用 epoch。个别字段保留上游原文（如 `iclassface` 的 `time`），在对应模型的 KDoc 中注明。
- **分页**：`?page=<从 1 起>&size=<n>`，响应带 `page` / `size` / `total`。
- **空值**：`null` 表示上游明确返回「没有」，字段缺失表示接口不提供，两者不混用。
- **能力开关**：涉及写操作的响应**必须**如实返回开关（`canBook` / `canCancel` / `canSubmit` / `canActivate` / `canSelectVouchers` / `availableSources` / `contactsAvailable` / `readOnly` 等），客户端据此决定是否显示按钮。

## 隐私

响应中**严禁**包含学生本人的学号、姓名、手机号和通讯录，仅以下公开数据或本人记录除外：

1. `fitness/score` 的本人姓名与学号；
2. `info/yellowpage`、`info/faculty` 的公开电话与教师姓名；
3. `emptyroom/rooms` 实时数据的上课教师姓名；
4. `attendance/records` 流水中的上课教师姓名。

- `accounts` 的 `id` 为打码学号（`2023****0001`），**严禁**返回密码、指纹和公钥。接口测试的夹具中必须含有这些值，再断言响应中没有。
- `GET /api/accounts` 的 `data.activeScheduleKey` 和写操作的 `snapshot.activeScheduleKey` 是当前账号的匿名标识，用于在浏览器中按账号保存自建日程。它由独立密钥与账号生成，切换账号后不变，不能用作登录凭证。未登录、密钥不可用或服务端未返回时，网页端暂停编辑本地日程，避免混淆打码后相同的账号。

## 接口列表

除 `status` 外均需令牌。标「需登录」的还要求服务端已有校园会话，否则返回 `401`。

| 前缀 | 接口 | 说明 |
|---|---|---|
| `status` | `GET` | 探活，免令牌，裸对象 |
| `session` | `GET` · `POST login` · `POST logout` · `GET/POST mfa` | 见下文「会话」 |
| `calendar` | `GET school` · `GET holidays` | 校历；`holidays` 是 ISO 日期 → 节日名 |
| `info` | `GET yellowpage` · `GET faculty` | 黄页、教师检索（`contactsAvailable` 固定 `false`） |
| `fitness` | `GET years` · `GET score?year=` | 体测（需登录） |
| `sports` | `GET modules` · `notices` · `notice?id=` · `graduation` · `item?year=&item=` · `courses?term=&list=` · `course?id=&term=` · `course-score` · `run-terms` · `run-score?term=` · `run-records?term=` · `run-rules` | 校园体育，只读（需登录）。模型取自 `:shared:model` 的 `CampusSportsModels`；`canSubmit`、`canFavorite` 固定为 `false`，学校页面地址为空，不提供体测二维码（内容是学号） |
| `notification` | `GET sources` · `GET list` | 通知聚合 |
| `inbox` | `GET` | 消息收纳（只读投影） |
| `emptyroom` | `GET cdn` · `GET rooms?source=direct\|live` · `GET seat-count?room=` | 空闲教室；未登录只有 `cdn` 档，座位数拿不到时为 `null` |
| `jwxt` | `GET terms` · `term` · `term-start` · `schedule[?merged=1]` · `changes` · `exams` · `textbooks` · `grades` · `school-courses` · `evaluations` · `evaluations/status` · `POST evaluations/submit` | 教务：课表（`merged=1` 为已合并调停课的版本）、考试、教材、成绩报表、全校课程、评教（QMS） |
| `jwapp` | `GET scores` · `precise-scores` · `score-detail?courseId=` | 移动教务成绩与教务精确成绩，两份不在服务端合并；无分项时 `detail: null` |
| `degree` | `GET progress` · `plans` · `plan` · `current-courses` · `POST recalculate` | 学业进度 |
| `library` | `GET campus` · `areas` · `seats` · `my` · `POST action` | 图书馆；`action` ∈ `seat` / `change` / `signin` / `leave` / `back` / `cancel` / `switch_campus` |
| `venue` | `GET products` · `slots` · `orders` · `status` · `captcha` · `POST book` · `POST cancel` · `GET pay` | 场馆；滑块验证的数据由服务端返回，浏览器绘制；`pay` 返回 302，支付页可能需要再次登录 |
| `card` | `GET balance` · `GET transactions` | 校园卡 |
| `pay` | `GET code` · `GET vouchers` · `POST vouchers/select` | 付款码（使用校园卡会话），不提供支付操作 |
| `coupon` | `GET list` · `GET detail` · `POST activate` | 加餐券，金额单位为分 |
| `dzpz` | `GET transcript` · `POST transcript/submit` · `POST transcript/preview` · `GET transcript/download?ticket=` | 电子成绩单，两段式：先提交拿 ticket，再下载 PDF |
| `attendance` | `GET terms` · `records` · `stats` · `streams` | 考勤 |
| `iclassface` | `GET records?date=` | 人脸签到流水 |
| `lms` | `GET courses` · `activities` · `outline` · `activity` · `due` · `course-match` · `notifications` · `bulletins?kind=org\|course` · `bulletins/detail?id=&courseId=` · `unread` · `POST notifications/read` · `POST bulletins/read` | 思源学堂；`outline` 是活动加分栏（以学校分栏接口为准）；`due` 读前按 TTL 采集学校待办；两个 `POST` 只标已读；公告列表和详情均返回 `data.bulletins` 数组，保留正文、分类及附件元数据，省略依赖站点会话的附件下载、预览、引用地址和回放地址 |
| `jiaocai` | `GET search` · `GET ssno` | 教材查询 |
| `jiaocai1` | `GET classify` · `search` · `book` · `page` · `cover` · `shelf` · `POST shelf` · `POST shelf/progress` · `DELETE shelf/{ssno}` | 教材全文库；书架存在 serve 侧 |
| `downloads` | `GET` · `POST` · `GET progress` · `DELETE {id}` · `POST {id}/pause\|resume\|cancel` | 回放下载，队列与落盘都在 serve 那台机器 |
| `feedback` | `GET replies` · `GET public-qa` · `POST submit` | 反馈；无校园会话，工单号由调用方生成 |
| `match` | `GET dining` | 匹配交友的消费统计（只有用餐时段与常去食堂两维） |
| `bus` | `GET runs` | 校车 |
| `webvpn` | `POST convert` | WebVPN 网址互转，纯函数 |
| `accounts` | `GET` · `POST switch` · `add` · `delete` · `password` | 多账号；四个写接口要求 HTTPS，明文下返回 `403` |
| `agent` | `GET/POST config` · `POST models` · `GET/POST sessions` · `GET sessions/{id}` · `POST sessions/{id}/rename\|delete` · `GET memory` · `POST memory/forget\|clear` · `POST chat` · `POST stop` · `GET status` | 小岱，见下文 |
| `demo-agent` | 同 `agent` | 演示模式的小岱：演示账号的假数据与独立的会话、记忆 |
| `sync` | `GET/POST/DELETE config` · `POST test` · `POST run` · `POST undo` · `GET profiles` · `POST copy-profile` | WebDAV 自动同步代理；`GET/POST config` 永不返回原始密码（只返回 `hasPassword`），`POST config` 拦截公网明文 HTTP，`DELETE config` 清空配置/凭据/基线 |

### 会话

- 会话保存在 `:server` 进程中（`ServeSession`），浏览器不持有校园凭据。登录成功后凭据写入磁盘，与桌面端使用同一份存储；退出登录时，凭据、cookie 和站点快照一并删除。
- `authenticated` 表示登录已完成，或已从磁盘凭据恢复；等待短信验证时仍为 `false`。恢复时不联网验证。
- 同一时间只允许一个登录流程，并发请求返回 `409`。
- 刚被统一认证拒绝的账号密码再次提交时，直接返回 `401`（`LOGIN_FAILED`），不转发给学校。更换密码或重启服务后可再次验证。
- 短信验证使用轮询：`GET mfa` 返回 `{pending, id, siteName, rejections, attemptsLeft}`，无等待项时后四项为 `null`；`POST mfa` 提交 `{"code"}` 或 `{"cancel": true}`，可附带 `id`，与当前等待项不一致时不生效。结果从下一次轮询或登录请求的响应中读取。

### 小岱

- API Key 和会话只保存在服务端，**严禁**返回 API Key，浏览器只能得到 `keyConfigured`。
- `POST chat` 的 SSE 事件：`delta` · `reasoning` · `tool_call` · `tool_result` · `usage` · `mfa` · `widget` · `nav` · `done` · `error`，另有保活注释帧。
- 网页端只开放白名单内的工具（`ServeAgentTools.NAMES`）：`get_calendar`、`get_schedule`、`get_exam_schedule`、`get_empty_rooms`、`search_yellow_page`、`preference`、`find_faculty`、`app_guide`、`search_campus_guide`、`calculate`。

## 修改接口

- 修改接口时，**必须**在同一个提交中同步修改本文、接口测试和 `:web` 的调用，并核对 `:testkit` 的夹具。
- 接口测试在 `:server:test`：启动真实的 `:server`，用 `:testkit` 的模拟学校网站提供数据，逐字段核对响应。数据解析由 `:shared:data` 的测试负责，两者都要有。
- `:web` 只支持 `:server`：打开时读 `/api/status`，连不上或地址后面不是 `:server` 时显示提示。`?route=probe` 查看当前浏览器与服务的能力。
- 调试页面时先运行 `:server`（8123），再运行 `./gradlew :web:wasmJsBrowserDevelopmentRun`，开发服务器（8097）会把 `/api` 转给它。
