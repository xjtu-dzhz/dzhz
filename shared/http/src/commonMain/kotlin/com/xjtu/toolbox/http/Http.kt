package com.xjtu.toolbox.http

import kotlin.time.Duration
import kotlinx.io.IOException

// ════════════════════════════════════════════════════════════════════════════════════════════
// OkHttp 5.5.0 别名层（客户端、调用、拦截器、Cookie）。请求/响应/URL 见 HttpMessages.kt、HttpUrl.kt，
// 因默认参数 / 嵌套类 / Companion 而拿出来的顶层函数见 HttpAdapters.kt。
//
// JVM / Android：jvmSharedMain 里 actual typealias 到 okhttp3.*。
// iOS：另一份「迷你 OkHttp」实现同一份声明。
//
// 数据层 `:shared:data` 调用点的改法（其余写法逐字不变，只是 import 的包从 okhttp3 换成本包）：
//
// | 原写法                                           | 改成                                              | 原因 |
// |--------------------------------------------------|---------------------------------------------------|------|
// | import okhttp3.X                                 | import com.xjtu.toolbox.http.X                    | 换包 |
// | import okhttp3.RequestBody.Companion.toRequestBody | import com.xjtu.toolbox.http.toRequestBody      | Companion 扩展变顶层函数 |
// | …MediaType.Companion.toMediaType / HttpUrl.Companion.toHttpUrl / toHttpUrlOrNull / ResponseBody.Companion.toResponseBody | 同上，`import com.xjtu.toolbox.http.<函数名>` | 同上 |
// | resp.header("Name")                              | 加 `import com.xjtu.toolbox.http.header`          | 原成员带默认参数 defaultValue，改为顶层扩展 |
// | FormBody.Builder()                               | FormBodyBuilder()                                 | 原构造器带默认参数 charset |
// | MultipartBody.Builder()                          | MultipartBodyBuilder()                            | 原构造器带默认参数 boundary |
// | MultipartBody.FORM                               | MULTIPART_FORM                                    | Companion 属性变顶层属性 |
// | Cookie.parseAll(url, headers)                    | parseAllCookies(url, headers)                     | Companion 函数变顶层函数 |
// | .connectTimeout(30, TimeUnit.SECONDS)（read/write/callTimeout 同） | .connectTimeout(30.seconds)（kotlin.time） | TimeUnit 只有 JVM 有 |
// | body.byteStream()                                | body.source()（BufferedSource.read / readByteArray） | InputStream 只有 JVM 有，共 2 处：LmsApi、HttpDownloadEngine |
// | okio.BufferedSource / okio.BufferedSink          | com.xjtu.toolbox.http.BufferedSource / BufferedSink | 同名别名 |
// | okhttp3.Protocol.HTTP_1_1                        | com.xjtu.toolbox.http.Protocol.HTTP_1_1           | 换包 |
// | request.delete()（无参，用了默认 body）           | 暂不提供，要用时用 .method("DELETE", body)         | 成员带默认参数；数据层现在没有用到 |
// | Dispatcher / ConnectionPool / client.connectionPool / BrotliInterceptor / JavaNetCookieJar | 不进别名层，留在 JVM 专属源集或经注入 | 只有少数文件用，iOS 没有对应物 |
//
// 其余没有列出的 okhttp3 成员（Headers.Builder、Request.tag、Response.handshake、WebSocket、Cache 等）数据层没有用到，没有声明。
// ════════════════════════════════════════════════════════════════════════════════════════════

// ── 客户端 ──

expect class OkHttpClient() {
    val cookieJar: CookieJar
    fun newCall(request: Request): Call
    fun newBuilder(): Builder

    class Builder() {
        fun followRedirects(followRedirects: Boolean): Builder
        fun followSslRedirects(followProtocolRedirects: Boolean): Builder
        fun retryOnConnectionFailure(retryOnConnectionFailure: Boolean): Builder
        fun cookieJar(cookieJar: CookieJar): Builder
        fun callTimeout(duration: Duration): Builder
        fun connectTimeout(duration: Duration): Builder
        fun readTimeout(duration: Duration): Builder
        fun writeTimeout(duration: Duration): Builder

        // OkHttp 另有 inline 的 lambda 重载；这里只留 Interceptor 版，lambda 写法靠 fun interface 的 SAM 转换（待编译验证）。
        fun addInterceptor(interceptor: Interceptor): Builder
        fun addNetworkInterceptor(interceptor: Interceptor): Builder
        fun build(): OkHttpClient
    }
}

expect interface Call {
    fun request(): Request
    fun execute(): Response
    fun enqueue(responseCallback: Callback)
    fun cancel()
    fun isCanceled(): Boolean
}

expect interface Callback {
    fun onFailure(call: Call, e: IOException)
    fun onResponse(call: Call, response: Response)
}

// ── 拦截器：数据层有 addInterceptor { chain -> ... } 的 lambda 写法，所以是 fun interface ──
// ⚠️ 待编译验证：expect fun interface + actual typealias 到 okhttp3.Interceptor 后，SAM 转换是否仍然成立。
expect fun interface Interceptor {
    fun intercept(chain: Chain): Response

    interface Chain {
        fun request(): Request
        fun proceed(request: Request): Response
        fun call(): Call
    }
}

// ── Cookie ──

expect interface CookieJar {
    fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>)
    fun loadForRequest(url: HttpUrl): List<Cookie>
}

expect class Cookie {
    val name: String
    val value: String
    val expiresAt: Long
    val domain: String
    val path: String
    val secure: Boolean
    val httpOnly: Boolean
    val persistent: Boolean
    val hostOnly: Boolean
    fun matches(url: HttpUrl): Boolean

    class Builder() {
        fun name(name: String): Builder
        fun value(value: String): Builder
        fun expiresAt(expiresAt: Long): Builder
        fun domain(domain: String): Builder
        fun hostOnlyDomain(domain: String): Builder
        fun path(path: String): Builder
        fun secure(): Builder
        fun httpOnly(): Builder
        fun build(): Cookie
    }
}

// ── okio 的缓冲读写：只露数据层真正用到的成员。okio 自己就是 sealed interface，所以这里也是 sealed ──
// iOS 一侧：typealias 到 okio 的同名类型，或自己写一个 sealed interface 的 actual。

expect sealed interface BufferedSource : AutoCloseable {
    fun exhausted(): Boolean
    fun readUtf8(): String
    fun readUtf8Line(): String?
    fun readUtf8LineStrict(): String
    fun readUtf8LineStrict(limit: Long): String
    fun readByteArray(): ByteArray
    fun read(sink: ByteArray, offset: Int, byteCount: Int): Int
}

expect sealed interface BufferedSink : AutoCloseable
