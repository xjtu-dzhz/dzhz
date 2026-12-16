// iOS 的单跳传输：NSURLSession。只发一跳，不跳转、不碰 cookie、不缓存；其余逻辑全在 commonMain 的 mini 里。
//
// 与 OkHttp 的行为差异（见交付报告）：
//  - connectTimeout / writeTimeout 无法单独设置：NSURLSession 只有「空闲超时」，这里把 readTimeout 作为请求的 timeoutInterval；
//  - callTimeout 靠信号量的限时等待 + 取消 task 实现；
//  - NSURLSession 自带 Accept / Accept-Language / Accept-Encoding，并自动解压 gzip/deflate/br，
//    解压后本类会去掉 Content-Encoding 与 Content-Length（与 OkHttp 透明 gzip 一致）；
//  - 多条 Set-Cookie 会被系统合成一条（", " 连接），这里拆回多条；
//  - 协议固定报 HTTP_1_1（拿不到真实协议）。
@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.xjtu.toolbox.http.mini

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.io.IOException
import okio.Buffer
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFRunLoopGetCurrent
import platform.CoreFoundation.CFRunLoopGetMain
import platform.CoreFoundation.CFStringConvertEncodingToNSStringEncoding
import platform.CoreFoundation.CFStringConvertIANACharSetNameToEncoding
import platform.CoreFoundation.kCFStringEncodingInvalidId
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSURLErrorCancelled
import platform.Foundation.NSURLErrorTimedOut
import platform.Foundation.NSURLRequest
import platform.Foundation.NSURLRequestReloadIgnoringLocalCacheData
import platform.Foundation.NSURLResponse
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionDataTask
import platform.Foundation.NSURLSessionTask
import platform.Foundation.NSURLSessionTaskDelegateProtocol
import platform.Foundation.NSHTTPURLResponse.Companion.localizedStringForStatusCode
import platform.Foundation.create
import platform.Foundation.HTTPBody
import platform.Foundation.HTTPMethod
import platform.darwin.DISPATCH_TIME_FOREVER
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.NSObject
import platform.darwin.QOS_CLASS_USER_INITIATED
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_global_queue
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait
import platform.darwin.dispatch_time
import platform.posix.memcpy
import kotlin.concurrent.Volatile

/** 在这个会话里，任何 3xx 都交回给上层（delegate 回 null 拒绝系统自己的跳转）。 */
private class NoRedirectDelegate : NSObject(), NSURLSessionTaskDelegateProtocol {
  override fun URLSession(
    session: NSURLSession,
    task: NSURLSessionTask,
    willPerformHTTPRedirection: NSHTTPURLResponse,
    newRequest: NSURLRequest,
    completionHandler: (NSURLRequest?) -> Unit,
  ) {
    completionHandler(null)
  }
}

class NSURLSessionTransport(private val session: NSURLSession) : OneHopTransport {
  override fun checkCanBlock() {
    // 与 kotlinx.coroutines 判断主线程的方式一致
    if (CFRunLoopGetCurrent() == CFRunLoopGetMain()) {
      throw IllegalStateException("不能在主线程调用 Call.execute()（对应 Android 的 NetworkOnMainThreadException）")
    }
  }

  override fun runAsync(block: () -> Unit) {
    dispatch_async(dispatch_get_global_queue(QOS_CLASS_USER_INITIATED.toLong(), 0u)) { block() }
  }

  override fun newHop(request: Request, timeouts: HopTimeouts): Hop = NSURLSessionHop(session, request, timeouts)

  companion object {
    /** 进程级共享会话：无 cookie 存储、无缓存、不自动跳转。 */
    val shared: NSURLSessionTransport by lazy {
      val config = NSURLSessionConfiguration.defaultSessionConfiguration
      config.HTTPCookieStorage = null
      config.HTTPShouldSetCookies = false
      config.URLCache = null
      config.requestCachePolicy = NSURLRequestReloadIgnoringLocalCacheData
      config.timeoutIntervalForResource = 24.0 * 3600.0
      val queue = NSOperationQueue()
      NSURLSessionTransport(NSURLSession.sessionWithConfiguration(config, NoRedirectDelegate(), queue))
    }
  }
}

private class NSURLSessionHop(
  private val session: NSURLSession,
  private val request: Request,
  private val timeouts: HopTimeouts,
) : Hop {
  @Volatile private var canceled = false

  @Volatile private var task: NSURLSessionDataTask? = null

  override fun cancel() {
    canceled = true
    task?.cancel()
  }

  override fun execute(): HopResponse {
    val nsRequest = buildRequest()
    val semaphore = dispatch_semaphore_create(0)
    var resultData: NSData? = null
    var resultResponse: NSURLResponse? = null
    var resultError: NSError? = null

    val dataTask =
      session.dataTaskWithRequest(nsRequest) { data, response, error ->
        resultData = data
        resultResponse = response
        resultError = error
        dispatch_semaphore_signal(semaphore)
      }
    task = dataTask
    if (canceled) dataTask.cancel()
    dataTask.resume()

    if (timeouts.callRemainingMillis > 0) {
      val timedOut = dispatch_semaphore_wait(semaphore, dispatch_time(DISPATCH_TIME_NOW, timeouts.callRemainingMillis * 1_000_000L)) != 0L
      if (timedOut) {
        dataTask.cancel()
        throw SocketTimeoutException("timeout (call timeout)")
      }
    } else {
      dispatch_semaphore_wait(semaphore, DISPATCH_TIME_FOREVER)
    }
    task = null

    val error = resultError
    if (error != null) {
      val code = error.code
      when {
        canceled || code == NSURLErrorCancelled -> throw IOException("Canceled (NSURLError $code)")
        code == NSURLErrorTimedOut -> throw SocketTimeoutException("timeout (NSURLError $code)")
        else -> throw IOException("NSURLError $code: ${error.localizedDescription}")
      }
    }
    val http = resultResponse as? NSHTTPURLResponse ?: throw IOException("非 HTTP 响应 (NSURLError 0)")

    val code = http.statusCode.toInt()
    val headers = Headers.Builder()
    var encoded = false
    for ((k, v) in http.allHeaderFields) {
      val name = k as? String ?: continue
      val value = v as? String ?: continue
      when {
        name.equals("Set-Cookie", ignoreCase = true) -> splitSetCookieHeader(value).forEach { headers.addLenient(name, it) }
        name.equals("Content-Encoding", ignoreCase = true) && !value.equals("identity", ignoreCase = true) -> encoded = true
        else -> headers.addLenient(name, value)
      }
    }
    if (encoded) headers.removeAll("Content-Length") // 已被系统解压，原长度不再对应 body

    val body = Buffer()
    resultData?.toByteArray()?.let { body.write(it) }
    return HopResponse(code, localizedStringForStatusCode(http.statusCode), Protocol.HTTP_1_1, headers.build(), body)
  }

  private fun buildRequest(): NSMutableURLRequest {
    val url = NSURL.URLWithString(request.url.toString()) ?: throw IOException("无法转换 URL (NSURLError -1002): ${request.url}")
    val req = NSMutableURLRequest.requestWithURL(url)
    req.HTTPMethod = request.method
    req.cachePolicy = NSURLRequestReloadIgnoringLocalCacheData
    req.HTTPShouldHandleCookies = false
    req.timeoutInterval = if (timeouts.readMillis > 0) timeouts.readMillis / 1000.0 else 24.0 * 3600.0
    for (i in 0 until request.headers.size) {
      val name = request.headers.name(i)
      // 这些由 NSURLSession 自己管；手动设会被忽略或破坏分帧
      if (name.equals("Host", true) || name.equals("Content-Length", true) || name.equals("Connection", true) || name.equals("Transfer-Encoding", true)) continue
      req.addValue(request.headers.value(i), forHTTPHeaderField = name)
    }
    request.body?.let { req.HTTPBody = it.toByteArray().toNSData() }
    return req
  }
}

private fun ByteArray.toNSData(): NSData =
  if (isEmpty()) NSData() else usePinned { NSData.create(bytes = it.addressOf(0), length = size.toULong()) }

private fun NSData.toByteArray(): ByteArray {
  val n = length.toInt()
  val out = ByteArray(n)
  if (n > 0) out.usePinned { memcpy(it.addressOf(0), bytes, length) }
  return out
}

/** 让 ResponseBody.string() 能解 GBK 等 common 不支持的字符集（用 IANA 名换成 CFStringEncoding）。 */
fun installNsCharsetDecoder() {
  CharsetSupport.decoder = { bytes, name ->
    val defaultResult = null
    val nameRef = CFBridgingRetain(NSString.create(string = name))
    if (nameRef == null) {
      defaultResult
    } else {
      val cf = CFStringConvertIANACharSetNameToEncoding(nameRef.reinterpret())
      CFRelease(nameRef)
      if (cf == kCFStringEncodingInvalidId) {
        defaultResult
      } else {
        NSString.create(data = bytes.toNSData(), encoding = CFStringConvertEncodingToNSStringEncoding(cf))?.toString()
      }
    }
  }
}
