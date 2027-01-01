package com.xjtu.toolbox.termreport

import kotlin.time.Clock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.xjtu.toolbox.agent.PidaiAppearanceHost
import com.xjtu.toolbox.ui.skin.AppSkins
import com.xjtu.toolbox.util.AppSession
import com.xjtu.toolbox.util.DailyCounters
import com.xjtu.toolbox.util.UsageLog
import com.xjtu.toolbox.util.nowOnCampus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** 小游戏每天各玩了多少秒（项 = 游戏名）。 */
val GamePlaytime = DailyCounters("game_playtime", perAccount = true)

/** App 本身的使用：`launch` 回到前台、`hour:<0–23>` 那次的钟点、`open:<路由 id>` 打开了哪个功能。 */
val AppUsage = DailyCounters("app_usage", perAccount = true)

/** 回到前台时调，[session] 是刚开始的那一段。 */
fun recordAppLaunch(session: AppSession) {
    AppUsage.add("launch")
    AppUsage.add("hour:${nowOnCampus().hour}")
    session.record()
}

/** 退到后台时调。形象和主题在这时记：冷启动那会儿还没从盘上读出来。 */
fun recordAppLeave(session: AppSession, nowMs: Long) {
    session.record(nowMs)
    UsageLog.add(UsageLog.LOOK, "pidai:${PidaiAppearanceHost.characterId}")
    UsageLog.add(UsageLog.LOOK, "theme:${AppSkins.current?.id.orEmpty()}")
}

/**
 * 没有进程级前后台事件的端放在最外层：在前台算一次打开，退到后台记下时刻和时长。
 * 不放在主界面里，那一层换账号、重新登录会重建。[signedIn] 为 false（没登录、演示）时不记；
 * 账号恢复得晚，认出来再记这次打开。
 */
@Composable
fun TrackAppUse(signedIn: Boolean) {
    val counts by rememberUpdatedState(signedIn)
    var opened by remember { mutableStateOf<AppSession?>(null) }
    LifecycleStartEffect(Unit) {
        opened = AppSession.start()
        onStopOrDispose {
            opened = null
            // 退到后台后很快会被挂起，当场写完
            AppSession.stop()?.takeIf { counts }?.let { recordAppLeave(it, Clock.System.now().toEpochMilliseconds()) }
        }
    }
    val session = opened
    var counted by remember { mutableStateOf<AppSession?>(null) }
    LaunchedEffect(session, signedIn) {
        if (session == null || !signedIn || counted === session) return@LaunchedEffect
        counted = session
        withContext(Dispatchers.Default + NonCancellable) { recordAppLaunch(session) }
    }
}

/** 单次超过这么久多半是忘了关，按上限记。 */
private const val MAX_SESSION_S = 4 * 60 * 60L

/** 包在游戏页里：在前台才计时，退到后台或离开页面时记一笔。 */
@Composable
fun TrackGamePlaytime(game: String) {
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, game) {
        var since: Long? = null
        fun stop() {
            since?.let { GamePlaytime.add(game, ((Clock.System.now().toEpochMilliseconds() - it) / 1000).coerceAtMost(MAX_SESSION_S)) }
            since = null
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> if (since == null) since = Clock.System.now().toEpochMilliseconds()
                Lifecycle.Event.ON_STOP -> stop()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            stop()
        }
    }
}
