// 迷你 OkHttp 的最底层：只发「一跳」。自动跳转、cookie、默认头都在上层（Interceptor.kt）做，
// 这样 iOS 行为可以在 JVM 上用 OkHttp 单跳传输做对照测试。
package com.xjtu.toolbox.http.mini

import okio.BufferedSource

/** 传输层契约：不自动跳转、不碰 cookie、不缓存；请求头原样发出（Host/Content-Length 等由平台自己处理）。 */
interface OneHopTransport {
  fun newHop(request: Request, timeouts: HopTimeouts): Hop

  /** 当前线程不允许阻塞时抛 IllegalStateException（iOS 主线程）。默认允许。 */
  fun checkCanBlock() {}

  /** 在后台线程跑 [block]，给 Call.enqueue 用。 */
  fun runAsync(block: () -> Unit)
}

interface Hop {
  /** 阻塞直到响应头与响应体收齐；失败抛 kotlinx.io.IOException（超时用 [SocketTimeoutException]）。 */
  fun execute(): HopResponse

  fun cancel()
}

/** 0 表示不限。callRemainingMillis 是整个调用剩余的时间。 */
class HopTimeouts(
  val connectMillis: Int,
  val readMillis: Int,
  val writeMillis: Int,
  val callRemainingMillis: Long,
)

class HopResponse(
  val code: Int,
  val message: String,
  val protocol: Protocol,
  val headers: Headers,
  val body: BufferedSource,
)

/** 进程级默认传输层。iOS 在加载时注册（见 iosMain 的 Http.ios.kt）；JVM 测试里显式 transport(...)。 */
object DefaultTransport {
  var provider: (() -> OneHopTransport)? = null

  internal fun get(): OneHopTransport =
    provider?.invoke()
      ?: throw IllegalStateException("没有注册 OneHopTransport：iOS 请先调用 installIosHttp()，测试请用 Builder.transport(...)")
}
