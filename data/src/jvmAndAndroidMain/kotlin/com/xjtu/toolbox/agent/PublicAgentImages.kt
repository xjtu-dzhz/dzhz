package com.xjtu.toolbox.agent

import com.xjtu.toolbox.network.HttpClients
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

private val client by lazy {
    // 图片地址是模型给的：走和联网搜索同一套公网策略，不让它摸到内网
    PublicNetwork.applyPublicNetworkPolicy(HttpClients.base.newBuilder())
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
}

/** 小岱回复里的远程图，安卓和桌面同一份。各个小岱页面共用缓存。 */
val publicAgentImages: AgentImageLoader = NetworkAgentImageLoader(
    fetchBytes = { url, maxBytes ->
        withContext(Dispatchers.IO) {
            client.newCall(Request.Builder().url(url).get().build()).execute().use { resp ->
                val len = resp.body.contentLength()
                if (!resp.isSuccessful || len > maxBytes) null else resp.body.bytes()
            }
        }
    },
)
