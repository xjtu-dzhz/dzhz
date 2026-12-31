package com.xjtu.toolbox.main

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.xjtu.toolbox.auth.AuthExpiryHandler
import com.xjtu.toolbox.auth.LocalAuthExpiry
import com.xjtu.toolbox.core.l10n.CoreStrings
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.platform.showFailure
import io.github.dzhz.ui.background.pageBackgroundColor
import io.github.dzhz.ui.controls.BackButton
import io.github.dzhz.ui.feedback.ErrorState
import io.github.dzhz.ui.feedback.LoadingState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.time.Clock

/**
 * 页面里登录失效时留在原地：重新登录一次，登上了换一份新的页面重新取数；登不上，或刚登过又失效，
 * 就停下说明原因，由用户点重试。各端的子页都套这一层，页面照常调 [LocalAuthExpiry]。
 *
 * 会话层在报失效之前已经重登并重发过一次，这里再失败多半是学校那边的问题，所以不反复自动重登。
 *
 * 页面手上有内容（上次存下的也算，见 [AuthExpiryHandler.onAuthExpired] 的 `hasContent`）时在后台重登，内容一直留着，
 * 登不上只提示一句；能离线看的页面（课表）总是这样。什么都没有时才换成等待和失败的画面。
 *
 * @param onBack 非空时等待和失败的画面左上角有返回键
 */
@Composable
fun StayOnAuthExpiry(
    route: AppRoute,
    onBack: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val host = LocalAuthExpiry.current
    // 放在页面自己的 ViewModel 作用域里：转屏后还是那份新页面，离开页面时一起清
    val state: PageRelogin = viewModel(key = "page-relogin-${route.id}") { PageRelogin() }
    val handler = remember(state, host) {
        object : AuthExpiryHandler {
            override fun onAuthExpired(route: AppRoute, onBack: () -> Unit) = onAuthExpired(route, hasContent = false, onBack)
            override fun onAuthExpired(route: AppRoute, hasContent: Boolean, onBack: () -> Unit) =
                state.expired(route, keepContent = hasContent || route.offlineCapable)
            override suspend fun relogin(route: AppRoute): Boolean = host.relogin(route)
        }
    }
    val strings = CoreStrings.current
    val phase = state.phase
    LaunchedEffect(state, host, phase) {
        when (phase) {
            PageRelogin.Phase.Relogin -> {
                val ok = try {
                    host.relogin(state.expiredRoute ?: route)
                } catch (_: CancellationException) {
                    // 切账号会取消登录任务；页面自己还在，按没登上算，不能停在等待画面
                    currentCoroutineContext().ensureActive()
                    false
                }
                state.finished(ok)
            }
            PageRelogin.Phase.Failed -> if (state.keepContent) {
                showFailure(strings.reloginFailed)
                state.dismiss()
            }
            PageRelogin.Phase.Content -> Unit
        }
    }
    if (state.keepContent || phase == PageRelogin.Phase.Content) {
        CompositionLocalProvider(LocalAuthExpiry provides handler) {
            key(state.round) { WithModels(state.models, content) }
        }
    } else {
        Box(Modifier.fillMaxSize().background(pageBackgroundColor).windowInsetsPadding(WindowInsets.statusBars)) {
            if (phase == PageRelogin.Phase.Relogin) LoadingState(strings.reloginInProgress, Modifier.fillMaxSize())
            else ErrorState(strings.reloginFailed, onRetry = state::retry, modifier = Modifier.fillMaxSize())
            if (onBack != null) Box(Modifier.padding(start = 12.dp, top = 8.dp)) { BackButton(onBack) }
        }
    }
}

/** 一页的登录失效走到哪一步了。 */
internal class PageRelogin(
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) : ViewModel() {
    enum class Phase { Content, Relogin, Failed }

    var phase by mutableStateOf(Phase.Content)
        private set

    /** 换过几份页面。 */
    var round by mutableIntStateOf(0)
        private set

    /** 换过的页面用这一份存 ViewModel，旧的停在失效那一刻，不能接着用；没换过为 null。 */
    var models: ViewModelStore? = null
        private set

    var expiredRoute: AppRoute? = null
        private set

    /** 这次失效时页面上有内容，重登期间和失败后都留着。 */
    var keepContent by mutableStateOf(false)
        private set

    private var reloggedAt: Long? = null

    /** 页面报失效。同一次失效的几个请求先后报来只算一次。 */
    fun expired(route: AppRoute, keepContent: Boolean) {
        if (phase != Phase.Content) return
        expiredRoute = route
        this.keepContent = keepContent
        val justRelogged = reloggedAt?.let { now() - it in 0 until WINDOW_MS } == true
        phase = if (justRelogged) Phase.Failed else Phase.Relogin
    }

    fun retry() {
        if (phase == Phase.Failed) phase = Phase.Relogin
    }

    fun dismiss() {
        if (phase == Phase.Failed) phase = Phase.Content
    }

    fun finished(ok: Boolean) {
        if (phase != Phase.Relogin) return
        if (!ok) {
            phase = Phase.Failed
            return
        }
        reloggedAt = now()
        models?.clear()
        models = ViewModelStore()
        round++
        phase = Phase.Content
    }

    override fun onCleared() {
        models?.clear()
    }

    companion object {
        /** 重登后这么久以内又失效，就不再自动重登。与 `AutoReopenGuard` 同值。 */
        const val WINDOW_MS = 30_000L
    }
}

/** 用 [models] 存 [content] 里的 ViewModel，其余（SavedStateHandle 等）沿用原来的作用域；null = 用原来的。 */
@Composable
private fun WithModels(models: ViewModelStore?, content: @Composable () -> Unit) {
    val parent = LocalViewModelStoreOwner.current
    if (models == null || parent == null) {
        content()
        return
    }
    val owner = remember(models, parent) { ownerOf(models, parent) }
    CompositionLocalProvider(LocalViewModelStoreOwner provides owner, content = content)
}

private fun ownerOf(models: ViewModelStore, parent: ViewModelStoreOwner): ViewModelStoreOwner =
    if (parent is HasDefaultViewModelProviderFactory) {
        object : ViewModelStoreOwner, HasDefaultViewModelProviderFactory by parent {
            override val viewModelStore: ViewModelStore = models
        }
    } else {
        object : ViewModelStoreOwner {
            override val viewModelStore: ViewModelStore = models
        }
    }
