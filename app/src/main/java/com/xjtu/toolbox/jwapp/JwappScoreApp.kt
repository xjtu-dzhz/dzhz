package com.xjtu.toolbox.jwapp

import android.content.Context
import com.xjtu.toolbox.data.DataCache
import kotlinx.coroutines.Dispatchers

/** `:app` 侧的成绩屏缓存：账号分目录的 [DataCache] 套上共享的 [StoreJwappScoreCache]。 */
fun appJwappScoreCache(context: Context, accountId: String?): JwappScoreCache =
    StoreJwappScoreCache(DataCache(context.applicationContext, accountId), Dispatchers.IO)
