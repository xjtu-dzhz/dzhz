package com.xjtu.toolbox.termreport

import kotlin.time.Clock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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

/** 小游戏每天各玩了多少秒（项 = 游戏名）。 */
val GamePlaytime = DailyCounters("game_playtime", perAccount = true)

/** App 本身的使用：`launch` 回到前台、`hour:<0–23>` 那次的钟点、`open:<路由 id>` 打开了哪个功能。 */
val AppUsage = DailyCounters("app_usage", perAccount = true)

/** 回到前台时调，[session] 是刚开始的那一段。 */
fun recordAppLaunch(session: AppSession) {
    AppUsage.add("launch")
    AppUsage.add("hour:${nowOnCampus().hour}")
    session.record()
    UsageLog.add(UsageLog.LOOK, "pidai:${PidaiAppearanceHost.characterId}")
    UsageLog.add(UsageLog.LOOK, "theme:${AppSkins.current?.id.orEmpty()}")
}

/** 没有进程级前后台事件的端包在主界面里：在前台算一次打开，退到后台记下时刻和时长。 */
@Composable
fun TrackAppUse() = LifecycleStartEffect(Unit) {
    recordAppLaunch(AppSession.start())
    onStopOrDispose { AppSession.stop()?.record(Clock.System.now().toEpochMilliseconds()) }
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
