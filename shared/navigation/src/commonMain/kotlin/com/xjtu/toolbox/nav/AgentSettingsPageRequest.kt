package com.xjtu.toolbox.nav

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.xjtu.toolbox.util.singletonState

/**
 * 「打开设置页时直达小岱设置整页」的一次性请求。
 *
 * 小岱里点设置 / 推送设置时用：设置页原本挂在抽屉自己的浮层槽位或页内浮层里，小岱一直留在下面；
 * 所以宿主先收起抽屉 / 退掉小岱页，再压 [AppRoute.Settings] 并挂上这一笔，
 * 设置页首次组合时直接落到小岱那一页（见 `SettingsScreen` 的 `openAgentPage`）。
 *
 * 只在设置页消费一次：导航没成、请求没被读到也会在设置页第一次露面时清掉，不让之后某次进设置页意外跳过去。
 */
object AgentSettingsPageRequest {
    var pending by singletonState { mutableStateOf(false) }
        private set

    fun request() {
        pending = true
    }

    fun consume() {
        pending = false
    }
}
