package com.xjtu.toolbox.platform

import platform.Foundation.NSProcessInfo

/**
 * iOS 侧安全存储占位实现。
 * 真实 Keychain 接入归属 #1184，由 @yibinlin6 接入。
 */
actual fun secureKeyValueStore(name: String, legacyFallbackName: String?): KeyValueStore =
    throw NotImplementedError("iOS 侧钥匙串由 #1184 @yibinlin6 接入")

/** 清除指定密文存储，待 #1184 Keychain 接入。 */
actual fun wipeSecureStore(name: String): Unit =
    throw NotImplementedError("iOS 侧钥匙串由 #1184 @yibinlin6 接入")

/** iOS 单调时钟（毫秒），取系统运行时长。 */
actual fun elapsedRealtimeMs(): Long =
    (NSProcessInfo.processInfo.systemUptime * 1000.0).toLong()

/** iOS 设备指纹兜底种子字段。 */
actual fun stableDeviceFingerprintFields(): List<String> = listOf("iOS")
