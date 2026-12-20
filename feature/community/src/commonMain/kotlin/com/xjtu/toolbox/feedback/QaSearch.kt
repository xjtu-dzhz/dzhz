package com.xjtu.toolbox.feedback

import io.github.xjtudzhz.pinyin.PinyinSearch

// 只合并可互换的说法。图书馆、座位、预约经常同时出现，但场馆预约和教室座位并不指向图书馆。
private val aliases = listOf(
    listOf("课表", "课程表", "日程", "schedule"),
    listOf("校园卡", "饭卡", "一卡通"),
    listOf("空教室", "空闲教室", "自习室"),
    listOf("绩点", "gpa", "平均学分绩点", "课程成绩", "学业成绩", "考试成绩"),
    listOf("图书馆", "图书室"),
    listOf("座位", "座席", "约座", "选座"),
    listOf("预约", "预订"),
    listOf("勿扰", "免打扰"),
    listOf("闪退", "崩溃", "卡死"),
    listOf("登录", "登陆"),
    listOf("小组件", "桌面卡片", "widget"),
    listOf("小岱", "ai", "智能助手", "助手", "小dai", "xiaodai"),
    listOf("录播", "回放"),
    // 服务目录里也有「今天」「扫码」等关联词，不能把它们当成互换的名称。
    listOf("思源学堂", "思源", "新思源", "lms"),
    listOf("考勤", "出勤"),
    listOf("刷脸", "人脸识别", "人脸考勤", "iclassface"),
    listOf("课程查询", "查课"),
    listOf("教材", "课本"),
    listOf("历年卷", "真题"),
    listOf("学业进度", "毕业进度"),
    listOf("付款码", "支付码"),
    listOf("校车", "班车", "通勤车", "bus"),
    listOf("乐跑", "校园跑", "跑步记录"),
    listOf("体测", "体质测试", "体能测试"),
    listOf("webvpn", "vpn", "校外访问"),
    listOf("一网通办", "服务大厅", "superapp"),
    listOf("学期手账", "学期总结", "学期报告", "学期回顾"),
    listOf("年度手账", "年度总结", "年度报告", "年终总结"),
    listOf("番茄钟", "番茄计时", "pomodoro"),
    listOf("待办", "todo"),
    listOf("账号", "帐号"),
    listOf("开发版", "dev"),
    listOf("测试版", "beta"),
    listOf("安卓", "android"),
    listOf("鸿蒙", "harmonyos"),
    listOf("苹果手机", "iphone", "ios"),
    listOf("windows", "win"),
    listOf("深色模式", "暗色模式", "夜间模式"),
    listOf("小贴士", "tips"),
)
private val byAlias = buildMap { aliases.forEach { group -> group.forEach { put(it, group) } } }
private val filler = Regex(
    "礼貌投稿|为什么|可不可以|能不能|怎么|不能|这样|可以|希望|加一个|加个|新增|一个|加回来|功能|一下|什么|请问|建议|谢谢|能否|麻烦|能加|[的了吗呢啊吧]",
)
private val assistantAlias = Regex("小dai(?![a-z0-9])")
private val words = Regex("[a-z0-9]+|[一-鿿]+")
private val campusWord = Regex(
    byAlias.keys.filter { it.all { ch -> ch in '一'..'鿿' } }.sortedByDescending { it.length }.joinToString("|"),
)

// 按字符归一化以保留原文下标，匹配到全角英文时也能标亮。
private fun String.foldWidth() = buildString(length) {
    for (ch in this@foldWidth) append((if (ch in '！'..'～') ch - 0xfee0 else ch).lowercaseChar())
}

private fun Char?.isLatinWord() = this != null && (this in 'a'..'z' || this in '0'..'9')

// AI 不匹配 mail，404 不匹配 4040。搜索和标亮共用同样的边界。
private fun String.indexOfTerm(term: String, start: Int = 0): Int {
    var at = indexOf(term, start)
    if (!term.first().isLatinWord() && !term.last().isLatinWord()) return at
    while (at >= 0 && (
        term.first().isLatinWord() && getOrNull(at - 1).isLatinWord() ||
            term.last().isLatinWord() && getOrNull(at + term.length).isLatinWord()
    )) {
        at = indexOf(term, at + term.length)
    }
    return at
}

private fun String.isPinyinQuery() = length in 2..32 && all { it in 'a'..'z' } && this !in byAlias

private fun equivalents(word: String): List<String> {
    byAlias[word]?.let { return it }
    if (word.isPinyinQuery() && word.length >= 4) {
        // 只扩展全拼命中的别名，首字母不扩展。
        aliases.firstOrNull { group -> group.any { PinyinSearch.match(it, word) == PinyinSearch.Kind.Pinyin } }
            ?.let { return it + word }
    }
    return listOf(word)
}

private fun queryParts(query: String, drafting: Boolean): List<List<String>> {
    val tokens = linkedSetOf<String>()
    fun fragments(part: String) {
        for (i in 1 until part.length) tokens.add(part.substring(i - 1, i + 1))
    }
    val cleaned = query.foldWidth().replace(assistantAlias, "小岱").replace(filler, " ").trim()
    if (!drafting && cleaned.length == 1 && cleaned.first() in '一'..'鿿') tokens.add(cleaned)
    for (match in words.findAll(cleaned)) {
        val word = match.value
        if (word.first().isLatinWord()) {
            if (!drafting || word.length > 1) tokens.add(word)
            continue
        }
        var start = 0
        for (alias in campusWord.findAll(word)) {
            fragments(word.substring(start, alias.range.first))
            tokens.add(alias.value)
            start = alias.range.last + 1
        }
        fragments(word.substring(start))
    }
    // 单独询问成绩时也找绩点，反向只扩展明确的学业用语，避免 GPA 命中小游戏成绩。
    if (tokens.singleOrNull() == "成绩") return listOf(listOf("成绩") + byAlias.getValue("gpa"))
    if (drafting) tokens.remove("支持")
    // 长报告的故障描述可能在日志中间。优先保留全文中的已知功能名，再限制普通片段的逐条比较量。
    val selected = if (tokens.size <= 512) tokens else {
        val ordinary = tokens.filterNot { it in byAlias }
        tokens.filter { it in byAlias } + ordinary.take(256) + ordinary.takeLast(256)
    }
    return selected.map(::equivalents).distinct()
}

internal data class QaMatch(val qa: FeedbackPublicQa, val terms: List<String> = emptyList())

private fun String.matchesTitle(term: String): Boolean {
    if (indexOfTerm(term) >= 0) return true
    if (!term.isPinyinQuery()) return false
    val kind = PinyinSearch.match(this, term)
    return kind == PinyinSearch.Kind.Pinyin || kind == PinyinSearch.Kind.Initials
}

/** 只在本地比较草稿。标题计 2 分，回答计 1 分，同一片段不叠加。 */
internal fun searchQa(query: String, items: List<FeedbackPublicQa>, drafting: Boolean = false): List<QaMatch> {
    if (query.isBlank()) return if (drafting) emptyList() else items.map { QaMatch(it) }
    val parts = queryParts(query, drafting)
    if (parts.isEmpty()) return emptyList()
    // 三段中仅命中一个标题可搜索、不可提示。长草稿常包含操作细节，不让无关描述淹没三个标题命中。
    val threshold = if (drafting) minOf(parts.size, 6) else (parts.size * 2 + 2) / 3
    val phrase = query.trim().foldWidth()
    val ranked = items.mapNotNull { qa ->
        val title = qa.question.foldWidth()
        val answer = qa.answer.foldWidth()
        var score = 0
        val hits = mutableListOf<String>()
        for (group in parts) {
            val titles = group.filter { title.matchesTitle(it) }
            val answers = group.filter { answer.indexOfTerm(it) >= 0 }
            score += when {
                titles.isNotEmpty() -> 2
                answers.isNotEmpty() -> 1
                else -> 0
            }
            hits.addAll(titles)
            hits.addAll(answers)
        }
        // 只在同分时优先标题原文连续命中，避免同义词覆盖更准确的结果。
        val rank = score * 2 + if (title.indexOfTerm(phrase) >= 0) 1 else 0
        if (score >= threshold) QaMatch(qa, hits.distinct()) to rank else null
    }.sortedByDescending { it.second }
    return (if (drafting) ranked.take(3) else ranked).map { it.first }
}

/** 拼音库只返回是否命中。在可见卡片上缩短命中窗口得到对应原文。 */
private fun matchedPinyin(text: String, term: String): String? {
    if (!term.isPinyinQuery() || !text.matchesTitle(term)) return null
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

internal fun qaHighlights(text: String, terms: List<String>, pinyin: Boolean): List<IntRange> = buildList {
    val folded = text.foldWidth()
    for (term in terms) {
        val hit = if (pinyin && folded.indexOfTerm(term) < 0) matchedPinyin(folded, term) ?: continue else term
        var at = folded.indexOfTerm(hit)
        while (at >= 0) {
            add(at until at + hit.length)
            at = folded.indexOfTerm(hit, at + hit.length)
        }
    }
}
