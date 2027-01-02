package com.xjtu.toolbox.ios

import com.xjtu.toolbox.campus.IosCampusSession
import com.xjtu.toolbox.campus.fetchSchedule
import com.xjtu.toolbox.campus.timetable
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.schedule.CustomCourseStore
import com.xjtu.toolbox.schedule.JwxtScheduleSource
import com.xjtu.toolbox.schedule.KeyValueCustomCourseStore
import com.xjtu.toolbox.schedule.ScheduleCacheStore
import com.xjtu.toolbox.schedule.ensureScheduleCache

/**
 * 自建日程的存储名，与桌面一致，数据存档按它认。所有账号放在一份里，每条自带账号；
 * 删账号时用 `iosCustomCourses.deleteByAccount`。
 */
internal const val IOS_CUSTOM_COURSE_STORE = "custom_courses"

internal val iosCustomCourses: CustomCourseStore by lazy { KeyValueCustomCourseStore(keyValueStore(IOS_CUSTOM_COURSE_STORE)) }

/** 缺哪学期（[term] 为空是本学期）的课表就补哪学期；[studentId] 给了才补教材。 */
internal suspend fun ensureIosSchedule(
    workspace: IosWorkspace,
    session: IosCampusSession,
    cache: ScheduleCacheStore = workspace.cache,
    timetable: JwxtScheduleSource = session.timetable(interactive = false),
    term: String? = null,
    studentId: String? = session.accountId,
    isCurrent: () -> Boolean = workspace::isCurrent,
) = ensureScheduleCache(
    cache, timetable, term, studentId, isCurrent,
    fetchCourses = { session.fetchSchedule(timetable, it, userInitiated = false).courses },
    holidays = { workspace.holidays.peekCached(cache) },
)
