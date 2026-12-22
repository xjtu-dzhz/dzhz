package com.xjtu.toolbox.main

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.xjtu.toolbox.agent.ProactiveBubbleHost
import com.xjtu.toolbox.browser.ClipboardLinkHit
import com.xjtu.toolbox.browser.ClipboardSchoolLink
import com.xjtu.toolbox.browser.PendingRecheck
import com.xjtu.toolbox.browser.clipboardLinkMessage
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.ui.overlay.OpenDrawers
import com.xjtu.toolbox.ui.overlay.rememberOverlayHost
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * 剪贴板里的校园链接 → 提示用户（开关与判定见 [ClipboardSchoolLink]）。
 *
 * 挂在整个会话最外层而不是主界面里：主界面被压栈页盖住时会退出组合，挂在里面就收不到「切回盒子」那一下。
 * 检查永远在首帧之后、协程里做，不占启动路径；只在 App 在前台且窗口有焦点时读剪贴板。
 *
 * 提示分两种落点：
 * - **主界面露着**（底栏在、不在小岱页、大半屏小岱没开、也没有半屏抽屉盖着底栏）：小岱球头顶冒泡，
 *   点气泡进内置浏览器；别的气泡正在冒时先让位，等它冒完再冒；
 * - **不在主界面**（压栈子页、小岱页、大半屏小岱开着），或**主界面有半屏抽屉盖着底栏**
 *   （主页设置、通知来源、收纳设置……见 [com.xjtu.toolbox.ui.overlay.OpenDrawers]）：
 *   不用悬浮球冒泡，改在底部显示一条可点的消息条（见 [ClipboardLinkBarHost]），点消息条直接进内置浏览器。
 *   消息条画在页面的后面几层（根部覆盖层之外），MIUIX 的 OverlayBottomSheet 在页面的 Scaffold 里、在它下面，
 *   所以抽屉开着也看得到、点得到，抽屉里其它地方照样能点。
 *
 * 有两种盖子下面什么都看不见、也点不到的情况，提醒一律先留着（不记「已提醒」），盖子掀开再出：
 * - 主界面开着**自带独立窗口**的抽屉（`WindowBottomSheet`：「新建待办」「添加日程」）：主窗口里的气泡和
 *   消息条都会被那个窗口整个挡住（[OpenDrawers.anyWindowOpen]）；
 * - **根部覆盖层里有交互中的浮层**（同窗口的 `MorphSheet` 课程/考试详情、公告、更新说明，`MorphDialog` 确认框、
 *   两步验证，各类下拉菜单……）：它们画在全部页面内容之后，会把消息条盖住，并且自己吃掉全部触摸
 *   （`OverlayHostState.blocking`）。
 *
 * 通过系统「默认打开」把校园链接交给盒子时（`ACTION_VIEW` 的学校链接，冷启动和 `onNewIntent` 都算）：
 * 剪贴板里往往就是刚点的那条链接，这一趟不提醒它——启动入口带着闸门选定的路由地址置位抑制
 * （[ClipboardSchoolLink.suppressNextAlert]），监听器只压住剪贴板里**与它相同**的那次复制；
 * **导航真正落地后**才由 `LaunchRouteEffect` 调 [ClipboardSchoolLink.commitSuppressedLaunch] 记为已提醒（落盘），
 * 之后切回前台、重进盒子也不会再为它弹。导航没落地（被后来的启动替换、离线、维护没打开）则撤销抑制，
 * 同一次复制照常提醒；剪贴板里若是另一条链接，也照常提醒，不被这次无关的启动吞掉。
 *
 * 真正显示出去那一刻才标记「已提醒」（按剪贴板时间戳记这一次复制）：被挡下、或关掉开关的那次不算提醒过；
 * 同一次复制不会因为来回切前后台而反复提醒，重新复制一条才再提醒。
 * 延迟显示（等抽屉、等浮层、等别的气泡）之后、交给气泡或消息条之前会重读剪贴板复核：
 * 剪贴板已经清空或换成别的内容就不再拿旧目标冒充提醒，换成新的一次复制就按新的那条继续走。
 *
 * @param bubbleSlotReady 实时读取「主界面此刻露着、不在小岱页、大半屏小岱也没开」（小岱球头顶的气泡位本来就空着）。
 *   传读取函数而不是布尔快照：复核剪贴板要挂起在 IO 上，等它返回时调用方可能还没重组、旧布尔值已经过期，
 *   守卫必须每次现读此刻的状态（审核 #1131 三轮）。半屏抽屉盖没盖着底栏由本函数自己读 [OpenDrawers] 判定，
 *   调用方不用把它算进这个值——否则抽屉关掉的那一刻计数已归零、重组还没把新值交进来，会拿旧值误判落点。
 * @param focused 窗口此刻有焦点（默认读窗口信息；单测可直接传）
 */
@Composable
internal fun ClipboardLinkWatcher(
    bubbleSlotReady: () -> Boolean,
    focused: Boolean = LocalWindowInfo.current.isWindowFocused,
    window: Any? = LocalWindowInfo.current,
    recheck: suspend (Context, ClipboardLinkHit) -> PendingRecheck = { context, hit -> recheckPending(context, hit) },
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(Unit) { ClipboardSchoolLink.load(context) }
    val enabled = ClipboardSchoolLink.enabled
    val loaded = ClipboardSchoolLink.loaded
    // 按「抑制的是哪一条」做 key：抑制目标换了也要重新处理，不能只看有没有抑制
    val suppressedTarget = ClipboardSchoolLink.suppressedTarget
    // 根部覆盖层宿主（AppRoot 在 OverlayHost 里面时才有）：有交互中的同窗口浮层盖着时提醒先留着
    val overlayHost = rememberOverlayHost()
    var pending by remember { mutableStateOf<ClipboardLinkHit?>(null) }

    // 开关关掉：已经冒出来的气泡、正在显示的底部消息条一并收回，待显示的也作废。
    // 还没读完盘时 enabled 只是默认的 false，别把「还没读」当成「关着」去清掉刚进来的默认打开抑制。
    LaunchedEffect(loaded, enabled) {
        if (!loaded || enabled) return@LaunchedEffect
        pending = null
        ClipboardSchoolLink.clearSuppressed()
        if (ProactiveBubbleHost.message?.id == ClipboardSchoolLink.MESSAGE_ID) ProactiveBubbleHost.clear()
        if (ClipboardLinkBar.target != null) ClipboardLinkBar.clear()
    }

    // 系统「默认打开」把校园链接交给盒子这一趟：不冒任何剪贴板提醒（气泡、消息条都不冒）。
    // 已经冒出来的、正是刚打开那条的剪贴板提醒收回（盒子本来就在前台时可能刚冒出来）；别的链接的提醒不动。
    // 还没显示出去的待提醒不在这里丢掉：显示循环会等这次抑制结束（落地记已提醒 → 作废；撤销 → 照常提醒）。
    // 抑制被导航落地清掉（suppressedTarget 变 null）时不在这里做任何事：那是恢复正常的信号，不是要收回提醒。
    LaunchedEffect(suppressedTarget) {
        val target = suppressedTarget ?: return@LaunchedEffect
        if (shownClipboardBubbleTarget()?.let(ClipboardSchoolLink::isSuppressedTarget) == true) ProactiveBubbleHost.clear()
        if (ClipboardLinkBar.target?.let(ClipboardSchoolLink::isSuppressedTarget) == true) ClipboardLinkBar.clear()
    }

    // 每次回到前台（RESUMED）且窗口有焦点读一次；开关一打开也立刻读一次。
    // 离开前台时 repeatOnLifecycle 把里面的协程取消，下次回前台再从头执行——这期间不读剪贴板。
    LaunchedEffect(enabled, focused, lifecycle) {
        if (!enabled || !focused) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                // 等这一帧画完再读：剪贴板检查不抢启动
                withFrameNanos { }
                val hit = withContext(Dispatchers.IO) { ClipboardSchoolLink.findNew(context) }
                // 读到的这次复制先都放进 pending（包括正被默认打开抑制着的那条）：
                // 是否显示由显示循环现读抑制状态决定——落地记了已提醒就作废，撤销抑制后照常提醒，
                // 别的链接不受这次默认打开影响。
                if (hit != null) pending = hit
                // 留在 RESUMED 里；下一次回前台由 repeatOnLifecycle 重新执行本块
                awaitCancellation()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 读剪贴板失败（厂商限制等）不影响盒子，也不记成「提醒过」
                Log.w("ClipboardLink", "检查剪贴板失败", e)
            }
        }
    }

    // 注意不把 suppressedTarget 放进 key：抑制在导航落地时被清掉、或新一次默认打开置位，都不该重启这个显示流程。
    // 待显示的是否被抑制由循环里现读（recheckPending 在同一把锁里判断），新抑制到来时上面的 effect 会作废匹配的 pending。
    LaunchedEffect(pending, enabled, focused) {
        val hit = pending ?: return@LaunchedEffect
        if (!enabled) {
            pending = null
            return@LaunchedEffect
        }
        if (!focused) return@LaunchedEffect
        // 落点不是一次定死的：等的时候抽屉可能开了（气泡位被盖住 → 该走底部消息条）、浮层或独立窗口抽屉
        // 可能盖上又收起、别的气泡可能冒完又冒新的。每显示一次之前都按此刻的状态重选落点，
        // 直到真正显示出去，或复核发现这次复制已经不值得提醒。
        display@ while (true) {
            if (!enabled || !focused) return@LaunchedEffect
            // 有自带独立窗口的抽屉开着（WindowBottomSheet，如「新建待办」「添加日程」）：主窗口里的气泡与底部消息条
            // 都会被它整个挡住。先留着不显示、也不记「已提醒」，等它关了再提醒——宁可晚一拍，也别让提醒没人看见。
            if (OpenDrawers.anyWindowOpen) {
                snapshotFlow { !OpenDrawers.anyWindowOpen }.first { it }
                if (!enabled) return@LaunchedEffect
            }
            // 同窗口的 MorphSheet / MorphDialog / 菜单（根部覆盖层里的交互层）画在消息条和气泡之上并吃掉全部触摸：
            // 等它们收起再出提醒，免得提醒显示在它们下面被挡住、却已经记成「已提醒」。
            if (overlayHost != null && overlayHost.blocking) {
                snapshotFlow { overlayHost.blocking }.first { !it }
                // 等它收起后宿主会重组；先让出一帧再决定落点，别拿浮层还开着时的旧 bubbleSlotReady
                withFrameNanos { }
                if (!enabled) return@LaunchedEffect
            }
            // 有没有半屏抽屉盖着底栏以此刻的计数为准（不读调用方传进来的旧布尔值）
            if (!bubbleSlotReady() || OpenDrawers.anyOpen) {
                // 主界面有半屏抽屉盖着底栏 / 不在主界面（压栈子页 / 小岱页 / 大半屏小岱）：底部消息条，不等气泡位
                when (val check = recheck(context, hit)) {
                    is PendingRecheck.Changed -> {
                        pending = check.next
                        return@LaunchedEffect
                    }
                    PendingRecheck.Deferred -> {
                        awaitSuppressionChanged()
                        continue@display
                    }
                    PendingRecheck.Done -> {
                        pending = null
                        return@LaunchedEffect
                    }
                    PendingRecheck.Current -> {
                        // 复核是 IO 挂起调用：等它返回的这段时间里状态可能又变了（抽屉关了 / 浮层或独立窗口抽屉又开了 /
                        // 焦点丢了）。发布之前按此刻的状态再核一次，别把消息条画在刚打开的浮层下面、或记成已提醒却看不见。
                        if (!enabled || !focused) return@LaunchedEffect
                        if (OpenDrawers.anyWindowOpen || overlayHost?.blocking == true || (bubbleSlotReady() && !OpenDrawers.anyOpen)) continue@display
                        // 复核返回后抑制可能刚被置位（新一次默认打开）：现读一次，别抢在默认打开前冒出来
                        if (ClipboardSchoolLink.isSuppressedTarget(hit.target)) {
                            awaitSuppressionChanged()
                            continue@display
                        }
                        ClipboardSchoolLink.markAlerted(context, hit)
                        // 带上本窗口的身份：消息条只在叫出它的这个窗口里画（主界面与独立页各挂一个宿主）
                        ClipboardLinkBar.show(hit.target, window)
                        pending = null
                        return@LaunchedEffect
                    }
                }
            }
            // 主界面：小岱球头顶冒泡；别的气泡在冒时先让位，等它冒完。
            // 等的时候也盯抽屉：抽屉一开气泡位就没了，这时不再干等抽屉关，而是回到循环顶部改走底部消息条；
            // 只有气泡位仍然可用时才继续等别的气泡。
            // 这里不盯 lifecycle 状态（读它会让本层随前后台重组）；回到前台时上面的读剪贴板协程会重新跑。
            // 也盯「被默认打开抑制着」：抑制期间不占气泡位；撤销后恢复可用，落地后复核会返回 Done 不再显示。
            val toBottomBar = snapshotFlow {
                val barNow = !bubbleSlotReady() || OpenDrawers.anyOpen
                val suppressedNow = ClipboardSchoolLink.isSuppressedTarget(hit.target)
                val bubbleFree = focused && !OpenDrawers.anyWindowOpen && overlayHost?.blocking != true &&
                    ProactiveBubbleHost.message == null && !ProactiveBubbleHost.autoSuppressed
                when {
                    barNow -> true
                    suppressedNow -> null
                    bubbleFree -> false
                    else -> null
                }
            }.first { it != null }!!
            if (!enabled) return@LaunchedEffect
            if (toBottomBar) continue@display
            when (val check = recheck(context, hit)) {
                is PendingRecheck.Changed -> {
                    pending = check.next
                    return@LaunchedEffect
                }
                PendingRecheck.Deferred -> {
                    awaitSuppressionChanged()
                    continue@display
                }
                PendingRecheck.Done -> {
                    pending = null
                    return@LaunchedEffect
                }
                PendingRecheck.Current -> {
                    // 同上：复核返回后再按此刻的状态确认「气泡位仍然可用」才发布；变了就回到循环顶部重选落点
                    if (!enabled || !focused) return@LaunchedEffect
                    val stillBubble = bubbleSlotReady() && !OpenDrawers.anyOpen && !OpenDrawers.anyWindowOpen &&
                        overlayHost?.blocking != true && ProactiveBubbleHost.message == null && !ProactiveBubbleHost.autoSuppressed
                    if (!stillBubble) continue@display
                    if (ClipboardSchoolLink.isSuppressedTarget(hit.target)) {
                        awaitSuppressionChanged()
                        continue@display
                    }
                    ClipboardSchoolLink.markAlerted(context, hit)
                    ProactiveBubbleHost.message = clipboardLinkMessage(hit.target)
                    pending = null
                    return@LaunchedEffect
                }
            }
        }
    }
}

/**
 * 挂起直到「默认打开抑制」不再是当前这一次（导航落地记了已提醒 / 导航失败被撤销 / 开关关掉）：
 * 返回后调用方回到循环顶部，按同一把锁里的复核结果决定照常显示还是作废。
 */
private suspend fun awaitSuppressionChanged() {
    snapshotFlow { ClipboardSchoolLink.suppressedTarget }.first { it == null }
}

/** 正在冒的剪贴板气泡说的是哪条链接；不是剪贴板气泡（或没在冒）返回 null。 */
private fun shownClipboardBubbleTarget(): String? =
    ProactiveBubbleHost.message
        ?.takeIf { it.id == ClipboardSchoolLink.MESSAGE_ID }
        ?.let { (it.openRoute as? AppRoute.Browser)?.url }

/**
 * 展示前复核：延迟显示的提醒可能已经过期（等抽屉、等浮层、等别的气泡期间，剪贴板被清空或换成别的内容）。
 * 在 [ClipboardSchoolLink] 的同一把锁里重读剪贴板并核对开关与抑制状态：还是同一次复制且没被默认打开压住才放行；
 * 换成了新的一次复制就换成新的继续走；已经不再值得提醒或已被默认打开记为已提醒就作废。
 * 宁可晚一拍，也不拿旧目标冒充「剪贴板里的链接」。
 */
private suspend fun recheckPending(context: Context, hit: ClipboardLinkHit): PendingRecheck {
    return withContext(Dispatchers.IO) { ClipboardSchoolLink.recheckPending(context, hit) }
}
