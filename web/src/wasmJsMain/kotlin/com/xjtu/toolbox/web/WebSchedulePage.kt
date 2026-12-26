package com.xjtu.toolbox.web

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.core.net.ApiMode
import com.xjtu.toolbox.core.net.CampusAccountsApi
import com.xjtu.toolbox.core.net.CampusApi
import com.xjtu.toolbox.demo.AccountPageScope
import com.xjtu.toolbox.demo.DemoScheduleHost
import com.xjtu.toolbox.platform.showBriefMessage
import com.xjtu.toolbox.schedule.CustomCourse
import com.xjtu.toolbox.schedule.ScheduleHost
import com.xjtu.toolbox.ui.components.TextLink
import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** localStorage 已按源隔离。再区分同源的两种后端和账号，显示名不作 Serve 的存储键。 */
internal data class WebScheduleOwner(val key: String, val label: String)

internal suspend fun readScheduleOwner(client: HttpClient, mode: ApiMode): WebScheduleOwner? {
    return when (mode) {
        ApiMode.SERVE -> {
            val snapshot = CampusAccountsApi(client, API_BASE, mode).accounts()
            if (!snapshot.authenticated) return null
            val active = snapshot.accounts.singleOrNull { it.active } ?: return null
            val key = snapshot.activeScheduleKey ?: return null
            WebScheduleOwner("web:serve:$key", "Serve 账号 ${active.id}")
        }
        ApiMode.CAMPUS_API -> {
            val status = CampusApi(client, API_BASE, mode).status()
            val user = status.username?.trim()?.takeIf { it.isNotEmpty() && status.authenticated } ?: return null
            WebScheduleOwner("web:campus:$user", "campus-api 账号 ****${user.takeLast(4)}")
        }
    }
}

/** 直接打开日程或刷新也要确认账号，不能依赖用户先进入账号管理页。 */
@Composable
internal fun WebSchedulePage(
    client: HttpClient,
    mode: ApiMode,
    authorized: Boolean,
    demo: DemoScheduleHost?,
    content: @Composable ColumnScope.(ScheduleHost) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        if (demo != null) {
            content(demo)
            return@Column
        }
        WebScheduleGapNote(mode)
        var attempt by remember { mutableIntStateOf(0) }
        val generation = serveIdentityGeneration
        key(client, mode, authorized, generation, attempt) {
            var owner by remember { mutableStateOf<WebScheduleOwner?>(null) }
            var loading by remember { mutableStateOf(true) }
            LaunchedEffect(Unit) {
                try {
                    if (mode != ApiMode.SERVE || authorized) owner = readScheduleOwner(client, mode)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // 断网时仍可读课表缓存，但不猜测本地日程归属。
                } finally {
                    loading = false
                }
            }
            val current = owner
            if (loading) {
                WebGapNote("正在确认日程账号…")
                return@key
            }
            val host = remember(current) { WebScheduleHost(client, mode, current) }
            if (current == null) {
                WebGapNote("暂时无法确认账号，已隐藏自建日程。请确认已登录并使用新版服务器。")
                TextLink(text = "重试", onClick = { attempt++ })
            } else {
                UnassignedCourses(host, current) {
                    readScheduleOwner(client, mode) == current && generation == serveIdentityGeneration
                }
            }
            // ScheduleScreen 使用固定的「schedule」ViewModel 键，切号时须连同旧订阅一起释放。
            AccountPageScope(current, demo = false) { content(host) }
        }
    }
}

@Composable
private fun UnassignedCourses(
    host: WebScheduleHost,
    owner: WebScheduleOwner,
    isCurrent: suspend () -> Boolean,
) {
    val courses = host.customCourses
    val scope = rememberCoroutineScope()
    val generation = serveIdentityGeneration
    var pending by remember(host) { mutableStateOf(emptyList<CustomCourse>()) }
    var busy by remember(host) { mutableStateOf(false) }
    LaunchedEffect(host) {
        try {
            pending = courses.snapshotForAppend("")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            showBriefMessage("旧日程读取失败，未更改归属")
        }
    }
    if (pending.isEmpty()) return
    WebGapNote("此浏览器有 ${pending.size} 条旧版自建日程未分配账号。确认都属于你后，可将所有学期的这些日程归入${owner.label}。暂不归入会保留原数据。")
    Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        TextLink(text = "暂不归入", enabled = !busy, onClick = { pending = emptyList() })
        TextLink(text = "归入当前账号", enabled = !busy, onClick = {
            busy = true
            scope.launch {
                try {
                    check(isCurrent())
                    courses.claimUnassigned(owner.key, pending) { generation == serveIdentityGeneration }
                    pending = emptyList()
                    showBriefMessage("已将旧日程归入当前账号")
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    showBriefMessage("归属未更改，请刷新后核对账号和日程")
                } finally {
                    busy = false
                }
            }
        })
    }
}
