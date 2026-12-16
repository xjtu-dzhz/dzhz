/*
 * Copyright (C) 2015 Square, Inc.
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
// 改写自 OkHttp parent-5.5.0：okhttp3/HttpUrl.kt、okhttp3/internal/url/-Url.kt、okhttp3/internal/-HostnamesCommon.kt。
// 与原版的差异：
//  - 主机名只支持 ASCII（不做 IDN/Punycode），非 ASCII 主机解析为 null；
//  - IPv6 字面量只做小写与字符校验，不做压缩规范化；
//  - 不提供 toUri/toUrl/topPrivateDomain。
package com.xjtu.toolbox.http.mini

import okio.Buffer

class HttpUrl internal constructor(
  val scheme: String,
  val username: String,
  val password: String,
  val host: String,
  val port: Int,
  val pathSegments: List<String>,
  private val queryNamesAndValues: List<String?>?,
  val fragment: String?,
  private val url: String,
) {
  val isHttps: Boolean get() = scheme == "https"

  val encodedUsername: String
    get() {
      if (username.isEmpty()) return ""
      val usernameStart = scheme.length + 3
      val usernameEnd = url.delimiterOffset(":@", usernameStart, url.length)
      return url.substring(usernameStart, usernameEnd)
    }

  val encodedPassword: String
    get() {
      if (password.isEmpty()) return ""
      val passwordStart = url.indexOf(':', scheme.length + 3) + 1
      val passwordEnd = url.indexOf('@')
      return url.substring(passwordStart, passwordEnd)
    }

  val pathSize: Int get() = pathSegments.size

  val encodedPath: String
    get() {
      val pathStart = url.indexOf('/', scheme.length + 3)
      val pathEnd = url.delimiterOffset("?#", pathStart, url.length)
      return url.substring(pathStart, pathEnd)
    }

  val encodedPathSegments: List<String>
    get() {
      val pathStart = url.indexOf('/', scheme.length + 3)
      val pathEnd = url.delimiterOffset("?#", pathStart, url.length)
      val result = mutableListOf<String>()
      var i = pathStart
      while (i < pathEnd) {
        i++ // 跳过 '/'
        val segmentEnd = url.delimiterOffset('/', i, pathEnd)
        result.add(url.substring(i, segmentEnd))
        i = segmentEnd
      }
      return result
    }

  val encodedQuery: String?
    get() {
      if (queryNamesAndValues == null) return null
      val queryStart = url.indexOf('?') + 1
      val queryEnd = url.delimiterOffset('#', queryStart, url.length)
      return url.substring(queryStart, queryEnd)
    }

  val query: String?
    get() {
      if (queryNamesAndValues == null) return null
      val result = StringBuilder()
      queryNamesAndValues.toQueryString(result)
      return result.toString()
    }

  val querySize: Int get() = if (queryNamesAndValues != null) queryNamesAndValues.size / 2 else 0

  fun queryParameter(name: String): String? {
    if (queryNamesAndValues == null) return null
    for (i in 0 until queryNamesAndValues.size step 2) {
      if (name == queryNamesAndValues[i]) return queryNamesAndValues[i + 1]
    }
    return null
  }

  val queryParameterNames: Set<String>
    get() {
      if (queryNamesAndValues == null) return emptySet()
      val result = LinkedHashSet<String>()
      for (i in 0 until queryNamesAndValues.size step 2) result.add(queryNamesAndValues[i]!!)
      return result
    }

  fun queryParameterValues(name: String): List<String?> {
    if (queryNamesAndValues == null) return emptyList()
    val result = mutableListOf<String?>()
    for (i in 0 until queryNamesAndValues.size step 2) {
      if (name == queryNamesAndValues[i]) result.add(queryNamesAndValues[i + 1])
    }
    return result
  }

  fun queryParameterName(index: Int): String {
    if (queryNamesAndValues == null) throw IndexOutOfBoundsException()
    return queryNamesAndValues[index * 2]!!
  }

  fun queryParameterValue(index: Int): String? {
    if (queryNamesAndValues == null) throw IndexOutOfBoundsException()
    return queryNamesAndValues[index * 2 + 1]
  }

  val encodedFragment: String?
    get() = if (fragment == null) null else url.substring(url.indexOf('#') + 1)

  fun resolve(link: String): HttpUrl? = newBuilder(link)?.build()

  fun newBuilder(): Builder {
    val result = Builder()
    result.scheme = scheme
    result.encodedUsername = encodedUsername
    result.encodedPassword = encodedPassword
    result.host = host
    // 默认端口记为 -1，这样改 scheme 时端口会跟着变
    result.port = if (port != defaultPort(scheme)) port else -1
    result.encodedPathSegments.clear()
    result.encodedPathSegments.addAll(encodedPathSegments)
    result.encodedQuery(encodedQuery)
    result.encodedFragment = encodedFragment
    return result
  }

  fun newBuilder(link: String): Builder? =
    try {
      Builder().parse(this, link)
    } catch (_: IllegalArgumentException) {
      null
    }

  /** 去掉用户名密码、路径、查询后的 URL，日志里用。 */
  fun redact(): String = newBuilder("/...")!!.username("").password("").build().toString()

  override fun equals(other: Any?): Boolean = other is HttpUrl && other.url == url

  override fun hashCode(): Int = url.hashCode()

  override fun toString(): String = url

  class Builder {
    internal var scheme: String? = null
    internal var encodedUsername = ""
    internal var encodedPassword = ""
    internal var host: String? = null
    internal var port = -1
    internal val encodedPathSegments = mutableListOf("")
    internal var encodedQueryNamesAndValues: MutableList<String?>? = null
    internal var encodedFragment: String? = null

    fun scheme(scheme: String): Builder {
      when {
        scheme.equals("http", ignoreCase = true) -> this.scheme = "http"
        scheme.equals("https", ignoreCase = true) -> this.scheme = "https"
        else -> throw IllegalArgumentException("unexpected scheme: $scheme")
      }
      return this
    }

    fun username(username: String): Builder {
      this.encodedUsername = username.canonicalize(encodeSet = USERNAME_ENCODE_SET)
      return this
    }

    fun encodedUsername(encodedUsername: String): Builder {
      this.encodedUsername = encodedUsername.canonicalize(encodeSet = USERNAME_ENCODE_SET, alreadyEncoded = true)
      return this
    }

    fun password(password: String): Builder {
      this.encodedPassword = password.canonicalize(encodeSet = PASSWORD_ENCODE_SET)
      return this
    }

    fun encodedPassword(encodedPassword: String): Builder {
      this.encodedPassword = encodedPassword.canonicalize(encodeSet = PASSWORD_ENCODE_SET, alreadyEncoded = true)
      return this
    }

    fun host(host: String): Builder {
      val encoded = host.percentDecode().toCanonicalHost() ?: throw IllegalArgumentException("unexpected host: $host")
      this.host = encoded
      return this
    }

    fun port(port: Int): Builder {
      require(port in 1..65535) { "unexpected port: $port" }
      this.port = port
      return this
    }

    private fun effectivePort(): Int = if (port != -1) port else defaultPort(scheme!!)

    fun addPathSegment(pathSegment: String): Builder {
      push(pathSegment, 0, pathSegment.length, addTrailingSlash = false, alreadyEncoded = false)
      return this
    }

    fun addPathSegments(pathSegments: String): Builder = addPathSegments(pathSegments, alreadyEncoded = false)

    fun addEncodedPathSegment(encodedPathSegment: String): Builder {
      push(encodedPathSegment, 0, encodedPathSegment.length, addTrailingSlash = false, alreadyEncoded = true)
      return this
    }

    fun addEncodedPathSegments(encodedPathSegments: String): Builder = addPathSegments(encodedPathSegments, alreadyEncoded = true)

    private fun addPathSegments(pathSegments: String, alreadyEncoded: Boolean): Builder {
      var offset = 0
      do {
        val segmentEnd = pathSegments.delimiterOffset("/\\", offset, pathSegments.length)
        val addTrailingSlash = segmentEnd < pathSegments.length
        push(pathSegments, offset, segmentEnd, addTrailingSlash, alreadyEncoded)
        offset = segmentEnd + 1
      } while (offset <= pathSegments.length)
      return this
    }

    fun setPathSegment(index: Int, pathSegment: String): Builder {
      val canonical = pathSegment.canonicalize(encodeSet = PATH_SEGMENT_ENCODE_SET)
      require(!isDot(canonical) && !isDotDot(canonical)) { "unexpected path segment: $pathSegment" }
      encodedPathSegments[index] = canonical
      return this
    }

    fun setEncodedPathSegment(index: Int, encodedPathSegment: String): Builder {
      val canonical = encodedPathSegment.canonicalize(encodeSet = PATH_SEGMENT_ENCODE_SET, alreadyEncoded = true)
      encodedPathSegments[index] = canonical
      require(!isDot(canonical) && !isDotDot(canonical)) { "unexpected path segment: $encodedPathSegment" }
      return this
    }

    fun removePathSegment(index: Int): Builder {
      encodedPathSegments.removeAt(index)
      if (encodedPathSegments.isEmpty()) encodedPathSegments.add("")
      return this
    }

    fun encodedPath(encodedPath: String): Builder {
      require(encodedPath.startsWith("/")) { "unexpected encodedPath: $encodedPath" }
      resolvePath(encodedPath, 0, encodedPath.length)
      return this
    }

    fun query(query: String?): Builder {
      this.encodedQueryNamesAndValues =
        query?.canonicalize(encodeSet = QUERY_ENCODE_SET, plusIsSpace = true, unicodeAllowed = true)?.toQueryNamesAndValues()
      return this
    }

    fun encodedQuery(encodedQuery: String?): Builder {
      this.encodedQueryNamesAndValues =
        encodedQuery
          ?.canonicalize(encodeSet = QUERY_ENCODE_SET, alreadyEncoded = true, plusIsSpace = true, unicodeAllowed = true)
          ?.toQueryNamesAndValues()
      return this
    }

    fun addQueryParameter(name: String, value: String?): Builder {
      if (encodedQueryNamesAndValues == null) encodedQueryNamesAndValues = mutableListOf()
      encodedQueryNamesAndValues!!.add(name.canonicalize(encodeSet = QUERY_COMPONENT_ENCODE_SET, plusIsSpace = true, unicodeAllowed = true))
      encodedQueryNamesAndValues!!.add(value?.canonicalize(encodeSet = QUERY_COMPONENT_ENCODE_SET, plusIsSpace = true, unicodeAllowed = true))
      return this
    }

    fun addEncodedQueryParameter(encodedName: String, encodedValue: String?): Builder {
      if (encodedQueryNamesAndValues == null) encodedQueryNamesAndValues = mutableListOf()
      encodedQueryNamesAndValues!!.add(
        encodedName.canonicalize(encodeSet = QUERY_COMPONENT_REENCODE_SET, alreadyEncoded = true, plusIsSpace = true, unicodeAllowed = true),
      )
      encodedQueryNamesAndValues!!.add(
        encodedValue?.canonicalize(encodeSet = QUERY_COMPONENT_REENCODE_SET, alreadyEncoded = true, plusIsSpace = true, unicodeAllowed = true),
      )
      return this
    }

    fun setQueryParameter(name: String, value: String?): Builder {
      removeAllQueryParameters(name)
      addQueryParameter(name, value)
      return this
    }

    fun setEncodedQueryParameter(encodedName: String, encodedValue: String?): Builder {
      removeAllEncodedQueryParameters(encodedName)
      addEncodedQueryParameter(encodedName, encodedValue)
      return this
    }

    fun removeAllQueryParameters(name: String): Builder {
      if (encodedQueryNamesAndValues == null) return this
      val nameToRemove = name.canonicalize(encodeSet = QUERY_COMPONENT_ENCODE_SET, plusIsSpace = true, unicodeAllowed = true)
      removeAllCanonicalQueryParameters(nameToRemove)
      return this
    }

    fun removeAllEncodedQueryParameters(encodedName: String): Builder {
      if (encodedQueryNamesAndValues == null) return this
      val nameToRemove =
        encodedName.canonicalize(encodeSet = QUERY_COMPONENT_REENCODE_SET, alreadyEncoded = true, plusIsSpace = true, unicodeAllowed = true)
      removeAllCanonicalQueryParameters(nameToRemove)
      return this
    }

    private fun removeAllCanonicalQueryParameters(canonicalName: String) {
      val list = encodedQueryNamesAndValues!!
      for (i in list.size - 2 downTo 0 step 2) {
        if (canonicalName == list[i]) {
          list.removeAt(i + 1)
          list.removeAt(i)
          if (list.isEmpty()) {
            encodedQueryNamesAndValues = null
            return
          }
        }
      }
    }

    fun fragment(fragment: String?): Builder {
      this.encodedFragment = fragment?.canonicalize(encodeSet = FRAGMENT_ENCODE_SET, unicodeAllowed = true)
      return this
    }

    fun encodedFragment(encodedFragment: String?): Builder {
      this.encodedFragment = encodedFragment?.canonicalize(encodeSet = FRAGMENT_ENCODE_SET, alreadyEncoded = true, unicodeAllowed = true)
      return this
    }

    fun build(): HttpUrl {
      return HttpUrl(
        scheme = checkNotNull(scheme) { "scheme == null" },
        username = encodedUsername.percentDecode(),
        password = encodedPassword.percentDecode(),
        host = checkNotNull(host) { "host == null" },
        port = effectivePort(),
        pathSegments = encodedPathSegments.map { it.percentDecode() },
        queryNamesAndValues = encodedQueryNamesAndValues?.map { it?.percentDecode(plusIsSpace = true) },
        fragment = encodedFragment?.percentDecode(),
        url = toString(),
      )
    }

    override fun toString(): String =
      buildString {
        if (scheme != null) {
          append(scheme)
          append("://")
        } else {
          append("//")
        }
        if (encodedUsername.isNotEmpty() || encodedPassword.isNotEmpty()) {
          append(encodedUsername)
          if (encodedPassword.isNotEmpty()) {
            append(':')
            append(encodedPassword)
          }
          append('@')
        }
        if (host != null) {
          if (':' in host!!) {
            append('[')
            append(host)
            append(']')
          } else {
            append(host)
          }
        }
        if (port != -1 || scheme != null) {
          val effectivePort = effectivePort()
          if (scheme == null || effectivePort != defaultPort(scheme!!)) {
            append(':')
            append(effectivePort)
          }
        }
        for (segment in encodedPathSegments) {
          append('/')
          append(segment)
        }
        if (encodedQueryNamesAndValues != null) {
          append('?')
          encodedQueryNamesAndValues!!.toQueryString(this)
        }
        if (encodedFragment != null) {
          append('#')
          append(encodedFragment)
        }
      }

    internal fun parse(base: HttpUrl?, input: String): Builder {
      var pos = input.indexOfFirstNonAsciiWhitespace()
      val limit = input.indexOfLastNonAsciiWhitespace(pos)

      pos = parseScheme(base, input, pos, limit)

      // authority
      val slashCount = slashCount(input, pos, limit)
      if (slashCount >= 2 || base == null || base.scheme != this.scheme) {
        pos = parseAuthority(input, pos + slashCount, limit)
      } else {
        inheritAuthority(base, input, pos, limit)
      }

      // path
      val pathDelimiterOffset = input.delimiterOffset("?#", pos, limit)
      resolvePath(input, pos, pathDelimiterOffset)
      pos = pathDelimiterOffset

      parseQueryAndFragment(input, pos, limit)
      return this
    }

    /** 读 `http:` / `https:`，返回其后的位置；没有协议时沿用 [base] 的。 */
    private fun parseScheme(base: HttpUrl?, input: String, pos: Int, limit: Int): Int {
      val schemeDelimiterOffset = schemeDelimiterOffset(input, pos, limit)
      if (schemeDelimiterOffset == -1) {
        requireNotNull(base) { "Expected URL scheme 'http' or 'https' but no scheme was found for ${input.take(6)}" }
        this.scheme = base.scheme
        return pos
      }
      return when {
        input.startsWith("https:", pos, ignoreCase = true) -> {
          this.scheme = "https"
          pos + "https:".length
        }
        input.startsWith("http:", pos, ignoreCase = true) -> {
          this.scheme = "http"
          pos + "http:".length
        }
        else -> throw IllegalArgumentException("Expected URL scheme 'http' or 'https' but was '${input.substring(0, schemeDelimiterOffset)}'")
      }
    }

    /** 读用户信息、主机与端口（`//` 之后到路径之前），返回其后的位置。 */
    private fun parseAuthority(input: String, startPos: Int, limit: Int): Int {
      var pos = startPos
      var hasUsername = false
      var hasPassword = false
      while (true) {
        val componentDelimiterOffset = input.delimiterOffset("@/\\?#", pos, limit)
        if (componentDelimiterOffset == limit || input[componentDelimiterOffset] != '@') {
          parseHostAndPort(input, pos, componentDelimiterOffset)
          return componentDelimiterOffset
        }
        if (!hasPassword) {
          val passwordColonOffset = input.delimiterOffset(':', pos, componentDelimiterOffset)
          val canonicalUsername = input.canonicalize(pos, passwordColonOffset, USERNAME_ENCODE_SET, alreadyEncoded = true)
          this.encodedUsername = if (hasUsername) this.encodedUsername + "%40" + canonicalUsername else canonicalUsername
          if (passwordColonOffset != componentDelimiterOffset) {
            hasPassword = true
            this.encodedPassword = input.canonicalize(passwordColonOffset + 1, componentDelimiterOffset, PASSWORD_ENCODE_SET, alreadyEncoded = true)
          }
          hasUsername = true
        } else {
          this.encodedPassword = this.encodedPassword + "%40" + input.canonicalize(pos, componentDelimiterOffset, PASSWORD_ENCODE_SET, alreadyEncoded = true)
        }
        pos = componentDelimiterOffset + 1
      }
    }

    /** 主机与可选端口：`[pos, end)`。 */
    private fun parseHostAndPort(input: String, pos: Int, end: Int) {
      val portColonOffset = portColonOffset(input, pos, end)
      this.host = input.percentDecode(pos, portColonOffset).toCanonicalHost()
      if (portColonOffset + 1 < end) {
        this.port = parsePort(input, portColonOffset + 1, end)
        require(this.port != -1) { "Invalid URL port: \"${input.substring(portColonOffset + 1, end)}\"" }
      } else {
        this.port = defaultPort(this.scheme!!)
      }
      require(this.host != null) { "Invalid URL host: \"${input.substring(pos, portColonOffset)}\"" }
    }

    /** 相对引用：沿用 base 的用户信息、主机、端口、路径（只剩片段时连查询也沿用）。 */
    private fun inheritAuthority(base: HttpUrl, input: String, pos: Int, limit: Int) {
      this.encodedUsername = base.encodedUsername
      this.encodedPassword = base.encodedPassword
      this.host = base.host
      this.port = base.port
      this.encodedPathSegments.clear()
      this.encodedPathSegments.addAll(base.encodedPathSegments)
      if (pos == limit || input[pos] == '#') {
        encodedQuery(base.encodedQuery)
      }
    }

    /** `?查询` 与 `#片段`。 */
    private fun parseQueryAndFragment(input: String, startPos: Int, limit: Int) {
      var pos = startPos
      if (pos < limit && input[pos] == '?') {
        val queryDelimiterOffset = input.delimiterOffset('#', pos, limit)
        this.encodedQueryNamesAndValues =
          input
            .canonicalize(pos + 1, queryDelimiterOffset, QUERY_ENCODE_SET, alreadyEncoded = true, plusIsSpace = true, unicodeAllowed = true)
            .toQueryNamesAndValues()
        pos = queryDelimiterOffset
      }
      if (pos < limit && input[pos] == '#') {
        this.encodedFragment = input.canonicalize(pos + 1, limit, FRAGMENT_ENCODE_SET, alreadyEncoded = true, unicodeAllowed = true)
      }
    }

    private fun resolvePath(input: String, startPos: Int, limit: Int) {
      var pos = startPos
      if (pos == limit) return // 空路径：沿用 base
      val c = input[pos]
      if (c == '/' || c == '\\') {
        encodedPathSegments.clear()
        encodedPathSegments.add("")
        pos++
      } else {
        encodedPathSegments[encodedPathSegments.size - 1] = ""
      }
      var i = pos
      while (i < limit) {
        val pathSegmentDelimiterOffset = input.delimiterOffset("/\\", i, limit)
        val segmentHasTrailingSlash = pathSegmentDelimiterOffset < limit
        push(input, i, pathSegmentDelimiterOffset, segmentHasTrailingSlash, true)
        i = pathSegmentDelimiterOffset
        if (segmentHasTrailingSlash) i++
      }
    }

    private fun push(input: String, pos: Int, limit: Int, addTrailingSlash: Boolean, alreadyEncoded: Boolean) {
      val segment = input.canonicalize(pos, limit, PATH_SEGMENT_ENCODE_SET, alreadyEncoded = alreadyEncoded)
      if (isDot(segment)) return
      if (isDotDot(segment)) {
        pop()
        return
      }
      if (encodedPathSegments[encodedPathSegments.size - 1].isEmpty()) {
        encodedPathSegments[encodedPathSegments.size - 1] = segment
      } else {
        encodedPathSegments.add(segment)
      }
      if (addTrailingSlash) encodedPathSegments.add("")
    }

    private fun pop() {
      val removed = encodedPathSegments.removeAt(encodedPathSegments.size - 1)
      if (removed.isEmpty() && encodedPathSegments.isNotEmpty()) {
        encodedPathSegments[encodedPathSegments.size - 1] = ""
      } else {
        encodedPathSegments.add("")
      }
    }

    private fun isDot(input: String) = input == "." || input.equals("%2e", ignoreCase = true)

    private fun isDotDot(input: String) =
      input == ".." || input.equals("%2e.", ignoreCase = true) || input.equals(".%2e", ignoreCase = true) || input.equals("%2e%2e", ignoreCase = true)

    private fun schemeDelimiterOffset(input: String, pos: Int, limit: Int): Int {
      if (limit - pos < 2) return -1
      val c0 = input[pos]
      if ((c0 < 'a' || c0 > 'z') && (c0 < 'A' || c0 > 'Z')) return -1
      for (i in pos + 1 until limit) {
        when (input[i]) {
          in 'a'..'z', in 'A'..'Z', in '0'..'9', '+', '-', '.' -> continue
          ':' -> return i
          else -> return -1
        }
      }
      return -1
    }

    private fun slashCount(input: String, pos: Int, limit: Int): Int {
      var slashCount = 0
      var i = pos
      while (i < limit) {
        val c = input[i]
        if (c == '\\' || c == '/') {
          slashCount++
          i++
        } else {
          break
        }
      }
      return slashCount
    }

    private fun portColonOffset(input: String, pos: Int, limit: Int): Int {
      var i = pos
      while (i < limit) {
        when (input[i]) {
          '[' -> {
            while (++i < limit) {
              if (input[i] == ']') break
            }
          }
          ':' -> return i
        }
        i++
      }
      return limit
    }

    private fun parsePort(input: String, pos: Int, limit: Int): Int =
      try {
        val i = input.canonicalize(pos, limit, "").toInt()
        if (i in 1..65535) i else -1
      } catch (_: NumberFormatException) {
        -1
      }
  }

  companion object {
    fun defaultPort(scheme: String): Int =
      when (scheme) {
        "http" -> 80
        "https" -> 443
        else -> -1
      }

    fun get(url: String): HttpUrl = Builder().parse(null, url).build()

    fun parse(url: String): HttpUrl? = url.toHttpUrlOrNull()

    fun String.toHttpUrl(): HttpUrl = Builder().parse(null, this).build()

    fun String.toHttpUrlOrNull(): HttpUrl? =
      try {
        toHttpUrl()
      } catch (_: IllegalArgumentException) {
        null
      }

    internal const val USERNAME_ENCODE_SET = " \"':;<=>@[]^`{}|/\\?#"
    internal const val PASSWORD_ENCODE_SET = " \"':;<=>@[]^`{}|/\\?#"
    internal const val PATH_SEGMENT_ENCODE_SET = " \"<>^`{}|/\\?#"
    internal const val QUERY_ENCODE_SET = " \"'<>#"
    internal const val QUERY_COMPONENT_REENCODE_SET = " \"'<>#&="
    internal const val QUERY_COMPONENT_ENCODE_SET = " !\"#$&'(),/:;<=>?@[]\\^`{|}~"
    internal const val FORM_ENCODE_SET = " \"':;<=>@[]^`{}|/\\?#&!$(),~"
    internal const val FRAGMENT_ENCODE_SET = ""
  }
}

// ---- 编码/解码工具（对应 -Url.kt 里的 canonicalize / percentDecode） ----

internal fun List<String?>.toQueryString(out: StringBuilder) {
  for (i in 0 until size step 2) {
    val name = this[i]
    val value = this[i + 1]
    if (i > 0) out.append('&')
    out.append(name)
    if (value != null) {
      out.append('=')
      out.append(value)
    }
  }
}

internal fun String.toQueryNamesAndValues(): MutableList<String?> {
  val result = mutableListOf<String?>()
  var pos = 0
  while (pos <= length) {
    var ampersandOffset = indexOf('&', pos)
    if (ampersandOffset == -1) ampersandOffset = length
    val equalsOffset = indexOf('=', pos)
    if (equalsOffset == -1 || equalsOffset > ampersandOffset) {
      result.add(substring(pos, ampersandOffset))
      result.add(null)
    } else {
      result.add(substring(pos, equalsOffset))
      result.add(substring(equalsOffset + 1, ampersandOffset))
    }
    pos = ampersandOffset + 1
  }
  return result
}

internal fun String.isPercentEncoded(pos: Int, limit: Int): Boolean =
  pos + 2 < limit && this[pos] == '%' && hexDigitValue(this[pos + 1]) != -1 && hexDigitValue(this[pos + 2]) != -1

private const val HEX = "0123456789ABCDEF"

/**
 * 按 [encodeSet] 做百分号编码。alreadyEncoded 时保留已有的 %XX；plusIsSpace 表示 '+' 是空格
 * （此时未编码输入里的字面 '+' 要编成 %2B）；FORM_ENCODE_SET 下空格写成 '+'。
 */
internal fun String.canonicalize(
  pos: Int = 0,
  limit: Int = length,
  encodeSet: String,
  alreadyEncoded: Boolean = false,
  strict: Boolean = false,
  plusIsSpace: Boolean = false,
  unicodeAllowed: Boolean = false,
): String {
  val out = StringBuilder()
  var i = pos
  while (i < limit) {
    val count = if (this[i].isHighSurrogate() && i + 1 < limit && this[i + 1].isLowSurrogate()) 2 else 1
    val cp = if (count == 2) codePointOfSurrogatePair(this[i], this[i + 1]) else this[i].code
    when {
      // 已编码的输入里丢弃这些空白
      alreadyEncoded && cp.isTabOrLineBreak() -> Unit
      cp == '+'.code && plusIsSpace -> out.append(if (alreadyEncoded) "+" else "%2B")
      cp == ' '.code && encodeSet == HttpUrl.FORM_ENCODE_SET -> out.append('+')
      mustPercentEncode(cp, i, limit, encodeSet, alreadyEncoded, strict, unicodeAllowed) ->
        out.appendPercentEncoded(substring(i, i + count))
      else -> out.appendRange(this, i, i + count)
    }
    i += count
  }
  return out.toString()
}

private fun codePointOfSurrogatePair(high: Char, low: Char): Int {
  val highBits = high.code - 0xD800
  val lowBits = low.code - 0xDC00
  return 0x10000 + (highBits shl 10) + lowBits
}

private fun Int.isTabOrLineBreak(): Boolean =
  this == '\t'.code || this == '\n'.code || this == '\u000c'.code || this == '\r'.code

/** 控制字符、非 ASCII（不允许 Unicode 时）、编码集里的字符，以及不该原样保留的 '%' 都要编码。 */
private fun String.mustPercentEncode(
  cp: Int,
  i: Int,
  limit: Int,
  encodeSet: String,
  alreadyEncoded: Boolean,
  strict: Boolean,
  unicodeAllowed: Boolean,
): Boolean = when {
  cp < 0x20 || cp == 0x7f -> true
  cp >= 0x80 -> !unicodeAllowed
  cp == '%'.code -> '%' in encodeSet || !alreadyEncoded || strict && !isPercentEncoded(i, limit)
  else -> encodeSet.indexOf(cp.toChar()) >= 0
}

private fun StringBuilder.appendPercentEncoded(text: String) {
  for (b in text.encodeToByteArray()) {
    val v = b.toInt() and 0xff
    append('%').append(HEX[v shr 4]).append(HEX[v and 0xf])
  }
}

internal fun String.percentDecode(pos: Int = 0, limit: Int = length, plusIsSpace: Boolean = false): String {
  var needs = false
  for (i in pos until limit) {
    val c = this[i]
    if (c == '%' || (c == '+' && plusIsSpace)) {
      needs = true
      break
    }
  }
  if (!needs) return substring(pos, limit)
  val out = Buffer()
  var i = pos
  while (i < limit) {
    val c = this[i]
    if (c == '%' && i + 2 < limit) {
      val d1 = hexDigitValue(this[i + 1])
      val d2 = hexDigitValue(this[i + 2])
      if (d1 != -1 && d2 != -1) {
        out.writeByte((d1 shl 4) + d2)
        i += 3
        continue
      }
    } else if (c == '+' && plusIsSpace) {
      out.writeByte(' '.code)
      i++
      continue
    }
    val count = if (c.isHighSurrogate() && i + 1 < limit && this[i + 1].isLowSurrogate()) 2 else 1
    out.write(substring(i, i + count).encodeToByteArray())
    i += count
  }
  return out.readByteArray().decodeToString()
}

// ---- 主机名（对应 -HostnamesCommon.kt，只支持 ASCII） ----

/** 规范化主机：小写 ASCII。非 ASCII（需要 Punycode）或含非法字符返回 null。 */
internal fun String.toCanonicalHost(): String? {
  if (isEmpty()) return null
  if (':' in this) {
    val inner = if (startsWith("[") && endsWith("]")) substring(1, length - 1) else this
    if (inner.isEmpty()) return null
    for (c in inner) {
      if (!(c == ':' || c == '.' || hexDigitValue(c) != -1)) return null
    }
    return inner.lowercase()
  }
  for (c in this) if (c.code >= 0x80) return null
  val lower = lowercase()
  for (c in lower) {
    if (c <= '\u001f' || c >= '\u007f' || " #%/:?@[\\]".indexOf(c) >= 0) return null
  }
  return lower
}

internal fun String.canParseAsIpAddress(): Boolean {
  if (':' in this) return true
  val parts = split('.')
  return parts.size == 4 && parts.all { p -> p.isNotEmpty() && p.length <= 3 && p.all { it in '0'..'9' } }
}
