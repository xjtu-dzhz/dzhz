package com.xjtu.toolbox.profile

import com.xjtu.toolbox.auth.AppLoginState
import com.xjtu.toolbox.auth.LoginType
import com.xjtu.toolbox.auth.ensureSite
import com.xjtu.toolbox.ss.SsProfileApi

/** 「我的」页学籍卡要展示的一条 ss 资料字段。 */
internal data class StudentInfoField(
    val caption: String,
    val code: String,
    val value: String,
    val level: StudentFieldLevel,
)

/**
 * 一个栏目的内容：[rows] 每行是一组字段（基本信息单行，家庭成员/教育经历多行）。
 * 敏感栏目的值也在内存里，但只有系统验证通过后 UI 才展示。
 */
internal data class StudentInfoPart(
    val title: String,
    val rows: List<List<StudentInfoField>>,
    val restricted: Boolean,
)

/** 一次现取的 ss 基本信息文档。敏感策略要求不写任何本地缓存，所以只在内存里活一次。 */
internal data class StudentInfoDoc(val parts: List<StudentInfoPart>)

/**
 * 学工系统「基本信息」的取数口：基本信息、家庭成员、教育经历，全部现取，借智慧社区的会话。
 * 这里是敏感字段唯一的取数路径——不落盘、不进 DataCache、不打日志，取完只活在内存里。
 */
internal object StudentInfoSource {
    fun demo(student: com.xjtu.toolbox.demo.DemoStudent): StudentInfoDoc {
        val fields = listOf(
            "姓名" to student.name, "学号" to student.studentId, "学院" to student.department,
            "专业" to student.major, "书院" to student.academy, "校区" to student.campus,
            "年级" to "${student.grade}级", "学制" to "${student.schoolingYears}年", "班级" to student.className,
            "校园卡号" to student.cardNumber,
        ).map { (caption, value) -> StudentInfoField(caption, caption, value, StudentInfoPrivacy.levelOf(caption)) }
        return StudentInfoDoc(listOf(StudentInfoPart("基本信息", listOf(fields), false)))
    }


    /** 未登录统一认证或学工系统不可用时返回 null；学校拒绝的栏目按缺省跳过。 */
    suspend fun fetch(loginState: AppLoginState): StudentInfoDoc? {
        val manager = loginState.sessionManager ?: return null
        val loaded = try {
            // 用户展开卡片才算主动看资料；撞上短信验证时静默退出，不发短信不弹窗
            val site = manager.ensureSite(LoginType.SS, userInitiated = true, silent = true)
            SsProfileApi(site).load(SsProfileApi.Part.entries)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            return null
        }
        val parts = SsProfileApi.Part.entries.mapNotNull { part ->
            val restricted = part != SsProfileApi.Part.BASE
            val rows = loaded[part].orEmpty().map { row ->
                row.map { StudentInfoField(it.caption, it.code, it.value, if (restricted) StudentFieldLevel.SENSITIVE else StudentInfoPrivacy.levelOf(it.caption)) }
            }
            rows.takeIf { it.isNotEmpty() }?.let { StudentInfoPart(part.title, it, restricted) }
        }
        return parts.takeIf { it.isNotEmpty() }?.let(::StudentInfoDoc)
    }
}
