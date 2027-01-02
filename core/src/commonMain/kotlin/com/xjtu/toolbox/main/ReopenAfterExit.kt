package com.xjtu.toolbox.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import com.xjtu.toolbox.nav.awaitWindowSettled

/**
 * 页面登录过期、已经自己退回后，等它退完再重新打开。没退完就打开同一页，导航会接着用正在退场的那一页，
 * 连同里面过期的数据和出错提示，等于没有重开。
 *
 * [pending] 由 [open] 清掉，不能提前清：它一变，这里的等待就会被取消，再也打不开。
 */
@Composable
fun <T : Any> ReopenAfterExit(pending: T?, open: (T) -> Unit) {
    val reopen by rememberUpdatedState(open)
    LaunchedEffect(pending) {
        val request = pending ?: return@LaunchedEffect
        // 出栈后隔一帧退场动画才起步，起步前看起来像已经停稳
        withFrameNanos { }
        awaitWindowSettled()
        reopen(request)
    }
}
