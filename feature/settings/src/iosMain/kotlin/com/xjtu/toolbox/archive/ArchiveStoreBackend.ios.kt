@file:OptIn(ExperimentalForeignApi::class)

package com.xjtu.toolbox.archive

import com.xjtu.toolbox.platform.keyValueStoreRootPath
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import platform.Foundation.NSFileManager
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.stringWithContentsOfFile

/** iOS 侧的 store 投影（只读）：读 `keyValueStore` 在 Application Support 下落的 `<name>.json`。 */
actual fun archiveDataRoot(): String? = keyValueStoreRootPath()

actual fun archiveStoreBackend(): ArchiveStoreBackend = IosStoreBackend(keyValueStoreRootPath())

private class IosStoreBackend(private val root: String) : ArchiveStoreBackend {

    override fun storeNames(): List<String> =
        (NSFileManager.defaultManager.contentsOfDirectoryAtPath(root, null) ?: emptyList<Any?>())
            .filterIsInstance<String>()
            .filter { it.endsWith(".json") }
            .map { it.removeSuffix(".json") }
            .sorted()

    override fun readStore(rawName: String): StoreSnapshot? {
        if (!ArchivePaths.isSafeSegment(rawName)) return null
        val text = NSString.stringWithContentsOfFile("$root/$rawName.json", NSUTF8StringEncoding, null) ?: return null
        val obj = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        val keys = linkedMapOf<String, StoreValue>()
        obj.forEach { (k, v) -> keys[k] = inferNulSeparated(v.jsonPrimitive.content) }
        return ArchiveCodec.normalizeWrittenAt(rawName, keys)
    }
}
