package com.xjtu.toolbox.profile

import com.xjtu.toolbox.schedule.ScheduleCacheStore
import com.xjtu.toolbox.schedule.readStaleAs
import com.xjtu.toolbox.schedule.writeAs

object StudentInfoCache {
    /** 分区直接编码账号，避免两个不同的账号经文件名字符替换后共用一份缓存。 */
    fun publicStore(accountId: String): com.xjtu.toolbox.platform.KeyValueStore {
        require(accountId.isNotBlank())
        val id = com.xjtu.toolbox.platform.base64UrlEncode(accountId.encodeToByteArray())
        return com.xjtu.toolbox.platform.keyValueStore("student_info_public_$id", retainCorruptCopy = false)
    }

    private const val PUBLIC_CACHE = "student_info_public"

    @kotlinx.serialization.Serializable
    private data class CachedField(val caption: String, val code: String, val value: String)

    /** 上次存下的公开级字段（不论多久前）；没有就是 null。旧版多存的栏目（性别、邮编）读到时从盘上去掉。 */
    fun cachedPublic(cache: ScheduleCacheStore): StudentInfoDoc? {
        val stored = cache.readStaleAs<List<CachedField>>(PUBLIC_CACHE) ?: return null
        val doc = StudentInfoDoc(StudentInfoDoc(stored.mapNotNull { StudentInfoField.of(it.caption, it.code, it.value) }).public)
        if (doc.fields.size < stored.size) savePublic(cache, doc)
        return doc.takeIf { it.fields.isNotEmpty() }
    }

    /** 只存公开级，个人级不写盘。 */
    fun savePublic(cache: ScheduleCacheStore, doc: StudentInfoDoc) {
        cache.writeAs(PUBLIC_CACHE, doc.public.map { CachedField(it.caption, it.code, it.value) })
    }
}
