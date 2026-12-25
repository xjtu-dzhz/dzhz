package com.xjtu.toolbox.desktop.archive

import com.xjtu.toolbox.archive.remote.AutoSyncState
import com.xjtu.toolbox.archive.remote.WebDavSyncStore
import com.xjtu.toolbox.archive.sync.SyncOutcome
import com.xjtu.toolbox.archive.sync.SyncTrigger
import com.xjtu.toolbox.archive.sync.UnifiedSyncEngine
import com.xjtu.toolbox.platform.Log
import com.xjtu.toolbox.platform.StoreWriteGate
import com.xjtu.toolbox.platform.keyValueStoreWriteObserver
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 桌面端进程内 WebDAV 自动同步服务：
 * 仅在持有数据根写锁（[StoreWriteGate.allowsWrites]）、开关已开启且未因鉴权失败暂停时运行；
 * 提供启动拉取、按周期轮询、30s 脏标记防抖及退出时 3s 有界补刷。
 */
internal class DesktopAutoSyncService(
    private val scope: CoroutineScope,
    private val syncStore: WebDavSyncStore = DesktopArchiveHost.createDesktopSyncStore(),
    private val engine: UnifiedSyncEngine = DesktopArchiveHost.sharedDesktopSyncEngine(syncStore),
    private val allowsWrites: () -> Boolean = { StoreWriteGate.allowsWrites },
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val debounceMs: Long = DEFAULT_DEBOUNCE_MS,
    private val shutdownTimeoutMs: Long = SHUTDOWN_TIMEOUT_MS,
) {
    private val lock = Any()
    private var loopJob: Job? = null
    private var debounceJob: Job? = null
    private val syncing = AtomicBoolean(false)
    private val writeObserver: (String) -> Unit = { _ ->
        if (!syncing.get()) markDirtyActive()
    }

    @Volatile
    private var dirty: Boolean = false

    fun start() {
        active = this
        keyValueStoreWriteObserver = writeObserver
        refresh(runStartupPull = true)
    }

    fun refresh(runStartupPull: Boolean = false) {
        synchronized(lock) {
            loopJob?.cancel()
            loopJob = null
            val state = syncStore.loadAutoSyncState()
            if (!canRun(state) || state.options.intervalMinutes <= 0) {
                debounceJob?.cancel()
                debounceJob = null
                return
            }
            val intervalMs = effectiveIntervalMinutes(state.options.intervalMinutes) * 60_000L
            loopJob = scope.launch(Dispatchers.IO) {
                if (runStartupPull) {
                    val outcome = runSync(SyncTrigger.AUTO_APP_START)
                    if (outcome is SyncOutcome.PausedAuthError) return@launch
                }
                while (isActive) {
                    delay(intervalMs)
                    if (!canRun()) return@launch
                    val outcome = runSync(SyncTrigger.AUTO_BACKGROUND)
                    if (outcome is SyncOutcome.PausedAuthError) return@launch
                }
            }
        }
    }

    fun markDirty() {
        synchronized(lock) {
            if (!canRun()) {
                dirty = false
                return
            }
            dirty = true
            debounceJob?.cancel()
            debounceJob = scope.launch(Dispatchers.IO) {
                delay(debounceMs)
                dirty = false
                runSync(SyncTrigger.AUTO_CHANGE_DEBOUNCE)
            }
        }
    }

    suspend fun flushOnShutdown() {
        val shouldFlush = synchronized(lock) {
            val need = dirty && canRun()
            dirty = false
            debounceJob?.cancel()
            debounceJob = null
            loopJob?.cancel()
            loopJob = null
            need
        }
        if (!shouldFlush) return
        withContext(Dispatchers.IO) {
            withTimeoutOrNull(shutdownTimeoutMs) {
                runSync(SyncTrigger.AUTO_CHANGE_DEBOUNCE)
            }
        }
    }

    fun stop() {
        synchronized(lock) {
            if (active === this) {
                active = null
                if (keyValueStoreWriteObserver === writeObserver) {
                    keyValueStoreWriteObserver = null
                }
            }
            dirty = false
            debounceJob?.cancel()
            debounceJob = null
            loopJob?.cancel()
            loopJob = null
        }
    }

    internal fun canRun(state: AutoSyncState = syncStore.loadAutoSyncState()): Boolean =
        allowsWrites() && syncStore.isConfigured() && state.options.enabled && !state.pausedAuth

    private suspend fun runSync(trigger: SyncTrigger): SyncOutcome? {
        if (!canRun()) return null
        syncing.set(true)
        return try {
            val outcome = engine.syncNow(trigger)
            if (allowsWrites()) {
                syncStore.recordAutoSyncOutcome(outcome, nowMs())
            }
            if (outcome is SyncOutcome.PausedAuthError) {
                cancelJobs()
            }
            outcome
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "桌面自动同步失败：${e.message}")
            null
        } finally {
            syncing.set(false)
        }
    }

    private fun cancelJobs() {
        synchronized(lock) {
            debounceJob?.cancel()
            debounceJob = null
            loopJob?.cancel()
            loopJob = null
        }
    }

    companion object {
        private const val TAG = "DesktopAutoSync"
        const val DEFAULT_INTERVAL_MINUTES = 120
        const val MIN_INTERVAL_MINUTES = 30
        const val DEFAULT_DEBOUNCE_MS = 30_000L
        const val SHUTDOWN_TIMEOUT_MS = 3_000L

        @Volatile
        private var active: DesktopAutoSyncService? = null

        fun effectiveIntervalMinutes(intervalMinutes: Int): Int =
            intervalMinutes.coerceAtLeast(MIN_INTERVAL_MINUTES)

        fun refreshActive() {
            active?.refresh(runStartupPull = false)
        }

        fun markDirtyActive() {
            active?.markDirty()
        }
    }
}
