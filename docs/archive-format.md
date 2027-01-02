# 存档与同步格式

「导出 / 导入存档」和 WebDAV 同步在安卓、iOS、鸿蒙、桌面端和网页端使用同一种格式，实现在 `feature/settings/.../archive/`。各平台的存储方式不同，例如安卓为 SharedPreferences、Room 与 `cache/data_cache*`，桌面端为数据目录下的 `<store>.properties`，网页端为 `localStorage["xjtu-toolbox.<store>.<key>"]`；统一的是 store 名、键名、值的含义和存档格式。

## 目录布局

```
<archive>/                      # 目录即存档，zip 只是传输形态
  manifest.json
  global/                       # 无账号后缀的 store
    stores/<store>.json
    files/<相对路径>
  accounts/<suffix>/            # suffix = AccountContext.suffixFor(accountId)
    stores/<store>.json
    files/<相对路径>
```

本机名称为 `<store>` 加账号后缀；桌面端另加 `.properties`，网页端另加 `xjtu-toolbox.` 前缀。例如 `accounts/_2253415556/stores/course_colors.json` ⇄ `course_colors_2253415556.properties`。

账号后缀：`null` → `default`，其余为 `_` + 把非字母数字逐字符换成 `_`（`""` → `_`）。该映射可能重复，`manifest` 因此记录原始 `accountId`。导入时发现两个账号映射到同一后缀，**必须**报错，**严禁**合并。

## `manifest.json`

| 字段 | 说明 |
|---|---|
| `format` | 固定 `xjtu-toolbox-archive` |
| `version` | 通常为 `1`；含有旧版无法区分的自建日程时为 `2`。遇到未知版本，导入在写入前停止 |
| `createdAt` | ISO-8601 带时区 |
| `createdBy` | `android` / `ios` / `desktop-linux` / `desktop-windows` / `desktop-macos` / `web` / `serve` / `harmony` |
| `appVersion` | 导出端的版本文本 |
| `noAccount` | 可缺省；没有账号的平台导出时为 `true` |
| `accounts[]` | `{accountId, suffix, accountType, lastUsedAt}` |
| `stores[]` / `files[]` | 存档内出现的 store 名与文件相对路径，按码点升序 |
| `redacted[]` | 按规则剔除的条目，导入时据此提示哪些内容未包含 |
| `ttlClass` | 可缺省，仅作提示，有效期由读取方决定 |

`version` 仅在同一份自建日程中存在旧版无法区分的行时升为 `2`，例如两条预约的账号、学期、名称、星期、节次、周次和创建时刻都相同，但起止分钟不同，或只有其中一条带精确分钟。完全相同的重复行和单个精确预约仍为 `1`。各 store 文件的版本始终为 `1`。旧版无法导入版本 `2` 的存档，升级后即可恢复。

## `stores/<store>.json`

```json
{
  "format": "xjtu-toolbox/store",
  "version": 1,
  "store": "app_settings",
  "suffix": "",
  "keys": {
    "dark_mode":      { "t": "s", "v": "dark" },
    "favorite_seats": { "t": "set", "v": ["A-1", "B-2"] },
    "last_check_at":  { "t": "l", "v": 1760000000000, "at": 1760000000000 }
  }
}
```

- `t` ∈ `s` / `b` / `i`（int32）/ `l`（int64）/ `f`（float）/ `set`（字符串数组），**必须**带类型标签，否则 Properties 与 localStorage 无法还原类型。桌面、网页、iOS 和鸿蒙的本机存储只有文本，导出时统一由 `inferStoreValue` 判断类型：写回后与原文一致的才算数字，`007`、`3.10` 仍为字符串。
- `v` 不能为 `null`，各平台写入 `null` 都等于删除该键。空字符串是 `{"t":"s","v":""}`，空 `set` 不等于键不存在。
- `at` 可选，UTC epoch 毫秒，表示最近一次写入。桌面端和网页端的附加键 `<key>#written_at` 在存档中并入 `at`，不作为独立键出现。
- 输出**必须**字节稳定：`keys` 按 key 码点升序，`set` 去重升序；注入固定时钟后两次导出字节相同。
- `store`、`suffix` 字段与文件路径一致。

### 督学应用名单

[小岱督学](pidai.md#小岱督学)所选应用的包名存为全局设置 `pidai_study/targets`，随存档和 WebDAV 同步。系统授权、检测方式和运行状态不保存，恢复名单不会切换检测方式、授予权限或启动督学。

### 小游戏的成绩

`games` 中的最高分与战绩只增不减，两边不一致时取较大的值，不比较 `at`，键名见 `GameRecordKeys`：

- 最高分 `best_<游戏>` 由各台设备共用。
- 战绩 `<游戏>_<win|loss|draw>_<难度>` 是分设备记录之前的累计，不再写入。之后的对局记在 `<同名>|g<代>|<设备>`，每台设备只写带自身编号的键，读取时与原有累计相加。
- 清除记录时，`cleared|<键名>` 加一并删除 `<键名>` 本身，此后的成绩记在 `|g<代>` 的键中，之前各代不再计入。只删除键时，未联网的设备会在下次同步时带回旧成绩。各代带 `|` 的键保留，避免触发「删除过多」的确认。
- 因此，合并导入不能恢复已清除的成绩，需要用存档替换；撤销自动同步也只能暂时恢复其他设备清除的成绩，再次同步后仍以清除为准。

### 小游戏的排行榜身份

- 身份按游戏选择。设备默认身份存于 `usage_device/board_uid`，在某款游戏上沿用的身份存于 `board_uid|<游戏>`，不进存档和同步。选择不沿用的记在 `board_declined|<游戏>`，不再询问。
- 上榜后，身份写入 `games` 的 `board_uid|<游戏>|<设备>`，值为 `u:<身份>`。每台设备只写自己的键；其他设备据此查询该游戏的榜单，有记录时由用户选择是否沿用，**严禁**替换设备已有的身份。
- 首次使用时，已有成绩的设备以反馈标识为默认身份，其余生成新的身份。旧版本没有单独保存榜单身份，因此 `feedback/anon_id` 和本机的反馈标识也作为候选，查过不在榜上的不再重复查询（`board_earlier_done|<游戏>`）。
- 反馈标识存于 `usage_device/anon_id`（安卓由设备算出，不保存），不进存档。`feedback/anon_id` 是旧版本的存储位置，只读不写，以免盖掉存档带来的值。

### 札记的使用记录

`usage_log<suffix>` 保存年度札记的按天记录，键为 `记录|设备|yyyy-MM`，值为 `日 → 项 → 数` 的 JSON 字符串，保留 760 天。每台设备只写带自身编号的键，合并与同步时互不覆盖，读取时相加。关闭「记录使用情况」（`app_settings/year_records`）后不再写入。

- 记录名：`day`（首次与末次使用的时刻、前台时长）、`look`（小岱形象和主题）、`notices`（打开的通知来源）、`study_rooms`（标记过的自习教室）、`phone_off`（每晚最后一次使用手机的时刻，以当天零点起的分钟计，仅安卓），以及按天累加的计数。
- `phone_off` 默认关闭，须在每台手机上单独打开。开关与设备编号保存在 `usage_device`，不进存档、同步和系统备份。
- `venue_log<suffix>` 保存场馆预约，键为订单号，值为场次数组，保留 760 天，随开关停止、随清空删除。`year_note<suffix>` 保存写给年底的一句话，键为年份，不随清空删除。
- 当天和前一天的记录在 `usage_recent<suffix>`，隔天后才并入 `usage_log`，避免每次打开应用都触发上传。它不进存档和同步。
- 清空时写入 `cleared|设备`，值为清空当天的日期，多台设备以最晚的为准，该日期及以前的记录一律不计。除用户清空时外，设备**严禁**改写其他设备的键，否则会覆盖对方刚并入的内容。各月的键保留为空表，不删除，以免触发「删除过多」的确认。
- 旧的 `app_usage`、`game_playtime`、`zyxf_usage`、`room_queries`、`agent_usage` 不再写入，读取时一并计入。旧版本仍在同步 `agent_usage`，**严禁**删除，否则会被当作用户删除。

## `files/**`

已由 `AppJson` 编码的 JSON 原样保存，不重新建模。

| 路径 | 内容 |
|---|---|
| `files/agent_sessions/index.json`、`convo_<id>.json` | 小岱会话索引与会话内容 |
| `files/courses/custom_courses.json` | 自建课程行数组（`id` 为导出设备的自增主键，导入时不沿用） |
| `files/media/download_tasks.json` | 下载任务 |
| `files/jiaocai/jiaocai1_shelf.json` | 教材书架 |
| `files/schedule/<key>.json` | 课表类缓存（课表、考试、教材、学期、开学日等），不写入 `stores/` |
| `files/schedule/score_report.json` | 成绩报表缓存，文件名不带学号（账号已由路径区分）；导入时也认旧名 `score_report_<学号>.json` |
| `accounts/<suffix>/files/profile/avatar_custom.jpg` | 用户自定义头像（二进制原始字节，不经 UTF-8 编解码） |
| `global/files/themes/<themeId>/`（预留） | 主题包：`theme.json` 及图片、字体 |

二进制文件（后缀不区分大小写匹配 `.jpg`、`.jpeg`、`.png`、`.webp`、`.gif`、`.ttf`、`.otf`、`.woff2`）按原始字节读写，不经 UTF-8 编解码，也不改变存档版本。`manifest.files[]` 同时列出文本与二进制相对路径，按码点升序。

数组按固定键排序输出，不依赖数据库返回顺序。

## 存储的分类

每个 store 在 `ArchiveRegistry` 中登记。新增存储时**必须**登记，未登记的按普通全局设置处理，会进入存档和同步。

| 分类 | 存档 | 同步 |
|---|---|---|
| `CORE_SYNC` | 包含 | 同步 |
| `OPTIONAL_HEAVY`：头像、壁纸、小岱会话 | 包含 | 可由用户关闭 |
| `PROFILE_SLOT`：首页布局、底栏 | 包含 | 按设备形态分别同步，可由用户关闭 |
| `DEVICE_LOCAL`：只对本机有意义的设置 | 包含 | 不同步 |
| `REBUILDABLE`：可重新取得的缓存 | 包含 | 不同步 |
| `EXCLUDED`：凭据与本机私有数据 | 不包含 | 不同步 |

以下内容**严禁**进入存档和同步：

- **凭据与会话**：`xjtu_credentials`、`xjtu_accounts`、`xjtu_cookies`、`cookies_*`、`sites_*`、`agent_config_secure*`、`github_community`、`community_images_*`、`plugin_sec_*`；
- **服务端与登录保护**：`serve`、`serve_schedule`、`cas_gate`；
- **同步自身的凭据与状态**：`webdav_credentials`、`webdav_sync`、`archive_written_at`、`archive_import_ledger`；
- **本机私有数据**：`data_cache_meta`、`daily_counters_moved`、`usage_device`、`usage_recent*`、`home_care*`、`mobile_schedule_*`、`plugin_kv_*`、`plugin_widget_*`，以及 `agent_config_fallback`。

完整名单以 `ArchiveRegistry` 为准。第一类会列入 `redacted`，其余不列入。

安卓的 `data_cache*` 目录不进存档。更新应用后清理缓存的规则见 `UpgradeCaches`：安卓清 `data_cache*`，iOS、桌面端和网页端清 `schedule_cache*`。启动时**必须**先清理再导入存档，否则刚导入的内容会被清除。

## 导入

默认合并：

- 两边都有的键按 `at` 新者胜，任一方缺 `at` 时本机胜；[小游戏的成绩](#小游戏的成绩)取较大的值；
- 本机有、存档没有的键保持不变；存档有、本机没有的写入；
- `set` 整体覆盖，不取并集，否则「取消收藏」无法生效；
- 自建日程、下载任务和书架**逐行**比对，不作为整份文件处理。两边都有的以本机为准；本机没有的追加，并重新分配自增主键。

| 内容 | 识别同一行的依据 |
|---|---|
| 自建日程 | 账号、学期、课名、星期、节次、周次、创建时刻；`0 ≤ startMinuteOfDay < endMinuteOfDay ≤ 1440` 时另比对这两个值 |
| 下载任务 | 去掉签名的视频地址 |
| 书架 | `ssno` |

存档中的自建日程缺少分钟值时：

- 两边各只有一行对应时，视为同一行。合并保留本机内容，替换时可由存档补全分钟；旧存档不会抹掉本机已有的精确时间。起止分钟都缺少或都为 `-1` 才算缺少，只缺其一或区间无效的不与精确预约配对。
- 对应多个预约时全部保留。此时无法判断旧行属于哪一个，可能需要用户手动核对。
- 存档中完全重复的行只计一次。两种导入方式都保留本机原有编号。

以上用于离线导入，WebDAV 同步依据共同基线合并。

用户也可以选择「用备份替换本机」：

- 只处理存档中出现的 store 和 `files/` 内容，删除本机多出的键；未出现的 store 和其他账号的数据**严禁**改动。
- 逐行比对的内容按存档改写，保留本机主键，不删除行。
- `ArchiveRedLines` 中的 store 无论如何都不删除。
- 替换前不自动备份。

写入前逐步记录原有内容，替换中途失败时据此恢复（安卓上每类行数据使用一个 Room 事务），未能恢复的数量写入失败原因。缺少 `manifest.json`、`format` 或 `version` 无法识别、JSON 不完整时，在写入前报错。

桌面端启动时导入数据目录下的 `archive/` 或 `*.zip`。导出写入 `<数据目录>/export/`，不在扫描范围内，不会被重新导入。

安卓启动时只导入 `files/archive/` 中的存档，成功后移入 `processed/`，失败则移入 `failed/`，已导入的记录在 `files/archive_imported.txt`。设置页预览的副本在 `files/archive_preview/`，启动时只清理，不导入。

## 默认培养方案

学业进度在账号对应的 `degree<suffix>` 存储中用 `default_plan_<账号原文的 SHA-256 十六进制摘要>` 保存默认方案。值为 JSON 字符串，包含方案代码 `code`、名称 `name`、学院 `college` 和年级 `grade`。抵扣确认仍使用独立的 `confirmed` 键。临时预览不写入，选择也不会提交给教务系统。

默认方案随存档导出，并按 `CORE_SYNC` 同步。恢复教务默认时删除当前账号的选择，下一次同步时传播到其他设备。

## 有效期

存档只保存写入时间 `at`，是否过期由读取方判断。只保存系统时间，写入时间晚于当前时间的按刚写入处理。有效期：课表类为永久或一学期（90 天）、成绩报表 7 天、CDN 空教室 1 天、直查空教室 7 天、座位数 365 天、站点快照 12 小时、反馈回复 6 小时、考勤 2 小时（全量重扫 3 天）、收纳 30 天 / 7 天。

## WebDAV 同步

自动同步与单包备份 `dzhz-archive.zip` 使用同一目录 `<rootUrl>/<remoteDir>/`：

```
<rootUrl>/<remoteDir>/
  state.json                        # schemaVersion, rev, updatedAt, updatedBy, sharedPath, sharedSha256, profiles{}, blobs{}, accountIds[], directoryId
  shared/snapshot-<rev>-<dev>.zip   # 共享快照，不含凭据、布局和二进制媒体
  profiles/<slotId>.json            # 各设备形态的布局：mobile-compact / tablet-wide / desktop-web
  blobs/<sha256>.bin                # 头像与壁纸等媒体，按内容去重
```

### 哪些数据参与同步

- 本机没有保存的账号，以及本平台无法识别的存储和文件，不参与合并和删除判断，不写入本机，上传时原样放回。规则在公共层的 `SyncScope`，各平台在 `SyncSnapshotProvider` 中声明本机的账号和可识别的数据。
- **新增存储或文件时，无法读取它的平台必须声明不识别**，否则下次同步会当作用户删除。
- 自建日程按行内的 `accountId` 区分，没有账号的行归本机。好友课表等多个账号共用的存储，按键名中的账号区分。
- 自建日程有内容但无法解析时，同步报错并停止，**严禁**当作没有日程。
- 个别行无法解析、但能认出属于哪个账号的哪条日程时，写入时原样保留。其余无法解析的行被后来的写入丢掉后，不算用户删除，下次同步从云端取回；基线记录另存原文的摘要（`unreadableCourses`），同一份只这样处理一次。

### 防止误删

- `directoryId` 是同步目录首次建立时生成的编号，基线中也保存一份。旧版建立的目录没有编号，也不补发；旧版写回时会丢掉编号，由记有编号的新版设备在下次上传时补回。
- 云端为空、编号不同，或 `rev` 小于基线（目录被清空后重建，或还原成更早的备份）时，云端缺少的内容都不算删除，合并后两边都保留。
- 账号集合不一致，或设置、小岱对话、自建日程、书架中任何一类将从本机删除超过三成（该类至少 10 项）时，**必须**先请用户确认。多个原因合并为一次确认，确认后原因有变化则再次确认。

### 账号变动

- 基线记录当时本机的账号（`localAccountIds`，仅保存在本机）。账号从本机移除后，缺少的内容不算用户删除；新登录的账号，本机留有没有写入时间的旧副本时，以云端为准。
- 删除账号只影响本机。选择清除本地数据时，**必须**先作废整份基线，再清空该账号的内容；云端和其他设备不受影响，重新登录后可以取回。选择保留时，本机和云端都不变。退出登录不移除账号，照常同步。

### 并发与撤销

- 写入 `state.json` 时使用 `If-Match`，返回 `412` 时重试。
- 写入本机前保存回滚快照，保留最近 3 次（`sync_rollback/patches.json`），可以撤销。
- 撤销只改本机：先改基线，再还原内容。同步过的每个地址各有一份基线，须一起修改；不是当前地址的，只改确实记着撤销前内容的条目。
- 撤销后再次同步时，撤掉的新增内容会重新取回，恢复的删除留在本机并补回云端，修改过的以云端为准。复制布局算本机修改，照常同步。
- 安卓以独立的 `archive_written_at` 记录各键的写入时间，用于按 `at` 合并。它**严禁**进入存档、同步和系统备份（见 `data_extraction_rules.xml`）。

### 与旧版本兼容

- 云端没有 `state.json` 但有 `dzhz-archive.zip` 时，首次同步自动读取旧包并合并，旧包不删除。
- 旧版的基线没有 `localAccountIds`。升级后第一次同步时，任何一边缺少的内容都保留，因此升级前后尚未同步的删除会恢复一次。
- 旧桌面端和旧 Serve 将自建日程整段写入 `global/stores/custom_courses.json`。新版只同步 `files/courses/custom_courses.json`，旧文件原样保留，不再更新。升级后第一次同步时，同一条日程以云端的行为准。
- 含有[版本 `2`](#manifestjson) 的自建日程时，`state.json` 的 `schemaVersion` 由整数 `1` 升为对象 `{"major":2}`。旧版只读取整数而不检查数值，写成数字 `2` 无法阻止它覆盖数据；遇到对象时，旧版提示「远端 state.json 格式无效」，此时应升级应用，**严禁**删除或手动修改云端文件。
- 云端账号多于一个时，`schemaVersion` 升为 `{"major":3}`，内容没有改动也会升级。没有账号记录的旧版会将自己未登录的账号当作已删除，并从云端删掉，只能阻止它继续同步。
- 升级后的目录不再降回旧格式。设备在基线中记录最低版本，发现云端变回旧格式，或缺少 `state.json` 而留有旧的单包备份时，在合并前停止，避免将缺少的行当作删除。此时应恢复完整的同步目录，或改用新的空目录。

## 测试

各平台导入同一份存档并核对同一组值，网页端见 `ArchiveInteropTest`。另须覆盖：字节稳定、导出后可读回、损坏的存档不改动本机数据、凭据不出现、账号后缀规则、`#written_at` 的处理。桌面端的 `.properties` 首行带时间戳，只比较解析后的键值。
