/*
 * Copyright (C) 2014 Square, Inc.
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
// 改写自 OkHttp parent-5.5.0：okhttp3/Response.kt、ResponseBody.kt、Protocol.kt。
// 差异：// 没有 handshake / cacheResponse / challenges；body 在 priorResponse 里是空体。
package com.xjtu.toolbox.http.mini

import com.xjtu.toolbox.http.mini.MediaType.Companion.toMediaTypeOrNull
import okio.Buffer
import okio.BufferedSource

enum class Protocol(private val protocol: String) {
  HTTP_1_0("http/1.0"),
  HTTP_1_1("http/1.1"),
  SPDY_3("spdy/3.1"),
  HTTP_2("h2"),
  H2_PRIOR_KNOWLEDGE("h2_prior_knowledge"),
  QUIC("quic"),
  HTTP_3("h3"),
  ;

  override fun toString(): String = protocol

  companion object {
    fun get(protocol: String): Protocol =
      entries.firstOrNull { it.protocol == protocol } ?: throw kotlinx.io.IOException("Unexpected protocol: $protocol")
  }
}

abstract class ResponseBody : AutoCloseable {
  abstract fun contentType(): MediaType?

  abstract fun contentLength(): Long

  abstract fun source(): BufferedSource

  fun bytes(): ByteArray {
    val source = source()
    try {
      return source.readByteArray()
    } finally {
      source.close()
    }
  }

  fun string(): String {
    var data = bytes()
    // UTF-8 BOM 去掉，与 OkHttp 的 readBomAsCharset 行为一致
    if (data.size >= 3 && data[0] == 0xEF.toByte() && data[1] == 0xBB.toByte() && data[2] == 0xBF.toByte()) {
      data = data.copyOfRange(3, data.size)
    }
    return CharsetSupport.decode(data, contentType()?.charsetName())
  }

  override fun close() {
    try {
      source().close()
    } catch (_: Exception) {
      // 关闭失败不影响调用方
    }
  }

  companion object {
    fun String.toResponseBody(contentType: MediaType?): ResponseBody {
      var finalType = contentType
      if (contentType != null && contentType.charsetName() == null) {
        finalType = "$contentType; charset=utf-8".toMediaTypeOrNull()
      }
      return encodeToByteArray().toResponseBody(finalType)
    }

    fun ByteArray.toResponseBody(contentType: MediaType?): ResponseBody {
      val buffer = Buffer()
      buffer.write(this)
      return RealResponseBody(contentType, size.toLong(), buffer)
    }

    internal val EMPTY: ResponseBody = ByteArray(0).toResponseBody(null)
  }
}

internal class RealResponseBody(
  private val contentType: MediaType?,
  private val contentLength: Long,
  private val source: BufferedSource,
) : ResponseBody() {
  override fun contentType(): MediaType? = contentType

  override fun contentLength(): Long = contentLength

  override fun source(): BufferedSource = source
}

class Response internal constructor(
  val request: Request,
  val protocol: Protocol,
  val message: String,
  val code: Int,
  val headers: Headers,
  val body: ResponseBody,
  val networkResponse: Response?,
  val priorResponse: Response?,
  val sentRequestAtMillis: Long,
  val receivedResponseAtMillis: Long,
) : AutoCloseable {
  val isSuccessful: Boolean get() = code in 200..299

  val isRedirect: Boolean
    get() =
      when (code) {
        300, 301, 302, 303, 307, 308 -> true
        else -> false
      }

  fun headers(name: String): List<String> = headers.values(name)

  /** 注意：没有单参重载（OkHttp 的默认参数在这里不能有），iOS 侧由顶层扩展适配。 */
  fun header(name: String, defaultValue: String?): String? = headers[name] ?: defaultValue

  /** 读出最多 [byteCount] 字节的副本，不消耗原 body。 */
  fun peekBody(byteCount: Long): ResponseBody {
    val peeked = body.source().peek()
    val buffer = Buffer()
    var remaining = byteCount
    while (remaining > 0) {
      val read = peeked.read(buffer, remaining)
      if (read == -1L) break
      remaining -= read
    }
    val bytes = buffer.readByteArray()
    return RealResponseBody(body.contentType(), bytes.size.toLong(), Buffer().also { it.write(bytes) })
  }

  fun newBuilder(): Builder = Builder(this)

  override fun close() {
    body.close()
  }

  override fun toString(): String = "Response{protocol=$protocol, code=$code, message=$message, url=${request.url}}"

  open class Builder {
    internal var request: Request? = null
    internal var protocol: Protocol? = null
    internal var code = -1
    internal var message: String? = null
    internal var headers: Headers.Builder
    internal var body: ResponseBody = ResponseBody.EMPTY
    internal var networkResponse: Response? = null
    internal var priorResponse: Response? = null
    internal var sentRequestAtMillis = 0L
    internal var receivedResponseAtMillis = 0L

    constructor() {
      headers = Headers.Builder()
    }

    internal constructor(response: Response) {
      this.request = response.request
      this.protocol = response.protocol
      this.code = response.code
      this.message = response.message
      this.headers = response.headers.newBuilder()
      this.body = response.body
      this.networkResponse = response.networkResponse
      this.priorResponse = response.priorResponse
      this.sentRequestAtMillis = response.sentRequestAtMillis
      this.receivedResponseAtMillis = response.receivedResponseAtMillis
    }

    open fun request(request: Request): Builder {
      this.request = request
      return this
    }

    open fun protocol(protocol: Protocol): Builder {
      this.protocol = protocol
      return this
    }

    open fun code(code: Int): Builder {
      this.code = code
      return this
    }

    open fun message(message: String): Builder {
      this.message = message
      return this
    }

    open fun header(name: String, value: String): Builder {
      headers[name] = value
      return this
    }

    open fun addHeader(name: String, value: String): Builder {
      headers.add(name, value)
      return this
    }

    open fun removeHeader(name: String): Builder {
      headers.removeAll(name)
      return this
    }

    open fun headers(headers: Headers): Builder {
      this.headers = headers.newBuilder()
      return this
    }

    open fun body(body: ResponseBody): Builder {
      this.body = body
      return this
    }

    open fun networkResponse(networkResponse: Response?): Builder {
      this.networkResponse = networkResponse
      return this
    }

    open fun priorResponse(priorResponse: Response?): Builder {
      this.priorResponse = priorResponse
      return this
    }

    open fun sentRequestAtMillis(sentRequestAtMillis: Long): Builder {
      this.sentRequestAtMillis = sentRequestAtMillis
      return this
    }

    open fun receivedResponseAtMillis(receivedResponseAtMillis: Long): Builder {
      this.receivedResponseAtMillis = receivedResponseAtMillis
      return this
    }

    open fun build(): Response {
      check(code >= 0) { "code < 0: $code" }
      return Response(
        request = checkNotNull(request) { "request == null" },
        protocol = checkNotNull(protocol) { "protocol == null" },
        message = checkNotNull(message) { "message == null" },
        code = code,
        headers = headers.build(),
        body = body,
        networkResponse = networkResponse,
        priorResponse = priorResponse,
        sentRequestAtMillis = sentRequestAtMillis,
        receivedResponseAtMillis = receivedResponseAtMillis,
      )
    }
  }
}

/** 给 priorResponse 用：保留状态和头，丢弃 body（OkHttp 的 stripBody）。 */
internal fun Response.stripBody(): Response = newBuilder().body(ResponseBody.EMPTY).build()
