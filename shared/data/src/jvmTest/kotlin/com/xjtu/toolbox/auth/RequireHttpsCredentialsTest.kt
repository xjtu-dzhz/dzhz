package com.xjtu.toolbox.auth

import java.io.IOException
import java.net.ServerSocket
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * `requireHttpsCredentials`（插件站点专用）的逐跳明文拦截（CodeRabbit 七轮 Major）：
 * 凭据 POST 自身的 307/308 降级跳转会保留请求体，网络拦截器在任何明文跳转的请求字节发出前直接失败。
 * 用本地监听 socket 保证连接可建立（网络拦截器在连接之后、发送之前运行）：
 * 开启时连接成功但请求不会发出（消息含 cleartext hop）；关闭时请求正常到达对端。
 */
class RequireHttpsCredentialsTest {

    @Test
    fun 开启后明文请求在发出前被拦截() {
        ServerSocket(0).use { server ->
            // 接受连接即可；拦截器开启时请求字节根本不会写过来
            Thread {
                runCatching { server.accept().use { it.getInputStream().readNBytes(16) } }
            }.apply { isDaemon = true }.start()

            val login = XJTULogin("https://cas.xjtu.edu.cn/cas/login", requireHttpsCredentials = true)
            val e = runCatching {
                login.client.newCall(Request.Builder().url("http://127.0.0.1:${server.localPort}/x").build()).execute()
            }.exceptionOrNull()
            assertNotNull(e, "明文请求应失败")
            assertTrue(
                e is IOException && e.message.orEmpty().contains("cleartext hop"),
                "期望拦截器抛 cleartext hop，实际：${e::class.simpleName}: ${e.message}",
            )
        }
    }

    @Test
    fun 默认关闭时明文请求正常发出() {
        ServerSocket(0).use { server ->
            val received = java.util.concurrent.atomic.AtomicBoolean(false)
            Thread {
                runCatching {
                    server.accept().use { s ->
                        s.getInputStream().readNBytes(64)
                        received.set(true)
                    }
                }
            }.apply { isDaemon = true }.start()

            val login = XJTULogin("https://cas.xjtu.edu.cn/cas/login")
            runCatching {
                login.client.newCall(Request.Builder().url("http://127.0.0.1:${server.localPort}/x").build()).execute()
            }
            assertTrue(received.get(), "默认（非插件站点）不应有明文拦截")
        }
    }
}
