package com.xjtu.toolbox.profile

/** 个人档案页学生资料的字段分级（#721）。 */
enum class StudentFieldLevel {
    /** 公开：学院、专业、班级、年级、辅导员等，直接显示，小岱可读。 */
    PUBLIC,

    /** 个人：本人手机号、邮箱、宿舍，遮挡显示（138\*\*\*\*1234），点一下看完整；小岱每次读取都要用户同意。 */
    PERSONAL,
}

/**
 * 应用收哪些学工资料。只收这里列出的栏目，其余的（证件、银行账户、家庭、户籍、健康、高考成绩等，以及学校新增的）
 * 解析时就丢掉，不进内存、不显示、不给小岱。按学校表单里的栏目名（caption）整个匹配：「家庭电话」不能因为带「电话」收进来。
 */
object StudentInfoPrivacy {

    val publicCaptions = setOf(
        "姓名", "学号", "学院", "书院", "专业", "班级", "书院班级", "年级", "学制", "校区",
        "入学年月", "入学类型", "学籍状态", "学生类别", "培养层次", "导师姓名",
    )

    val personalCaptions = setOf("手机号", "联系电话", "电子信箱", "住宿地址", "宿舍区", "宿舍楼")

    /** 学工表单里叫法不同的几栏，统一成迎新系统那份资料的名字。 */
    private val renamed = mapOf("院系" to "学院", "专业班级" to "班级", "现在年级" to "年级")

    fun nameOf(caption: String): String = caption.trim().let { renamed[it] ?: it }

    /** [caption] 这一栏属于哪一级；不收的栏目是 null。 */
    fun levelOf(caption: String): StudentFieldLevel? = when (nameOf(caption)) {
        in publicCaptions -> StudentFieldLevel.PUBLIC
        in personalCaptions -> StudentFieldLevel.PERSONAL
        else -> null
    }

    /**
     * 个人级值的遮挡。手机号保前 3 后 2（138\*\*\*\*1234），邮箱保前两位和域名，
     * 其余只留前两位——住址、生源地这类后半截就是定位信息，一律不露。
     */
    fun maskValue(value: String): String {
        val v = value.trim()
        if (v.isEmpty()) return v
        val digits = v.filter { it.isDigit() }
        if (digits.length >= 7 && digits.length * 2 >= v.length) {
            // 按「数字在原串里的位置」逐个遮挡：前 3 后 2 保留，中间全打星。
            // 不能用去空格后的连续数字去 replace——「138-1234-5678」里没有这个连续子串。
            val maskedDigits = buildString {
                digits.forEachIndexed { i, c ->
                    append(if (i < 3 || i >= digits.length - 2) c else '*')
                }
            }
            var di = 0
            return buildString {
                v.forEach { ch ->
                    if (ch.isDigit()) append(maskedDigits[di++]) else append(ch)
                }
            }
        }
        val at = v.indexOf('@')
        if (at > 0) {
            val local = v.take(at)
            return if (local.length <= 2) "${local.take(1)}**${v.substring(at)}" else "${local.take(2)}***${v.substring(at)}"
        }
        return if (v.length <= 2) "**" else v.take(2) + "****"
    }
}
