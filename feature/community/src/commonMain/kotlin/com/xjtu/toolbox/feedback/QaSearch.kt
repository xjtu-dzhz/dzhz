package com.xjtu.toolbox.feedback

import io.github.xjtudzhz.pinyin.PinyinSearch

/** 每组别名只算一份覆盖率，避免「成绩 GPA 绩点」重复加分。 */
private val aliases = listOf(
    listOf("课表", "课程表", "日程"),
    listOf("校园卡", "饭卡", "一卡通"),
    listOf("空教室", "空闲教室", "自习室"),
    listOf("成绩", "绩点", "gpa"),
    listOf("图书馆", "座位", "预约"),
    listOf("闪退", "崩溃", "卡死"),
    listOf("登录", "登陆"),
    listOf("小组件", "桌面卡片", "widget"),
    listOf("小岱", "ai", "助手"),
)
private val byAlias = buildMap { aliases.forEach { group -> group.forEach { put(it, group) } } }
private val filler = Regex("礼貌投稿|为什么|可不可以|能不能|怎么|不能|这样|可以|希望|加个|功能|一下|什么|请问|[的了吗呢啊吧]")
private val words = Regex("[a-z0-9]+|[一-鿿]+")
private val campusWord = Regex(
    byAlias.keys.filter { it.first() in '一'..'鿿' }.sortedByDescending { it.length }.joinToString("|"),
)

// 较长拼音优先扩展到校园词表，首字母和短前缀只用于标题，避免误触发整组别名。
private fun latinTerms(word: String): List<String> {
    byAlias[word]?.let { return it }
    if (word.length in 4..32) {
        val group = aliases.firstOrNull { group ->
            group.any { PinyinSearch.match(it, word) == PinyinSearch.Kind.Pinyin }
        }
        if (group != null) return group + word
    }
    return listOf(word)
}

private fun queryParts(query: String, drafting: Boolean): Set<List<String>> = buildSet {
    fun fragments(text: String) {
        if (text.length == 1 && !drafting) add(listOf(text))
        for (i in 1 until text.length) add(listOf(text.substring(i - 1, i + 1)))
    }
    for (match in words.findAll(query.lowercase().replace(filler, " "))) {
        val word = match.value
        if (word.first() !in '一'..'鿿') {
            // 连续的字母和数字整体保留。
            add(latinTerms(word))
            continue
        }
        var start = 0
        for (alias in campusWord.findAll(word)) {
            fragments(word.substring(start, alias.range.first))
            add(byAlias.getValue(alias.value))
            start = alias.range.last + 1
        }
        fragments(word.substring(start))
    }
}

internal data class QaMatch(val qa: FeedbackPublicQa, val terms: List<String> = emptyList())

/** 只在本地比较草稿。标题计 2 分，回答计 1 分，同一片段不叠加。 */
internal fun searchQa(query: String, items: List<FeedbackPublicQa>, drafting: Boolean = false): List<QaMatch> {
    if (query.isBlank()) return if (drafting) emptyList() else items.map { QaMatch(it) }
    val parts = queryParts(query, drafting)
    if (parts.isEmpty()) return emptyList()
    val terms = parts.flatten()
    // 搜索允许三个片段命中一个标题；写作提示至少一半，单个关键词也可由回答命中。
    val threshold = if (drafting) parts.size else (parts.size * 2 + 2) / 3
    val ranked = items.mapNotNull { qa ->
        val score = parts.fold(0) { total, group ->
            total + when {
                group.any { qa.question.contains(it, ignoreCase = true) } -> 2
                group.any { it.isPinyinQuery() && PinyinSearch.match(qa.question, it) != null } -> 2
                group.any { qa.answer.contains(it, ignoreCase = true) } -> 1
                else -> 0
            }
        }
        if (score >= threshold) qa to score else null
    }.sortedByDescending { it.second }
    return (if (drafting) ranked.take(3) else ranked).map { QaMatch(it.first, terms) }
}

private fun String.isPinyinQuery() = length in 2..32 && first() in 'a'..'z' && this !in byAlias

/** 拼音库只返回是否命中。在可见卡片上逐步缩短命中窗口，得到要标亮的原文。 */
internal fun matchedPinyin(text: String, term: String): String? {
    if (!term.isPinyinQuery()) return null
    val kind = PinyinSearch.match(text, term) ?: return null
    var low = 1
    var high = text.length
    while (low < high) {
        val mid = (low + high) / 2
        if (PinyinSearch.match(text.take(mid), term) == kind) high = mid else low = mid + 1
    }
    val end = low
    for (start in end - 1 downTo (end - term.length).coerceAtLeast(0)) {
        val span = text.substring(start, end)
        if (PinyinSearch.match(span, term) == kind) return span
    }
    return null
}
