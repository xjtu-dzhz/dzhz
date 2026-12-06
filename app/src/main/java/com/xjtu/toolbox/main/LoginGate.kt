package com.xjtu.toolbox.main

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.auth.AppLoginState
import com.xjtu.toolbox.auth.LoginType
import com.xjtu.toolbox.auth.siteKey
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.ui.components.BackButton
import com.xjtu.toolbox.ui.components.LocalPageVisible
import com.xjtu.toolbox.ui.components.MorphingLoader
import com.xjtu.toolbox.ui.components.pageBackgroundColor
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 一次站点登录的结果：[error] 为 null 即成功；[retryAfterSeconds] > 0 时这段时间内再登也是立刻失败（网关冷却）。 */
internal class LoginOutcome(val error: String?, val retryAfterSeconds: Long = 0L) {
    val ok: Boolean get() = error == null
}

/**
 * 发起（或接上正在跑的）站点登录，由 [AppRouter.login] 提供。
 * 登录不挂在页面上：页面离开了它照样跑完，下次点开就是登好的。
 */
internal val LocalSiteLogin = staticCompositionLocalOf<((LoginType) -> Deferred<LoginOutcome>)?> { null }

/**
 * 要登录的页面的门禁：页面先进，登录在页面里等，不在外面弹窗挡着。
 *
 * - [cached]：这一页有上次的内容可看。直接显示内容，登录在后台做——页面自己的取数会等这次登录落定再重放。
 * - 否则先显示「正在连接…」，登上了原地换成内容；等过 [GATE_WAIT_MS] 先报超时、给出重试，
 *   登录本身仍在后台跑，成了照样直接进。失败时原因和重试都在页面里，不弹提示。
 *
 * [onBack] 非空时左上角有返回键（压栈的页面）；底栏上的页面没有上一级，不传。
 */
@Composable
internal fun LoginGate(
    type: LoginType,
    title: String,
    cached: Boolean,
    loginState: AppLoginState,
    onBack: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val manager = loginState.sessionManager
    // 按账号隔离：切账号复用同一个 SessionManager，只按 manager 记的话会沿用上一个账号的「已登录」或报错
    val account = loginState.accountId
    val login = LocalSiteLogin.current
    val pageVisible = LocalPageVisible.current
    var ready by remember(manager, account) { mutableStateOf(manager?.getSiteOrNull(type.siteKey())?.hasLogin == true) }
    if (ready || cached) {
        if (!ready && login != null && loginState.hasCredentials) {
            LaunchedEffect(account) {
                // 这一格可能在后台提前落地：等用户真切过来再登
                snapshotFlow { pageVisible.value }.first { it }
                if (login(type).await().ok) ready = true
            }
        }
        content()
        return
    }
    var failure by remember(account) { mutableStateOf<String?>(null) }
    var waiting by remember(account) { mutableStateOf(true) }
    var lockedUntil by remember(account) { mutableLongStateOf(0L) }
    var attempt by remember(account) { mutableIntStateOf(0) }
    LaunchedEffect(manager, account, attempt) {
        failure = null
        waiting = true
        if (manager == null || login == null || !loginState.hasCredentials) {
            failure = "请先在「我的」里登录校园账号"
            waiting = false
            return@LaunchedEffect
        }
        snapshotFlow { pageVisible.value }.first { it }
        val job = login(type)
        val quick = withTimeoutOrNull(GATE_WAIT_MS) { job.await() }
        waiting = false
        if (quick == null) failure = "${type.label}连接超时"
        val outcome = quick ?: job.await()
        if (outcome.ok) {
            ready = true
        } else {
            failure = outcome.error
            lockedUntil = System.currentTimeMillis() + outcome.retryAfterSeconds * 1000L
        }
    }
    // 冷却还剩几秒；0 = 可以重试
    val lockedFor by produceState(0L, lockedUntil) {
        while (true) {
            value = ((lockedUntil - System.currentTimeMillis() + 999L) / 1000L).coerceAtLeast(0L)
            if (value == 0L) break
            delay(500L)
        }
    }
    Box(Modifier.fillMaxSize().background(pageBackgroundColor).windowInsetsPadding(WindowInsets.statusBars)) {
        if (onBack != null) Box(Modifier.padding(start = 12.dp, top = 8.dp)) { BackButton(onBack) }
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(title, style = MiuixTheme.textStyles.title3, fontWeight = FontWeight.Bold, color = MiuixTheme.colorScheme.onSurface)
            val message = failure
            if (message == null) {
                MorphingLoader(size = 40.dp)
                Text("正在连接${type.label}…", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            } else {
                Text(message, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, textAlign = TextAlign.Center)
                if (loginState.hasCredentials) {
                    // 一次只登一遍：这次结果出来之前、网关冷却没过之前都不能再点
                    val enabled = !waiting && lockedFor == 0L
                    Button(onClick = { attempt++ }, enabled = enabled, colors = ButtonDefaults.buttonColorsPrimary()) {
                        Text(
                            if (lockedFor > 0L) "$lockedFor 秒后可重试" else "重试",
                            color = if (enabled) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 这一页能不能不等登录先画内容：
 * - 没账号时，按账号存的缓存没什么可看，只放行不归账号的本地内容；
 * - 有缓存的页面（课表、成绩）直接画上次的内容；
 * - 教材例外：离线能看的只有书架，联网时仍先登录再检索。
 */
internal fun AppRoute.showsBeforeLogin(hasCredentials: Boolean, online: Boolean): Boolean = when {
    !hasCredentials -> usableWithoutAccount
    loginType == LoginType.JIAOCAI && online -> false
    else -> offlineCapable
}

/** 页面里等登录的上限：过了先把话说清楚，登录本身接着在后台跑。 */
private const val GATE_WAIT_MS = 15_000L
