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
// 改写自 OkHttp parent-5.5.0：okhttp3/Request.kt、internal/http/HttpMethod.kt。
package com.xjtu.toolbox.http.mini

import com.xjtu.toolbox.http.mini.HttpUrl.Companion.toHttpUrl
import com.xjtu.toolbox.http.mini.RequestBody.Companion.toRequestBody
import kotlin.reflect.KClass

class Request internal constructor(builder: Builder) {
  val url: HttpUrl = checkNotNull(builder.url) { "url == null" }
  val method: String = builder.method
  val headers: Headers = builder.headers.build()
  val body: RequestBody? = builder.body
  internal val tags: Map<KClass<*>, Any> = builder.tags.toMap()

  val isHttps: Boolean get() = url.isHttps

  fun header(name: String): String? = headers[name]

  fun headers(name: String): List<String> = headers.values(name)

  /** 默认标签（用 Any::class 作键）。 */
  fun tag(): Any? = tags[Any::class]

  fun tag(type: KClass<*>): Any? = tags[type]

  fun newBuilder(): Builder = Builder(this)

  override fun toString(): String = "Request{method=$method, url=$url}"

  open class Builder {
    internal var url: HttpUrl? = null
    internal var method: String
    internal var headers: Headers.Builder
    internal var body: RequestBody? = null
    internal var tags: MutableMap<KClass<*>, Any> = mutableMapOf()

    constructor() {
      this.method = "GET"
      this.headers = Headers.Builder()
    }

    internal constructor(request: Request) {
      this.url = request.url
      this.method = request.method
      this.body = request.body
      this.tags = if (request.tags.isEmpty()) mutableMapOf() else request.tags.toMutableMap()
      this.headers = request.headers.newBuilder()
    }

    open fun url(url: HttpUrl): Builder {
      this.url = url
      return this
    }

    open fun url(url: String): Builder {
      // OkHttp 把 ws/wss 当成 http/https
      val normalized =
        when {
          url.startsWith("ws:", ignoreCase = true) -> "http:${url.substring(3)}"
          url.startsWith("wss:", ignoreCase = true) -> "https:${url.substring(4)}"
          else -> url
        }
      return url(normalized.toHttpUrl())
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

    open fun get(): Builder = method("GET", null)

    open fun head(): Builder = method("HEAD", null)

    open fun post(body: RequestBody): Builder = method("POST", body)

    open fun delete(body: RequestBody?): Builder = method("DELETE", body)

    open fun put(body: RequestBody): Builder = method("PUT", body)

    open fun patch(body: RequestBody): Builder = method("PATCH", body)

    open fun method(method: String, body: RequestBody?): Builder {
      require(method.isNotEmpty()) { "method.isEmpty() == true" }
      if (body == null) {
        require(!HttpMethod.requiresRequestBody(method)) { "method $method must have a request body." }
      } else {
        require(HttpMethod.permitsRequestBody(method)) { "method $method must not have a request body." }
      }
      this.method = method
      this.body = body
      return this
    }

    open fun tag(tag: Any?): Builder = tag(Any::class, tag)

    open fun <T : Any> tag(type: KClass<T>, tag: T?): Builder {
      if (tag == null) tags.remove(type) else tags[type] = tag
      return this
    }

    open fun build(): Request = Request(this)
  }
}

internal object HttpMethod {
  fun requiresRequestBody(method: String): Boolean =
    method == "POST" || method == "PUT" || method == "PATCH" || method == "PROPPATCH" || method == "REPORT"

  fun permitsRequestBody(method: String): Boolean = !(method == "GET" || method == "HEAD")

  fun redirectsToGet(method: String, responseCode: Int): Boolean {
    if (responseCode == 303) return method != "PROPFIND"
    if (responseCode == 307 || responseCode == 308) return false
    return method != "PROPFIND" && method != "QUERY"
  }
}

internal val EMPTY_REQUEST: RequestBody = ByteArray(0).let { with(RequestBody.Companion) { it.toRequestBody(null, 0, 0) } }
