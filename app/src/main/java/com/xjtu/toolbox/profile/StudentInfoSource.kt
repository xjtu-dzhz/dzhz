package com.xjtu.toolbox.profile

import com.xjtu.toolbox.auth.AppLoginState
import com.xjtu.toolbox.auth.ensureSite
import com.xjtu.toolbox.growth.GrowthBusinessApi
import com.xjtu.toolbox.growth.GrowthBusinessType
import com.xjtu.toolbox.growth.GrowthProfileApi
import com.xjtu.toolbox.growth.GrowthProfilePart
import com.xjtu.toolbox.growth.growthText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
 * 成长支持「基本信息」的取数口：基本信息栏目、家庭成员、教育经历，全部现取。
 * 这里是敏感字段唯一的取数路径——不落盘、不进 DataCache、不打日志，取完只活在内存里。
 */
internal object StudentInfoSource {

    /** 未登录统一认证或成长支持不可用时返回 null；学校拒绝的栏目按缺省跳过。 */
    suspend fun fetch(loginState: AppLoginState): StudentInfoDoc? = withContext(Dispatchers.IO) {
        // 演示模式（#843）：学籍卡 ss 区与小岱 student_info 工具统一返回假资料
        if (com.xjtu.toolbox.demo.DemoFlag.active) return@withContext com.xjtu.toolbox.demo.DummyProfile.studentInfo
        val manager = loginState.sessionManager ?: return@withContext null
        val site = try {
            // 用户展开卡片才算主动看资料；撞上短信验证时静默退出，不发短信不弹窗
            manager.ensureSite(GrowthBusinessType.PROFILE.siteKey, userInitiated = true, silent = true)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            return@withContext null
        }
        val api = GrowthProfileApi(GrowthBusinessApi(site, GrowthBusinessType.PROFILE))
        val parts = buildList {
            basePart(api)?.let { add(it) }
            restrictedPart(api, GrowthProfilePart.FAMILY, "家庭成员")?.let { add(it) }
            restrictedPart(api, GrowthProfilePart.EDUCATION, "教育经历")?.let { add(it) }
        }
        if (parts.all { it.rows.isEmpty() }) null else StudentInfoDoc(parts)
    }

    private fun mapRow(doc: com.xjtu.toolbox.growth.GrowthRecordDocument, row: kotlinx.serialization.json.JsonObject, levelOf: (String) -> StudentFieldLevel): List<StudentInfoField> =
        doc.fields.filterNot { it.hidden }.mapNotNull { field ->
            // 选择类字段（学院/政治面貌等）原生页优先读 XXX_DISPLAY 的显示值，这里同口径，避免把代码当名称
            val value = row["${field.name}_DISPLAY"]?.growthText()?.trim().orEmpty()
                .ifBlank { row[field.name]?.growthText()?.trim().orEmpty() }
            if (value.isEmpty()) return@mapNotNull null
            StudentInfoField(field.caption, field.name, value, levelOf(field.caption))
        }

    /** 基本信息栏目：按字段名分级。 */
    private suspend fun basePart(api: GrowthProfileApi): StudentInfoPart? {
        val doc = runCatching { api.load(GrowthProfilePart.BASE) }.getOrNull() ?: return null
        val row = doc.rows.firstOrNull() ?: return null
        val fields = mapRow(doc, row) { StudentInfoPrivacy.levelOf(it) }
        if (fields.isEmpty()) return null
        return StudentInfoPart("基本信息", listOf(fields), restricted = false)
    }

    /** 家庭成员 / 教育经历：整栏从严，每行每个字段都按敏感处理。 */
    private suspend fun restrictedPart(api: GrowthProfileApi, part: GrowthProfilePart, title: String): StudentInfoPart? {
        val doc = runCatching { api.load(part) }.getOrNull() ?: return null
        val rows = doc.rows.map { mapRow(doc, it) { StudentFieldLevel.SENSITIVE } }.filter { it.isNotEmpty() }
        if (rows.isEmpty()) return null
        return StudentInfoPart(title, rows, restricted = true)
    }
}
