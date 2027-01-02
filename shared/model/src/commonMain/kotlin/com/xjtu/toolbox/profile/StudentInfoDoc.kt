package com.xjtu.toolbox.profile

/** 个人档案页要展示的一条学工资料。用 [of] 创建，不收的栏目不会有对象。 */
class StudentInfoField private constructor(
    val caption: String,
    val code: String,
    val value: String,
    val level: StudentFieldLevel,
) {
    companion object {
        /** [caption] 不在收取范围内（见 [StudentInfoPrivacy]）时返回 null。 */
        fun of(caption: String, code: String, value: String): StudentInfoField? =
            StudentInfoPrivacy.levelOf(caption)?.let { StudentInfoField(StudentInfoPrivacy.nameOf(caption), code, value, it) }
    }
}

/** 一次现取的学工基本信息。落盘的只有公开级，其余只在内存里活一次。 */
class StudentInfoDoc(val fields: List<StudentInfoField>) {
    val public: List<StudentInfoField> get() = fields.filter { it.level == StudentFieldLevel.PUBLIC }
}
