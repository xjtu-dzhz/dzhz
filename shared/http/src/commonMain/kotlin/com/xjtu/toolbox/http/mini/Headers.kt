/*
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
// 改写自 OkHttp parent-5.5.0：okhttp3/Headers.kt、internal/-HeadersCommon.kt。
package com.xjtu.toolbox.http.mini

class Headers private constructor(
  private val namesAndValues: Array<String>,
) : Iterable<Pair<String, String>> {
  /** 同名多值时取最后一个，与 OkHttp 一致。 */
  operator fun get(name: String): String? {
    for (i in namesAndValues.size - 2 downTo 0 step 2) {
      if (name.equals(namesAndValues[i], ignoreCase = true)) return namesAndValues[i + 1]
    }
    return null
  }

  val size: Int get() = namesAndValues.size / 2

  fun name(index: Int): String = namesAndValues[index * 2]

  fun value(index: Int): String = namesAndValues[index * 2 + 1]

  fun names(): Set<String> {
    val byLower = LinkedHashMap<String, String>()
    for (i in 0 until size) byLower.getOrPut(name(i).lowercase()) { name(i) }
    return byLower.entries.sortedBy { it.key }.mapTo(LinkedHashSet()) { it.value }
  }

  fun values(name: String): List<String> {
    var result: MutableList<String>? = null
    for (i in 0 until size) {
      if (name.equals(name(i), ignoreCase = true)) {
        if (result == null) result = ArrayList(2)
        result.add(value(i))
      }
    }
    return result ?: emptyList()
  }

  override fun iterator(): Iterator<Pair<String, String>> = Array(size) { name(it) to value(it) }.iterator()

  fun newBuilder(): Builder {
    val result = Builder()
    result.namesAndValues.addAll(namesAndValues)
    return result
  }

  fun toMultimap(): Map<String, List<String>> {
    val result = LinkedHashMap<String, MutableList<String>>()
    for (i in 0 until size) {
      result.getOrPut(name(i).lowercase()) { ArrayList(2) }.add(value(i))
    }
    return result.toList().sortedBy { it.first }.toMap()
  }

  override fun equals(other: Any?): Boolean = other is Headers && namesAndValues.contentEquals(other.namesAndValues)

  override fun hashCode(): Int = namesAndValues.contentHashCode()

  override fun toString(): String =
    buildString {
      for (i in 0 until size) {
        append(name(i))
        append(": ")
        append(value(i))
        append("\n")
      }
    }

  class Builder {
    internal val namesAndValues: MutableList<String> = ArrayList(20)

    /** 解析 "name: value" 一行。 */
    fun add(line: String): Builder {
      val index = line.indexOf(':')
      require(index != -1) { "Unexpected header: $line" }
      return add(line.substring(0, index).trim(), line.substring(index + 1))
    }

    fun add(name: String, value: String): Builder {
      checkName(name)
      checkValue(value, name)
      return addLenient(name, value)
    }

    fun addUnsafeNonAscii(name: String, value: String): Builder {
      checkName(name)
      return addLenient(name, value)
    }

    fun addAll(headers: Headers): Builder {
      for (i in 0 until headers.size) addLenient(headers.name(i), headers.value(i))
      return this
    }

    internal fun addLenient(name: String, value: String): Builder {
      namesAndValues.add(name)
      namesAndValues.add(value.trim())
      return this
    }

    fun removeAll(name: String): Builder {
      var i = 0
      while (i < namesAndValues.size) {
        if (name.equals(namesAndValues[i], ignoreCase = true)) {
          namesAndValues.removeAt(i)
          namesAndValues.removeAt(i)
          i -= 2
        }
        i += 2
      }
      return this
    }

    operator fun set(name: String, value: String): Builder {
      checkName(name)
      checkValue(value, name)
      removeAll(name)
      addLenient(name, value)
      return this
    }

    operator fun get(name: String): String? {
      for (i in namesAndValues.size - 2 downTo 0 step 2) {
        if (name.equals(namesAndValues[i], ignoreCase = true)) return namesAndValues[i + 1]
      }
      return null
    }

    fun build(): Headers = Headers(namesAndValues.toTypedArray())
  }

  companion object {
    fun headersOf(vararg namesAndValues: String): Headers {
      require(namesAndValues.size % 2 == 0) { "Expected alternating header names and values" }
      val trimmed = Array(namesAndValues.size) { namesAndValues[it].trim() }
      for (i in trimmed.indices step 2) {
        checkName(trimmed[i])
        checkValue(trimmed[i + 1], trimmed[i])
      }
      return Headers(trimmed)
    }

    fun Map<String, String>.toHeaders(): Headers {
      val result = Array(size * 2) { "" }
      var i = 0
      for ((k, v) in this) {
        val name = k.trim()
        val value = v.trim()
        checkName(name)
        checkValue(value, name)
        result[i] = name
        result[i + 1] = value
        i += 2
      }
      return Headers(result)
    }

    internal fun checkName(name: String) {
      require(name.isNotEmpty()) { "name is empty" }
      for (i in name.indices) {
        val c = name[i]
        require(c in '!'..'~') { "Unexpected char 0x${c.code.toString(16)} at $i in header name: $name" }
      }
    }

    internal fun checkValue(value: String, name: String) {
      for (i in value.indices) {
        val c = value[i]
        require(c == '\t' || c in ' '..'~') {
          // 认证与 Cookie 头的值不进异常信息
          val shown = if (name.equals("Authorization", true) || name.equals("Cookie", true)) "" else ": $value"
          "Unexpected char 0x${c.code.toString(16)} at $i in $name value$shown"
        }
      }
    }
  }
}
