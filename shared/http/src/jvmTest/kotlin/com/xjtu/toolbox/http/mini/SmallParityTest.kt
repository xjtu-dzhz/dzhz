package com.xjtu.toolbox.http.mini

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import okio.Buffer

/** Headers / MediaType / FormBody / MultipartBody / Set-Cookie 拆分：与 OkHttp 逐项对照。 */
class SmallParityTest {
  private fun bytesOf(body: RequestBody): String = Buffer().also { body.writeTo(it) }.readUtf8()

  private fun bytesOf(body: okhttp3.RequestBody): String = Buffer().also { body.writeTo(it) }.readUtf8()

  @Test
  fun formBody_matchesOkHttp() {
    val pairs = listOf("a b" to "c+d", "k&=" to "é中%41", "x" to "'\"<>~!*()", "empty" to "")
    val ok = okhttp3.FormBody.Builder().also { b -> pairs.forEach { b.add(it.first, it.second) } }.build()
    val mini = FormBody.Builder().also { b -> pairs.forEach { b.add(it.first, it.second) } }.build()
    assertEquals(bytesOf(ok), bytesOf(mini))
    assertEquals(ok.contentLength(), mini.contentLength())
    assertEquals(ok.contentType().toString(), mini.contentType().toString())
    assertEquals(ok.name(0), mini.name(0))
    assertEquals(ok.value(1), mini.value(1))

    val okE = okhttp3.FormBody.Builder().addEncoded("a%20b", "c+d%2B").build()
    val miniE = FormBody.Builder().addEncoded("a%20b", "c+d%2B").build()
    assertEquals(bytesOf(okE), bytesOf(miniE))
  }

  @Test
  fun multipartBody_matchesOkHttp() {
    val okBody =
      okhttp3.MultipartBody.Builder("BOUNDARY")
        .setType(okhttp3.MultipartBody.FORM)
        .addFormDataPart("f", "v\"1\n")
        .addFormDataPart("file", "a b.txt", with(okhttp3.RequestBody.Companion) { "hello".toRequestBody(with(okhttp3.MediaType.Companion) { "text/plain".toMediaType() }) })
        .build()
    val miniBody =
      MultipartBody.Builder("BOUNDARY")
        .setType(MultipartBody.FORM)
        .addFormDataPart("f", "v\"1\n")
        .addFormDataPart("file", "a b.txt", with(RequestBody.Companion) { "hello".toRequestBody(with(MediaType.Companion) { "text/plain".toMediaType() }) })
        .build()
    assertEquals(bytesOf(okBody), bytesOf(miniBody))
    assertEquals(okBody.contentLength(), miniBody.contentLength())
    assertEquals(okBody.contentType().toString(), miniBody.contentType().toString())
  }

  @Test
  fun stringRequestBody_addsUtf8Charset() {
    val m = with(RequestBody.Companion) { "中".toRequestBody(with(MediaType.Companion) { "text/plain".toMediaType() }) }
    assertEquals("text/plain; charset=utf-8", m.contentType().toString())
    assertEquals(3L, m.contentLength())
  }

  @Test
  fun mediaType_parse() {
    with(MediaType.Companion) {
      val m = "Text/HTML; Charset=\"GBK\"; q=0.5".toMediaType()
      assertEquals("text", m.type)
      assertEquals("html", m.subtype)
      assertEquals("GBK", m.charsetName())
      assertEquals("0.5", m.parameter("q"))
      assertNull("nonsense".toMediaTypeOrNull())
      assertEquals("application/json", "application/json".toMediaType().toString())
    }
  }

  @Test
  fun headers_lastValueWinsAndCaseInsensitive() {
    val h = Headers.Builder().add("A", "1").add("a", "2").add("B", "3").build()
    assertEquals("2", h["A"])
    assertEquals(listOf("1", "2"), h.values("a"))
    assertEquals(3, h.size)
    assertEquals(setOf("A", "B"), h.names())
    assertEquals("9", h.newBuilder().set("A", "9").build()["A"])
  }

  @Test
  fun headers_rejectBadChars() {
    var failed = false
    try {
      Headers.Builder().add("X", "a\nb")
    } catch (_: IllegalArgumentException) {
      failed = true
    }
    assertTrue(failed)
  }

  @Test
  fun splitCombinedSetCookie() {
    val combined = "a=1; Path=/; Expires=Wed, 21 Oct 2037 07:28:00 GMT, b=2; Path=/x, c=3"
    assertEquals(
      listOf("a=1; Path=/; Expires=Wed, 21 Oct 2037 07:28:00 GMT", "b=2; Path=/x", "c=3"),
      splitSetCookieHeader(combined),
    )
    assertEquals(listOf("only=1"), splitSetCookieHeader("only=1"))
  }
}
