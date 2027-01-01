package com.xjtu.toolbox.agent

import com.xjtu.toolbox.util.decodeUrlComponentOrNull

private val PHONE = Regex("""(?<!\d)1[3-9]\d{9}(?!\d)""")

/** 中间八位得是真日期，不然动态、文章的长编号也会算进来。 */
private val ID_CARD = Regex("""(?<!\d)[1-9]\d{5}(?:19|20)\d{2}(?:0[1-9]|1[0-2])(?:0[1-9]|[12]\d|3[01])\d{3}[\dXx](?!\d)""")

/** 10 位、以年级开头；秒级时间戳以 17 开头，不会误报。 */
private val STUDENT_ID = Regex("""(?<!\d)[2-4]\d{9}(?!\d)""")

/** 一段文字里疑似的个人信息，只看样子。 */
fun personalDataHints(text: String): List<String> = listOfNotNull(
    "手机号".takeIf { PHONE.containsMatchIn(text) },
    "身份证号".takeIf { ID_CARD.containsMatchIn(text) },
    "学号".takeIf { STUDENT_ID.containsMatchIn(text) },
)

/** 本人的学号和真实姓名，用来认出它们有没有被写进网址；不知道的留空。 */
class OwnIdentity(val studentId: String = "", val name: String = "")

/**
 * [url] 里带着本人的哪几样信息：学号、姓名按 [own] 比，手机号、身份证号看样子，[recorded] 是这次对话读出来过的个人资料（值到栏目名）。
 * 学号不看样子：网页编号也常是十位数字。转义过几层的都解开再看。
 */
fun personalDataInUrl(url: String, own: OwnIdentity, recorded: Map<String, String> = emptyMap()): List<String> {
    val seen = generateSequence(url, ::unescapeOnce).take(MAX_ESCAPES + 1).joinToString("\n")
    fun has(value: String, least: Int) = value.trim().let { it.length >= least && seen.contains(it, ignoreCase = true) }
    return buildList {
        if (has(own.studentId, 2)) add("学号")
        if (has(own.name, 2)) add("姓名")
        addAll(personalDataHints(seen) - "学号")
        recorded.forEach { (value, label) -> if (has(value, LEAST_RECORDED)) add(label) }
    }.distinct()
}

/** 打开 [url] 前要不要问：只在里面带着本人信息时问，别的网址都直接打开。 */
fun pageApproval(url: String, own: OwnIdentity): ToolApproval? {
    val found = personalDataInUrl(url, own, StudentInfoMasking.recorded())
    if (found.isEmpty()) return null
    return ToolApproval("允许小岱打开这个网页？", "网址：$url\n里面带有你的${found.joinToString("、")}。", ToolApproval.Kind.OUTBOUND)
}

/** 资料里的短值多是地名、民族这类常用词，出现在网址里说明不了什么。 */
private const val LEAST_RECORDED = 4
private const val MAX_ESCAPES = 4
private val ESCAPED = Regex("(?:%[0-9A-Fa-f]{2})+")

/** 解一层百分号转义，写坏的那几个照原样留着；没有可解的返回 null。 */
private fun unescapeOnce(text: String): String? =
    text.replace(ESCAPED) { decodeUrlComponentOrNull(it.value) ?: it.value }.takeIf { it != text }
