package com.xjtu.toolbox.schedule

import kotlinx.coroutines.CoroutineScope
import kotlinx.datetime.LocalDate

/**
 * 从 [ScheduleViewModel] 拆出去的几块要用的东西。学期、账号、会话只有 [ScheduleViewModel] 那一份，这里用时现读，不另存。
 * 发请求前先 [captureSession]：回来时不是同一个账号、同一份缓存，结果就不能用。
 */
internal interface ScheduleScope {
    val host: ScheduleHost
    val jobs: CoroutineScope
    /** 按账号绑的，换账号就是另一份。 */
    val cache: ScheduleCacheStore
    val accountId: String
    val studentId: String
    val source: JwxtScheduleSource?
    /** 正在看的学期，还不知道时是空串。 */
    val term: String
    val courses: List<CourseItem>
    val startOfTerm: LocalDate?
    fun editableWeeks(): Int
    fun captureSession(): () -> Boolean
    suspend fun send(event: ScheduleEvent)
}
