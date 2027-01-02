package com.xjtu.toolbox.archive

import com.xjtu.toolbox.platform.keyValueStoreRoot
import java.io.File
import java.util.Properties

/** 桌面（jvm）侧的 store 投影（只读）。 */
actual fun archiveDataRoot(): String? = keyValueStoreRoot().absolutePath

actual fun archiveStoreBackend(): ArchiveStoreBackend = JvmStoreBackend(keyValueStoreRoot())

internal class JvmStoreBackend(private val root: File) : ArchiveStoreBackend {

    override fun storeNames(): List<String> =
        root.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".properties") }
            ?.map { it.name.removeSuffix(".properties") }
            ?.sorted()
            ?: emptyList()

    override fun readStore(rawName: String): StoreSnapshot? {
        if (!ArchivePaths.isSafeSegment(rawName)) return null
        val rootCanonical = runCatching { root.canonicalFile }.getOrNull() ?: return null
        val file = runCatching { File(rootCanonical, "$rawName.properties").canonicalFile }.getOrNull() ?: return null
        if (!file.toPath().startsWith(rootCanonical.toPath()) || file.toPath() == rootCanonical.toPath()) return null
        if (!file.exists()) return null
        val props = Properties()
        runCatching { file.inputStream().use { props.load(it) } }
        val keys = linkedMapOf<String, StoreValue>()
        props.stringPropertyNames().forEach { key ->
            val value = props.getProperty(key) ?: return@forEach
            keys[key] = inferValue(value)
        }
        return ArchiveCodec.normalizeWrittenAt(rawName, keys)
    }
}

/** 桌面：Properties 只有字符串，带标签值靠反推；`set` 用 `\u0000` 分隔（与 `SecureStore.jvm.kt` 一致）。 */
private fun inferValue(raw: String): StoreValue {
    if (raw.contains('\u0000')) {
        return StoreValue.SetValue(raw.split('\u0000').filter { it.isNotEmpty() })
    }
    raw.toBooleanStrictOrNull()?.let { return StoreValue.B(it) }
    raw.toIntOrNull()?.takeIf { it.toString() == raw }?.let { return StoreValue.I(it) }
    raw.toLongOrNull()?.takeIf { it.toString() == raw }?.let { return StoreValue.L(it) }
    raw.toFloatOrNull()?.takeIf { it.isFinite() && it.toString() == raw }?.let { return StoreValue.F(it) }
    return StoreValue.S(raw)
}
