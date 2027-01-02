package com.xjtu.toolbox.lms

import kotlin.time.Instant
import kotlinx.serialization.Serializable

// 网页接口 `/api/lms*` 的数据格式：服务端写、网页端读，两边用同一份，字段不会一边改了另一边没跟上。

/** `GET /api/lms/due` 的 `data`：日程页「接下来」那一栏（未提交 + 有截止）。 */
@Serializable
data class LmsDueData(val count: Int = 0, val items: List<LmsDueDto> = emptyList())

/** 一条作业截止（`:model` 的 [LmsDue] 的线上形状；作业标题/课程名不是个人数据）。 */
@Serializable
data class LmsDueDto(
    val courseId: Int = 0,
    val courseName: String = "",
    val activityId: Int = 0,
    val title: String = "",
    /** 上游给的截止文本，原样留（`:model` 的 `LmsDue.deadline`）。 */
    val deadline: String = "",
    val submitted: Boolean = false,
    /** 学堂的「测试」：只进待办，不进日程。 */
    val exam: Boolean = false,
    /** 这一条是什么时候拉到的（ISO-8601；0 ⇒ null）。 */
    val fetchedAt: String? = null,
)

fun LmsDue.toDto(): LmsDueDto = LmsDueDto(
    courseId = courseId,
    courseName = courseName,
    activityId = activityId,
    title = title,
    deadline = deadline,
    submitted = submitted,
    exam = exam,
    fetchedAt = fetchedAt.takeIf { it > 0L }?.let { Instant.fromEpochMilliseconds(it).toString() },
)
/** `GET /api/lms/activities` 的 `data`。 */
@Serializable
data class LmsActivitiesData(
    /** 请求里那个课程 id，原样回。 */
    val courseId: Int = 0,
    val count: Int = 0,
    val activities: List<LmsActivityBriefDto> = emptyList(),
)

/** 一门课的活动加分栏；[homeworkSubmitted] 的键是作业 id（JSON 对象键只能是字符串）。 */
@Serializable
data class LmsOutlineData(
    val courseId: Int = 0,
    val activities: List<LmsActivityBriefDto> = emptyList(),
    val categories: List<LmsCategoryDto> = emptyList(),
    val homeworkSubmitted: Map<String, Boolean> = emptyMap(),
)

/** 一栏：新站栏目名（`courseware`、`homework`…）与成员活动 id。 */
@Serializable
data class LmsCategoryDto(val key: String = "", val activityIds: List<Int> = emptyList())

/** 列表里的一条活动（`:core` 的 [LmsActivity] 在列表接口里能给出来的那些格）。 */
@Serializable
data class LmsActivityBriefDto(
    val id: Int = 0,
    val courseId: Int = 0,
    val type: String = "",
    val title: String = "",
    val moduleId: Int? = null,
    val startTime: String? = null,
    val visibleStartAt: String? = null,
    val endTime: String? = null,
    /** 截止时间：**只有列表接口给**（详情里没有），见[LmsActivity.deadline]。 */
    val deadline: String? = null,
    val submitByGroup: Boolean = false,
    val published: Boolean = false,
    val createdAt: String = "",
    val updatedAt: String = "",
    /** 活动是否已结束（学堂关掉后附件 `/blob` 会 403）。 */
    val isClosed: Boolean = false,
)

/** `GET /api/lms/activity` 的 `data`。 */
@Serializable
data class LmsActivityData(
    val id: Int = 0,
    val courseId: Int = 0,
    val type: String = "",
    val title: String = "",
    /** 正文原文（HTML）：作业/课件在 `data.description`，页面型在 `data.content`（`:data` 挑好的那个）。 */
    val description: String? = null,
    val moduleId: Int? = null,
    val startTime: String? = null,
    val visibleStartAt: String? = null,
    val endTime: String? = null,
    val deadline: String? = null,
    val published: Boolean = false,
    val createdAt: String = "",
    val updatedAt: String = "",
    val isClosed: Boolean = false,
    /** 附件**元数据**；三个下载/预览地址不投影。 */
    val uploads: List<LmsUploadDto> = emptyList(),
    /** `type == "homework"` 时的那一块。 */
    val homework: LmsHomeworkDto? = null,
    /** `type == "lesson"` 时的那一块。 */
    val lesson: LmsLessonDto? = null,
    /** `type == "lecture_live"` 时的那一块。 */
    val live: LmsLiveDto? = null,
)

/** 一份附件的元数据（`{id, name, type, size}`，**没有地址**）。 */
@Serializable
data class LmsUploadDto(val id: Int = 0, val name: String = "", val type: String = "", val size: Long = 0)

/** 作业专有格。 */
@Serializable
data class LmsHomeworkDto(
    val submitByGroup: Boolean = false,
    val groupId: Int? = null,
    val groupSetName: String? = null,
    val userSubmitCount: Int = 0,
    val averageScore: Double? = null,
    val highestScore: Double? = null,
    val lowestScore: Double? = null,
    /** 已批阅人数。 */
    val hasScoreCount: Int? = null,
    /** 允许提交次数；[nonSubmitTimes] 为 true 表示不限次。 */
    val submitTimes: Int? = null,
    val nonSubmitTimes: Boolean = false,
)

/** 课堂专有格。视频列表与地址不投影，只给条数。 */
@Serializable
data class LmsLessonDto(val lessonStart: String? = null, val lessonEnd: String? = null, val replayVideoCount: Int = 0)

/** 直播专有格。流地址与回放列表不投影。 */
@Serializable
data class LmsLiveDto(
    val liveRoomName: String? = null,
    val liveRoomCode: String? = null,
    val liveStatus: String? = null,
    val externalLiveId: Int? = null,
    val viewLive: Boolean = false,
    val viewRecord: Boolean = false,
)

fun LmsActivity.toBriefDto() = LmsActivityBriefDto(
    id = id,
    courseId = courseId,
    // 学校的原始类型串：认不出的新类型也照传，客户端据此分栏、显示
    type = typeValue.ifEmpty { type.value },
    title = title,
    moduleId = moduleId,
    startTime = startTime,
    visibleStartAt = visibleStartAt,
    endTime = endTime,
    deadline = deadline,
    submitByGroup = submitByGroup,
    published = published,
    createdAt = createdAt,
    updatedAt = updatedAt,
    isClosed = isClosed,
)

fun LmsActivity.toDetailDto() = LmsActivityData(
    id = id,
    courseId = courseId,
    type = typeValue.ifEmpty { type.value },
    title = title,
    description = description,
    moduleId = moduleId,
    startTime = startTime,
    visibleStartAt = visibleStartAt,
    endTime = endTime,
    deadline = deadline,
    published = published,
    createdAt = createdAt,
    updatedAt = updatedAt,
    isClosed = isClosed,
    uploads = uploads.map { LmsUploadDto(id = it.id, name = it.name, type = it.type, size = it.size) },
    homework = if (type == LmsActivityType.HOMEWORK) {
        LmsHomeworkDto(
            submitByGroup = submitByGroup,
            groupId = groupId,
            groupSetName = groupSetName,
            userSubmitCount = userSubmitCount,
            averageScore = averageScore,
            highestScore = highestScore,
            lowestScore = lowestScore,
            hasScoreCount = hasScoreCount,
            submitTimes = submitTimes,
            nonSubmitTimes = nonSubmitTimes,
        )
    } else {
        null
    },
    lesson = if (type == LmsActivityType.LESSON) {
        LmsLessonDto(lessonStart = lessonStart, lessonEnd = lessonEnd, replayVideoCount = replayVideoCount)
    } else {
        null
    },
    live = if (type == LmsActivityType.LECTURE_LIVE) {
        LmsLiveDto(
            liveRoomName = liveRoomName,
            liveRoomCode = liveRoomCode,
            liveStatus = liveStatus,
            externalLiveId = externalLiveId,
            viewLive = viewLive,
            viewRecord = viewRecord,
        )
    } else {
        null
    },
)

// ── 网页端读回模型 ────────────────────────────────────────────────

fun LmsDueDto.toDue() = LmsDue(
    courseId = courseId,
    courseName = courseName,
    activityId = activityId,
    title = title,
    deadline = deadline,
    submitted = submitted,
    exam = exam,
    // 0 = 不知道什么时候拉的
    fetchedAt = fetchedAt?.let { runCatching { Instant.parse(it).toEpochMilliseconds() }.getOrNull() } ?: 0L,
)

fun LmsActivityBriefDto.toActivity() = LmsActivity(
    id = id,
    courseId = courseId,
    type = LmsActivityType.fromString(type),
    typeValue = type,
    title = title,
    moduleId = moduleId,
    startTime = startTime,
    visibleStartAt = visibleStartAt,
    endTime = endTime,
    deadline = deadline,
    submitByGroup = submitByGroup,
    published = published,
    createdAt = createdAt,
    updatedAt = updatedAt,
    isClosed = isClosed,
)

/** 不下发的那些格（附件地址、回放与直播地址、提交记录）留模型的默认值。 */
fun LmsActivityData.toActivity() = LmsActivity(
    id = id,
    courseId = courseId,
    type = LmsActivityType.fromString(type),
    typeValue = type,
    title = title,
    description = description,
    moduleId = moduleId,
    startTime = startTime,
    visibleStartAt = visibleStartAt,
    endTime = endTime,
    deadline = deadline,
    published = published,
    createdAt = createdAt,
    updatedAt = updatedAt,
    isClosed = isClosed,
    uploads = uploads.map { LmsUpload(id = it.id, name = it.name, type = it.type, size = it.size) },
    submitByGroup = homework?.submitByGroup ?: false,
    groupId = homework?.groupId,
    groupSetName = homework?.groupSetName,
    userSubmitCount = homework?.userSubmitCount ?: 0,
    averageScore = homework?.averageScore,
    highestScore = homework?.highestScore,
    lowestScore = homework?.lowestScore,
    hasScoreCount = homework?.hasScoreCount,
    submitTimes = homework?.submitTimes,
    nonSubmitTimes = homework?.nonSubmitTimes ?: false,
    lessonStart = lesson?.lessonStart,
    lessonEnd = lesson?.lessonEnd,
    replayVideoCount = lesson?.replayVideoCount ?: 0,
    liveRoomName = live?.liveRoomName,
    liveRoomCode = live?.liveRoomCode,
    liveStatus = live?.liveStatus,
    externalLiveId = live?.externalLiveId,
    viewLive = live?.viewLive ?: false,
    viewRecord = live?.viewRecord ?: false,
)
