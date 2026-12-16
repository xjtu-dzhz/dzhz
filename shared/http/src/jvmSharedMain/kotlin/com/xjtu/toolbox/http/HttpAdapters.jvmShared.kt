@file:Suppress("NOTHING_TO_INLINE")

package com.xjtu.toolbox.http

// 顶层适配函数的 JVM 实现：全部 inline 转调 OkHttp。
// Companion 扩展用 `import ... as` 起别名，免得与本文件里同名的 actual 函数互相遮蔽、变成自己调自己。
import okhttp3.HttpUrl.Companion.toHttpUrl as okToHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull as okToHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType as okToMediaType
import okhttp3.RequestBody.Companion.toRequestBody as okToRequestBody
import okhttp3.ResponseBody.Companion.toResponseBody as okToResponseBody

// actual 一侧不能经 typealias 访问嵌套类（okhttp3.FormBody.Builder），要写全名。
@Suppress("FunctionName")
actual inline fun FormBodyBuilder(): okhttp3.FormBody.Builder = okhttp3.FormBody.Builder()

@Suppress("FunctionName")
actual inline fun MultipartBodyBuilder(): okhttp3.MultipartBody.Builder = okhttp3.MultipartBody.Builder()

actual inline fun Response.header(name: String): String? = header(name, null)

actual val MULTIPART_FORM: MediaType get() = okhttp3.MultipartBody.FORM

actual inline fun parseAllCookies(url: HttpUrl, headers: Headers): List<Cookie> = okhttp3.Cookie.parseAll(url, headers)

actual inline fun String.toMediaType(): MediaType = okToMediaType()
actual inline fun String.toHttpUrl(): HttpUrl = okToHttpUrl()
actual inline fun String.toHttpUrlOrNull(): HttpUrl? = okToHttpUrlOrNull()

actual inline fun String.toRequestBody(contentType: MediaType?): RequestBody = okToRequestBody(contentType)
actual inline fun ByteArray.toRequestBody(contentType: MediaType?): RequestBody = okToRequestBody(contentType)

actual inline fun String.toResponseBody(contentType: MediaType?): ResponseBody = okToResponseBody(contentType)
actual inline fun ByteArray.toResponseBody(contentType: MediaType?): ResponseBody = okToResponseBody(contentType)
