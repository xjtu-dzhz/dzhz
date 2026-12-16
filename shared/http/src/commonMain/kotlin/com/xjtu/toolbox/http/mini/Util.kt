/*
 * Copyright (C) 2012 The Android Open Source Project
 * Copyright (C) 2013 Square, Inc.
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
// 参考 OkHttp parent-5.5.0：internal/-UtilCommon.kt、internal/-HeadersCommon.kt 中的小工具（改写，非逐字）。
package com.xjtu.toolbox.http.mini

import kotlinx.io.IOException
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/** 对应 java.util.concurrent.TimeUnit；common 里没有，iOS 上 actual typealias 到这个。 */
enum class TimeUnit(private val nanos: Long) {
  NANOSECONDS(1L),
  MICROSECONDS(1_000L),
  MILLISECONDS(1_000_000L),
  SECONDS(1_000_000_000L),
  MINUTES(60L * 1_000_000_000L),
  HOURS(3_600L * 1_000_000_000L),
  DAYS(86_400L * 1_000_000_000L),
  ;

  fun toNanos(duration: Long): Long = scale(duration, nanos, 1L)

  fun toMillis(duration: Long): Long =
    if (nanos >= 1_000_000L) scale(duration, nanos / 1_000_000L, 1L) else duration / (1_000_000L / nanos)

  fun toSeconds(duration: Long): Long =
    if (nanos >= 1_000_000_000L) scale(duration, nanos / 1_000_000_000L, 1L) else duration / (1_000_000_000L / nanos)

  /** 与 java 的 TimeUnit 一样饱和而不是溢出。 */
  private fun scale(d: Long, mul: Long, div: Long): Long {
    val max = Long.MAX_VALUE / mul
    if (d > max) return Long.MAX_VALUE
    if (d < -max) return Long.MIN_VALUE
    return d * mul / div
  }
}

/** 对应 java.net.ProtocolException（跳转次数超限等）。 */
class ProtocolException(message: String?) : IOException(message)

/** 对应 java.net.SocketTimeoutException；iOS 上 NSURLErrorTimedOut 映射到它。 */
class SocketTimeoutException(message: String?) : IOException(message)

/**
 * 字符集解码的平台钩子。common 只保证 UTF-8 / ISO-8859-1 / US-ASCII；
 * iOS 在安装传输层时换成基于 NSString 的实现，让 GBK 等中文站点能解码。
 */
internal object CharsetSupport {
  var decoder: (ByteArray, String) -> String? = ::defaultDecode

  fun decode(bytes: ByteArray, charsetName: String?): String {
    val name = charsetName ?: return bytes.decodeToString()
    return decoder(bytes, name) ?: bytes.decodeToString()
  }

  private fun defaultDecode(bytes: ByteArray, name: String): String? =
    when (name.lowercase()) {
      "utf-8", "utf8" -> bytes.decodeToString()
      "iso-8859-1", "latin1", "us-ascii", "ascii" -> {
        val chars = CharArray(bytes.size) { (bytes[it].toInt() and 0xff).toChar() }
        chars.concatToString()
      }
      else -> null
    }
}

internal fun hexDigitValue(c: Char): Int =
  when (c) {
    in '0'..'9' -> c - '0'
    in 'a'..'f' -> c - 'a' + 10
    in 'A'..'F' -> c - 'A' + 10
    else -> -1
  }

internal fun String.delimiterOffset(delimiters: String, startIndex: Int = 0, endIndex: Int = length): Int {
  for (i in startIndex until endIndex) if (delimiters.indexOf(this[i]) >= 0) return i
  return endIndex
}

internal fun String.delimiterOffset(delimiter: Char, startIndex: Int = 0, endIndex: Int = length): Int {
  for (i in startIndex until endIndex) if (this[i] == delimiter) return i
  return endIndex
}

internal fun Char.isHttpWhitespace(): Boolean = this == ' ' || this == '\t' || this == '\n' || this == '\u000c' || this == '\r'

internal fun String.indexOfFirstNonAsciiWhitespace(startIndex: Int = 0, endIndex: Int = length): Int {
  for (i in startIndex until endIndex) if (!this[i].isHttpWhitespace()) return i
  return endIndex
}

internal fun String.indexOfLastNonAsciiWhitespace(startIndex: Int = 0, endIndex: Int = length): Int {
  for (i in endIndex - 1 downTo startIndex) if (!this[i].isHttpWhitespace()) return i + 1
  return startIndex
}

internal fun String.trimSubstring(startIndex: Int = 0, endIndex: Int = length): String {
  val start = indexOfFirstNonAsciiWhitespace(startIndex, endIndex)
  val end = indexOfLastNonAsciiWhitespace(start, endIndex)
  return substring(start, end)
}

internal fun String.indexOfControlOrNonAscii(): Int {
  for (i in indices) {
    val c = this[i]
    if (c <= '\u001f' || c >= '\u007f') return i
  }
  return -1
}

@OptIn(ExperimentalTime::class)
internal fun currentTimeMillis(): Long = Clock.System.now().toEpochMilliseconds()

private val SET_COOKIE_SPLIT = Regex(",(?=\\s*[^;,=\\s]+=)")

/**
 * NSHTTPURLResponse.allHeaderFields 会把多条 Set-Cookie 用 ", " 合成一条；这里按「逗号后面紧跟 name=」拆回去。
 * Expires 里的逗号（"Wed, 21 Oct"）后面不是 name=，不会被误拆。
 */
internal fun splitSetCookieHeader(value: String): List<String> =
  value.split(SET_COOKIE_SPLIT).map { it.trim() }.filter { it.isNotEmpty() }
