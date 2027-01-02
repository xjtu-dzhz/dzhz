// l10n-ignore-file (upstream caption keys & demo fixture)
package com.xjtu.toolbox.profile

import com.xjtu.toolbox.auth.AppLoginState
import com.xjtu.toolbox.auth.AuthExpiredException
import com.xjtu.toolbox.data.DataCache

/** 学工系统「基本信息」的取数口，借智慧社区的会话。只有公开级存进账号缓存，打开页面先显示、没网也能看。 */
internal object StudentInfoSource {
    fun cachedPublic(context: android.content.Context, accountId: String): StudentInfoDoc? =
        accountId.takeIf { it.isNotBlank() }?.let { StudentInfoCache.cachedPublic(DataCache(context, it)) }

    fun savePublic(context: android.content.Context, accountId: String, doc: StudentInfoDoc) {
        if (accountId.isNotBlank()) StudentInfoCache.savePublic(DataCache(context, accountId), doc)
    }

    fun demo(student: com.xjtu.toolbox.demo.DemoStudent) = StudentInfoDoc(
        listOf(
            "姓名" to student.name, "学号" to student.studentId, "学院" to student.department,
            "专业" to student.major, "书院" to student.academy, "校区" to student.campus,
            "年级" to "${student.grade}级", "学制" to "${student.schoolingYears}年", "班级" to student.className,
        ).mapNotNull { (caption, value) -> StudentInfoField.of(caption, caption, value) },
    )

    /** 保留登录失败的类型供档案页提示，见 [loadStudentInfo]。 */
    suspend fun load(loginState: AppLoginState, interactive: Boolean): StudentInfoDoc? =
        (loginState.sessionManager ?: throw AuthExpiredException()).loadStudentInfo(interactive)

    /** 小岱仅需要知道资料是否可用。 */
    suspend fun fetch(loginState: AppLoginState): StudentInfoDoc? = try {
        load(loginState, interactive = false)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}
