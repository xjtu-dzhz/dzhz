package com.xjtu.toolbox.error

import com.xjtu.toolbox.l10n.ResolvedLanguage

/**
 * 要解析的学校页面。页面里一条数据都没解析出来、又看不出是「没有」时，抛 [PageUnrecognizedException]。
 * [feature] 和 [step] 会写进反馈，只说功能和步骤，不带页面内容和个人信息。
 */
enum class SchoolPage(val feature: String, val step: String, private val zh: String, private val en: String) {
    NOTICES("学校通知", "解析通知列表", "通知列表", "notice list"),
    TEXTBOOKS("教材", "解析教材报表", "教材报表", "textbook report"),
    VENUES("体育场馆", "读取场馆列表", "场馆列表", "venue list"),
    VENUE_SLOTS("体育场馆", "读取场馆时段", "场馆时段", "venue time slots"),
    FACULTY_HOME("教师主页", "解析个人主页", "教师主页", "faculty homepage");

    fun changedMessage(language: ResolvedLanguage): String = when (language) {
        ResolvedLanguage.ZH_CN -> "无法识别$zh，学校页面可能已改版"
        ResolvedLanguage.EN -> "Unable to read the $en. The school page may have changed."
    }

    companion object {
        /** 这句提示说的是哪个页面；不是 [changedMessage] 就是 null。经服务端转过来的错误只剩一句话，前面还加了「场馆：」这样的动作名，所以按结尾来认。 */
        fun ofMessage(message: String?): SchoolPage? = message?.let { text ->
            entries.firstOrNull { page -> ResolvedLanguage.entries.any { text.endsWith(page.changedMessage(it)) } }
        }
    }
}

private val EMPTY_PAGE = Regex("""暂无|没有数据|共\s*0\s*条""")

/** 页面上的文字 [text] 自己说了没有内容。 */
fun saysEmpty(text: String): Boolean = EMPTY_PAGE.containsMatchIn(text)

/** 页面取到了，但结构认不出来。已有的缓存照常显示，不能用空结果盖掉。 */
class PageUnrecognizedException(val page: SchoolPage) : RuntimeException(page.changedMessage(ResolvedLanguage.ZH_CN))
