package com.xjtu.toolbox.schedule

import com.xjtu.toolbox.platform.KeyValueStore

/** 一个账号的课表缓存和自建日程存在哪。界面、小组件、提醒、小岱和存档要用同一份。 */
interface ScheduleStorage {
    val customCourses: CustomCourseStore

    /** 课表等缓存；账号已经换掉时写入会抛取消。 */
    fun cacheStore(): KeyValueStore

    /** 别的进程可能改过，读之前重新取一遍。 */
    fun reloadExternal()

    /** 可以清掉的缓存有多大，[clear] 时一并清掉。自建日程不算。 */
    fun visitCachedEntries(clear: Boolean): Long
}
