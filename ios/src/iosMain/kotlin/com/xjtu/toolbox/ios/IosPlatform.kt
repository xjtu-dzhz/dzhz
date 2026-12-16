package com.xjtu.toolbox.ios

import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import kotlin.time.Clock

/** 用系统浏览器（Safari）打开外链。 */
internal fun openInSafari(url: String) {
    val target = NSURL.URLWithString(url) ?: return
    UIApplication.sharedApplication.openURL(target, emptyMap<Any?, Any?>(), null)
}

internal fun nowMs(): Long = Clock.System.now().toEpochMilliseconds()
