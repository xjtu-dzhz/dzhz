package com.xjtu.toolbox.jiaocai1

import com.xjtu.toolbox.schedule.ScheduleCacheStore
import com.xjtu.toolbox.schedule.readAs
import com.xjtu.toolbox.schedule.writeAs

/** 分类树落在按账号的 JSON 缓存里；键 `jiaocai1_classify_v2` 不能改（老缓存靠它命中）。 */
class StoreJiaocai1Cache(private val store: ScheduleCacheStore) : Jiaocai1Cache {

    override fun readCategories(maxAgeMs: Long): List<Jiaocai1Category>? = store.readAs(KEY, maxAgeMs)

    override fun writeCategories(items: List<Jiaocai1Category>) = store.writeAs(KEY, items)

    private companion object {
        const val KEY = "jiaocai1_classify_v2"
    }
}
