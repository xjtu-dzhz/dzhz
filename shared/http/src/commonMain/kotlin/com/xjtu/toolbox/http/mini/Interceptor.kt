/*
 * Copyright (C) 2016 Square, Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
// 改写自 OkHttp parent-5.5.0：okhttp3/Interceptor.kt、internal/http/RealInterceptorChain.kt、
// internal/http/RetryAndFollowUpInterceptor.kt（只保留跳转）、internal/http/BridgeInterceptor.kt、
// internal/http/CallServerInterceptor.kt（换成 OneHopTransport）。
//
// 拦截器顺序与 OkHttp 完全一致：
//   应用拦截器 -> RetryAndFollowUp（跳转）-> Bridge（头/cookie）-> 网络拦截器（每一跳都会经过）-> 传输层
//
// 与 OkHttp 的差异（刻意精简）：
//  - 不做连接失败重试，不处理 401/407/408/421/503 的认证与重试（没有 Authenticator）；
//  - Bridge 不加 "Accept-Encoding: gzip"，也不自己解压：NSURLSession 会自动协商并解压 gzip/deflate/br，
//    若再手动加这个头反而会让系统不再自动解压；
//  - 不检查「网络拦截器必须保持同一主机和端口」；没有 Connection / Handshake。
package com.xjtu.toolbox.http.mini

import kotlinx.io.IOException
import kotlin.time.TimeSource

fun interface Interceptor {
  fun intercept(chain: Chain): Response

  interface Chain {
    fun request(): Request

    fun proceed(request: Request): Response

    fun call(): Call

    fun connectTimeoutMillis(): Int

    fun withConnectTimeout(timeout: Int, unit: TimeUnit): Chain

    fun readTimeoutMillis(): Int

    fun withReadTimeout(timeout: Int, unit: TimeUnit): Chain

    fun writeTimeoutMillis(): Int

    fun withWriteTimeout(timeout: Int, unit: TimeUnit): Chain
  }

  companion object {
    inline operator fun invoke(crossinline block: (chain: Chain) -> Response): Interceptor =
      Interceptor { block(it) }
  }
}

internal class RealInterceptorChain(
  val call: RealCall,
  private val interceptors: List<Interceptor>,
  private val index: Int,
  /** 第一个网络拦截器（没有则是传输层）在 [interceptors] 里的下标；从这里起要求恰好调用一次 proceed。 */
  private val networkStartIndex: Int,
  private val request: Request,
  private val connectTimeoutMillis: Int,
  private val readTimeoutMillis: Int,
  private val writeTimeoutMillis: Int,
  val deadline: TimeSource.Monotonic.ValueTimeMark?,
) : Interceptor.Chain {
  private var calls = 0

  private fun copy(
    index: Int = this.index,
    request: Request = this.request,
    connectTimeoutMillis: Int = this.connectTimeoutMillis,
    readTimeoutMillis: Int = this.readTimeoutMillis,
    writeTimeoutMillis: Int = this.writeTimeoutMillis,
  ) = RealInterceptorChain(call, interceptors, index, networkStartIndex, request, connectTimeoutMillis, readTimeoutMillis, writeTimeoutMillis, deadline)

  override fun request(): Request = request

  override fun call(): Call = call

  override fun connectTimeoutMillis(): Int = connectTimeoutMillis

  override fun withConnectTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain =
    copy(connectTimeoutMillis = checkTimeout("connectTimeout", timeout, unit))

  override fun readTimeoutMillis(): Int = readTimeoutMillis

  override fun withReadTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain =
    copy(readTimeoutMillis = checkTimeout("readTimeout", timeout, unit))

  override fun writeTimeoutMillis(): Int = writeTimeoutMillis

  override fun withWriteTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain =
    copy(writeTimeoutMillis = checkTimeout("writeTimeout", timeout, unit))

  override fun proceed(request: Request): Response {
    check(index < interceptors.size)
    calls++
    val inNetwork = index >= networkStartIndex
    if (inNetwork) {
      check(calls == 1) { "network interceptor ${interceptors[index - 1]} must call proceed() exactly once" }
    }
    val next = copy(index = index + 1, request = request)
    val interceptor = interceptors[index]
    val response = interceptor.intercept(next)
    if (inNetwork) {
      check(index + 1 >= interceptors.size || next.calls == 1) { "network interceptor $interceptor must call proceed() exactly once" }
    }
    return response
  }
}

internal fun checkTimeout(name: String, timeout: Int, unit: TimeUnit): Int {
  check(timeout >= 0) { "$name < 0" }
  val millis = unit.toMillis(timeout.toLong())
  check(millis <= Int.MAX_VALUE) { "$name too large" }
  check(millis != 0L || timeout <= 0) { "$name too small" }
  return millis.toInt()
}

/** 对应 OkHttp 的 RetryAndFollowUpInterceptor 里「跳转」那一半。 */
internal class RetryAndFollowUpInterceptor(
  private val followRedirects: Boolean,
  private val followSslRedirects: Boolean,
) : Interceptor {
  override fun intercept(chain: Interceptor.Chain): Response {
    val realChain = chain as RealInterceptorChain
    var request = chain.request()
    val call = realChain.call
    var followUpCount = 0
    var priorResponse: Response? = null
    while (true) {
      if (call.isCanceled()) throw IOException("Canceled")

      var response = realChain.proceed(request)

      // 清掉下游拦截器加的头/cookie：对上层暴露的 request 是跳转前的原始请求
      response =
        response
          .newBuilder()
          .request(request)
          .priorResponse(priorResponse?.stripBody())
          .build()

      val followUp = followUpRequest(response) ?: return response

      val followUpBody = followUp.body
      if (followUpBody != null && followUpBody.isOneShot()) return response

      response.body.close()

      if (++followUpCount > MAX_FOLLOW_UPS) {
        throw ProtocolException("Too many follow-up requests: $followUpCount")
      }

      request = followUp
      priorResponse = response
    }
  }

  private fun followUpRequest(userResponse: Response): Request? =
    when (userResponse.code) {
      300, 301, 302, 303, 307, 308 -> buildRedirectRequest(userResponse, userResponse.request.method)
      else -> null // 401/407/408/421/503 等需要认证或重试的情况：不处理
    }

  private fun buildRedirectRequest(userResponse: Response, method: String): Request? {
    if (!followRedirects) return null

    val location = userResponse.header("Location", null) ?: return null
    // 不跟随到不支持协议的跳转
    val url = userResponse.request.url.resolve(location) ?: return null

    val sameScheme = url.scheme == userResponse.request.url.scheme
    if (!sameScheme && !followSslRedirects) return null

    val requestBuilder = userResponse.request.newBuilder()
    if (HttpMethod.permitsRequestBody(method)) {
      val responseCode = userResponse.code
      if (HttpMethod.redirectsToGet(method, responseCode)) {
        requestBuilder.method("GET", null)
        requestBuilder.removeHeader("Transfer-Encoding")
        requestBuilder.removeHeader("Content-Length")
        requestBuilder.removeHeader("Content-Type")
      } else {
        requestBuilder.method(method, userResponse.request.body)
      }
    }

    // 跨主机（或端口、协议）跳转时去掉认证头
    val from = userResponse.request.url
    if (!(from.host == url.host && from.port == url.port && from.scheme == url.scheme)) {
      requestBuilder.removeHeader("Authorization")
    }

    return requestBuilder.url(url).build()
  }

  companion object {
    /** OkHttp 的上限是 20 次跳转。 */
    const val MAX_FOLLOW_UPS = 20
  }
}

/** 对应 BridgeInterceptor：补默认头、每一跳都读写 CookieJar。 */
internal class BridgeInterceptor(private val cookieJar: CookieJar) : Interceptor {
  override fun intercept(chain: Interceptor.Chain): Response {
    val userRequest = chain.request()
    val requestBuilder = userRequest.newBuilder()

    val body = userRequest.body
    if (body != null) {
      val contentType = body.contentType()
      if (contentType != null) requestBuilder.header("Content-Type", contentType.toString())

      val contentLength = body.contentLength()
      if (contentLength != -1L) {
        requestBuilder.header("Content-Length", contentLength.toString())
        requestBuilder.removeHeader("Transfer-Encoding")
      } else {
        requestBuilder.header("Transfer-Encoding", "chunked")
        requestBuilder.removeHeader("Content-Length")
      }
    }

    if (userRequest.header("Host") == null) {
      requestBuilder.header("Host", userRequest.url.toHostHeader())
    }
    if (userRequest.header("Connection") == null) {
      requestBuilder.header("Connection", "Keep-Alive")
    }
    // 刻意不加 Accept-Encoding: gzip（见文件头说明）

    val cookies = cookieJar.loadForRequest(userRequest.url)
    if (cookies.isNotEmpty()) {
      requestBuilder.header("Cookie", cookieHeader(cookies))
    }

    if (userRequest.header("User-Agent") == null) {
      requestBuilder.header("User-Agent", USER_AGENT)
    }

    val networkRequest = requestBuilder.build()
    val networkResponse = chain.proceed(networkRequest)

    // 每一跳（含 3xx）的 Set-Cookie 都先落进 jar，下一跳的 loadForRequest 才能读到
    cookieJar.receiveHeaders(networkRequest.url, networkResponse.headers)

    return networkResponse.newBuilder().request(networkRequest).build()
  }

  private fun cookieHeader(cookies: List<Cookie>): String =
    buildString {
      cookies.forEachIndexed { index, cookie ->
        if (index > 0) append("; ")
        append(cookie.name).append('=').append(cookie.value)
      }
    }

  private fun HttpUrl.toHostHeader(): String {
    val h = if (':' in host) "[$host]" else host
    return if (port != HttpUrl.defaultPort(scheme)) "$h:$port" else h
  }

  companion object {
    const val USER_AGENT = "okhttp/5.5.0"
  }
}

/** 链的末端：交给 [OneHopTransport] 发一跳。 */
internal class CallServerInterceptor(private val transport: OneHopTransport) : Interceptor {
  override fun intercept(chain: Interceptor.Chain): Response {
    val realChain = chain as RealInterceptorChain
    val call = realChain.call
    val request = chain.request()
    if (call.isCanceled()) throw IOException("Canceled")

    var callRemaining = 0L
    val deadline = realChain.deadline
    if (deadline != null) {
      callRemaining = call.client.callTimeoutMillis - deadline.elapsedNow().inWholeMilliseconds
      if (callRemaining <= 0L) throw SocketTimeoutException("timeout")
    }

    val sentAt = currentTimeMillis()
    val hop =
      transport.newHop(
        request,
        HopTimeouts(chain.connectTimeoutMillis(), chain.readTimeoutMillis(), chain.writeTimeoutMillis(), callRemaining),
      )
    call.currentHop = hop
    if (call.isCanceled()) {
      hop.cancel()
      throw IOException("Canceled")
    }
    val hopResponse =
      try {
        hop.execute()
      } finally {
        call.currentHop = null
      }
    if (call.isCanceled()) {
      hopResponse.body.close()
      throw IOException("Canceled")
    }

    val contentType = hopResponse.headers["Content-Type"]?.toMediaTypeOrNullSafe()
    val contentLength = hopResponse.headers["Content-Length"]?.toLongOrNull() ?: -1L
    return Response(
      request = request,
      protocol = hopResponse.protocol,
      message = hopResponse.message,
      code = hopResponse.code,
      headers = hopResponse.headers,
      body = RealResponseBody(contentType, contentLength, hopResponse.body),
      networkResponse = null,
      priorResponse = null,
      sentRequestAtMillis = sentAt,
      receivedResponseAtMillis = currentTimeMillis(),
    )
  }

  private fun String.toMediaTypeOrNullSafe(): MediaType? = with(MediaType.Companion) { toMediaTypeOrNull() }
}
