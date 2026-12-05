package com.xjtu.toolbox.growth

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.ViewModel
import com.xjtu.toolbox.auth.AuthExpiredException
import com.xjtu.toolbox.auth.LocalAuthExpiry
import com.xjtu.toolbox.nav.AppRoute
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow

/** 成长各页 ViewModel 的公共部分：报错文案，会话过期时通知页面走重新认证。 */
internal abstract class GrowthPageViewModel(private val fallback: String) : ViewModel() {
    private val expired = Channel<AuthExpiredException>(Channel.CONFLATED)
    val authExpired = expired.receiveAsFlow()
    protected fun failure(e: Throwable): String {
        if (e is CancellationException) throw e
        if (e is AuthExpiredException) expired.trySend(e)
        return e.message?.takeIf { it.isNotBlank() } ?: fallback
    }
}

/** 子页所在的路由，重新认证后回到这里。 */
internal val LocalGrowthRoute = staticCompositionLocalOf<AppRoute> { AppRoute.GrowthServices }
internal val LocalGrowthSessionRecovery = staticCompositionLocalOf<((AuthExpiredException) -> Unit)?> { null }

@Composable
internal fun GrowthAuthWatch(vm: GrowthPageViewModel, onBack: () -> Unit, route: AppRoute = LocalGrowthRoute.current) {
    val expiry = LocalAuthExpiry.current
    val recover = LocalGrowthSessionRecovery.current
    LaunchedEffect(vm, route, recover) {
        vm.authExpired.collect { error ->
            if (recover == null) expiry.onAuthExpired(route, onBack) else recover(error)
        }
    }
}
