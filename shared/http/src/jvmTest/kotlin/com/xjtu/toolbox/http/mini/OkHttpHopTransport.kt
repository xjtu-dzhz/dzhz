package com.xjtu.toolbox.http.mini

import java.util.concurrent.TimeUnit as JTimeUnit
import kotlinx.io.IOException
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * 测试用单跳传输：用真 OkHttp 发一跳，关掉跳转、cookie、重试。
 * 迷你实现 + 这个传输 应当和「纯 OkHttp」行为一致，这正是对照测试要验证的。
 */
class OkHttpHopTransport : OneHopTransport {
  private val base: okhttp3.OkHttpClient =
    okhttp3.OkHttpClient.Builder()
      .followRedirects(false)
      .followSslRedirects(false)
      .cookieJar(okhttp3.CookieJar.NO_COOKIES)
      .retryOnConnectionFailure(false)
      .build()

  override fun newHop(request: Request, timeouts: HopTimeouts): Hop {
    val client =
      base.newBuilder()
        .connectTimeout(timeouts.connectMillis.toLong(), JTimeUnit.MILLISECONDS)
        .readTimeout(timeouts.readMillis.toLong(), JTimeUnit.MILLISECONDS)
        .writeTimeout(timeouts.writeMillis.toLong(), JTimeUnit.MILLISECONDS)
        .build()
    val builder = okhttp3.Request.Builder().url(request.url.toString())
    for (i in 0 until request.headers.size) builder.addHeader(request.headers.name(i), request.headers.value(i))
    val body = request.body?.toByteArray()?.toRequestBody(null)
    builder.method(request.method, body ?: if (HttpMethod.requiresRequestBody(request.method)) ByteArray(0).toRequestBody(null) else null)
    val call = client.newCall(builder.build())
    return object : Hop {
      override fun execute(): HopResponse {
        val r =
          try {
            call.execute()
          } catch (e: java.net.SocketTimeoutException) {
            throw SocketTimeoutException(e.message)
          } catch (e: java.io.IOException) {
            throw IOException(e.message, e)
          }
        val headers = Headers.Builder()
        for (i in 0 until r.headers.size) headers.addLenient(r.headers.name(i), r.headers.value(i))
        return HopResponse(r.code, r.message, Protocol.HTTP_1_1, headers.build(), r.body.source())
      }

      override fun cancel() = call.cancel()
    }
  }

  override fun runAsync(block: () -> Unit) {
    Thread(block).apply { isDaemon = true }.start()
  }
}
