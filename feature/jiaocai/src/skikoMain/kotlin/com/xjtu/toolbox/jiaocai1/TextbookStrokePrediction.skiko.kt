package com.xjtu.toolbox.jiaocai1

import androidx.compose.runtime.Composable
import androidx.compose.ui.input.pointer.PointerEvent

// 只用已采样的笔迹，手势是否取消由公共逻辑判断。
@Composable
internal actual fun rememberTextbookStrokePredictor(): TextbookStrokePredictor? = null

internal actual fun PointerEvent.platformStrokeCancelled(): Boolean? = null
