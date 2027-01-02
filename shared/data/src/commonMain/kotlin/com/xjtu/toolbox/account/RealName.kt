package com.xjtu.toolbox.account

import com.xjtu.toolbox.platform.Log
import kotlinx.coroutines.CancellationException

/**
 * 把学校系统里取到的姓名记到账号上，「我的」、首页问候和小岱都读它。
 *
 * 档案本身只在缓存或内存里，清缓存、重启后就没了；不记下来，学校系统一时连不上时界面就只剩学号。
 * 空的不写，不抹掉已有的。返回这次有没有改动。
 */
fun AccountStore.rememberRealName(accountId: String, name: String?): Boolean {
    val fresh = name?.trim().orEmpty()
    if (fresh.isEmpty() || (get(accountId) ?: return false).nickname == fresh) return false
    return update(accountId) { it.copy(nickname = fresh) } != null
}

/** 依次问几个学校系统要姓名，用第一个给出来的；都没有返回 null，不提示用户。 */
suspend fun firstRealName(vararg sources: suspend () -> String?): String? {
    for (source in sources) {
        try {
            source()?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("RealName", "没取到姓名，换下一个来源：${e.message}") // l10n-ignore
        }
    }
    return null
}
