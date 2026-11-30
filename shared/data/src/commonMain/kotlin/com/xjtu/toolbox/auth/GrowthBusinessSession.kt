package com.xjtu.toolbox.auth

import com.xjtu.toolbox.growth.GrowthBusinessApi
import com.xjtu.toolbox.growth.GrowthBusinessType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException

class GrowthBusinessSession(val type: GrowthBusinessType) : CasSiteSession(type.siteKey, type.title, mustUseWebVpn = false) {
    override fun createLogin(client: OkHttpClient, visitorId: String?, cachedRsaKey: String?): XJTULogin =
        object : XJTULogin(type.index, client, visitorId, cachedRsaKey) {
            override fun postLogin(response: Response) {
                initializeGrowthRole(client, type.appName, type.index)
                if (!runBlocking { GrowthBusinessApi(this@GrowthBusinessSession, type).probe() }) throw IOException("${type.title}尚未取得业务权限")
            }
        }
    override suspend fun validateLogin(): Boolean = withContext(Dispatchers.IO) { GrowthBusinessApi(this@GrowthBusinessSession, type).probe() }
}
