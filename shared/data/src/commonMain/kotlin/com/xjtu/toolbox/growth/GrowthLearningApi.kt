package com.xjtu.toolbox.growth

import kotlinx.serialization.json.*
import java.io.InputStream

class GrowthMediaInput(val stream: InputStream, val length: Long, private val closeAction: () -> Unit) : AutoCloseable {
    override fun close() = closeAction()
}
data class GrowthClassroomCourse(val id: String, val details: JsonObject, val chapters: List<JsonObject>)
data class GrowthClassroomVideo(val course: GrowthClassroomCourse, val chapter: String, val details: JsonObject) {
    val token get() = details.text("SPFJ")
    val maximumWatchedSeconds get() = details.text("ZDBFSJ").toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
    val totalSeconds get() = (details.text("SC").toDoubleOrNull() ?: 0.0) * 60.0
    val record get() = course.details.text("KCZT") !in setOf("0", "2") && (details.text("WCSC").toDoubleOrNull() ?: 0.0) < (details.text("SC").toDoubleOrNull() ?: 0.0)
}

class GrowthLearningApi(private val api: GrowthBusinessApi) {
    init { require(api.type == GrowthBusinessType.CLASSROOM) }
    val files = api.formIO()
    suspend fun course(id: String): GrowthClassroomCourse {
        require(id.isNotBlank()) { "学校课程标识缺失" }
        val data = api.wrapped("WdkcController/getDetail.do", buildJsonObject { put("KCDM", id) }) as? JsonObject ?: error("学校课程详情格式变化")
        val detail = data["detail"] as? JsonObject ?: error("学校未返回课程详情")
        val chapters = (data["kczjList"] as? JsonArray)?.map { it as? JsonObject ?: error("学校章节格式变化") } ?: error("学校未返回课程章节")
        return GrowthClassroomCourse(id, detail, chapters)
    }
    suspend fun chapter(course: GrowthClassroomCourse, id: String): GrowthClassroomVideo {
        require(course.chapters.any { it.text("ZJDM") == id }) { "该章节不属于当前课程" }
        val data = api.wrapped("WdkcController/getZjDetail.do", buildJsonObject { put("ZJDM", id) }) as? JsonObject ?: error("学校未返回章节详情")
        require(data.text("SPFJ").isNotBlank() && data.text("SC").toDoubleOrNull()?.let { it > 0 } == true) { "学校未提供可播放的视频" }
        return GrowthClassroomVideo(course, id, data)
    }
    suspend fun open(video: GrowthClassroomVideo, offset: Long, length: Long) = api.video(video.token, offset, length)
    suspend fun record(video: GrowthClassroomVideo, seconds: Double) {
        require(video.record && seconds.isFinite() && seconds >= 0 && seconds <= video.totalSeconds + 1) { "无效的学习播放进度" }
        api.wrapped("WdkcController/saveRecord.do", buildJsonObject { put("ZJDM", video.chapter); put("TIME", seconds.coerceAtMost(video.totalSeconds)) }, write = true)
    }
}

data class GrowthCreditCourse(val details: JsonObject, val headers: List<String>, val records: List<JsonObject>)
class GrowthCreditApi(private val api: GrowthBusinessApi) {
    init { require(api.type == GrowthBusinessType.CREDIT) }
    suspend fun detail(id: String): GrowthCreditCourse {
        require(id.isNotBlank())
        val data = api.wrapped("studentPub/getCourseDetail.do", buildJsonObject { put("KCDM", id) }) as? JsonObject ?: error("学校未返回课程学分详情")
        val headers = (data["HEAD"] as? JsonArray)?.map { it.growthText() } ?: emptyList()
        val rows = (data["MXLIST"] as? JsonArray)?.map { it as? JsonObject ?: error("学校学分明细格式变化") } ?: emptyList()
        return GrowthCreditCourse(data, headers, rows)
    }
    suspend fun children(id: String): List<JsonObject> = (api.wrapped("studentPub/getChildrenNode.do", buildJsonObject { put("LS", id) }) as? JsonArray)
        ?.map { it as? JsonObject ?: error("学校学分分类格式变化") } ?: error("学校未返回学分分类")
}
