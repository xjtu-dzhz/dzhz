package com.xjtu.toolbox.profile

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.util.singletonState

/** 常见单姓。不在这里面的当作认不准，叫全名。 */
private const val SURNAMES =
    "王李张刘陈杨黄赵吴周徐孙马朱胡郭何高林罗郑梁谢宋唐许韩冯邓曹彭曾肖田董袁潘于蒋蔡余杜叶程苏魏吕丁任沈姚卢姜崔钟谭陆汪范金石廖贾夏韦付方白邹孟熊秦邱江尹薛闫段雷侯龙史陶黎贺顾毛郝龚邵万钱严覃武戴莫孔向汤" +
        "常温康施文牛樊葛邢安齐易乔伍庞颜倪庄聂章鲁岳翟殷詹申欧耿关兰焦俞左柳甘祝包宁尚符舒阮柯纪梅童凌毕单季裴霍涂成苗谷盛曲翁冉骆蓝路游辛靳欧管柴蒙鲍华喻祁蒲房滕屈饶解牟艾尤阳时穆农司卓古吉缪简车项连芦麦褚娄窦戚岑景党宫费卜冷晏席卫米柏宗瞿桂全佟应臧闵苟邬边卞姬师和仇栾隋商刁沙荣巫寇桑郎甄丛仲虞敖巩明佘池查麻苑迟邝"

private val COMPOUND_SURNAMES = setOf(
    "欧阳", "司马", "上官", "诸葛", "东方", "皇甫", "尉迟", "公孙", "慕容", "令狐", "宇文", "长孙", "司徒", "夏侯",
    "端木", "百里", "呼延", "南宫", "轩辕", "独孤", "申屠", "澹台", "闻人", "太史", "东郭", "西门", "钟离", "司空", "公冶", "濮阳",
)

/**
 * 有把握时只叫名字：张建国、欧阳建国都是「建国」。
 * 两个字的、去掉复姓只剩一个字的、四个字的单姓、带间隔号或字母的、姓氏不常见的，都叫全名。
 */
fun callNameOf(fullName: String): String {
    val name = fullName.trim()
    return when {
        name.any { it !in '一'..'鿿' } -> name
        name.take(2) in COMPOUND_SURNAMES -> if (name.length == 4) name.drop(2) else name
        name.length == 3 && name[0] in SURNAMES -> name.drop(1)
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
    private const val MODE = "call_name_mode"
    private const val CUSTOM = "call_name"
    private var revision by singletonState { mutableIntStateOf(0) }

    private fun store(account: String?) = keyValueStore(PERSONAL_STORE + AccountContext.suffixFor(account))

    fun mode(account: String?): CallNameMode = revision.let {
        val saved = store(account).getString(MODE)
        CallNameMode.entries.firstOrNull { it.key == saved } ?: CallNameMode.GIVEN
    }

    /** 自己写的那个；没写过是空串。 */
    fun custom(account: String?): String = revision.let { store(account).getString(CUSTOM).orEmpty() }

    /** 怎么称呼 [account]；空串是不称呼。自己写的还空着时按默认的来。 */
    fun of(account: String?, fullName: String): String = when (mode(account)) {
        CallNameMode.HIDDEN -> ""
        CallNameMode.FULL -> fullName.trim()
        CallNameMode.CUSTOM -> custom(account).ifEmpty { callNameOf(fullName) }
        CallNameMode.GIVEN -> callNameOf(fullName)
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
