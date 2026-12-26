package com.xjtu.toolbox.ui.input

import androidx.compose.foundation.Indication
import androidx.compose.foundation.LocalIndication
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import com.xjtu.toolbox.ui.components.SinkGlowFeedback
import com.xjtu.toolbox.ui.theme.LocalIsDarkTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType

/**
 * 界面按哪种输入方式定手感（#1060）。页面不判断平台，只在组件里读 [LocalInputProfile]。
 *
 * [Pointer] 只是多出键鼠的操作方式并缩短动效，触屏手势照样能用：带触摸屏的电脑、手机浏览器也走这一档。
 */
enum class InputProfile {
    /** 触屏：按压反馈缓，靠下拉、横滑、长按操作。 */
    Touch,

    /** 鼠标键盘：有悬停反馈，按压反馈短，手势都有按键或按钮替代。 */
    Pointer;

    val isPointer: Boolean get() = this == Pointer

    /** 转场、错峰这类时长：[touchMs] 是触屏的值，指针档取一半。 */
    fun motionMs(touchMs: Int): Int = if (isPointer) touchMs / 2 else touchMs

    fun motionMs(touchMs: Long): Long = if (isPointer) touchMs / 2 else touchMs
}

/** 当前档位，由 `XJTUToolBoxTheme` 按平台提供；不在主题里时按触屏。 */
val LocalInputProfile = staticCompositionLocalOf { InputProfile.Touch }

/** 本平台的档位：桌面、Web 为指针，安卓为触屏。 */
expect val platformInputProfile: InputProfile

/** 可点卡片的按压形变：触屏下沉，指针不形变、只有底色变化。直接用 [PressableCard][com.xjtu.toolbox.ui.components.PressableCard] 就都有了。 */
@Composable
internal fun appPressFeedbackType(): PressFeedbackType =
    if (LocalInputProfile.current.isPointer) PressFeedbackType.None else PressFeedbackType.Sink

/** 可点元素的按压：触屏是下沉加变暗（[SinkGlowFeedback]），指针用全局的悬停 / 按压底色。都按节点的裁剪画，圆角元素先 `clip`。卡片里的一行 [sink] 给 false，下沉会露出上下两行之间的缝。 */
@Composable
fun appSinkFeedback(sink: Boolean = true): Indication {
    if (LocalInputProfile.current.isPointer) return LocalIndication.current
    val dark = LocalIsDarkTheme.current
    return remember(dark, sink) { SinkGlowFeedback(dark, sink) }
}
