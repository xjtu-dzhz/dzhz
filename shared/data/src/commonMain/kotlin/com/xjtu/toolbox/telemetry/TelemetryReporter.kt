package com.xjtu.toolbox.telemetry

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 匿名统计的入口：只上报每个自然日的一条活跃事件及版本信息。各端给出存储、发送方式和版本。
 *
 * - 默认未选择：不生成安装 ID、不排事件、不发请求，要用户在弹窗里明确选。
 * - 允许后上报每日活跃与版本；暂不开启或之后关闭时只上报同一匿名 ID 的 opt_out 状态。
 * - 之后重新开启沿用同一 ID 并恢复正常统计；可在设置 → 数据与隐私里随时切换。
 * - 所有网络失败都被吞掉并留在本机队列，绝不影响启动、公告或反馈。
 */
class TelemetryReporter(
    private val store: TelemetryStore,
    transport: TelemetryTransport,
    version: TelemetryVersionInfo,
    /** 当前构建是否允许把数据发到后端，见 [telemetryAvailableFor]。 */
    val isAvailable: Boolean,
    private val scope: CoroutineScope,
) {
    private val engine = TelemetryEngine(store, transport, version)
    private val retryLock = Mutex()
    private var retryJob: Job? = null

    val isEnabled: Boolean get() = isAvailable && store.isEnabled()

    /** 需要在用户协议之后询问一次；已有选择就不再询问。 */
    val needsConsent: Boolean get() = isAvailable && store.consent() == null

    /** 首启弹窗或设置开关调用。在后台执行，不让磁盘或网络阻塞界面。 */
    fun setEnabled(enabled: Boolean) = launch { engine.setEnabled(enabled) }

    /** 回到前台时调用：允许时每日排入 app_active；任何状态都重试待发的 opt_out 和旧版删除请求。 */
    fun onForeground() = launch { engine.onForeground() }

    private fun launch(action: suspend () -> Boolean) {
        if (!isAvailable) return
        scope.launch(Dispatchers.IO) { handleAttempt(action()) }
    }

    /**
     * 失败后仅在本次进程存活期间做有限指数退避：30s、60s、120s、240s。
     * 全部失败也没关系，队列/旧版删除请求已落盘，下次进程启动或回到前台继续重试。
     */
    private suspend fun handleAttempt(ok: Boolean) = retryLock.withLock {
        if (ok) {
            retryJob?.cancel()
            retryJob = null
            return@withLock
        }
        if (retryJob?.isActive == true) return@withLock
        retryJob = scope.launch(Dispatchers.IO) {
            var waitMs = RETRY_START_MS
            repeat(RETRY_ROUNDS) {
                delay(waitMs)
                if (engine.onForeground()) return@launch
                waitMs = (waitMs * 2).coerceAtMost(RETRY_MAX_MS)
            }
        }
    }

    private companion object {
        const val RETRY_START_MS = 30_000L
        const val RETRY_ROUNDS = 4
        const val RETRY_MAX_MS = 10 * 60_000L
    }
}
