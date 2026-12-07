package com.xjtu.toolbox.schedule

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.xjtu.toolbox.demo.DemoScheduleHost
import com.xjtu.toolbox.ui.glass.PageScaffold
import com.xjtu.toolbox.ui.glass.rememberCouiTopAppBarScrollBehavior

/** 每次进入时拥有独立的 ViewModelStore，退回后连同样例状态一起释放。 */
@Composable
fun DemoScheduleScreen(host: DemoScheduleHost, onExit: () -> Unit) {
    val owner = remember(host) {
        object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }
    }
    DisposableEffect(owner) { onDispose { owner.viewModelStore.clear() } }
    var actions by remember(host) { mutableStateOf<(@Composable RowScope.() -> Unit)?>(null) }
    var bottomContent by remember(host) { mutableStateOf<(@Composable () -> Unit)?>(null) }
    val scroll = rememberCouiTopAppBarScrollBehavior()
    PageScaffold(
        title = "日程",
        onBack = onExit,
        scrollBehavior = scroll,
        actions = { actions?.invoke(this) },
        bottomContent = { bottomContent?.invoke() },
    ) { page ->
        CompositionLocalProvider(
            LocalViewModelStoreOwner provides owner,
            LocalUseSavedCourseColors provides false,
        ) {
            ScheduleScreen(
                host = host,
                onActionsChange = { actions = it },
                onBottomContentChange = { bottomContent = it },
                contentTopPadding = page.top,
                topAppBarScrollBehavior = scroll,
            )
        }
    }
}
