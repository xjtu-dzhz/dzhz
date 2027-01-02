---
name: dzhz-ui-review
description: 审查岱宗盒子的界面，找出按钮堆叠、主次不清、危险操作不醒目、用错控件这类问题并改好。用户说「看看这页好不好看」「查一遍界面」，或改完界面要自查时用。
---

# 审查岱宗盒子的界面

按组件库的 [`ui-review`](../../thirdparty/compose-dzhz-ui/skills/ui-review/SKILL.md) 审查。子模块目录为空时，先运行 `git submodule update --init`。

盒子另须遵守：

- [`docs/ui-guidelines.md`](../../docs/ui-guidelines.md) 的约定。
- 桌面端可以离屏出图，例如 `./gradlew :desktop:renderHomePreview`。
- 界面由各平台共用，修改后须考虑键鼠操作和宽屏。
- 地图、插画、海报和小游戏可以有自己的颜色和字号。
