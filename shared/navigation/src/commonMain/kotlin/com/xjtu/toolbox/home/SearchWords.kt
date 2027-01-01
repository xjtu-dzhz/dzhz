package com.xjtu.toolbox.home

import com.xjtu.toolbox.l10n.ResolvedLanguage
import io.github.xjtudzhz.pinyin.PinyinSearch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 搜索共用的说法，词条见 shared/navigation/search-words/。首页搜索和反馈问答读同一份，加词只改那里。 */
object SearchWords {
    @Serializable
    private class Data(
        val synonyms: List<List<String>>,
        val serviceKeywords: Map<String, List<String>>,
        val stopWords: List<String>,
        val genericWords: Set<String>,
        val answers: Map<Answer, List<String>>,
        val askWords: List<String>,
    )

    /** 首页手上就有答案的几种问法。 */
    @Suppress("EnumEntryName")
    @Serializable
    enum class Answer { balance, week, next, exam }

    /** 一个功能的全部叫法，都已折成半角小写。[title] 是中文名。 */
    class Service(val routeId: String, val title: String, val names: Set<String>)

    private val data = Json.decodeFromString<Data>(SEARCH_WORDS_JSON)

    val synonyms: List<List<String>> get() = data.synonyms

    /** 键是功能的中文名。 */
    val serviceKeywords: Map<String, List<String>> get() = data.serviceKeywords

    /** 太宽泛、不能据此认定是哪个功能的词。 */
    val genericWords: Set<String> get() = data.genericWords
    internal val stopWords: List<String> get() = data.stopWords

    /** 一个词所在的那组同义词。 */
    val synonymsOf: Map<String, List<String>> = buildMap {
        for (group in data.synonyms) for (term in group) {
            check(put(term, group) == null) { "同义词重复：$term" } // l10n-ignore
        }
    }

    /** 按中文规范名索引，英文界面下也认中文说法，同时带上英文名。 */
    val services: List<Service> by lazy {
        val english = AppServices.allFor(ResolvedLanguage.EN).associateBy { it.route.id }
        AppServices.allFor(ResolvedLanguage.ZH_CN).map { service ->
            val names = service.aliases + service.features.map { it.substringBefore('：') } +
                data.serviceKeywords[service.title].orEmpty() + service.title + listOfNotNull(english[service.route.id]?.title)
            Service(service.route.id, service.title.foldWidth(), names.mapTo(LinkedHashSet()) { it.trim().foldWidth() })
        }
    }

    /** 每种说法能到的功能，键和查询一样去掉套话；同义词算在它那一组的功能名下。 */
    private val routesByTerm: Map<String, Set<String>> by lazy {
        buildMap<String, MutableSet<String>> {
            fun key(term: String) = core(term).ifEmpty { term }
            for (service in services) for (name in service.names) getOrPut(key(name)) { linkedSetOf() }.add(service.routeId)
            for (group in data.synonyms) {
                val routes = group.flatMapTo(linkedSetOf()) { get(key(it)).orEmpty() }
                if (routes.isNotEmpty()) for (term in group) getOrPut(key(term)) { linkedSetOf() }.addAll(routes)
            }
        }
    }

    private val filler = Regex(data.stopWords.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) })

    /** 把「怎么」「请问」这类套话换成空格。[text] 要先经过 [foldWidth]。 */
    fun dropFiller(text: String): String = filler.replace(text, " ")

    /** 去掉套话后剩下的实词；中文里的空白没有意义，连起来。 */
    private fun core(query: String): String {
        val words = dropFiller(query.foldWidth()).split(' ', '\n', '\t').filter { it.isNotEmpty() }
        return words.joinToString(if (query.any { it.isHan() }) "" else " ").trimQueryEdges()
    }

    /**
     * [query] 说的是哪些功能，最贴切的在前，返回路由 id。
     * [loose] 时还从整句里找认得的词，「我想查一下挂科」也能到成绩。
     */
    fun routesFor(query: String, loose: Boolean): List<String> {
        val text = core(query)
        if (text.length < 2) return emptyList()
        val spelled = text.length >= MIN_PINYIN && text.all { it in 'a'..'z' }
        val named = routesByTerm.mapNotNull { (term, routes) ->
            val rank = when {
                term == text -> 0
                text in term -> 1
                spelled && PinyinSearch.match(term, text) == PinyinSearch.Kind.Pinyin -> 2
                else -> return@mapNotNull null
            }
            rank to routes
        }.sortedBy { it.first }.flatMap { it.second }.distinct()
        if (named.isNotEmpty() || !loose) return named
        val found = routesByTerm.keys.filter { it.length >= 2 && it !in data.genericWords && text.hasWord(it) }
        return found.filter { word -> found.none { it != word && word in it } }
            .sortedByDescending { it.length }.flatMap { routesByTerm.getValue(it) }.distinct()
    }

    /** [query] 问的是不是首页手上就有的那几样。两个字的说法只认句末，「考试成绩」不是在问考试。 */
    fun answersFor(query: String): List<Answer> {
        val text = core(query)
        if (text.length < 2) return emptyList()
        return data.answers.filterValues { phrases ->
            phrases.any { phrase ->
                val word = core(phrase)
                if (word.length > 2) text.hasWord(word) else word.length == 2 && text.endsWith(word)
            }
        }.keys.sortedBy { it.ordinal }
    }

    private val askWords = data.askWords.sortedByDescending { it.length }

    /** 问地点、电话时说的是什么：「校医院的电话是多少」给「校医院」。太短、认不准的给空。 */
    fun subjectOf(query: String): String {
        var text = core(query)
        while (true) {
            val word = askWords.firstOrNull { text.startsWith(it) || text.endsWith(it) } ?: break
            text = text.removePrefix(word).removeSuffix(word).trim()
        }
        return text.takeIf { it.length >= if (it.any { c -> c.isHan() }) 2 else 3 }.orEmpty()
    }

    private const val MIN_PINYIN = 4
}

private fun Char.isHan() = this in '一'..'鿿'

/** 含有 [word]；字母数字要整词对上，map 不算在 maple 里。 */
private fun String.hasWord(word: String): Boolean {
    fun Char?.joins(edge: Char) = this != null && edge.isAsciiWord() && isAsciiWord()
    var at = indexOf(word)
    while (at >= 0) {
        if (!getOrNull(at - 1).joins(word.first()) && !getOrNull(at + word.length).joins(word.last())) return true
        at = indexOf(word, at + 1)
    }
    return false
}

private fun Char.isAsciiWord() = this in 'a'..'z' || this in '0'..'9'

/** 全角折成半角、转小写。逐字对应，保留原文下标。 */
fun String.foldWidth() = buildString(length) {
    for (ch in this@foldWidth) append((if (ch in '！'..'～') ch - 0xfee0 else ch).lowercaseChar())
}

/** 只去掉首尾标点和空白，不动中间的词。 */
fun String.trimQueryEdges() = trim {
    it.isWhitespace() || when (it.category) {
        CharCategory.START_PUNCTUATION, CharCategory.END_PUNCTUATION,
        CharCategory.INITIAL_QUOTE_PUNCTUATION, CharCategory.FINAL_QUOTE_PUNCTUATION,
        CharCategory.OTHER_PUNCTUATION, CharCategory.DASH_PUNCTUATION,
        CharCategory.CONNECTOR_PUNCTUATION -> true
        else -> false
    }
}
