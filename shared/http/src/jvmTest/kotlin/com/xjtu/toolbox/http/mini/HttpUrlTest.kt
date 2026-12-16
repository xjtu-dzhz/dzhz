package com.xjtu.toolbox.http.mini

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** HttpUrl：典型用例 + 与 okhttp3.HttpUrl 的差分对照。 */
class HttpUrlTest {
  private fun parse(s: String): HttpUrl? = with(HttpUrl.Companion) { s.toHttpUrlOrNull() }

  private fun okParse(s: String): okhttp3.HttpUrl? = with(okhttp3.HttpUrl.Companion) { s.toHttpUrlOrNull() }

  private fun same(a: HttpUrl?, b: okhttp3.HttpUrl?, ctx: String) {
    assertEquals(b == null, a == null, "nullness: $ctx")
    if (a == null || b == null) return
    assertEquals(b.toString(), a.toString(), "toString: $ctx")
    assertEquals(b.scheme, a.scheme)
    assertEquals(b.host, a.host, ctx)
    assertEquals(b.port, a.port, ctx)
    assertEquals(b.username, a.username, ctx)
    assertEquals(b.password, a.password, ctx)
    assertEquals(b.encodedPath, a.encodedPath, ctx)
    assertEquals(b.pathSegments, a.pathSegments, ctx)
    assertEquals(b.query, a.query, ctx)
    assertEquals(b.encodedQuery, a.encodedQuery, ctx)
    assertEquals(b.fragment, a.fragment, ctx)
    assertEquals(b.encodedFragment, a.encodedFragment, ctx)
    assertEquals(b.queryParameterNames, a.queryParameterNames, ctx)
  }

  @Test
  fun basics() {
    val u = parse("HTTPS://User:Pa%20ss@Example.COM:8443/a/b%2Fc/../d?x=1&y=a+b&x=2#Frag")!!
    assertEquals("https", u.scheme)
    assertEquals("example.com", u.host)
    assertEquals(8443, u.port)
    assertEquals("User", u.username)
    assertEquals("Pa ss", u.password)
    assertEquals(listOf("a", "d"), u.pathSegments)
    assertEquals(listOf("1", "2"), u.queryParameterValues("x"))
    assertEquals("a b", u.queryParameter("y"))
    assertEquals("Frag", u.fragment)
    assertEquals(443, parse("https://a.com/")!!.port)
    assertEquals(80, parse("http://a.com")!!.port)
    assertEquals("/", parse("http://a.com")!!.encodedPath)
  }

  @Test
  fun invalid() {
    assertNull(parse("ftp://a.com/"))
    assertNull(parse("a.com/x"))
    assertNull(parse("http://"))
    assertNull(parse("http://a.com:0/"))
    assertNull(parse("http://a.com:99999/"))
    assertNull(parse("http://a b.com/"))
    assertNull(parse("http://例え.jp/")) // 迷你实现不做 IDN，行为差异已知
  }

  @Test
  fun differentialAbsolute() {
    listOf(
      "http://a.com", "http://a.com/", "https://a.com:443/x", "http://A.COM:80/x/./y/../z", "http://a.com/a b/ü?q=a b&r=ü#f g",
      "http://a.com/%7Efoo/%zz", "http://a.com/a?", "http://a.com/a?#", "http://a.com/?=v&k", "http://u@a.com/", "http://:p@a.com/",
      "http://u:p:q@a.com/", "http://[::1]:8080/x", "http://127.0.0.1:9/", "  http://a.com/x  ", "http:\\\\a.com\\x\\y", "http://a.com//x//y/",
      "http://a.com/a;b=c?d=e;f", "http://a.com/\"<>^`{|}", "http://a.com/?q=\"<>#", "https://sso.xjtu.edu.cn/login?service=https%3A%2F%2Fa.com%2Fcb%3Fx%3D1",
    ).forEach { same(parse(it), okParse(it), it) }
  }

  @Test
  fun differentialResolve() {
    val bases = listOf("http://a.com/b/c/d?q#f", "https://a.com:8443/", "http://a.com/b/c/")
    val links =
      listOf(
        "", "g", "./g", "g/", "/g", "//other.com/g", "?y", "g?y", "#s", "g#s", "..", "../", "../g", "../../g", "../../../g", "./", ".",
        "g;x=1/./y", "http://b.org/x", "https:g", "http:g", "HTTP://B.org", "mailto:a@b.c", "javascript:x", "/a/../b", "..;/x", "%2e%2e/x",
        "\\g", "  g  ", "g?q=ü", "/path with space",
      )
    for (b in bases) for (l in links) {
      same(parse(b)!!.resolve(l), okParse(b)!!.resolve(l), "resolve($b, $l)")
    }
  }

  @Test
  fun differentialBuilder() {
    fun mini() =
      HttpUrl.Builder().scheme("https").host("Sso.Example.com").port(8443).addPathSegment("a b").addPathSegments("c/d%2Fe/").addQueryParameter("k", "v w+&=")
        .addQueryParameter("n", null).setQueryParameter("k", "z é").fragment("f g").build()
    fun real() =
      okhttp3.HttpUrl.Builder().scheme("https").host("Sso.Example.com").port(8443).addPathSegment("a b").addPathSegments("c/d%2Fe/").addQueryParameter("k", "v w+&=")
        .addQueryParameter("n", null).setQueryParameter("k", "z é").fragment("f g").build()
    same(mini(), real(), "builder")
    same(mini().newBuilder().scheme("http").build(), real().newBuilder().scheme("http").build(), "scheme swap keeps default port")
  }
}
