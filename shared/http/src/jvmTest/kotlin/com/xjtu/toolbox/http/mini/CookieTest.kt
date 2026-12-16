package com.xjtu.toolbox.http.mini

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Cookie 解析：OkHttp CookieTest 的典型用例 + 与 okhttp3.Cookie 的差分对照。 */
class CookieTest {
  private val now = 1_700_000_000_000L
  private fun url(s: String) = with(HttpUrl.Companion) { s.toHttpUrl() }

  private fun parse(u: String, c: String) = Cookie.parse(now, url(u), c)

  @Test
  fun basics() {
    val c = parse("https://a.example.com/x/y/z", "SID=abc; Path=/x; Domain=example.com; Secure; HttpOnly; Max-Age=60; SameSite=Lax")!!
    assertEquals("SID", c.name)
    assertEquals("abc", c.value)
    assertEquals("example.com", c.domain)
    assertEquals("/x", c.path)
    assertTrue(c.secure && c.httpOnly && c.persistent && !c.hostOnly)
    assertEquals(now + 60_000, c.expiresAt)
    assertEquals("Lax", c.sameSite)
  }

  @Test
  fun hostOnlyAndDefaultPath() {
    val c = parse("http://a.com/dir/page", "k=v")!!
    assertTrue(c.hostOnly)
    assertEquals("a.com", c.domain)
    assertEquals("/dir", c.path)
    assertEquals("/", parse("http://a.com/page", "k=v")!!.path)
    assertTrue(!c.persistent)
  }

  @Test
  fun rejects() {
    assertNull(parse("http://a.com/", "novalue"))
    assertNull(parse("http://a.com/", "=v"))
    assertNull(parse("http://a.com/", "k=v; Domain=b.com"))
    assertNull(parse("http://a.com/", "k=v; Domain=com")) // 简化的公共后缀校验
    assertNull(parse("http://a.b.com/", "k=v; Domain=com"))
    assertNotNull(parse("http://a.b.com/", "k=v; Domain=.b.com"))
  }

  @Test
  fun maxAgeBeatsExpires_andNonPositiveMeansExpired() {
    val c = parse("http://a.com/", "k=v; Expires=Wed, 21 Oct 2037 07:28:00 GMT; Max-Age=10")!!
    assertEquals(now + 10_000, c.expiresAt)
    assertEquals(Long.MIN_VALUE, parse("http://a.com/", "k=v; Max-Age=0")!!.expiresAt)
    assertEquals(Long.MIN_VALUE, parse("http://a.com/", "k=v; Max-Age=-5")!!.expiresAt)
  }

  @Test
  fun expiresDateParsing() {
    assertEquals(784_111_777_000L, parse("http://a.com/", "k=v; Expires=Sun, 06-Nov-94 08:49:37 GMT")!!.expiresAt)
    assertEquals(1_445_412_480_000L, parse("http://a.com/", "k=v; Expires=Wed, 21 Oct 2015 07:28:00 GMT")!!.expiresAt)
  }

  @Test
  fun matches() {
    val c = parse("http://a.example.com/", "k=v; Domain=example.com; Path=/p")!!
    assertTrue(c.matches(url("http://b.example.com/p")))
    assertTrue(c.matches(url("http://example.com/p/q")))
    assertTrue(!c.matches(url("http://example.com/pp")))
    assertTrue(!c.matches(url("http://notexample.com/p")))
    val hostOnly = parse("http://a.com/", "k=v")!!
    assertTrue(!hostOnly.matches(url("http://x.a.com/")))
    val secure = parse("https://a.com/", "k=v; Secure")!!
    assertTrue(!secure.matches(url("http://a.com/")))
    assertTrue(secure.matches(url("https://a.com/")))
  }

  @Test
  fun differentialAgainstOkHttp() {
    val cases =
      listOf(
        "http://a.example.com/x/y" to "k=v",
        "http://a.example.com/x/y" to "k=v; Path=/x",
        "http://a.example.com/x/y" to "k=v; Path=x",
        "http://a.example.com/x/y" to "k=v; Domain=example.com",
        "http://a.example.com/x/y" to "k=v; Domain=.example.com; Secure; HttpOnly",
        "http://a.example.com/x/y" to "k=v; Domain=other.com",
        "http://a.example.com/" to "k=v; Domain=a.example.com",
        "http://a.example.com/" to "  k  =  v  ; PATH = /a ; secure",
        "http://a.example.com/" to "k=v; Expires=Wed, 21 Oct 2015 07:28:00 GMT",
        "http://a.example.com/" to "k=v; Expires=Thu, 01 Jan 1970 00:00:00 GMT",
        "http://a.example.com/" to "k=v; Expires=garbage",
        "http://a.example.com/" to "k=v; Max-Age=abc",
        "http://a.example.com/" to "k=v; Max-Age=99999999999999999999",
        "http://a.example.com/" to "k=v; Max-Age=0; Expires=Wed, 21 Oct 2037 07:28:00 GMT",
        "http://a.example.com/" to "k=\"quoted value\"",
        "http://a.example.com/" to "k=v=w",
        "http://a.example.com/" to "k=",
        "http://a.example.com/" to "k=v;;; ;",
        "http://a.example.com/" to "k=é",
        "https://127.0.0.1/" to "k=v; Domain=127.0.0.1",
        "http://localhost/" to "k=v; Domain=localhost",
        "http://a.example.com/" to "k=v; SameSite=Strict",
        "http://a.example.com/" to "k=v; Domain=example.com.",
      )
    for ((u, c) in cases) {
      val real = okhttp3.Cookie.parse(okhttp3.HttpUrl.get(u), c)
      val mini = parse(u, c)
      assertEquals(real == null, mini == null, "nullness: $c")
      if (real == null || mini == null) continue
      assertEquals(real.name, mini.name, c)
      assertEquals(real.value, mini.value, c)
      assertEquals(real.domain, mini.domain, c)
      assertEquals(real.path, mini.path, c)
      assertEquals(real.secure, mini.secure, c)
      assertEquals(real.httpOnly, mini.httpOnly, c)
      assertEquals(real.persistent, mini.persistent, c)
      assertEquals(real.hostOnly, mini.hostOnly, c)
      assertEquals(real.sameSite, mini.sameSite, c)
      if (c.contains("Max-Age", true) && real.expiresAt in 1 until 253402300799999L) {
        // Max-Age 依赖当前时间，允许几秒误差
        assertTrue(kotlin.math.abs(real.expiresAt - System.currentTimeMillis() - (mini.expiresAt - now)) < 5000, c)
      } else {
        assertEquals(real.expiresAt, mini.expiresAt, c)
      }
    }
  }
}
