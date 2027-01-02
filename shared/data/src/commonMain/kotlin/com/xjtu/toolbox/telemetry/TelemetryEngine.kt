package com.xjtu.toolbox.telemetry

import kotlin.time.Clock
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString

/** 只许走 HTTPS，不带 cookie、账号或任何第三方请求头；失败返回 false。 */
interface TelemetryTransport {
    suspend fun postEvents(json: String): Boolean
    suspend fun postForget(json: String): Boolean
}

/**
 * 遥测状态机。所有状态转换和网络请求都在同一把互斥锁之后，避免开关、前后台与重试互相穿插。
 * 网络失败一律只保留队列并返回 false，不向业务抛出异常。
 */
internal class TelemetryEngine(
    private val store: TelemetryStore,
    private val transport: TelemetryTransport,
    private val version: TelemetryVersionInfo,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val mutex = Mutex()

    suspend fun onForeground(): Boolean = mutex.withLock {
        if (store.isEnabled()) {
            // 允许统计：每个北京时间自然日最多排入一条 app_active，后台重试只清已有队列。
            runCatching { store.enqueueDailyActive(now()) }
        } else if (store.consent() == TelemetryConsent.DISABLED && store.installId() == null) {
            // 旧版关闭时曾删掉 ID；升级后补建一个新的匿名标识，仅上报暂不开启状态。
            runCatching { store.recordDeclined(now()) }
        }
        val flushed = flushLocked()
        val forgotten = retryForgetsLocked()
        flushed && forgotten
    }

    suspend fun setEnabled(enabled: Boolean): Boolean = mutex.withLock {
        if (enabled) {
            runCatching {
                store.enable()
                store.enqueueDailyActive(now())
            }
            val flushed = flushLocked()
            val forgotten = retryForgetsLocked()
            flushed && forgotten
        } else {
            // 首次拒绝或关闭统计：停止活跃上报，只发一条 opt_out，之后重新开启沿用同一 ID。
            val recorded = runCatching { store.recordDeclined(now()) }.isSuccess
            if (!recorded) return@withLock false
            val flushed = flushLocked()
            val forgotten = retryForgetsLocked()
            flushed && forgotten
        }
    }

    private suspend fun flushLocked(): Boolean {
        val installId = store.installId() ?: return store.pendingEvents().isEmpty()
        val events = store.pendingEvents()
        if (events.isEmpty()) return true
        val batch = TelemetryBatch(
            schemaVersion = 1,
            platform = version.platform,
            installId = installId,
            versionName = version.versionName,
            versionCode = version.versionCode,
            channel = version.channel,
            events = events,
            previousVersion = store.previousVersion().takeIf { events.all { it.name == TELEMETRY_EVENT_APP_ACTIVE } },
        )
        val accepted = runCatching { transport.postEvents(telemetryJson.encodeToString(batch)) }
            .getOrDefault(false)
        return accepted && runCatching {
            store.removeEvents(events.map { it.id }.toSet())
            if (batch.previousVersion != null) store.clearPreviousVersion()
        }.isSuccess
    }

    /** 仅用于升级前旧版本已经发出过的彻底删除请求；新版暂不开启走队列里的 opt_out。 */
    private suspend fun retryForgetsLocked(): Boolean {
        var allDone = true
        for (id in store.pendingForgets()) {
            val accepted = runCatching {
                transport.postForget(telemetryJson.encodeToString(TelemetryForgetRequest(id)))
            }.getOrDefault(false)
            if (accepted) {
                val cleared = runCatching { store.clearPendingForget(id) }.isSuccess
                if (!cleared) allDone = false
            } else {
                allDone = false
            }
        }
        return allDone
    }
}
