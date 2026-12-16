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
// 改写自 OkHttp parent-5.5.0：okhttp3/RequestBody.kt、FormBody.kt、MultipartBody.kt。
// 差异：字符集只支持 UTF-8 / ISO-8859-1；
// 不提供 File/ByteString 版本，也不提供 gzip 等 RequestBody 工具。
package com.xjtu.toolbox.http.mini

import com.xjtu.toolbox.http.mini.MediaType.Companion.toMediaType
import com.xjtu.toolbox.http.mini.MediaType.Companion.toMediaTypeOrNull
import kotlin.random.Random
import okio.Buffer
import okio.BufferedSink

abstract class RequestBody {
  abstract fun contentType(): MediaType?

  /** 未知长度返回 -1（桥接拦截器会改发 Transfer-Encoding: chunked）。 */
  open fun contentLength(): Long = -1L

  abstract fun writeTo(sink: BufferedSink)

  open fun isDuplex(): Boolean = false

  /** 只能发送一次的请求体：跳转时不再重放。 */
  open fun isOneShot(): Boolean = false

  companion object {
    fun String.toRequestBody(contentType: MediaType?): RequestBody {
      var charsetName = "utf-8"
      var finalContentType = contentType
      if (contentType != null) {
        val cs = contentType.charsetName()
        if (cs == null) {
          finalContentType = "$contentType; charset=utf-8".toMediaTypeOrNull()
        } else {
          charsetName = cs.lowercase()
        }
      }
      val bytes =
        when (charsetName) {
          "utf-8", "utf8" -> encodeToByteArray()
          "iso-8859-1", "latin1" -> ByteArray(length) { if (this[it].code < 256) this[it].code.toByte() else '?'.code.toByte() }
          else -> throw IllegalArgumentException("unsupported request charset: $charsetName")
        }
      return bytes.toRequestBody(finalContentType, 0, bytes.size)
    }

    fun ByteArray.toRequestBody(contentType: MediaType?, offset: Int, byteCount: Int): RequestBody {
      require(offset >= 0 && byteCount >= 0 && offset + byteCount <= size) { "offset=$offset, byteCount=$byteCount, size=$size" }
      val data = this
      return object : RequestBody() {
        override fun contentType() = contentType

        override fun contentLength() = byteCount.toLong()

        override fun writeTo(sink: BufferedSink) {
          sink.write(data, offset, byteCount)
        }
      }
    }
  }
}

/** 传输层要发的字节。 */
internal fun RequestBody.toByteArray(): ByteArray {
  val buffer = Buffer()
  writeTo(buffer)
  return buffer.readByteArray()
}

class FormBody internal constructor(
  encodedNames: List<String>,
  encodedValues: List<String>,
) : RequestBody() {
  private val encodedNames: List<String> = encodedNames.toList()
  private val encodedValues: List<String> = encodedValues.toList()

  val size: Int get() = encodedNames.size

  fun encodedName(index: Int): String = encodedNames[index]

  fun name(index: Int): String = encodedName(index).percentDecode(plusIsSpace = true)

  fun encodedValue(index: Int): String = encodedValues[index]

  fun value(index: Int): String = encodedValue(index).percentDecode(plusIsSpace = true)

  override fun contentType(): MediaType = CONTENT_TYPE

  override fun contentLength(): Long = toBytes().size.toLong()

  override fun writeTo(sink: BufferedSink) {
    sink.write(toBytes())
  }

  private fun toBytes(): ByteArray =
    buildString {
      for (i in 0 until size) {
        if (i > 0) append('&')
        append(encodedNames[i])
        append('=')
        append(encodedValues[i])
      }
    }.encodeToByteArray()

  class Builder {
    private val names = mutableListOf<String>()
    private val values = mutableListOf<String>()

    fun add(name: String, value: String): Builder {
      names += name.canonicalize(encodeSet = HttpUrl.FORM_ENCODE_SET, plusIsSpace = true)
      values += value.canonicalize(encodeSet = HttpUrl.FORM_ENCODE_SET, plusIsSpace = true)
      return this
    }

    fun addEncoded(name: String, value: String): Builder {
      names += name.canonicalize(encodeSet = HttpUrl.FORM_ENCODE_SET, alreadyEncoded = true, plusIsSpace = true)
      values += value.canonicalize(encodeSet = HttpUrl.FORM_ENCODE_SET, alreadyEncoded = true, plusIsSpace = true)
      return this
    }

    fun build(): FormBody = FormBody(names, values)
  }

  companion object {
    private val CONTENT_TYPE: MediaType = "application/x-www-form-urlencoded".toMediaType()
  }
}

class MultipartBody internal constructor(
  private val boundaryString: String,
  val type: MediaType,
  val parts: List<Part>,
) : RequestBody() {
  private val contentType: MediaType = "$type; boundary=$boundaryString".toMediaType()
  private var contentLength = -1L

  val boundary: String get() = boundaryString

  val size: Int get() = parts.size

  fun part(index: Int): Part = parts[index]

  override fun contentType(): MediaType = contentType

  override fun contentLength(): Long {
    var result = contentLength
    if (result == -1L) {
      result = writeOrCountBytes(null, true)
      contentLength = result
    }
    return result
  }

  override fun writeTo(sink: BufferedSink) {
    writeOrCountBytes(sink, false)
  }

  private fun writeOrCountBytes(sink: BufferedSink?, countBytes: Boolean): Long {
    var byteCount = 0L
    val buffer: Buffer? = if (countBytes) Buffer() else null
    val out: BufferedSink = if (countBytes) buffer!! else sink!!
    for (part in parts) {
      val headers = part.headers
      val body = part.body
      out.write(DASHDASH)
      out.write(boundaryString.encodeToByteArray())
      out.write(CRLF)
      if (headers != null) {
        for (h in 0 until headers.size) {
          out.write(headers.name(h).encodeToByteArray())
          out.write(COLONSPACE)
          out.write(headers.value(h).encodeToByteArray())
          out.write(CRLF)
        }
      }
      val contentType = body.contentType()
      if (contentType != null) {
        out.write("Content-Type: ".encodeToByteArray())
        out.write(contentType.toString().encodeToByteArray())
        out.write(CRLF)
      }
      val contentLength = body.contentLength()
      if (contentLength != -1L) {
        out.write("Content-Length: ".encodeToByteArray())
        out.write(contentLength.toString().encodeToByteArray())
        out.write(CRLF)
      } else if (countBytes) {
        return -1L
      }
      out.write(CRLF)
      if (countBytes) byteCount += contentLength else body.writeTo(out)
      out.write(CRLF)
    }
    out.write(DASHDASH)
    out.write(boundaryString.encodeToByteArray())
    out.write(DASHDASH)
    out.write(CRLF)
    if (countBytes) byteCount += buffer!!.size
    return byteCount
  }

  class Part private constructor(
    val headers: Headers?,
    val body: RequestBody,
  ) {
    companion object {
      fun create(headers: Headers?, body: RequestBody): Part {
        require(headers?.get("Content-Type") == null) { "Unexpected header: Content-Type" }
        require(headers?.get("Content-Length") == null) { "Unexpected header: Content-Length" }
        return Part(headers, body)
      }

      fun createFormData(name: String, value: String): Part = createFormData(name, null, value.toRequestBodyUtf8())

      fun createFormData(name: String, filename: String?, body: RequestBody): Part {
        val disposition =
          buildString {
            append("form-data; name=")
            appendQuotedString(name)
            if (filename != null) {
              append("; filename=")
              appendQuotedString(filename)
            }
          }
        val headers = Headers.Builder().addUnsafeNonAscii("Content-Disposition", disposition).build()
        return create(headers, body)
      }

      private fun String.toRequestBodyUtf8(): RequestBody = with(RequestBody.Companion) { toRequestBody(null) }
    }
  }

  class Builder(private val boundary: String) {
    private var type = MIXED
    private val parts = mutableListOf<Part>()

    constructor() : this(randomBoundary())

    fun setType(type: MediaType): Builder {
      require(type.type == "multipart") { "multipart != $type" }
      this.type = type
      return this
    }

    fun addPart(body: RequestBody): Builder = addPart(Part.create(null, body))

    fun addPart(headers: Headers?, body: RequestBody): Builder = addPart(Part.create(headers, body))

    fun addFormDataPart(name: String, value: String): Builder = addPart(Part.createFormData(name, value))

    fun addFormDataPart(name: String, filename: String?, body: RequestBody): Builder = addPart(Part.createFormData(name, filename, body))

    fun addPart(part: Part): Builder {
      parts += part
      return this
    }

    fun build(): MultipartBody {
      check(parts.isNotEmpty()) { "Multipart body must have at least one part." }
      return MultipartBody(boundary, type, parts.toList())
    }
  }

  companion object {
    val MIXED: MediaType = "multipart/mixed".toMediaType()
    val ALTERNATIVE: MediaType = "multipart/alternative".toMediaType()
    val DIGEST: MediaType = "multipart/digest".toMediaType()
    val PARALLEL: MediaType = "multipart/parallel".toMediaType()
    val FORM: MediaType = "multipart/form-data".toMediaType()

    private val COLONSPACE = byteArrayOf(':'.code.toByte(), ' '.code.toByte())
    private val CRLF = byteArrayOf('\r'.code.toByte(), '\n'.code.toByte())
    private val DASHDASH = byteArrayOf('-'.code.toByte(), '-'.code.toByte())

    private fun randomBoundary(): String {
      val hex = "0123456789abcdef"
      return buildString { repeat(32) { append(hex[Random.nextInt(16)]) } }
    }

    private fun StringBuilder.appendQuotedString(key: String) {
      append('"')
      for (ch in key) {
        when (ch) {
          '\n' -> append("%0A")
          '\r' -> append("%0D")
          '"' -> append("%22")
          else -> append(ch)
        }
      }
      append('"')
    }
  }
}
