package com.xjtu.toolbox.feedback

import com.xjtu.toolbox.home.AppServices
import io.github.xjtudzhz.pinyin.PinyinSearch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 离线词条见 feature/community/dictionary/qa.json。服务名仍来自 AppServices。 */
@Serializable
internal data class QaLexicon(
    val synonyms: List<List<String>>,
    val expandWhenAlone: Map<String, List<String>>,
    val filters: Filters,
) {
    @Serializable
    data class Filters(
        val stopWords: List<String>,
        val draftOnly: Set<String>,
        val noServiceExpansion: Set<String>,
    )
}

private val lexicon = Json.decodeFromString<QaLexicon>(QA_DICTIONARY_JSON)
private val aliases = lexicon.synonyms
private val byAlias = buildMap {
    for (group in aliases) for (term in group) {
        check(put(term, group) == null) { "问答同义词重复：$term" }
    }
}
// 按字面值匹配，长词优先。中文和拉丁字母混写的别名在切词前独立出来。
private fun literals(terms: Collection<String>) =
    terms.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }

private val filler = lexicon.filters.stopWords.takeIf { it.isNotEmpty() }?.let { Regex(literals(it)) }
private val mixedWords = byAlias.keys.filter { word ->
    word.any { it.isLatinWord() } && word.any { it in '一'..'鿿' }
}.takeIf { it.isNotEmpty() }?.let { Regex("(?:${literals(it)})(?![a-z0-9])") }
private val words = Regex("[a-z0-9]+|[一-鿿]+")
private val campusWord = byAlias.keys.filter { word -> word.all { it in '一'..'鿿' } }
    .takeIf { it.isNotEmpty() }?.let { Regex(literals(it)) }

// 按字符归一化以保留原文下标，匹配到全角英文时也能标亮。
internal fun String.foldWidth() = buildString(length) {
    for (ch in this@foldWidth) append((if (ch in '！'..'～') ch - 0xfee0 else ch).lowercaseChar())
}

// 与全局搜索共用内置服务目录。按全名索引，不能把同一服务的所有关联词互相替换。
private val serviceNames by lazy {
    buildMap<String, MutableSet<String>> {
        for (service in AppServices.all) {
            val title = service.title.foldWidth()
            val names = service.aliases + service.features.map { it.substringBefore('：') } + title
            for (name in names) getOrPut(name.trim().foldWidth()) { mutableSetOf() }.add(title)
        }
    }
}

internal fun String.isPinyinQuery() = length in 2..32 && all { it in 'a'..'z' } && this !in byAlias

private fun equivalents(word: String): List<String> {
    byAlias[word]?.let { return it }
    if (word.isPinyinQuery() && word.length >= 4) {
        // 只扩展全拼命中的别名，首字母不扩展。
        aliases.firstOrNull { group -> group.any { PinyinSearch.match(it, word) == PinyinSearch.Kind.Pinyin } }
            ?.let { return it + word }
    }
    return listOf(word)
}

internal fun queryParts(query: String, drafting: Boolean): List<List<String>> {
    val tokens = linkedSetOf<String>()
    fun fragments(part: String) {
        for (i in 1 until part.length) tokens.add(part.substring(i - 1, i + 1))
    }
    val normalized = query.foldWidth()
    val separated = mixedWords?.replace(normalized) { match ->
        " " + byAlias.getValue(match.value).first() + " "
    } ?: normalized
    val cleaned = (filler?.replace(separated, " ") ?: separated).trim()
    if (!drafting && cleaned.length == 1 && cleaned.first() in '一'..'鿿') tokens.add(cleaned)
    for (match in words.findAll(cleaned)) {
        val word = match.value
        if (word.first().isLatinWord()) {
            if (!drafting || word.length > 1) tokens.add(word)
            continue
        }
        var start = 0
        for (alias in campusWord?.findAll(word) ?: emptySequence()) {
            fragments(word.substring(start, alias.range.first))
            tokens.add(alias.value)
            start = alias.range.last + 1
        }
        fragments(word.substring(start))
    }
    if (drafting) tokens.removeAll(lexicon.filters.draftOnly)
    // 只沿一个方向扩展独立查询，避免把一般成绩与游戏成绩混为一谈。
    tokens.singleOrNull()?.let { word ->
        lexicon.expandWhenAlone[word]?.let { targets ->
            return listOf((equivalents(word) + targets.flatMap { byAlias[it] ?: listOf(it) }).distinct())
        }
    }
    // 长报告的故障描述可能在日志中间。优先保留全文中的已知功能名，再限制普通片段的逐条比较量。
    val selected = if (tokens.size <= 512) tokens else {
        val ordinary = tokens.filterNot { it in byAlias }
        tokens.filter { it in byAlias } + ordinary.take(256) + ordinary.takeLast(256)
    }
    return selected.map(::equivalents).distinct()
}


internal fun isServiceTerm(phrase: String) = phrase in serviceNames

// 仅搜索时扩展到唯一所属服务。「课件」有多个归属，「今天」等通用词不推断服务。
private val genericTerms = lexicon.filters.noServiceExpansion
internal fun relatedService(phrase: String): String? =
    serviceNames[phrase]?.singleOrNull()?.takeIf {
        it != phrase && phrase !in byAlias && phrase !in genericTerms
    }
