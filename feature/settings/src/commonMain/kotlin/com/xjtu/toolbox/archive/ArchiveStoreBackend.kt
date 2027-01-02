package com.xjtu.toolbox.archive

/** 端内 store 投影。 */
interface ArchiveStoreBackend {
    /** 端上真实存在的 store 名（原样，含后缀，如 `schedule_cache_2253415556`）。 */
    fun storeNames(): List<String>

    /** 读一个 store 的全部键；不存在 ⇒ null。 */
    fun readStore(rawName: String): StoreSnapshot?

    /** 一次导出全部存储；浏览器可在一次枚举中按存储名分组。 */
    fun readAllStores(): List<StoreSnapshot> = storeNames().mapNotNull(::readStore)

    /** 端上存在的 store 里，registry 标了「不进档案」的。 */
    fun excludedNames(): List<String> = emptyList()
}

/**
 * 落盘只有文本的端（桌面、网页、iOS、鸿蒙）按内容认类型；集合各端分隔方式不同，先自己认出来。
 *
 * 写回去和原文一样才算数字，否则 `007`、`3.10`、`1234567f` 会被改掉，同步到别的设备就真的变了。
 * 各端用同一份：认得不一样的话，同一个值会被来回改写。
 */
fun inferStoreValue(raw: String): StoreValue =
    raw.toBooleanStrictOrNull()?.let { StoreValue.B(it) }
        ?: raw.toIntOrNull()?.takeIf { it.toString() == raw }?.let { StoreValue.I(it) }
        ?: raw.toLongOrNull()?.takeIf { it.toString() == raw }?.let { StoreValue.L(it) }
        ?: raw.toFloatOrNull()?.takeIf { it.isFinite() && it.toString() == raw }?.let { StoreValue.F(it) }
        ?: StoreValue.S(raw)

/** 桌面和 iOS 的 [inferStoreValue]：集合以 `\u0000` 分隔。 */
fun inferNulSeparated(raw: String): StoreValue =
    if ('\u0000' in raw) StoreValue.SetValue(raw.split('\u0000').filter { it.isNotEmpty() }) else inferStoreValue(raw)

/** 本端的 store 投影（三个 actual）。 */
expect fun archiveStoreBackend(): ArchiveStoreBackend

/** 本端「数据根目录」的绝对路径。 */
expect fun archiveDataRoot(): String?
