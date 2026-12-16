package com.xjtu.toolbox.http

// JVM + Android 共用的 actual：全部 typealias 回 okhttp3 / okio，编译后字节码里直接是 okhttp3.*。

actual typealias OkHttpClient = okhttp3.OkHttpClient
actual typealias Call = okhttp3.Call
actual typealias Callback = okhttp3.Callback
actual typealias Interceptor = okhttp3.Interceptor
actual typealias CookieJar = okhttp3.CookieJar
actual typealias Cookie = okhttp3.Cookie
actual typealias BufferedSource = okio.BufferedSource
actual typealias BufferedSink = okio.BufferedSink

actual typealias Request = okhttp3.Request
actual typealias Response = okhttp3.Response
actual typealias Protocol = okhttp3.Protocol
actual typealias RequestBody = okhttp3.RequestBody
actual typealias ResponseBody = okhttp3.ResponseBody
actual typealias FormBody = okhttp3.FormBody
actual typealias MultipartBody = okhttp3.MultipartBody

actual typealias HttpUrl = okhttp3.HttpUrl
actual typealias MediaType = okhttp3.MediaType
actual typealias Headers = okhttp3.Headers
