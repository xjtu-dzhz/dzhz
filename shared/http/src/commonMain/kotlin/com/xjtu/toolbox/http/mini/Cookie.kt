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
// 改写自 OkHttp parent-5.5.0：okhttp3/Cookie.kt、okhttp3/CookieJar.kt、okhttp3/internal/-CookieCommon.kt、internal/http/DatesJvm 的日期部分。
// 与原版的差异：
//  - 公共后缀（PSL）校验简化为「Domain 属性为单段名（无点）且不等于请求主机时拒绝」，不内置 PSL 数据库；
//  - 日期解析/格式化手写（无 java.util.Date）。
package com.xjtu.toolbox.http.mini

class Cookie internal constructor(
  val name: String,
  val value: String,
  val expiresAt: Long,
  val domain: String,
  val path: String,
  val secure: Boolean,
  val httpOnly: Boolean,
  val persistent: Boolean,
  val hostOnly: Boolean,
  val sameSite: String?,
) {
  fun matches(url: HttpUrl): Boolean {
    val domainMatch = if (hostOnly) url.host == domain else domainMatch(url.host, domain)
    if (!domainMatch) return false
    if (!pathMatch(url, path)) return false
    return !secure || url.isHttps
  }

  override fun equals(other: Any?): Boolean =
    other is Cookie &&
      other.name == name &&
      other.value == value &&
      other.expiresAt == expiresAt &&
      other.domain == domain &&
      other.path == path &&
      other.secure == secure &&
      other.httpOnly == httpOnly &&
      other.persistent == persistent &&
      other.hostOnly == hostOnly &&
      other.sameSite == sameSite

  override fun hashCode(): Int {
    var result = 17
    result = 31 * result + name.hashCode()
    result = 31 * result + value.hashCode()
    result = 31 * result + expiresAt.hashCode()
    result = 31 * result + domain.hashCode()
    result = 31 * result + path.hashCode()
    result = 31 * result + secure.hashCode()
    result = 31 * result + httpOnly.hashCode()
    result = 31 * result + persistent.hashCode()
    result = 31 * result + hostOnly.hashCode()
    result = 31 * result + (sameSite?.hashCode() ?: 0)
    return result
  }

  override fun toString(): String =
    buildString {
      append(name)
      append('=')
      append(value)
      if (persistent) {
        if (expiresAt == Long.MIN_VALUE) {
          append("; max-age=0")
        } else {
          append("; expires=").append(formatHttpDate(expiresAt))
        }
      }
      if (!hostOnly) {
        append("; domain=")
        append(domain)
      }
      append("; path=").append(path)
      if (secure) append("; secure")
      if (httpOnly) append("; httponly")
      if (sameSite != null) append("; samesite=").append(sameSite)
    }

  fun newBuilder(): Builder = Builder(this)

  class Builder {
    private var name: String? = null
    private var value: String? = null
    private var expiresAt = MAX_DATE
    private var domain: String? = null
    private var path = "/"
    private var secure = false
    private var httpOnly = false
    private var persistent = false
    private var hostOnly = false
    private var sameSite: String? = null

    constructor()

    internal constructor(cookie: Cookie) {
      this.name = cookie.name
      this.value = cookie.value
      this.expiresAt = cookie.expiresAt
      this.domain = cookie.domain
      this.path = cookie.path
      this.secure = cookie.secure
      this.httpOnly = cookie.httpOnly
      this.persistent = cookie.persistent
      this.hostOnly = cookie.hostOnly
      this.sameSite = cookie.sameSite
    }

    fun name(name: String): Builder {
      require(name.trim() == name) { "name is not trimmed" }
      this.name = name
      return this
    }

    fun value(value: String): Builder {
      require(value.trim() == value) { "value is not trimmed" }
      this.value = value
      return this
    }

    fun expiresAt(expiresAt: Long): Builder {
      var expiresAt = expiresAt
      if (expiresAt <= 0L) expiresAt = Long.MIN_VALUE
      if (expiresAt > MAX_DATE) expiresAt = MAX_DATE
      this.expiresAt = expiresAt
      this.persistent = true
      return this
    }

    fun domain(domain: String): Builder = domain(domain, false)

    fun hostOnlyDomain(domain: String): Builder = domain(domain, true)

    private fun domain(domain: String, hostOnly: Boolean): Builder {
      this.domain = domain.toCanonicalHost() ?: throw IllegalArgumentException("unexpected domain: $domain")
      this.hostOnly = hostOnly
      return this
    }

    fun path(path: String): Builder {
      require(path.startsWith("/")) { "path must start with '/'" }
      this.path = path
      return this
    }

    fun secure(): Builder {
      this.secure = true
      return this
    }

    fun httpOnly(): Builder {
      this.httpOnly = true
      return this
    }

    fun sameSite(sameSite: String): Builder {
      require(sameSite.trim() == sameSite) { "sameSite is not trimmed" }
      this.sameSite = sameSite
      return this
    }

    fun build(): Cookie =
      Cookie(
        name ?: throw NullPointerException("builder.name == null"),
        value ?: throw NullPointerException("builder.value == null"),
        expiresAt,
        domain ?: throw NullPointerException("builder.domain == null"),
        path,
        secure,
        httpOnly,
        persistent,
        hostOnly,
        sameSite,
      )
  }

  companion object {
    private val YEAR_PATTERN = Regex("(\\d{2,4})[^\\d]*")
    private val MONTH_PATTERN = Regex("(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec).*", RegexOption.IGNORE_CASE)
    private val DAY_OF_MONTH_PATTERN = Regex("(\\d{1,2})[^\\d]*")
    private val TIME_PATTERN = Regex("(\\d{1,2}):(\\d{1,2}):(\\d{1,2})[^\\d]*")
    private const val MONTHS = "janfebmaraprmayjunjulaugsepoctnovdec"

    /** OkHttp 的 HttpDate.MAX_DATE：9999-12-31T23:59:59.999Z */
    internal const val MAX_DATE = 253402300799999L

    private fun domainMatch(urlHost: String, domain: String): Boolean {
      if (urlHost == domain) return true
      return urlHost.endsWith(domain) &&
        urlHost[urlHost.length - domain.length - 1] == '.' &&
        !urlHost.canParseAsIpAddress()
    }

    private fun pathMatch(url: HttpUrl, path: String): Boolean {
      val urlPath = url.encodedPath
      if (urlPath == path) return true
      if (urlPath.startsWith(path)) {
        if (path.endsWith("/")) return true
        if (urlPath[path.length] == '/') return true
      }
      return false
    }

    private fun now(): Long = currentTimeMillis()

    fun parse(url: HttpUrl, setCookie: String): Cookie? = parse(now(), url, setCookie)

    internal fun parse(currentTimeMillis: Long, url: HttpUrl, setCookie: String): Cookie? {
      val cookiePairEnd = setCookie.delimiterOffset(';')
      val pairEqualsSign = setCookie.delimiterOffset('=', endIndex = cookiePairEnd)
      if (pairEqualsSign == cookiePairEnd) return null
      val cookieName = setCookie.trimSubstring(endIndex = pairEqualsSign)
      if (cookieName.isEmpty() || cookieName.indexOfControlOrNonAscii() != -1) return null
      val cookieValue = setCookie.trimSubstring(pairEqualsSign + 1, cookiePairEnd)
      if (cookieValue.indexOfControlOrNonAscii() != -1) return null

      val attributes = parseAttributes(setCookie, cookiePairEnd + 1)

      // Domain 必须匹配请求主机；没有 Domain 则是 host-only
      val urlHost = url.host
      val domain = attributes.domain ?: urlHost
      if (attributes.domain != null && !domainMatch(urlHost, domain)) return null
      // 简化的公共后缀校验：比请求主机短的 Domain 至少要有一个点（拒绝 com、cn 这类顶级域）
      if (urlHost.length != domain.length && '.' !in domain) return null

      val path = attributes.path?.takeIf { it.startsWith("/") } ?: defaultPath(url)

      return Cookie(
        cookieName, cookieValue, attributes.resolveExpiresAt(currentTimeMillis), domain, path,
        attributes.secureOnly, attributes.httpOnly, attributes.persistent, attributes.hostOnly, attributes.sameSite,
      )
    }

    /** name=value 之后的 `; 属性[=值]` 逐个读进 [CookieAttributes]。 */
    private fun parseAttributes(setCookie: String, start: Int): CookieAttributes {
      val attributes = CookieAttributes()
      var pos = start
      val limit = setCookie.length
      while (pos < limit) {
        val attributePairEnd = setCookie.delimiterOffset(';', pos, limit)
        val attributeEqualsSign = setCookie.delimiterOffset('=', pos, attributePairEnd)
        val attributeName = setCookie.trimSubstring(pos, attributeEqualsSign)
        val attributeValue = if (attributeEqualsSign < attributePairEnd) setCookie.trimSubstring(attributeEqualsSign + 1, attributePairEnd) else ""
        attributes.accept(attributeName, attributeValue)
        pos = attributePairEnd + 1
      }
      return attributes
    }

    /** 没写 Path（或不以 / 开头）时取请求路径去掉最后一段。 */
    private fun defaultPath(url: HttpUrl): String {
      val encodedPath = url.encodedPath
      val lastSlash = encodedPath.lastIndexOf('/')
      return if (lastSlash != 0) encodedPath.substring(0, lastSlash) else "/"
    }

    /** Set-Cookie 的各属性；非法的 Expires / Max-Age / Domain 直接忽略该属性。 */
    private class CookieAttributes {
      var expiresAt = MAX_DATE
      var deltaSeconds = -1L
      var domain: String? = null
      var path: String? = null
      var secureOnly = false
      var httpOnly = false
      var hostOnly = true
      var persistent = false
      var sameSite: String? = null

      fun accept(name: String, value: String) {
        when {
          name.equals("expires", ignoreCase = true) -> acceptExpires(value)
          name.equals("max-age", ignoreCase = true) -> acceptMaxAge(value)
          name.equals("domain", ignoreCase = true) -> acceptDomain(value)
          name.equals("path", ignoreCase = true) -> path = value
          name.equals("secure", ignoreCase = true) -> secureOnly = true
          name.equals("httponly", ignoreCase = true) -> httpOnly = true
          name.equals("samesite", ignoreCase = true) -> sameSite = value
        }
      }

      private fun acceptExpires(value: String) {
        try {
          expiresAt = parseExpires(value, 0, value.length)
          persistent = true
        } catch (_: IllegalArgumentException) {
          // 非法日期，忽略该属性
        }
      }

      private fun acceptMaxAge(value: String) {
        try {
          deltaSeconds = parseMaxAge(value)
          persistent = true
        } catch (_: NumberFormatException) {
          // 非法 max-age，忽略
        }
      }

      private fun acceptDomain(value: String) {
        try {
          domain = parseDomain(value)
          hostOnly = false
        } catch (_: IllegalArgumentException) {
          // 忽略
        }
      }

      /** Max-Age 优先于 Expires，不论两者出现顺序。 */
      fun resolveExpiresAt(currentTimeMillis: Long): Long = when (deltaSeconds) {
        Long.MIN_VALUE -> Long.MIN_VALUE
        -1L -> expiresAt
        else -> {
          val deltaMilliseconds = if (deltaSeconds <= Long.MAX_VALUE / 1000) deltaSeconds * 1000 else Long.MAX_VALUE
          val at = currentTimeMillis + deltaMilliseconds
          if (at < currentTimeMillis || at > MAX_DATE) MAX_DATE else at
        }
      }
    }

    fun parseAll(url: HttpUrl, headers: Headers): List<Cookie> {
      val cookieStrings = headers.values("Set-Cookie")
      var cookies: MutableList<Cookie>? = null
      for (i in cookieStrings.indices) {
        val cookie = parse(url, cookieStrings[i]) ?: continue
        if (cookies == null) cookies = mutableListOf()
        cookies.add(cookie)
      }
      return cookies ?: emptyList()
    }

    private fun parseMaxAge(s: String): Long {
      try {
        val parsed = s.toLong()
        return if (parsed <= 0L) Long.MIN_VALUE else parsed
      } catch (e: NumberFormatException) {
        if (Regex("-?\\d+").matches(s)) return if (s.startsWith("-")) Long.MIN_VALUE else Long.MAX_VALUE
        throw e
      }
    }

    private fun parseDomain(s: String): String {
      require(!s.endsWith("."))
      return s.removePrefix(".").toCanonicalHost() ?: throw IllegalArgumentException()
    }

    private fun parseExpires(s: String, startPos: Int, limit: Int): Long {
      var pos = dateCharacterOffset(s, startPos, limit, false)
      var hour = -1
      var minute = -1
      var second = -1
      var dayOfMonth = -1
      var month = -1
      var year = -1
      while (pos < limit) {
        val end = dateCharacterOffset(s, pos + 1, limit, true)
        val token = s.substring(pos, end)
        val time = if (hour == -1) TIME_PATTERN.matchEntire(token) else null
        val day = if (time == null && dayOfMonth == -1) DAY_OF_MONTH_PATTERN.matchEntire(token) else null
        val mon = if (time == null && day == null && month == -1) MONTH_PATTERN.matchEntire(token) else null
        val yr = if (time == null && day == null && mon == null && year == -1) YEAR_PATTERN.matchEntire(token) else null
        when {
          time != null -> {
            hour = time.groupValues[1].toInt()
            minute = time.groupValues[2].toInt()
            second = time.groupValues[3].toInt()
          }
          day != null -> dayOfMonth = day.groupValues[1].toInt()
          mon != null -> month = MONTHS.indexOf(mon.groupValues[1].lowercase()) / 3
          yr != null -> year = yr.groupValues[1].toInt()
        }
        pos = dateCharacterOffset(s, end + 1, limit, false)
      }
      // 两位年份：99 -> 1999，15 -> 2015
      if (year in 70..99) year += 1900
      if (year in 0..69) year += 2000
      require(year >= 1601)
      require(month != -1)
      require(dayOfMonth in 1..31)
      require(hour in 0..23)
      require(minute in 0..59)
      require(second in 0..59)
      val days = daysFromCivil(year, month + 1, dayOfMonth)
      return ((days * 24 + hour) * 60 + minute) * 60_000L + second * 1000L
    }

    private fun dateCharacterOffset(input: String, pos: Int, limit: Int, invert: Boolean): Int {
      for (i in pos until limit) {
        val c = input[i]
        val dateCharacter = (c < ' ' && c != '\t') || c >= '\u007f' || c in '0'..'9' || c in 'a'..'z' || c in 'A'..'Z' || c == ':'
        if (dateCharacter == !invert) return i
      }
      return limit
    }

    // 公历日期 <-> 自 1970-01-01 起的天数（Howard Hinnant 算法）
    private fun daysFromCivil(year: Int, month: Int, day: Int): Long {
      val y = if (month <= 2) year - 1 else year
      val era = (if (y >= 0) y else y - 399) / 400
      val yoe = y - era * 400
      val shiftedMonth = if (month > 2) month - 3 else month + 9
      val doy = (153 * shiftedMonth + 2) / 5 + day - 1
      val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
      return era * 146097L + doe - 719468L
    }

    private fun formatHttpDate(millis: Long): String {
      val totalSeconds = if (millis >= 0) millis / 1000 else (millis - 999) / 1000
      var days = totalSeconds / 86400
      var rem = totalSeconds - days * 86400
      if (rem < 0) {
        rem += 86400
        days -= 1
      }
      val z = days + 719468
      val era = (if (z >= 0) z else z - 146096) / 146097
      val doe = z - era * 146097
      val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
      val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
      val mp = (5 * doy + 2) / 153
      val d = (doy - (153 * mp + 2) / 5 + 1).toInt()
      val m = (if (mp < 10) mp + 3 else mp - 9).toInt()
      val januaryOrFebruary = if (m <= 2) 1 else 0
      val y = (yoe + era * 400 + januaryOrFebruary).toInt()
      val dow = ((days % 7 + 11) % 7).toInt() // 1970-01-01 是周四
      val dayNames = arrayOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
      val monthNames = arrayOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
      fun two(n: Long) = n.toString().padStart(2, '0')
      return "${dayNames[dow]}, ${two(d.toLong())} ${monthNames[m - 1]} ${y.toString().padStart(4, '0')} " +
        "${two(rem / 3600)}:${two(rem % 3600 / 60)}:${two(rem % 60)} GMT"
    }
  }
}

interface CookieJar {
  /** 每一跳的响应都会调用（含中间的 3xx）。 */
  fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>)

  /** 每一跳的请求都会调用，所以跳转后的请求也能带上中间跳下发的 cookie。 */
  fun loadForRequest(url: HttpUrl): List<Cookie>

  companion object {
    val NO_COOKIES: CookieJar = NoCookies()

    private class NoCookies : CookieJar {
      override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {}

      override fun loadForRequest(url: HttpUrl): List<Cookie> = emptyList()
    }
  }
}

internal fun CookieJar.receiveHeaders(url: HttpUrl, headers: Headers) {
  if (this === CookieJar.NO_COOKIES) return
  val cookies = Cookie.parseAll(url, headers)
  if (cookies.isEmpty()) return
  saveFromResponse(url, cookies)
}
