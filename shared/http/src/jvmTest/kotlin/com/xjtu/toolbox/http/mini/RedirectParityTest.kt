package com.xjtu.toolbox.http.mini

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 同一场景：真 OkHttp 与「迷你实现 + OkHttp 单跳传输」逐跳比对。 */
class RedirectParityTest {
  private fun both(
    cfg: Cfg = Cfg(),
    setup: (Env) -> Unit,
    req: (Env) -> ReqSpec,
  ): Outcome {
    val real = runWithOkHttp(cfg, setup, req)
    val mini = runWithMini(cfg, setup, req)
    assertEquals(real.error, mini.error, "error")
    assertEquals(real.code, mini.code, "code")
    assertEquals(real.bodyText, mini.bodyText, "body")
    assertEquals(real.finalTarget, mini.finalTarget, "final request target")
    assertEquals(real.location, mini.location, "Location")
    assertEquals(real.priors, mini.priors, "priorResponse chain")
    assertEquals(real.seen, mini.seen, "server-side requests")
    assertEquals(real.events, mini.events, "interceptor / cookie jar event order")
    return mini
  }

  private val form = "application/x-www-form-urlencoded"

  @Test
  fun unifiedAuthShape_postForm_302_cookiesCarriedToNextHop() {
    val o =
      both(
        setup = { e ->
          e.a.enqueue(resp(302, "Set-Cookie" to "JSESSIONID=s1; Path=/; HttpOnly", "Location" to "/sso?service=x"))
          e.a.enqueue(resp(302, "Set-Cookie" to "TGC=t1; Path=/", "Location" to "/final"))
          e.a.enqueue(resp(200, body = "welcome"))
        },
        req = { e -> ReqSpec("POST", e.ua("/login"), body = "username=a&password=b%2Bc", contentType = form) },
      )
    assertEquals("welcome", o.bodyText)
    assertEquals(listOf("POST", "GET", "GET"), o.seen.map { it.method })
    assertNull(o.seen[0].cookie)
    assertEquals("JSESSIONID=s1", o.seen[1].cookie)
    assertEquals("JSESSIONID=s1; TGC=t1", o.seen[2].cookie)
    assertEquals("username=a&password=b%2Bc", o.seen[0].body)
    assertEquals("", o.seen[1].body)
    assertNull(o.seen[1].contentType)
    assertEquals("okhttp/5.5.0", o.seen[0].userAgent)
    assertEquals(listOf(302, 302), o.priors)
  }

  @Test
  fun customUserAgent_keptOnEveryHop() {
    val o =
      both(
        setup = { e ->
          e.a.enqueue(resp(302, "Location" to "/b"))
          e.a.enqueue(resp(302, "Location" to "/c"))
          e.a.enqueue(resp(200))
        },
        req = { e -> ReqSpec("GET", e.ua("/a"), headers = listOf("User-Agent" to "Mozilla/5.0 Test")) },
      )
    assertTrue(o.seen.all { it.userAgent == "Mozilla/5.0 Test" })
  }

  @Test
  fun redirect303_postBecomesGet_dropsBodyAndContentType() {
    val o =
      both(
        setup = { e ->
          e.a.enqueue(resp(303, "Location" to "/next"))
          e.a.enqueue(resp(200, body = "done"))
        },
        req = { e -> ReqSpec("POST", e.ua("/p"), body = "k=v", contentType = form) },
      )
    assertEquals("GET", o.seen[1].method)
    assertEquals("", o.seen[1].body)
    assertNull(o.seen[1].contentType)
  }

  @Test
  fun redirect301and302_postBecomesGet() {
    for (code in listOf(301, 302)) {
      val o =
        both(
          setup = { e ->
            e.a.enqueue(resp(code, "Location" to "/next"))
            e.a.enqueue(resp(200))
          },
          req = { e -> ReqSpec("PUT", e.ua("/p"), body = "x", contentType = "text/plain") },
        )
      assertEquals(listOf("PUT", "GET"), o.seen.map { it.method }, "code=$code")
    }
  }

  @Test
  fun redirect307and308_keepMethodAndBody() {
    for (code in listOf(307, 308)) {
      val o =
        both(
          setup = { e ->
            e.a.enqueue(resp(code, "Location" to "/next?q=1"))
            e.a.enqueue(resp(200, body = "ok"))
          },
          req = { e -> ReqSpec("POST", e.ua("/p"), body = "payload", contentType = "text/plain; charset=utf-8") },
        )
      assertEquals(listOf("POST", "POST"), o.seen.map { it.method }, "code=$code")
      assertEquals("payload", o.seen[1].body)
      assertEquals("/next?q=1", o.seen[1].target)
      assertEquals("text/plain; charset=utf-8", o.seen[1].contentType)
    }
  }

  @Test
  fun crossHostRedirect_dropsAuthorization_sameHostKeepsIt() {
    val cross =
      both(
        setup = { e ->
          e.a.enqueue(resp(302, "Location" to e.ub("/b")))
          e.b.enqueue(resp(200))
        },
        req = { e -> ReqSpec("GET", e.ua("/a"), headers = listOf("Authorization" to "Bearer t")) },
      )
    assertEquals("Bearer t", cross.seen.single { it.server == "A" }.auth)
    assertNull(cross.seen.single { it.server == "B" }.auth)

    val same =
      both(
        setup = { e ->
          e.a.enqueue(resp(302, "Location" to "/b"))
          e.a.enqueue(resp(200))
        },
        req = { e -> ReqSpec("GET", e.ua("/a"), headers = listOf("Authorization" to "Bearer t")) },
      )
    assertTrue(same.seen.all { it.auth == "Bearer t" })
  }

  @Test
  fun followRedirectsFalse_returnsRedirectAsIs() {
    val o =
      both(
        cfg = Cfg(followRedirects = false),
        setup = { e -> e.a.enqueue(resp(302, "Location" to "/next", "Set-Cookie" to "a=1; Path=/")) },
        req = { e -> ReqSpec("GET", e.ua("/a")) },
      )
    assertEquals(302, o.code)
    assertEquals("/next", o.location)
    assertEquals(1, o.seen.size)
    // 即使不跳转，这一跳的 Set-Cookie 也要进 jar
    assertTrue(o.events.any { it.startsWith("save:/a:a") })
  }

  @Test
  fun followSslRedirectsFalse_schemeChangeNotFollowed() {
    val o =
      both(
        cfg = Cfg(followSslRedirects = false),
        setup = { e -> e.a.enqueue(resp(302, "Location" to "https://localhost:${e.a.port}/secure")) },
        req = { e -> ReqSpec("GET", e.ua("/a")) },
      )
    assertEquals(302, o.code)
    assertEquals(1, o.seen.size)
  }

  @Test
  fun cookieRules_pathExpiresMaxAgeSecure() {
    val o =
      both(
        setup = { e ->
          e.a.enqueue(
            resp(
              302,
              "Set-Cookie" to "p1=1; Path=/sub",
              "Set-Cookie" to "p2=2; Path=/",
              "Set-Cookie" to "p3=3; Path=/; Secure",
              "Set-Cookie" to "p4=4; Path=/; Expires=Wed, 21 Oct 2015 07:28:00 GMT",
              "Set-Cookie" to "p5=5; Path=/; Max-Age=3600",
              "Set-Cookie" to "p6=6; Path=/; Max-Age=0",
              "Set-Cookie" to "p7=7; Path=/; Expires=Fri, 31 Dec 2038 23:59:59 GMT",
              "Location" to "/sub/x",
            ),
          )
          e.a.enqueue(resp(302, "Location" to "/other"))
          e.a.enqueue(resp(200))
        },
        req = { e -> ReqSpec("GET", e.ua("/start")) },
      )
    assertEquals("p1=1; p2=2; p5=5; p7=7", o.seen[1].cookie)
    assertEquals("p2=2; p5=5; p7=7", o.seen[2].cookie)
  }

  @Test
  fun cookieRules_hostOnlyAndDomainAttribute() {
    val o =
      both(
        setup = { e ->
          // localhost 上 Domain=localhost：长度相同，不做公共后缀校验
          e.a.enqueue(resp(302, "Set-Cookie" to "d=1; Domain=localhost; Path=/", "Set-Cookie" to "h=2; Path=/", "Location" to "/n"))
          e.a.enqueue(resp(200))
        },
        req = { e -> ReqSpec("GET", e.ua("/a")) },
      )
    assertEquals("d=1; h=2", o.seen[1].cookie)
  }

  @Test
  fun interceptorOrderAndCounts() {
    val o =
      both(
        setup = { e ->
          e.a.enqueue(resp(302, "Location" to "/b"))
          e.a.enqueue(resp(200))
        },
        req = { e -> ReqSpec("GET", e.ua("/a")) },
      )
    // 应用拦截器只走一次（在跳转外层），网络拦截器每一跳一次（在 Bridge 里层）
    assertEquals(1, o.events.count { it.startsWith("app>") })
    assertEquals(2, o.events.count { it.startsWith("net>") })
    assertEquals(
      listOf("app>/a", "load:/a", "net>/a", "net<302", "load:/b", "net>/b", "net<200", "app<200"),
      o.events,
    )
  }

  @Test
  fun tooManyRedirects_throwsAtTwentyFirst() {
    val o =
      both(
        setup = { e -> repeat(30) { e.a.enqueue(resp(302, "Location" to "/loop")) } },
        req = { e -> ReqSpec("GET", e.ua("/loop")) },
      )
    assertNotNull(o.error)
    assertEquals("Too many follow-up requests: 21", o.error)
    assertEquals(21, o.seen.size)
  }

  @Test
  fun exactlyTwentyRedirects_stillSucceeds() {
    val o =
      both(
        setup = { e ->
          repeat(20) { e.a.enqueue(resp(302, "Location" to "/loop")) }
          e.a.enqueue(resp(200, body = "end"))
        },
        req = { e -> ReqSpec("GET", e.ua("/loop")) },
      )
    assertEquals("end", o.bodyText)
  }

  @Test
  fun relativeLocation_withQueryAndFragment_andMissingLocation() {
    both(
      setup = { e ->
        e.a.enqueue(resp(302, "Location" to "../up/x?y=1&z=a%20b#frag"))
        e.a.enqueue(resp(200))
      },
      req = { e -> ReqSpec("GET", e.ua("/dir/sub/page")) },
    ).also { assertEquals("/dir/up/x?y=1&z=a%20b", it.seen[1].target) }

    val noLocation =
      both(
        setup = { e -> e.a.enqueue(resp(302)) },
        req = { e -> ReqSpec("GET", e.ua("/a")) },
      )
    assertEquals(302, noLocation.code)
  }
}
