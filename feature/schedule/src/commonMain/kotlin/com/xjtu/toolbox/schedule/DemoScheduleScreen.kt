package com.xjtu.toolbox.schedule

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.xjtu.toolbox.demo.DemoScheduleHost
import com.xjtu.toolbox.demo.DemoScheduleSource
import com.xjtu.toolbox.ui.components.AppPageScaffold
import com.xjtu.toolbox.ui.glass.GlassTopAppBar
import com.xjtu.toolbox.ui.glass.rememberCouiTopAppBarScrollBehavior

/** 每次进入时拥有独立的 ViewModelStore，退回后连同样例状态一起释放。 */
@Composable
fun DemoScheduleScreen(host: DemoScheduleHost, onExit: () -> Unit, nextUp: String? = null) {
    val owner = remember(host) {
        object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }
    }
    DisposableEffect(owner) { onDispose { owner.viewModelStore.clear() } }
    var actions by remember(host) { mutableStateOf<(@Composable RowScope.() -> Unit)?>(null) }
    var bottomContent by remember(host) { mutableStateOf<(@Composable () -> Unit)?>(null) }
    val scroll = rememberCouiTopAppBarScrollBehavior()
    AppPageScaffold(topBar = {
        GlassTopAppBar(
            title = "演示课表",
            subtitle = listOfNotNull("${DemoScheduleSource.NAME} · ${DemoScheduleSource.STUDENT_ID}", nextUp).joinToString(" · "),
            glass = null,
            scrollBehavior = scroll,
            onBack = onExit,
            actions = { actions?.invoke(this) },
            bottomContent = { bottomContent?.invoke() },
        )
    }) { padding ->
        CompositionLocalProvider(
            LocalViewModelStoreOwner provides owner,
            LocalUseSavedCourseColors provides false,
        ) {
            Box(Modifier.fillMaxSize().padding(padding)) {
                ScheduleScreen(
                    host = host,
                    onActionsChange = { actions = it },
                    onBottomContentChange = { bottomContent = it },
                    topAppBarScrollBehavior = scroll,
                )
            }
        }
    }
}
