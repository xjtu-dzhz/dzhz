package com.xjtu.toolbox.http

import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.EagerInitialization

// iOS：别名层 actual 全部指向 com.xjtu.toolbox.http.mini 里的迷你 OkHttp 实现。

actual typealias OkHttpClient = com.xjtu.toolbox.http.mini.OkHttpClient
actual typealias Call = com.xjtu.toolbox.http.mini.Call
actual typealias Callback = com.xjtu.toolbox.http.mini.Callback
actual typealias Interceptor = com.xjtu.toolbox.http.mini.Interceptor
actual typealias CookieJar = com.xjtu.toolbox.http.mini.CookieJar
actual typealias Cookie = com.xjtu.toolbox.http.mini.Cookie
actual typealias Request = com.xjtu.toolbox.http.mini.Request
actual typealias Response = com.xjtu.toolbox.http.mini.Response
actual typealias Protocol = com.xjtu.toolbox.http.mini.Protocol
actual typealias RequestBody = com.xjtu.toolbox.http.mini.RequestBody
actual typealias ResponseBody = com.xjtu.toolbox.http.mini.ResponseBody
actual typealias FormBody = com.xjtu.toolbox.http.mini.FormBody
actual typealias MultipartBody = com.xjtu.toolbox.http.mini.MultipartBody
actual typealias HttpUrl = com.xjtu.toolbox.http.mini.HttpUrl
actual typealias MediaType = com.xjtu.toolbox.http.mini.MediaType
actual typealias Headers = com.xjtu.toolbox.http.mini.Headers

// 与 JVM 一样直接用 okio 的同名类型（okio 有 iOS 产物）
actual typealias BufferedSource = okio.BufferedSource
actual typealias BufferedSink = okio.BufferedSink

/**
 * 注册 NSURLSession 传输层。程序启动时 @EagerInitialization 会自动跑一次；
 * 若被链接器裁掉，在应用入口手动调一次即可（幂等）。
 */
fun installIosHttp() {
    com.xjtu.toolbox.http.mini.DefaultTransport.provider = { com.xjtu.toolbox.http.mini.NSURLSessionTransport.shared }
    com.xjtu.toolbox.http.mini.installNsCharsetDecoder()
}

@OptIn(ExperimentalStdlibApi::class, ExperimentalNativeApi::class)
@EagerInitialization
@Suppress("unused")
private val eagerInstall: Unit = installIosHttp()
