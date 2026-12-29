package com.xjtu.toolbox.desktop

import java.io.File

/**
 * macOS Sparkle 自动更新入口（JNI 实现在 `desktop/src/main/native/sparkle_bridge.m`）。
 * 只有经 `packageReleaseDmg` 嵌入 `Sparkle.framework` 的 macOS 安装包返回 `isSupported = true`；
 * `./gradlew :desktop:run` 或其他平台一律回退到 [DesktopUpdate] 的发布页检查。
 */
internal object SparkleBridge {
    private val loaded: Boolean by lazy { loadNativeLibrary() }

    val isSupported: Boolean
        get() = loaded && nativeAvailable()

    fun start() {
        if (isSupported) nativeStart()
    }

    fun checkForUpdates() {
        if (isSupported) nativeCheckForUpdates()
    }

    fun automaticallyChecksForUpdates(): Boolean =
        if (isSupported) nativeGetAutomaticallyChecks() else false

    fun setAutomaticallyChecksForUpdates(enabled: Boolean) {
        if (isSupported) nativeSetAutomaticallyChecks(enabled)
    }

    private fun loadNativeLibrary(): Boolean {
        if (!System.getProperty("os.name").orEmpty().startsWith("Mac", ignoreCase = true)) return false
        return runCatching {
            // 安装包里 desktop.jar 位于 Contents/app/，桥接库位于 Contents/Frameworks/
            val jarFile = File(SparkleBridge::class.java.protectionDomain.codeSource.location.toURI())
            val bundledLib = jarFile.parentFile?.parentFile?.let { File(it, "Frameworks/libdzhzsparkle.dylib") }
            if (bundledLib != null && bundledLib.isFile) {
                System.load(bundledLib.absolutePath)
            } else {
                System.loadLibrary("dzhzsparkle")
            }
            true
        }.getOrDefault(false)
    }

    @JvmStatic
    private external fun nativeAvailable(): Boolean

    @JvmStatic
    private external fun nativeStart()

    @JvmStatic
    private external fun nativeCheckForUpdates()

    @JvmStatic
    private external fun nativeGetAutomaticallyChecks(): Boolean

    @JvmStatic
    private external fun nativeSetAutomaticallyChecks(enabled: Boolean)
}
