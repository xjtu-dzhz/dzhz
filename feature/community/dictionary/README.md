# 反馈问答词典

编辑 [qa.json](qa.json) 后重新构建即可。Android、桌面和 Web 共用同一份数据，运行时无需联网。构建生成的文件不需要手改。

| 层 | 来源 | 用法 |
| --- | --- | --- |
| 功能目录 | [AppServices.all](../../../shared/navigation/src/commonMain/kotlin/com/xjtu/toolbox/home/AppServices.kt) | 自动收录服务名、别名和子功能名。明确搜索唯一归属的目录词时，所属服务排在直接匹配之后。草稿不会仅凭归属推荐。 |
| 双向同义词 | `synonyms` | 每行一组可互换的说法，例如 `["校园卡", "饭卡", "一卡通"]`。一个词只放一组，首词用纯中文或英文数字，英文用半角小写。 |
| 单向关联 | `expandWhenAlone` | 查询只剩这个词才扩展到目标组。例如单搜“成绩”能找到绩点，搜 GPA 不会因此推荐小游戏成绩。目标写已有同义词。 |
| 过滤 | `filters` | `stopWords` 去套话，`draftOnly` 仅在写反馈时过滤，`noServiceExpansion` 阻止通用词反推所属服务。 |

分词前先去套话，之后做同义词和单向关联匹配，最后补充目录结果。不要把同一页面的所有关键词塞进同义词组。例如座位、场馆、预约应分开。

在仓库根目录运行 `./gradlew :feature:community:jvmTest --tests '*Qa*Test*'`。测试会核对嵌入内容、每个同义词、单向关联、目录覆盖和误匹配样例。
