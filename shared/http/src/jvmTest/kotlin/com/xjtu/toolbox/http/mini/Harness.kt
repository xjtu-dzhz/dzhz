package com.xjtu.toolbox.http.mini

import java.util.concurrent.TimeUnit as JTimeUnit
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.MediaType.Companion.toMediaType as okToMediaType
import okhttp3.RequestBody.Companion.toRequestBody as okToRequestBody

/** 对照测试的公共设施：同一场景分别用真 OkHttp 与「迷你实现 + OkHttp 单跳传输」各跑一遍。 */

data class Cfg(val followRedirects: Boolean = true, val followSslRedirects: Boolean = true)

class ReqSpec(
  val method: String,
  val url: String,
  val headers: List<Pair<String, String>> = emptyList(),
  val body: String? = null,
  val contentType: String? = null,
)

data class SeenReq(
  val server: String,
  val method: String?,
  val target: String,
  val cookie: String?,
  val userAgent: String?,
  val auth: String?,
  val contentType: String?,
  val body: String,
)

data class Outcome(
  val code: Int?,
  val bodyText: String?,
  val finalTarget: String?,
  val location: String?,
  val priors: List<Int>,
  val events: List<String>,
  val seen: List<SeenReq>,
  val error: String?,
)

class Env(val a: MockWebServer, val b: MockWebServer) {
  fun ua(path: String): String = a.url(path).toString()

  fun ub(path: String): String = b.url(path).toString()
}

fun resp(code: Int, vararg headers: Pair<String, String>, body: String = ""): MockResponse =
  MockResponse.Builder().code(code).apply { headers.forEach { addHeader(it.first, it.second) } }.body(body).build()

private class OkJar(private val events: MutableList<String>, private val norm: (String) -> String) : okhttp3.CookieJar {
  private val store = mutableListOf<okhttp3.Cookie>()

  override fun saveFromResponse(url: okhttp3.HttpUrl, cookies: List<okhttp3.Cookie>) {
    events += norm("save:${url.encodedPath}:${cookies.joinToString(",") { it.name }}")
    for (c in cookies) {
      store.removeAll { it.name == c.name && it.domain == c.domain && it.path == c.path }
      store += c
    }
  }

  override fun loadForRequest(url: okhttp3.HttpUrl): List<okhttp3.Cookie> {
    events += norm("load:${url.encodedPath}")
    val now = System.currentTimeMillis()
    return store.filter { it.expiresAt > now && it.matches(url) }
  }
}

private class MiniJar(private val events: MutableList<String>, private val norm: (String) -> String) : CookieJar {
  private val store = mutableListOf<Cookie>()

  override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
    events += norm("save:${url.encodedPath}:${cookies.joinToString(",") { it.name }}")
    for (c in cookies) {
      store.removeAll { it.name == c.name && it.domain == c.domain && it.path == c.path }
      store += c
    }
  }

  override fun loadForRequest(url: HttpUrl): List<Cookie> {
    events += norm("load:${url.encodedPath}")
    val now = System.currentTimeMillis()
    return store.filter { it.expiresAt > now && it.matches(url) }
  }
}

private fun bodyOf(b: Any?): String =
  when (b) {
    null -> ""
    is okio.ByteString -> b.utf8()
    is okio.Buffer -> b.snapshot().utf8()
    else -> b.toString()
  }

private inline fun withServers(block: (MockWebServer, MockWebServer) -> Outcome): Outcome {
  val a = MockWebServer()
  val b = MockWebServer()
  a.start()
  b.start()
  try {
    return block(a, b)
  } finally {
    a.close()
    b.close()
  }
}

private fun collect(a: MockWebServer, b: MockWebServer, norm: (String) -> String): List<SeenReq> {
  val out = mutableListOf<SeenReq>()
  for ((name, s) in listOf("A" to a, "B" to b)) {
    repeat(s.requestCount) {
      val r = s.takeRequest(200, JTimeUnit.MILLISECONDS) ?: return@repeat
      out += SeenReq(
        server = name,
        method = r.method,
        target = r.url.encodedPath + (r.url.encodedQuery?.let { "?$it" } ?: ""),
        cookie = r.headers["Cookie"],
        userAgent = r.headers["User-Agent"],
        auth = r.headers["Authorization"],
        contentType = r.headers["Content-Type"],
        body = bodyOf(r.body),
      )
    }
  }
  return out.map { it.copy(target = norm(it.target)) }
}

fun runWithOkHttp(cfg: Cfg, setup: (Env) -> Unit, req: (Env) -> ReqSpec): Outcome =
  withServers { a, b ->
    val norm = { s: String -> s.replace(":${a.port}", ":A").replace(":${b.port}", ":B") }
    val events = mutableListOf<String>()
    val env = Env(a, b)
    setup(env)
    val client =
      okhttp3.OkHttpClient.Builder()
        .followRedirects(cfg.followRedirects)
        .followSslRedirects(cfg.followSslRedirects)
        .cookieJar(OkJar(events, norm))
        .addInterceptor { chain ->
          events += norm("app>${chain.request().url.encodedPath}")
          chain.proceed(chain.request()).also { events += "app<${it.code}" }
        }
        .addNetworkInterceptor { chain ->
          events += norm("net>${chain.request().url.encodedPath}")
          chain.proceed(chain.request()).also { events += "net<${it.code}" }
        }
        .build()
    val spec = req(env)
    val body = spec.body?.okToRequestBody(spec.contentType?.okToMediaType())
    val builder = okhttp3.Request.Builder().url(spec.url)
    spec.headers.forEach { builder.header(it.first, it.second) }
    builder.method(spec.method, body)
    val outcome: Outcome =
      try {
      client.newCall(builder.build()).execute().use { r ->
        val priors = generateSequence(r.priorResponse) { it.priorResponse }.map { it.code }.toList()
        Outcome(r.code, r.body.string(), norm(r.request.url.encodedPath), r.header("Location")?.let(norm), priors, events, emptyList(), null)
      }
    } catch (e: Exception) {
      Outcome(null, null, null, null, emptyList(), events, emptyList(), norm(e.message ?: ""))
    }
    outcome.copy(seen = collect(a, b, norm))
  }

fun runWithMini(cfg: Cfg, setup: (Env) -> Unit, req: (Env) -> ReqSpec): Outcome =
  withServers { a, b ->
    val norm = { s: String -> s.replace(":${a.port}", ":A").replace(":${b.port}", ":B") }
    val events = mutableListOf<String>()
    val env = Env(a, b)
    setup(env)
    val client =
      OkHttpClient.Builder()
        .transport(OkHttpHopTransport())
        .followRedirects(cfg.followRedirects)
        .followSslRedirects(cfg.followSslRedirects)
        .cookieJar(MiniJar(events, norm))
        .addInterceptor(
          Interceptor { chain ->
            events += norm("app>${chain.request().url.encodedPath}")
            chain.proceed(chain.request()).also { events += "app<${it.code}" }
          },
        )
        .addNetworkInterceptor(
          Interceptor { chain ->
            events += norm("net>${chain.request().url.encodedPath}")
            chain.proceed(chain.request()).also { events += "net<${it.code}" }
          },
        )
        .build()
    val spec = req(env)
    val body = spec.body?.let { with(RequestBody.Companion) { it.toRequestBody(spec.contentType?.let { ct -> with(MediaType.Companion) { ct.toMediaType() } }) } }
    val builder = Request.Builder().url(spec.url)
    spec.headers.forEach { builder.header(it.first, it.second) }
    builder.method(spec.method, body)
    val outcome: Outcome =
      try {
      client.newCall(builder.build()).execute().use { r ->
        val priors = generateSequence(r.priorResponse) { it.priorResponse }.map { it.code }.toList()
        Outcome(r.code, r.body.string(), norm(r.request.url.encodedPath), r.header("Location", null)?.let(norm), priors, events, emptyList(), null)
      }
    } catch (e: Exception) {
      Outcome(null, null, null, null, emptyList(), events, emptyList(), norm(e.message ?: ""))
    }
    outcome.copy(seen = collect(a, b, norm))
  }
