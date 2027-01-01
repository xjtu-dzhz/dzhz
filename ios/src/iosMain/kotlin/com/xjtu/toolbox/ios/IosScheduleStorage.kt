package com.xjtu.toolbox.ios

import com.xjtu.toolbox.platform.KeyValueStore
import com.xjtu.toolbox.schedule.CustomCourseStore
import com.xjtu.toolbox.schedule.KeyValueScheduleCacheStore
import com.xjtu.toolbox.schedule.ScheduleStorage
import kotlinx.coroutines.CancellationException

/** iPhone 一直用的那份：课表缓存每个账号一个文件，自建日程所有账号放在一起、每条自带账号。数据存档按这两个名字认。 */
internal class IosScheduleStorage(accountId: String, private val isCurrent: () -> Boolean) : ScheduleStorage {
    private val store = iosAccountStore(IOS_SCHEDULE_CACHE_STORE, accountId)

    override val customCourses: CustomCourseStore get() = iosCustomCourses

    override fun cacheStore(): KeyValueStore = object : KeyValueStore by store {
        override fun putString(key: String, value: String?) {
            requireCurrent()
            store.putString(key, value)
        }

        override fun putStringDurably(key: String, value: String?) {
            requireCurrent()
            store.putStringDurably(key, value)
        }
    }

    /** 只有一个进程读写。 */
    override fun reloadExternal() = Unit

    override fun visitCachedEntries(clear: Boolean): Long {
        requireCurrent()
        return KeyValueScheduleCacheStore(store).visitCache(clear)
    }

    private fun requireCurrent() {
        if (!isCurrent()) throw CancellationException("account switched")
    }
}
