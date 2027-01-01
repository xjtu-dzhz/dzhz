package com.xjtu.toolbox.profile

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.util.singletonState

/**
 * 单姓：公安部户政管理研究中心《二〇二〇年全国姓名报告》表 1「2020年百家姓」，按人口从多到少的前 100 个。
 * 复姓：同一份报告「常见复姓」一节列出的 14 个。
 * 出处：https://china.huanqiu.com/article/41qRMMCzCVs （环球网转载，含原表）
 */
private const val SURNAMES =
    "王李张刘陈杨黄赵吴周徐孙马朱胡郭何林罗高郑梁谢宋唐许韩邓冯曹彭曾肖田董潘袁蔡蒋余于杜叶程魏苏吕丁任卢" +
        "姚沈钟姜崔谭陆范汪廖石金韦贾夏付方邹熊白孟秦邱侯江尹薛闫段雷龙黎史陶贺毛郝顾龚邵万覃武钱戴严莫孔向常"

private val COMPOUND_SURNAMES =
    setOf("欧阳", "上官", "皇甫", "令狐", "诸葛", "司徒", "司马", "申屠", "夏侯", "贺兰", "完颜", "慕容", "尉迟", "长孙")

/** 人口最多的 20 个单姓。名字的第二个字是它们时，可能是父姓加母姓。 */
private val MAJOR_SURNAMES = SURNAMES.take(20)

/**
 * 有把握时只叫名字：张建国、欧阳建国都是「建国」，其余都叫全名：
 * 两个字的、去掉复姓只剩一个字的、四个字却不是复姓的、可能是父母双姓的（张杨果）、表外的姓，
 * 以及带间隔号、字母、生僻字（不在基本汉字区）的。
 */
fun callNameOf(fullName: String): String {
    val name = fullName.filterNot { it.isWhitespace() }
    return when {
        name.any { it !in '一'..'鿿' } -> fullName.trim()
        name.take(2) in COMPOUND_SURNAMES -> if (name.length == 4) name.drop(2) else name
        name.length == 3 && name[0] in SURNAMES && name[1] !in MAJOR_SURNAMES -> name.drop(1)
        else -> name
    }
}

enum class CallNameMode(val key: String) {
    /** 只叫名字，认不准时叫全名。 */
    GIVEN("given"),
    FULL("full"),
    CUSTOM("custom"),
    HIDDEN("hidden"),
}

/** 「怎么称呼你」：首页和小岱共用，按账号分开存在本机。 */
object CallNames {
    const val MAX_LENGTH = 12

    /** 没选过时怎么叫。要改默认只改这一处。 */
    val DEFAULT = CallNameMode.GIVEN
    private const val MODE = "call_name_mode"
    private const val CUSTOM = "call_name"
    private var revision by singletonState { mutableIntStateOf(0) }

    private fun store(account: String?) = keyValueStore(PERSONAL_STORE + AccountContext.suffixFor(account))

    fun mode(account: String?): CallNameMode = revision.let {
        val saved = store(account).getString(MODE)
        CallNameMode.entries.firstOrNull { it.key == saved } ?: DEFAULT
    }

    /** 自己写的那个；没写过是空串。 */
    fun custom(account: String?): String = revision.let { store(account).getString(CUSTOM).orEmpty() }

    /** 怎么称呼 [account]；空串是不称呼。自己写的还空着时按默认的来。 */
    fun of(account: String?, fullName: String): String = when (val mode = mode(account)) {
        CallNameMode.CUSTOM -> custom(account).ifEmpty { written(DEFAULT, fullName) }
        else -> written(mode, fullName)
    }

    private fun written(mode: CallNameMode, fullName: String): String = when (mode) {
        CallNameMode.HIDDEN, CallNameMode.CUSTOM -> ""
        CallNameMode.FULL -> fullName.trim()
        CallNameMode.GIVEN -> callNameOf(fullName)
    }

    /**
     * 写进小岱用户画像的称呼，空串是不写。画像会发给模型服务商：
     * 称呼就是真实姓名时（「张伟」分不出名字），用户自己选过才写。
     */
    fun forAgent(account: String?, fullName: String): String {
        val name = of(account, fullName)
        val picked = store(account).getString(MODE) == CallNameMode.FULL.key || mode(account) == CallNameMode.CUSTOM && custom(account).isNotEmpty()
        return if (picked || name.filterNot { it.isWhitespace() } != fullName.filterNot { it.isWhitespace() }) name else ""
    }

    fun set(account: String?, mode: CallNameMode) {
        store(account).putString(MODE, mode.key)
        revision++
    }

    fun setCustom(account: String?, name: String) {
        store(account).putString(CUSTOM, clean(name))
        set(account, CallNameMode.CUSTOM)
    }

    /** 称呼会写进小岱的系统提示：只留一行，长度有限。 */
    fun clean(name: String): String =
        name.map { if (it.isISOControl() || it == '\u2028' || it == '\u2029') ' ' else it }.joinToString("").trim().take(MAX_LENGTH).trim()
}

/** 称呼和常用校区存在一起。名字不能改。 */
internal const val PERSONAL_STORE = "personal"
