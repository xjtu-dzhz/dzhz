/*
 * Copyright (C) 2012 Square, Inc.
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
// 改写自 OkHttp parent-5.5.0：okhttp3/OkHttpClient.kt、Call.kt、Callback.kt、internal/connection/RealCall.kt（只留调用与拦截器链装配）。
// 不做：连接池、Dispatcher、代理、证书、HTTP/2、缓存、事件监听、重试。
package com.xjtu.toolbox.http.mini

import kotlin.concurrent.Volatile
import kotlin.time.Duration
import kotlin.time.TimeSource
import kotlinx.io.IOException

interface Call {
  fun request(): Request

  fun execute(): Response

  fun enqueue(responseCallback: Callback)

  fun cancel()

  fun isExecuted(): Boolean

  fun isCanceled(): Boolean

  fun clone(): Call

  fun interface Factory {
    fun newCall(request: Request): Call
  }
}

interface Callback {
  fun onFailure(call: Call, e: IOException)

  fun onResponse(call: Call, response: Response)
}

class OkHttpClient internal constructor(builder: Builder) : Call.Factory {
  constructor() : this(Builder())

  val interceptors: List<Interceptor> = builder.interceptors.toList()
  val networkInterceptors: List<Interceptor> = builder.networkInterceptors.toList()
  val cookieJar: CookieJar = builder.cookieJar
  val followRedirects: Boolean = builder.followRedirects
  val followSslRedirects: Boolean = builder.followSslRedirects
  val retryOnConnectionFailure: Boolean = builder.retryOnConnectionFailure
  val connectTimeoutMillis: Int = builder.connectTimeout
  val readTimeoutMillis: Int = builder.readTimeout
  val writeTimeoutMillis: Int = builder.writeTimeout
  val callTimeoutMillis: Int = builder.callTimeout
  internal val transport: OneHopTransport = builder.transport ?: DefaultTransport.get()

  override fun newCall(request: Request): Call = RealCall(this, request)

  fun newBuilder(): Builder = Builder(this)

  class Builder {
    internal val interceptors: MutableList<Interceptor> = mutableListOf()
    internal val networkInterceptors: MutableList<Interceptor> = mutableListOf()
    internal var cookieJar: CookieJar = CookieJar.NO_COOKIES
    internal var followRedirects = true
    internal var followSslRedirects = true
    internal var retryOnConnectionFailure = true
    internal var connectTimeout = 10_000
    internal var readTimeout = 10_000
    internal var writeTimeout = 10_000
    internal var callTimeout = 0
    internal var transport: OneHopTransport? = null

    constructor()

    internal constructor(client: OkHttpClient) {
      interceptors += client.interceptors
      networkInterceptors += client.networkInterceptors
      cookieJar = client.cookieJar
      followRedirects = client.followRedirects
      followSslRedirects = client.followSslRedirects
      retryOnConnectionFailure = client.retryOnConnectionFailure
      connectTimeout = client.connectTimeoutMillis
      readTimeout = client.readTimeoutMillis
      writeTimeout = client.writeTimeoutMillis
      callTimeout = client.callTimeoutMillis
      transport = client.transport
    }

    /** 测试用：换传输层。 */
    internal fun transport(transport: OneHopTransport): Builder = apply { this.transport = transport }

    fun interceptors(): MutableList<Interceptor> = interceptors

    fun networkInterceptors(): MutableList<Interceptor> = networkInterceptors

    fun addInterceptor(interceptor: Interceptor): Builder = apply { interceptors += interceptor }

    fun addNetworkInterceptor(interceptor: Interceptor): Builder = apply { networkInterceptors += interceptor }

    fun cookieJar(cookieJar: CookieJar): Builder = apply { this.cookieJar = cookieJar }

    fun followRedirects(followRedirects: Boolean): Builder = apply { this.followRedirects = followRedirects }

    fun followSslRedirects(followProtocolRedirects: Boolean): Builder = apply { this.followSslRedirects = followProtocolRedirects }

    /** 接受但不生效：迷你实现不做重试。 */
    fun retryOnConnectionFailure(retryOnConnectionFailure: Boolean): Builder = apply { this.retryOnConnectionFailure = retryOnConnectionFailure }

    fun connectTimeout(timeout: Long, unit: TimeUnit): Builder = apply { connectTimeout = checkDuration("timeout", timeout, unit) }

    fun connectTimeout(duration: Duration): Builder = connectTimeout(duration.inWholeMilliseconds, TimeUnit.MILLISECONDS)

    fun readTimeout(timeout: Long, unit: TimeUnit): Builder = apply { readTimeout = checkDuration("timeout", timeout, unit) }

    fun readTimeout(duration: Duration): Builder = readTimeout(duration.inWholeMilliseconds, TimeUnit.MILLISECONDS)

    fun writeTimeout(timeout: Long, unit: TimeUnit): Builder = apply { writeTimeout = checkDuration("timeout", timeout, unit) }

    fun writeTimeout(duration: Duration): Builder = writeTimeout(duration.inWholeMilliseconds, TimeUnit.MILLISECONDS)

    fun callTimeout(timeout: Long, unit: TimeUnit): Builder = apply { callTimeout = checkDuration("timeout", timeout, unit) }

    fun callTimeout(duration: Duration): Builder = callTimeout(duration.inWholeMilliseconds, TimeUnit.MILLISECONDS)

    fun build(): OkHttpClient = OkHttpClient(this)

    private fun checkDuration(name: String, duration: Long, unit: TimeUnit): Int {
      check(duration >= 0) { "$name < 0" }
      val millis = unit.toMillis(duration)
      require(millis <= Int.MAX_VALUE) { "$name too large." }
      require(millis != 0L || duration <= 0L) { "$name too small." }
      return millis.toInt()
    }
  }
}

internal class RealCall(
  val client: OkHttpClient,
  private val originalRequest: Request,
) : Call {
  @Volatile private var executed = false

  @Volatile private var canceled = false

  @Volatile internal var currentHop: Hop? = null

  override fun request(): Request = originalRequest

  override fun isExecuted(): Boolean = executed

  override fun isCanceled(): Boolean = canceled

  override fun cancel() {
    if (canceled) return
    canceled = true
    currentHop?.cancel()
  }

  override fun clone(): Call = RealCall(client, originalRequest)

  override fun execute(): Response {
    check(!executed) { "Already Executed" }
    executed = true
    // 主线程直接抛错（对应 Android 的 NetworkOnMainThreadException），开发时立刻暴露
    client.transport.checkCanBlock()
    return getResponseWithInterceptorChain()
  }

  override fun enqueue(responseCallback: Callback) {
    check(!executed) { "Already Executed" }
    executed = true
    client.transport.runAsync {
      val response =
        try {
          getResponseWithInterceptorChain()
        } catch (e: IOException) {
          responseCallback.onFailure(this, e)
          return@runAsync
        } catch (t: Throwable) {
          responseCallback.onFailure(this, IOException("Canceled or failed: $t", t))
          return@runAsync
        }
      responseCallback.onResponse(this, response)
    }
  }

  private fun getResponseWithInterceptorChain(): Response {
    // 顺序同 OkHttp：应用拦截器 -> 跳转 -> Bridge -> 网络拦截器 -> 传输
    val interceptors = mutableListOf<Interceptor>()
    interceptors += client.interceptors
    interceptors += RetryAndFollowUpInterceptor(client.followRedirects, client.followSslRedirects)
    interceptors += BridgeInterceptor(client.cookieJar)
    val networkStart = interceptors.size
    interceptors += client.networkInterceptors
    interceptors += CallServerInterceptor(client.transport)

    val deadline = if (client.callTimeoutMillis > 0) TimeSource.Monotonic.markNow() else null
    val chain =
      RealInterceptorChain(
        call = this,
        interceptors = interceptors,
        index = 0,
        networkStartIndex = networkStart,
        request = originalRequest,
        connectTimeoutMillis = client.connectTimeoutMillis,
        readTimeoutMillis = client.readTimeoutMillis,
        writeTimeoutMillis = client.writeTimeoutMillis,
        deadline = deadline,
      )
    return chain.proceed(originalRequest)
  }
}
