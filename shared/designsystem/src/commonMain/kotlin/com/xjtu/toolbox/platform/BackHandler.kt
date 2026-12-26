@file:Suppress("OPT_IN_USAGE")
@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.xjtu.toolbox.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import com.xjtu.toolbox.ui.components.LocalPageVisible
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** 跨端「返回」处理。所在的页看不见时（藏着的底栏页、被子页盖住）不接，返回归看得见的那一页。 */
@Composable
fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    androidx.compose.ui.backhandler.BackHandler(enabled = enabled && LocalPageVisible.current.value, onBack = onBack)
}

/**
 * 跟着手指走的「返回」：拉的过程中每次报 [onProgress]（0..1），松手退回上一级调 [onBack]，放弃调 [onCancel]。
 * 按返回键没有中间过程，直接 [onBack]。
 */
@Composable
fun FollowingBackHandler(enabled: Boolean, onProgress: suspend (Float) -> Unit, onCancel: suspend () -> Unit, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val progress by rememberUpdatedState(onProgress)
    val cancel by rememberUpdatedState(onCancel)
    val back by rememberUpdatedState(onBack)
    androidx.compose.ui.backhandler.PredictiveBackHandler(enabled = enabled && LocalPageVisible.current.value) { events ->
        try {
            events.collect { progress(it.progress.coerceIn(0f, 1f)) }
        } catch (e: CancellationException) {
            scope.launch { cancel() }
            throw e
        }
        back()
    }
}
