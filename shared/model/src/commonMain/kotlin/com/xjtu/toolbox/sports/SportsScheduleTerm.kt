package com.xjtu.toolbox.sports

/** 体育系统里的学期名 → 教务的学期代码；对不上返回 null。 */
fun sportsScheduleTerm(name: String): String? {
    val years = Regex("""20\d{2}""").findAll(name).map { it.value }.toList()
    if (years.size != 2 || years[1].toInt() != years[0].toInt() + 1) return null
    val semester = when {
        Regex("""20\d{2}[-－]20\d{2}[-－]1\s*$""").containsMatchIn(name) ||
            listOf("上学期", "第一学期", "秋季", "秋学期").any(name::contains) -> 1 // l10n-ignore
        Regex("""20\d{2}[-－]20\d{2}[-－]2\s*$""").containsMatchIn(name) ||
            listOf("下学期", "第二学期", "春季", "春学期").any(name::contains) -> 2 // l10n-ignore
        else -> return null
    }
    return "${years[0]}-${years[1]}-$semester"
}
