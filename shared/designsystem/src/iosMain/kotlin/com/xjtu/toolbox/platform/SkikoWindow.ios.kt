package com.xjtu.toolbox.platform

import com.xjtu.toolbox.ui.HapticFeel
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.UIKit.UIApplication
import platform.UIKit.UIImpactFeedbackGenerator
import platform.UIKit.UIImpactFeedbackStyle
import platform.UIKit.UINotificationFeedbackGenerator
import platform.UIKit.UINotificationFeedbackType
import platform.UIKit.UIScreen
import platform.UIKit.UIUserInterfaceStyle

/** iOS 默认窗口能力封装，保留原有 UIKit 触感、状态栏、屏幕常亮与设备短边语义。 */
@OptIn(ExperimentalForeignApi::class)
internal object IosSkikoWindow : SkikoWindow {
    override val useShortEdge: Boolean = true
    override val screenShortEdgeDp: Int
        get() = UIScreen.mainScreen.bounds.useContents { minOf(size.width, size.height) }.toInt()

    private var screenOnCount = 0

    override fun haptic(feel: HapticFeel) {
        when (feel) {
            HapticFeel.TICK, HapticFeel.CLICK ->
                UIImpactFeedbackGenerator(style = UIImpactFeedbackStyle.UIImpactFeedbackStyleMedium).impactOccurred()
            HapticFeel.LOW_TICK ->
                UIImpactFeedbackGenerator(style = UIImpactFeedbackStyle.UIImpactFeedbackStyleLight).impactOccurred()
            HapticFeel.SUCCESS ->
                UINotificationFeedbackGenerator().notificationOccurred(UINotificationFeedbackType.UINotificationFeedbackTypeSuccess)
            HapticFeel.ERROR ->
                UINotificationFeedbackGenerator().notificationOccurred(UINotificationFeedbackType.UINotificationFeedbackTypeError)
        }
    }

    /** 只在 App 的深浅与系统不一样时才覆盖。一直覆盖的话，系统切深色传不进来，「跟随系统」就不动了。 */
    override fun setSystemBars(darkTheme: Boolean) {
        val systemDark = UIScreen.mainScreen.traitCollection.userInterfaceStyle ==
            UIUserInterfaceStyle.UIUserInterfaceStyleDark
        UIApplication.sharedApplication.keyWindow?.overrideUserInterfaceStyle = when {
            darkTheme == systemDark -> UIUserInterfaceStyle.UIUserInterfaceStyleUnspecified
            darkTheme -> UIUserInterfaceStyle.UIUserInterfaceStyleDark
            else -> UIUserInterfaceStyle.UIUserInterfaceStyleLight
        }
    }

    override fun acquireScreenOn(): () -> Unit {
        if (screenOnCount++ == 0) {
            UIApplication.sharedApplication.idleTimerDisabled = true
        }
        var released = false
        return {
            if (!released) {
                released = true
                if (--screenOnCount == 0) {
                    UIApplication.sharedApplication.idleTimerDisabled = false
                }
            }
        }
    }
}

internal actual fun defaultSkikoWindow(): SkikoWindow? = IosSkikoWindow
