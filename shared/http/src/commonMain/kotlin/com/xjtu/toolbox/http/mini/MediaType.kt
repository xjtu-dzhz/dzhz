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
// 改写自 OkHttp parent-5.5.0：okhttp3/MediaType.kt、internal/-MediaTypeCommon.kt。
// 差异：不提供 charset()（common 的 Charset 支持不全），改给 charsetName() 由 CharsetSupport 解码。
package com.xjtu.toolbox.http.mini

class MediaType internal constructor(
  private val mediaType: String,
  val type: String,
  val subtype: String,
  private val parameterNamesAndValues: Array<String>,
) {
  fun parameter(name: String): String? {
    for (i in parameterNamesAndValues.indices step 2) {
      if (parameterNamesAndValues[i].equals(name, ignoreCase = true)) return parameterNamesAndValues[i + 1]
    }
    return null
  }

  /** charset 参数的原样名字（去引号）；没有则 null。 */
  fun charsetName(): String? = parameter("charset")?.trim('"')

  override fun toString(): String = mediaType

  override fun equals(other: Any?): Boolean = other is MediaType && other.mediaType == mediaType

  override fun hashCode(): Int = mediaType.hashCode()

  companion object {
    private const val TOKEN = "([a-zA-Z0-9-!#$%&'*+.^_`{|}~]+)"
    private const val QUOTED = "\"([^\"]*)\""
    private val TYPE_SUBTYPE = Regex("$TOKEN/$TOKEN")
    private val PARAMETER = Regex(";\\s*(?:$TOKEN=(?:$TOKEN|$QUOTED))?")

    fun get(mediaType: String): MediaType = mediaType.toMediaType()

    fun parse(mediaType: String): MediaType? = mediaType.toMediaTypeOrNull()

    fun String.toMediaType(): MediaType {
      val typeSubtype = TYPE_SUBTYPE.matchAt(this, 0) ?: throw IllegalArgumentException("No subtype found for: \"$this\"")
      val type = typeSubtype.groupValues[1].lowercase()
      val subtype = typeSubtype.groupValues[2].lowercase()
      val parameterNamesAndValues = mutableListOf<String>()
      var s = typeSubtype.range.last + 1
      while (s < length) {
        val parameter =
          PARAMETER.matchAt(this, s)
            ?: throw IllegalArgumentException("Parameter is not formatted correctly: \"${substring(s)}\" for: \"$this\"")
        val name = parameter.groups[1]?.value
        if (name == null) {
          s = parameter.range.last + 1
          continue
        }
        val token = parameter.groups[2]?.value
        val value =
          when {
            token == null -> parameter.groups[3]!!.value
            token.startsWith("'") && token.endsWith("'") && token.length > 2 -> token.substring(1, token.length - 1)
            else -> token
          }
        parameterNamesAndValues += name
        parameterNamesAndValues += value
        s = parameter.range.last + 1
      }
      return MediaType(this, type, subtype, parameterNamesAndValues.toTypedArray())
    }

    fun String.toMediaTypeOrNull(): MediaType? =
      try {
        toMediaType()
      } catch (_: IllegalArgumentException) {
        null
      }
  }
}
