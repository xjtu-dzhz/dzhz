package com.xjtu.toolbox.http

// 因默认参数 / 嵌套类构造器 / Companion 而不能放进 expect 类的成员，改成同名（或近似名）的顶层函数。
// JVM 上都是 inline 转调 OkHttp，字节码里直接调 okhttp3，没有额外一层。对照表见 Http.kt 顶部。

// ── 默认参数 ──

/** OkHttp 的 `Response.header(name, defaultValue = null)`；调用点要 `import com.xjtu.toolbox.http.header`。 */
expect fun Response.header(name: String): String?

/** 原 `FormBody.Builder(charset = null)`：调用点 `FormBody.Builder()` 改成 `FormBodyBuilder()`。 */
expect fun FormBodyBuilder(): FormBody.Builder

/** 原 `MultipartBody.Builder(boundary = 随机)`：调用点 `MultipartBody.Builder()` 改成 `MultipartBodyBuilder()`。 */
expect fun MultipartBodyBuilder(): MultipartBody.Builder

// ── Companion 成员 ──

/** 原 `MultipartBody.FORM`。 */
expect val MULTIPART_FORM: MediaType

/** 原 `Cookie.parseAll(url, headers)`。 */
expect fun parseAllCookies(url: HttpUrl, headers: Headers): List<Cookie>

// ── Companion 扩展：名字不变，调用点只改 import ──

expect fun String.toMediaType(): MediaType
expect fun String.toHttpUrl(): HttpUrl
expect fun String.toHttpUrlOrNull(): HttpUrl?

// OkHttp 的 `ByteArray.toRequestBody(contentType, offset, byteCount)` 还有 offset / byteCount，这里只留 contentType（数据层只用到这一种）。
expect fun String.toRequestBody(contentType: MediaType? = null): RequestBody
expect fun ByteArray.toRequestBody(contentType: MediaType? = null): RequestBody

expect fun String.toResponseBody(contentType: MediaType? = null): ResponseBody
expect fun ByteArray.toResponseBody(contentType: MediaType? = null): ResponseBody
