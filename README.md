<!--suppress HtmlDeprecatedAttribute -->

<div align="center">

<h1><img src="docs/icon.png" alt=""  style="height: 1em"/> 岱宗盒子 </h1>

<b style="margin-bottom: 2rem;">[下载](https://github.com/xjtu-dzhz/dzhz/releases/latest) | [反馈](https://github.com/xjtu-dzhz/dzhz/discussions/new/choose) | [插件开发](docs/plugins.md) | [加入我们](https://github.com/xjtu-dzhz/dzhz/discussions/new?category=join-us) | [爱发电](https://ifdian.net/a/dzhz-ui)</b>

[![GitHub License](https://img.shields.io/github/license/xjtu-dzhz/dzhz)](LICENSE)
[![GitHub Issues](https://img.shields.io/github/issues/xjtu-dzhz/dzhz)](https://github.com/xjtu-dzhz/dzhz/issues)
[![GitHub PRs](https://img.shields.io/github/issues-pr/xjtu-dzhz/dzhz)](https://github.com/xjtu-dzhz/dzhz/pulls)
[![Build & Release](https://img.shields.io/github/actions/workflow/status/xjtu-dzhz/dzhz/build.yml?label=build&logo=github)](https://github.com/xjtu-dzhz/dzhz/actions/workflows/build.yml)
![GitHub Stars](https://img.shields.io/github/stars/xjtu-dzhz/dzhz?style=social)
<br>

![Android](https://img.shields.io/badge/Android-2ea44f)
![Windows](https://img.shields.io/badge/Windows-2ea44f)
![macOS](https://img.shields.io/badge/macOS-2ea44f)
![Linux](https://img.shields.io/badge/Linux-2ea44f)
![网页](https://img.shields.io/badge/%E7%BD%91%E9%A1%B5-2ea44f)
![iOS 筹备中](https://img.shields.io/badge/iOS-%E7%AD%B9%E5%A4%87%E4%B8%AD-lightgrey)
![鸿蒙 筹备中](https://img.shields.io/badge/%E9%B8%BF%E8%92%99-%E7%AD%B9%E5%A4%87%E4%B8%AD-lightgrey)
<br>
![最新版本](https://img.shields.io/github/v/release/xjtu-dzhz/dzhz?label=%E6%9C%80%E6%96%B0%E7%89%88%E6%9C%AC&color=orange)

</div>

> 东方为岱宗者，言万物更相代于东方也。&nbsp;&nbsp;&nbsp;&nbsp;——班固《白虎通》

面向**西安交通大学学生**的跨平台校园工具箱，基于 Kotlin Multiplatform 与 Compose Multiplatform 构建，各端共享业务逻辑与界面实现。

移动端与桌面端直连学校系统，账号凭据与查询数据均不经项目服务器中转。

## 📥 下载安装

官网：<https://dzhz.top>

| 平台 | 获取方式 |
|------|------|
| Android 12 及以上 | [直接下载](https://dl.dzhz.top/apk/latest/app-release.apk) |
| Windows | [Releases](https://github.com/xjtu-dzhz/dzhz/releases/latest) 中的 `.exe` |
| macOS（Apple 芯片） | [Releases](https://github.com/xjtu-dzhz/dzhz/releases/latest) 中的 `.dmg`，[首次打开说明](docs/install.md#macos-首次打开) |
| Linux | [Releases](https://github.com/xjtu-dzhz/dzhz/releases/latest) 中的 `.deb` 或 `.tar.gz` |
| 网页 | [自行部署](docs/web.md) |
| iOS | 筹备中，可[自行签名安装](docs/ios.md) |
| 鸿蒙 | 筹备中 |

想抢先体验新功能？Android 端可在「设置 → 更新」切换到测试版。

> [!NOTE]
> 岱宗盒子承惠于[仙交百宝箱（XJTUToolBox）](https://github.com/yan-xiaoo/XJTUToolBox)良多，校园系统的诸多查询方法皆源出于此，谨志谢忱。
>
> 百宝箱久经打磨，功能扎实，兼顾本科生与研究生系统，访问流畅稳定，桌面端尤为推荐。

## ✨ 功能一览

| | |
|:---|:---|
| 📅 日程 | 课表 · 考试 · 待办 · 系统日历 · 自动勿扰 |
| 🎓 教务 | 成绩 · 考勤 · 学业进度 · 全校课程 · 评教 · 成绩单与证明 |
| 📚 学习 | 图书馆选座 · 空闲教室 · 思源学堂 · 教材 · 仲英学辅 |
| 🏫 校园 | 地图 · 校车 · 官方服务 · 黄页 · 教师主页 · 校历 · 天气 |
| 💳 生活 | 校园卡 · 付款码 · 加餐券 · 场馆预订 · 活动报名 · 校园体育 |
| 🎮 课余 | 学期札记 · 年度札记 · 小游戏 · 匹配交友 |
| 💬 社区 | 讨论 · 投票 · 反馈 |
| 🎨 外观 | 主题 · 首页卡片编排 · 深色模式 · 平板与折叠屏 |
| 🧩 插件 | 在线安装 · [自行开发](docs/plugins.md) |
| 💾 数据 | 多账号 · 存档 · WebDAV 同步 |

### 📱 各平台特色

| | |
|:---|:---|
| Android | 桌面小组件 · 自动勿扰 · 插件 · 小岱督学 · 触控笔批注 |
| iOS（筹备中） | 主屏幕与锁屏小组件 · 灵动岛 · 系统日历 · 课前提醒 |
| 鸿蒙（筹备中） | 桌面卡片 · 实况窗 · 星闪联机 · 离线文字识别 |
| 桌面端 | 宽屏布局 · 快捷键 · 右键菜单 · 系统通知 |
| 网页 | 免安装 · 可部署到服务器 · 跨设备使用 · 数据自管 |

### 🤖 小岱

校园 AI 助手，支持校园信息查询、日程管理、定时任务和联网搜索。需自备 API Key，兼容 OpenAI 接口，推荐 `deepseek-flash`。

> [!IMPORTANT]
> 使用小岱时，提问内容和相关校园数据会发送至你配置的模型服务。请谨慎选择服务商，仅使用可信的服务，并妥善保管 API Key。

## 🤝 欢迎参与

- **交流**：[社区](https://github.com/xjtu-dzhz/dzhz/discussions)
- **反馈**：应用内提交，或[提 Issue](https://github.com/xjtu-dzhz/dzhz/issues/new/choose)，请附上版本、机型和复现步骤，**不要粘贴账号、密码、Cookie 或 API Key**
- **开发**：代码、主题、插件、翻译和测试都欢迎，见[开发规范](CONTRIBUTING.md)，或[加入我们](https://github.com/xjtu-dzhz/dzhz/discussions/new?category=join-us)

## ⚠️ 使用须知

- **项目声明**：本项目为学生开源作品，非西安交通大学官方产品，与学校无隶属关系。
- **使用规范**：仅供学习与个人信息管理。请遵守学校各系统的使用规则，勿频繁刷新或批量抓取；课件、回放仅供个人学习，请勿外传。
- **功能可用性**：学校接口可能调整，功能以实际运行情况为准。
- **AI 内容**：生成内容可能有误，重要信息以学校官方渠道为准。
- **账号与资料**：请妥善保管账号、密码、API Key 和下载的个人资料。
- **数据上报**：崩溃日志默认匿名上报；使用统计需你同意，更新后会附一次更新前的版本；不同意时仍会上报一次该选择，附随机编号、应用版本和平台。两项均可在「设置 → 数据与隐私」更改。
- **排行榜与反馈**：上榜时上传分数、昵称和匿名设备标识，不含学号或账号，昵称留空即为匿名。精选反馈会公开，请勿填写个人信息。
- **插件**：部分插件与盒子权限相同，可读取登录会话和本机数据，请只安装可信来源。
- **安装包**：请只从官网、Releases 或应用内更新获取，不要安装他人转发的文件。来源不明时请[核对签名](docs/install.md#核对安卓安装包)，不一致就不要安装，也不要在其中登录。

## 🛠️ 开发

界面采用自研组件库 [compose-dzhz-ui](https://github.com/xjtu-dzhz/compose-dzhz-ui)。

[开发规范](CONTRIBUTING.md) · [插件开发](docs/plugins.md) · [主题制作](docs/themes.md) · [全部文档](docs)

## 🙏 致谢

**饮水思源**

岱宗盒子的各项校园服务，皆立足于西安交通大学完备的信息化体系。自开发以来，我们始终受益于网络信息中心建设的统一身份认证与校园网络，也受益于教务处、学生处、图书馆、体育学院、后勤保障部等部门悉心运维的业务系统。此类工作功在长远，却往往不为人所见。岱宗盒子特辟此页，以志其功，并向交大信息化的建设者致以崇高敬意。

感谢通过应用内反馈、官网、GitHub、QQ 群、飞书和集市提出问题与建议的同学。许多修复和功能都始于这些反馈。匿名反馈和群聊中的同学无法逐一列出，在此一并致谢。

感谢参与开发、设计、测试、翻译和社区管理的同学。

<a href="https://github.com/xjtu-dzhz/dzhz/graphs/contributors">
  <img src="https://contrib.rocks/image?repo=xjtu-dzhz/dzhz" alt="参与开发的同学" />
</a>

以及这些项目：

- [仲英学辅](https://github.com/xjtu-zyxf/zyxf) · [xjtu-links](https://xjtu-links.com/) · [Open-Meteo](https://open-meteo.com/)：资料、导航与天气
- [Etoile](https://github.com/JoyinJoester/Etoile)：社区的登录与讨论区代码改编自它
- [AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) · [COUI-Kit](https://github.com/ItosEO/COUI-Kit) · [Glasmio](https://github.com/NEORUAA/Glasmio) · [coui](https://github.com/suqi8/coui) · [Mochi](https://github.com/feice11/mochi-compose)：界面效果
- [XJTU-Course-Genius](https://github.com/Hz162/XJTU-Course-Genius)

其余来源与许可证见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

应用图标使用「交小西」Q 版形象，已获[交小西制作组](https://space.bilibili.com/3494379805215567)授权，版权归其所有，不适用本仓库的开源许可。本应用不由制作组出品。

## ⭐ Star 趋势

<a href="https://star-history.com/#xjtu-dzhz/dzhz&Date">
  <picture>
    <source
      media="(prefers-color-scheme: dark)"
      srcset="https://api.star-history.com/svg?repos=xjtu-dzhz/dzhz&type=Date&theme=dark"
    />
    <source
      media="(prefers-color-scheme: light)"
      srcset="https://api.star-history.com/svg?repos=xjtu-dzhz/dzhz&type=Date&theme=light"
    />
    <img
      alt="Star History Chart"
      src="https://api.star-history.com/svg?repos=xjtu-dzhz/dzhz&type=Date&theme=light"
    />
  </picture>
</a>

### 🔢 访问计数器

![Moe Counter](https://count.getloli.com/@dzhz-top-main?theme=booru-jaypee&padding=7&offset=0&align=top&scale=1&pixelated=1&darkmode=auto)

## 📜 开源协议

[GPL-3.0](LICENSE)
