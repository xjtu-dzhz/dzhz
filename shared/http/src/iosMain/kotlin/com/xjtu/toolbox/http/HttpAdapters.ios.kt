package com.xjtu.toolbox.http

import com.xjtu.toolbox.http.mini.Cookie as MiniCookie
import com.xjtu.toolbox.http.mini.HttpUrl.Companion.toHttpUrl as miniToHttpUrl
import com.xjtu.toolbox.http.mini.HttpUrl.Companion.toHttpUrlOrNull as miniToHttpUrlOrNull
import com.xjtu.toolbox.http.mini.MediaType.Companion.toMediaType as miniToMediaType
import com.xjtu.toolbox.http.mini.MultipartBody as MiniMultipartBody
import com.xjtu.toolbox.http.mini.RequestBody.Companion.toRequestBody as miniToRequestBody
import com.xjtu.toolbox.http.mini.ResponseBody.Companion.toResponseBody as miniToResponseBody

actual fun Response.header(name: String): String? = header(name, null)

actual fun FormBodyBuilder(): FormBody.Builder = FormBody.Builder()

actual fun MultipartBodyBuilder(): MultipartBody.Builder = MultipartBody.Builder()

actual val MULTIPART_FORM: MediaType = MiniMultipartBody.FORM

actual fun parseAllCookies(url: HttpUrl, headers: Headers): List<Cookie> = MiniCookie.parseAll(url, headers)

actual fun String.toMediaType(): MediaType = miniToMediaType()

actual fun String.toHttpUrl(): HttpUrl = miniToHttpUrl()

actual fun String.toHttpUrlOrNull(): HttpUrl? = miniToHttpUrlOrNull()

actual fun String.toRequestBody(contentType: MediaType?): RequestBody = miniToRequestBody(contentType)

actual fun ByteArray.toRequestBody(contentType: MediaType?): RequestBody = miniToRequestBody(contentType, 0, size)

actual fun String.toResponseBody(contentType: MediaType?): ResponseBody = miniToResponseBody(contentType)

actual fun ByteArray.toResponseBody(contentType: MediaType?): ResponseBody = miniToResponseBody(contentType)
